package com.yurken.englishtales.ui

import android.app.*
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.content.edit
import androidx.core.net.toUri
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.AppLanguage
import com.yurken.englishtales.R
import com.yurken.englishtales.data.LearningOwner
import com.yurken.englishtales.data.LearningReminderOwner
import com.yurken.englishtales.data.LearningSyncRuntime
import com.yurken.englishtales.monetization.*
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import java.text.DateFormat
import java.util.Date

@Composable
internal fun TrialReminderControl(ui: MonetizationUi) {
    val context = LocalContext.current
    val end = ui.reminderEnd(System.currentTimeMillis(), LearningReminders.allowed(context)) ?: return
    val owner = LearningReminderOwner.current(context) as? LearningOwner.Account ?: return
    var optedIn by remember(owner.id, end) { mutableStateOf(TrialReminder.enabled(context, owner.id, end)) }
    Row(Modifier.fillMaxWidth().heightIn(min=48.dp).toggleable(optedIn, role=Role.Checkbox) {
        TrialReminder.configure(context, owner.id, if (it) end else 0)
        optedIn = it
    }, verticalAlignment=Alignment.CenterVertically) {
        Checkbox(optedIn, null)
        Text(stringResource(R.string.p_remind), Modifier.padding(start=8.dp))
    }
}

/** One opt-in for one confirmed end instant. Recheck renewal online at delivery or stay silent. */
internal object TrialReminder {
    const val ACTION = "com.yurken.englishtales.TRIAL_REMINDER"
    private fun prefs(context: Context) = context.getSharedPreferences("reminders", Context.MODE_PRIVATE)
    fun enabled(context: Context, user: String, end: Long) = prefs(context).let {
        it.getString("trial_owner", null) == user && it.getLong("trial_end", 0) == end
    }
    fun configure(context: Context, user: String, end: Long) {
        prefs(context).edit {
            putString("trial_owner", user.takeIf { end > 0 })
            putLong("trial_end", end)
        }
        schedule(context)
    }
    fun schedule(context: Context) {
        val alarm = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(context, 72, Intent(context, LearningReminderReceiver::class.java)
            .setAction(ACTION), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        alarm.cancel(intent)
        val at = prefs(context).getLong("trial_end", 0) - TWO_DAYS
        if (at > System.currentTimeMillis() && LearningReminders.allowed(context))
            alarm.set(AlarmManager.RTC_WAKEUP, at, intent)
    }
    // Called on the reminder receiver's worker thread, never on the main thread.
    fun deliver(base: Context) {
        val user = LearningReminderOwner.current(base) as? LearningOwner.Account ?: return
        val end = prefs(base).getLong("trial_end", 0)
        fun eligible() = enabled(base, user.id, end) && LearningReminders.allowed(base) &&
            System.currentTimeMillis() in (end - TWO_DAYS) until end &&
            LearningSyncRuntime.ensureRestored(base).current?.userId == user.id
        if (!eligible()) return
        val status = runBlocking { withTimeout(6_000) { PremiumBilling.status(base, user.id) { eligible() } } }
        if (status.renewingTrialEnd != end || !eligible()) return
        LearningReminderOwner.ifCurrent(base, user) {
            val context = AppLanguage.wrap(base)
            val manager = context.getSystemService(NotificationManager::class.java)
            val title = context.getString(R.string.p_name)
            if (Build.VERSION.SDK_INT >= 26) manager.createNotificationChannel(
                NotificationChannel("premium_reminder", title, NotificationManager.IMPORTANCE_DEFAULT))
            val date = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT,
                AppLanguage.locale(context)).format(Date(end))
            val message = context.getString(R.string.p_notice, date)
            val manage = PendingIntent.getActivity(context, 73, Intent(Intent.ACTION_VIEW,
                MANAGE_SUBSCRIPTION.toUri()), PendingIntent.FLAG_IMMUTABLE)
            @Suppress("DEPRECATION")
            val builder = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, "premium_reminder")
                else Notification.Builder(context)
            manager.notify(72, builder.setSmallIcon(R.drawable.ic_notification).setContentTitle(title)
                .setContentText(message).setStyle(Notification.BigTextStyle().bigText(message))
                .setAutoCancel(true).setContentIntent(manage).build())
            configure(base, user.id, 0)
        }
    }
}
