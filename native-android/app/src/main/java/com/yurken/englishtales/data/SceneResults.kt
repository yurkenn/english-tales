package com.yurken.englishtales.data

import android.content.Context
import androidx.core.content.edit

/** Same owner/story/revision scope and deletion contract as comprehension scores. */
internal class SceneResults(context: Context, val owner: String, name: String = FILE) {
    companion object { const val FILE = "scene_results" }
    private val prefs = context.getSharedPreferences(name, Context.MODE_PRIVATE)
    private fun key(episode: SceneEpisode) = episode.scope(owner).key
    var sound: Boolean
        get() = prefs.getBoolean("$owner:sound", true)
        set(value) = prefs.edit { putBoolean("$owner:sound", value) }

    fun best(episode: SceneEpisode) = prefs.getInt("${key(episode)}:best", -1).takeIf { it >= 0 }
    fun resume(episode: SceneEpisode) =
        prefs.getString(key(episode), null)?.let { SceneRun.restore(episode, it) }

    fun save(run: SceneRun) {
        val key = key(run.episode)
        prefs.edit {
            putString(key, run.encode())
            if (run.finished) putInt("$key:best", maxOf(run.stars, best(run.episode) ?: 0))
        }
    }

    fun dismissResult(episode: SceneEpisode) {
        if (resume(episode)?.finished == true) prefs.edit { remove(key(episode)) }
    }
}
