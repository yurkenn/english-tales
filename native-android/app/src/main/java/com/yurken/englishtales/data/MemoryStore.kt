package com.yurken.englishtales.data

import android.content.Context
import android.util.Base64
import androidx.sqlite.db.SupportSQLiteDatabase
import com.yurken.englishtales.analytics.LearningSignal
import org.json.JSONObject

internal data class MemoryData(val book: MemoryBook, val met: Encounters)

/** Called by the learning actor only. One committed value per owner, outside Room and guest transfer. */
internal class MemoryStore(context: Context, private val owner: String) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun read(): MemoryBook {
        val raw = prefs.getString(owner, null) ?: return MemoryBook(owner)
        check(raw.length <= MemoryCodec.MAX_BYTES * 2)
        return MemoryCodec.decode(owner, Base64.decode(raw, Base64.NO_WRAP))
    }

    fun save(before: MemoryBook, after: MemoryBook, signal: (LearningSignal) -> Unit) {
        if (before == after) return
        check(owner == after.owner && owner == before.owner)
        val value = Base64.encodeToString(MemoryCodec.encode(after), Base64.NO_WRAP)
        check(prefs.edit().putString(owner, value).commit())
        if (before.run != null && after.run == null && before.history != after.history)
            signal(LearningSignal.MemoryCompleted)
        if (after.trail?.stories.orEmpty().count { it.done } > before.trail?.stories.orEmpty().count { it.done })
            signal(LearningSignal.TrailStoryCompleted)
    }

    companion object { const val FILE = "word_memory" }
}

internal fun SupportSQLiteDatabase.finishCounts(): Map<String, Int> = buildMap {
    query("SELECT revision_id, COUNT(*) FROM session_drafts WHERE kind='reading' AND state='completed' AND revision_id IS NOT NULL GROUP BY revision_id").use { c ->
        while (c.moveToNext()) put(c.getString(0), c.getInt(1))
    }
}

/** The daily reading event has no revision. Use completed sessions and their original timestamps,
 * including the local cloud snapshot once the outbox row has been pruned. No request is made. */
internal fun LearningStore.encounters(): Encounters {
    val db = readableDatabase
    val saved = mutableMapOf<String, Long>()
    val lookups = mutableMapOf<String, Long>()
    val finished = mutableMapOf<String, Long>()
    fun MutableMap<String, Long>.firstAt(key: String, at: Long) {
        if (at > 0 && at < (this[key] ?: Long.MAX_VALUE)) put(key, at)
    }
    db.query("SELECT event_id,created_at FROM engagement_events WHERE name='word_saved'").use { c ->
        while (c.moveToNext()) saved.firstAt(c.getString(0).removePrefix("save:").substringBeforeLast(':'), c.getLong(1))
    }
    db.query("SELECT lemma,looked_up_at FROM lemma_lookups").use { c ->
        while (c.moveToNext()) lookups.firstAt(c.getString(0), c.getLong(1))
    }
    db.query("""SELECT d.revision_id, MIN(o.created_at) FROM session_drafts d
        JOIN learning_outbox o ON o.id=d.id WHERE d.kind='reading' AND d.state='completed'
        AND o.created_at>=d.started_at AND d.revision_id IS NOT NULL GROUP BY d.revision_id""").use { c ->
        while (c.moveToNext()) finished.firstAt(c.getString(0), c.getLong(1))
    }
    db.query("SELECT snapshot_json FROM learning_cloud_state WHERE id=1").use { c ->
        if (c.moveToFirst()) {
            val cloud = LearningCloudSnapshot.decode(JSONObject(c.getString(0)), owner.id)
            cloud.sessions.forEach { s -> if (s.kind == "reading" && s.revisionId != null) finished.firstAt(s.revisionId, s.finishedAt) }
            cloud.words.forEach { w -> if (w.saved) saved.firstAt(w.id, w.updatedAt) }
        }
    }
    return Encounters(saved, lookups, finished, db.finishCounts())
}
