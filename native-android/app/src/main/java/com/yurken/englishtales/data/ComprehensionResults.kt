package com.yurken.englishtales.data

import android.content.Context
import androidx.core.content.edit

data class QuizScore(val correct: Int, val total: Int)

data class QuizScope(val ownerId: String, val storyId: String, val revisionId: String) {
    internal val key get() = "$ownerId:${storyId.length}:$storyId$revisionId"
}

// The legacy "comprehension" file has no ownership information. Never read or migrate it.
/** Local comprehension results per story (Q5.3); device-only, never synced or sent anywhere. */
class ComprehensionResults(context: Context, name: String = FILE) {
    companion object { internal const val FILE = "comprehension_scoped" }
    private val prefs = context.applicationContext.getSharedPreferences(name, Context.MODE_PRIVATE)

    fun best(scope: QuizScope): QuizScore? = prefs.getString(scope.key, null)?.split('/')?.let { parts ->
        runCatching { QuizScore(parts[0].toInt(), parts[1].toInt()) }.getOrNull()
    }

    /** Keeps the best ratio; a retry never lowers it. */
    fun record(scope: QuizScope, score: QuizScore): QuizScore {
        require(score.total > 0 && score.correct in 0..score.total)
        val previous = best(scope)
        val kept = if (previous == null || score.correct * previous.total > previous.correct * score.total) score else previous
        prefs.edit { putString(scope.key, "${kept.correct}/${kept.total}") }
        return kept
    }
}
