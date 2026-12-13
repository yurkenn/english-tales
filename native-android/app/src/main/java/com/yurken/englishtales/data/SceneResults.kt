package com.yurken.englishtales.data

import android.content.Context
import androidx.core.content.edit

/** Same owner/story/revision scope and deletion contract as comprehension scores. */
internal class SceneResults(context: Context, val owner: String, name: String = FILE) {
    companion object { const val FILE = "scene_results" }
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun key(episode: SceneContent) = episode.scope(owner).key
    var sound: Boolean
        get() = prefs.getBoolean("$owner:sound", true)
        set(value) = prefs.edit { putBoolean("$owner:sound", value) }

    fun best(episode: SceneContent) = prefs.getInt("${key(episode)}:best", -1).takeIf { it >= 0 }
    fun resume(episode: SceneEpisode) =
        prefs.getString(key(episode), null)?.let { SceneRun.restore(episode, it) }

    fun resume(game: BoardRound) =
        prefs.getString(key(game), null)?.let { BoardRun.restore(game, it) }

    fun save(run: SceneRun) = save(run.episode, run.encode(), run.stars.takeIf { run.finished })
    fun save(run: BoardRun) = save(run.game, run.encode(), run.stars.takeIf { run.answered == run.game.steps.size })

    private fun save(content: SceneContent, checkpoint: String, stars: Int?) {
        val key = key(content)
        prefs.edit {
            putString(key, checkpoint)
            if (stars != null) putInt("$key:best", maxOf(stars, best(content) ?: 0))
        }
    }

    fun dismissResult(game: BoardRound) {
        if (resume(game)?.finished == true) prefs.edit { remove(key(game)) }
    }

    fun dismissResult(episode: SceneEpisode) {
        if (resume(episode)?.finished == true) prefs.edit { remove(key(episode)) }
    }
}
