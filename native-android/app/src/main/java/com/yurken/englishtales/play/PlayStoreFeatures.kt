package com.yurken.englishtales.play

import android.content.Context
import android.content.SharedPreferences
import androidx.activity.ComponentActivity
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import com.google.android.play.core.appupdate.AppUpdateManager
import com.google.android.play.core.appupdate.AppUpdateManagerFactory
import com.google.android.play.core.appupdate.AppUpdateOptions
import com.google.android.play.core.install.InstallStateUpdatedListener
import com.google.android.play.core.install.model.AppUpdateType
import com.google.android.play.core.install.model.InstallStatus
import com.google.android.play.core.install.model.UpdateAvailability
import com.google.android.play.core.review.ReviewManager
import com.google.android.play.core.review.ReviewManagerFactory

/**
 * Play in-app update (flexible) and review request.
 * - An available update is offered at most once per version every [UPDATE_PROMPT_GAP_MS]; a downloaded
 *   update is surfaced through [updateReady] so the UI can offer a restart.
 * - The review flow is requested once, after a finished story and one more finished activity: on a later story's
 *   result, or when leaving a finished practice. Play decides whether it shows.
 * Failures (no Play Store, sideloaded/debug installs) are ignored: neither feature may block learning.
 */
class PlayStoreFeatures(
    private val activity: ComponentActivity,
    private val updates: AppUpdateManager = AppUpdateManagerFactory.create(activity),
    private val reviews: ReviewManager = ReviewManagerFactory.create(activity),
    private val prefs: SharedPreferences = activity.getSharedPreferences("play_store_features", Context.MODE_PRIVATE),
    private val clock: () -> Long = System::currentTimeMillis
) {
    private var disposed = false
    private var reviewLoading = false

    var updateReady by mutableStateOf(false)
        private set

    private val launcher: ActivityResultLauncher<IntentSenderRequest> =
        activity.activityResultRegistry.register("play-flexible-update", ActivityResultContracts.StartIntentSenderForResult()) {}
    private val listener = InstallStateUpdatedListener { state -> if (!disposed && state.installStatus() == InstallStatus.DOWNLOADED) updateReady = true }

    init { updates.registerListener(listener) }

    fun checkForUpdate() {
        if (disposed) return
        updates.appUpdateInfo.addOnSuccessListener { info ->
            if (disposed) return@addOnSuccessListener
            if (info.installStatus() == InstallStatus.DOWNLOADED) { updateReady = true; return@addOnSuccessListener }
            if (info.updateAvailability() != UpdateAvailability.UPDATE_AVAILABLE || !info.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) return@addOnSuccessListener
            val version = info.availableVersionCode()
            val now = clock()
            if (prefs.getInt(KEY_PROMPTED_VERSION, -1) == version && now - prefs.getLong(KEY_PROMPTED_AT, 0) < UPDATE_PROMPT_GAP_MS) return@addOnSuccessListener
            prefs.edit().putInt(KEY_PROMPTED_VERSION, version).putLong(KEY_PROMPTED_AT, now).apply()
            runCatching { updates.startUpdateFlowForResult(info, launcher, AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build()) }
        }
    }

    fun completeUpdate() { if (!disposed) updates.completeUpdate() }

    /** The first story's result is left alone: that screen can carry the Premium invitation. */
    fun onStoryFinished(finishedStories: Int, fits: () -> Boolean = { true }) { if (finishedStories >= 2) requestReview(fits) }

    fun onPracticeFinished(finishedStories: Int, fits: () -> Boolean = { true }) { if (finishedStories >= 1) requestReview(fits) }

    /** The request takes a moment, so [fits] is asked again before showing: the learner may have opened the plans meanwhile. */
    private fun requestReview(fits: () -> Boolean) {
        if (disposed || reviewLoading || prefs.getBoolean(KEY_REVIEW_REQUESTED, false)) return
        reviewLoading = true
        reviews.requestReviewFlow().addOnCompleteListener { task ->
            reviewLoading = false
            if (disposed || !task.isSuccessful || !fits()) return@addOnCompleteListener
            prefs.edit().putBoolean(KEY_REVIEW_REQUESTED, true).apply()
            runCatching { reviews.launchReviewFlow(activity, task.result) }
        }
    }

    fun dispose() {
        if (disposed) return
        disposed = true
        updates.unregisterListener(listener)
        launcher.unregister()
    }

    companion object {
        const val UPDATE_PROMPT_GAP_MS = 3 * 24 * 60 * 60 * 1000L
        private const val KEY_PROMPTED_VERSION = "update_prompted_version"
        private const val KEY_PROMPTED_AT = "update_prompted_at"
        private const val KEY_REVIEW_REQUESTED = "review_requested"
    }
}

val LocalPlayStoreFeatures = staticCompositionLocalOf<PlayStoreFeatures?> { null }
