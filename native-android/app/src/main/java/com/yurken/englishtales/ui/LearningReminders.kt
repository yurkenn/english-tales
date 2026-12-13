package com.yurken.englishtales.ui

import com.yurken.englishtales.AppLanguage
import android.Manifest
import androidx.compose.ui.res.stringResource
import android.app.*
import android.content.*
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.contentDescription
import com.yurken.englishtales.MainActivity
import com.yurken.englishtales.R
import com.yurken.englishtales.data.LearningStore
import com.yurken.englishtales.data.LearningOwner
import com.yurken.englishtales.data.LearningReminderOwner
import com.yurken.englishtales.data.LeagueMemory
import com.yurken.englishtales.data.LeagueZone
import java.util.Calendar
import java.util.Locale

/** A user-selected, inexact daily reminder. No exact-alarm or network permission. */
object LearningReminders {
    internal fun deliver(context: Context, storeFactory: (LearningOwner)->LearningStore={LearningStore(context,it)},
        show: (Int,Int)->Unit={due,streak ->show(context,due,streak)}) {
        val owner=LearningReminderOwner.current(context) ?: return
        storeFactory(owner).use { store ->
            val snapshot=store.snapshot()
            // Q5.10: the reminder names the reviews that are actually waiting.
            // A streak that today has not yet extended is named, since losing it is what brings most learners back.
            if(!snapshot.dailyGoalReached) LearningReminderOwner.ifCurrent(context,owner) {show(snapshot.dueWordIds.size,if(snapshot.todaySessions==0) snapshot.streak else 0)}
        }
    }
    private fun prefs(context: Context) = context.getSharedPreferences("reminders",Context.MODE_PRIVATE)
    fun enabled(context: Context) = prefs(context).getBoolean("enabled",false)
    fun hour(context: Context) = prefs(context).getInt("hour",19)
    fun minute(context: Context) = prefs(context).getInt("minute",0)
    fun allowed(context: Context): Boolean = context.getSystemService(NotificationManager::class.java).areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT<33 || context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)==PackageManager.PERMISSION_GRANTED)
    fun configure(context: Context, enabled: Boolean, hour: Int=hour(context), minute: Int=minute(context)) {
        prefs(context).edit().putBoolean("enabled",enabled).putInt("hour",hour).putInt("minute",minute).apply()
        schedule(context)
    }
    private fun pending(context: Context) = PendingIntent.getBroadcast(context,71,Intent(context,LearningReminderReceiver::class.java).setAction("com.yurken.englishtales.REMIND"),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
    fun schedule(context: Context) {
        TrialReminder.schedule(context)
        val manager=context.getSystemService(AlarmManager::class.java)
        manager.cancel(pending(context))
        if(!enabled(context) || !allowed(context)) return
        val next=Calendar.getInstance().apply {set(Calendar.HOUR_OF_DAY,hour(context));set(Calendar.MINUTE,minute(context));set(Calendar.SECOND,0);set(Calendar.MILLISECOND,0);if(timeInMillis<=System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR,1)}
        manager.set(AlarmManager.RTC_WAKEUP,next.timeInMillis,pending(context))
    }
    /** The weekly league line for a signed-in learner whose last read put them in this week's group. */
    internal fun leagueLine(context: Context,owner: LearningOwner?,now: Long=System.currentTimeMillis()): String? {
        val account=owner as? LearningOwner.Account ?: return null
        val place=LeagueMemory.read(context,account.id)?.takeIf {it.endsAt>now} ?: return null
        return when {
            place.zone==LeagueZone.Relegation -> context.getString(R.string.league_reminder_danger,place.rank)
            place.gap!=null -> context.getString(R.string.league_reminder_gap,place.rank,place.gap)
            else -> context.getString(R.string.league_reminder_lead)
        }
    }
    fun show(base: Context,dueWords: Int=0,streakAtRisk: Int=0) {
        val context=AppLanguage.wrap(base)
        if(!enabled(context) || !allowed(context)) return
        // The league place is the strongest daily pull, so it replaces the generic line when the learner has one.
        val league=runCatching {leagueLine(context,LearningReminderOwner.current(context))}.getOrNull()
        val manager=context.getSystemService(NotificationManager::class.java)
        if(Build.VERSION.SDK_INT>=26) manager.createNotificationChannel(NotificationChannel("daily_learning",context.getString(R.string.gunluk_ogrenme_hatirlaticisi),NotificationManager.IMPORTANCE_DEFAULT))
        val open=PendingIntent.getActivity(context,72,Intent(context,MainActivity::class.java).putExtra("daily_plan_request",System.currentTimeMillis()).addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        @Suppress("DEPRECATION")
        val builder=if(Build.VERSION.SDK_INT>=26) Notification.Builder(context,"daily_learning") else Notification.Builder(context)
        // The mascot sits beside the line: sleepy when the streak is at risk, reading otherwise.
        val art=runCatching {android.graphics.BitmapFactory.decodeResource(context.resources,if(streakAtRisk>0) R.drawable.mascot_sleepy else R.drawable.mascot_reading)}.getOrNull()
        if(art!=null) builder.setLargeIcon(art)
        manager.notify(71,builder.setSmallIcon(R.drawable.ic_notification).setContentTitle(if(streakAtRisk>0) context.getString(R.string.reminder_streak_title,streakAtRisk) else context.getString(R.string.bugunku_hikayen_seni_bekliyor))
            .setContentText(if(league!=null) league else if(streakAtRisk>0 && dueWords==0) context.getString(R.string.reminder_streak_text) else if(dueWords>0) context.resources.getQuantityString(R.plurals.reminder_due_words,dueWords,dueWords) else context.getString(R.string.kisa_bir_okuma_veya_kelime)).setContentIntent(open).setAutoCancel(true).build())
    }
}

class LearningReminderReceiver: BroadcastReceiver() {
    override fun onReceive(context: Context,intent: Intent) {
        if(intent.action!=TrialReminder.ACTION && intent.action!="com.yurken.englishtales.REMIND") {LearningReminders.schedule(context);return}
        val result=goAsync()
        Thread {
            try {
                if (intent.action == TrialReminder.ACTION) TrialReminder.deliver(context) else LearningReminders.deliver(context)
            } catch (_: Exception) {
                // An unreadable account must not fall back to another owner's goal.
            } finally {
                try {LearningReminders.schedule(context)} catch (_: Exception) {
                    // Scheduling failure must still release the broadcast without crashing.
                } finally {result.finish()}
            }
        }.start()
    }
}

@Composable
fun ReminderControls() {
    val context=LocalContext.current
    var enabled by remember {mutableStateOf(LearningReminders.enabled(context))}
    var hour by remember {mutableIntStateOf(LearningReminders.hour(context))}
    var minute by remember {mutableIntStateOf(LearningReminders.minute(context))}
    var denied by remember {mutableStateOf(false)}
    val alerts=LocalTaleAlerts.current
    // Every change is confirmed, and a missing permission is said plainly rather than failing silently.
    fun announce(on: Boolean,refused: Boolean) {
        if(refused) alerts.show(context.getString(R.string.alert_reminder_denied),TaleAlertKind.Warning)
        else if(on) alerts.success(context.getString(R.string.alert_reminder_on,String.format(Locale.getDefault(),"%02d:%02d",hour,minute)))
        else alerts.show(context.getString(R.string.alert_reminder_off),TaleAlertKind.Info)
    }
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {granted ->
        enabled=granted && LearningReminders.allowed(context);denied=!enabled;LearningReminders.configure(context,enabled,hour,minute);announce(enabled,denied)
    }
    val time=String.format(Locale.getDefault(),"%02d:%02d",hour,minute)
    val title=stringResource(R.string.kendi_saatinde_hatirlat)
    val stacked=androidx.compose.ui.platform.LocalDensity.current.fontScale>1.4f
    // An orange bell tile, the title and the switch on one row; the note and a tappable time chip sit below.
    Column(Modifier.fillMaxWidth().padding(vertical=4.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(36.dp).background(TaleOrange,RoundedCornerShape(11.dp)),contentAlignment=Alignment.Center) {ReferenceIcon("bell",TaleOnOrange,Modifier.size(20.dp))}
            // Large text moves the title under the tile row so long words never split beside the switch.
            if(!stacked) Text(title,fontSize=15.sp,fontWeight=FontWeight.ExtraBold,color=TaleInk,modifier=Modifier.weight(1f))
            else Spacer(Modifier.weight(1f))
            Switch(checked=enabled,modifier=Modifier.contentLabel(stringResource(R.string.gunluk_hatirlatici)),onCheckedChange={value ->
                denied=false
                if(!value) {enabled=false;LearningReminders.configure(context,false);announce(false,false)}
                else if(Build.VERSION.SDK_INT>=33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                else {enabled=LearningReminders.allowed(context);denied=!enabled;LearningReminders.configure(context,enabled,hour,minute);announce(enabled,denied)}
            })
        }
        if(stacked) Text(title,fontSize=15.sp,fontWeight=FontWeight.ExtraBold,color=TaleInk)
        Text(stringResource(R.string.istege_baglidir_gunluk_hedefini_tamamladiysan),fontSize=12.sp,color=TaleMuted)
        Row(Modifier.heightIn(min=48.dp).background(LocalTaleColors.current.tileBlue,RoundedCornerShape(14.dp))
            .clickable(role=Role.Button) {TimePickerDialog(context,{_,h,m ->hour=h;minute=m;LearningReminders.configure(context,enabled,h,m);if(enabled) announce(true,false)},hour,minute,true).show()}
            .padding(horizontal=14.dp),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            ReferenceIcon("clock",TaleBlue,Modifier.size(18.dp))
            Text(time,fontSize=16.sp,fontWeight=FontWeight.ExtraBold,color=TaleBlue)
        }
        if(denied || (enabled && !LearningReminders.allowed(context))) {
            Text(stringResource(R.string.bildirim_izni_kapali_dilersen_cihaz),fontSize=12.sp,color=TaleMuted)
            TextButton(onClick={
                val details=Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,android.net.Uri.parse("package:${context.packageName}"))
                if(android.os.Build.VERSION.SDK_INT>=26) SafeIntents.startFirst(context,Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(android.provider.Settings.EXTRA_APP_PACKAGE,context.packageName),details)
                else SafeIntents.startFirst(context,details)
            }) {Text(stringResource(R.string.bildirim_ayarlarini_ac))}
        }
    }
}
