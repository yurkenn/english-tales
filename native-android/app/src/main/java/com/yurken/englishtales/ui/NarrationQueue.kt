package com.yurken.englishtales.ui

/** One recording or a contiguous run of system utterances. The empty pack keeps the original TTS batch. */
internal data class NarrationPart(val first: Int, val texts: List<String>, val clip: VoiceClip?)

internal fun VoicePack.plan(texts: List<String>, speaker: String = NARRATOR) = buildList {
    var from = 0
    for ((i, text) in texts.withIndex()) {
        val clip = get(speaker, text) ?: continue
        if (from < i) add(NarrationPart(from, texts.subList(from, i), null))
        add(NarrationPart(i, listOf(text), clip))
        from = i + 1
    }
    if (from < texts.size) add(NarrationPart(from, texts.drop(from), null))
}

/** Only callbacks for the active TTS run may move the highlight or advance playback. */
internal class NarrationQueue {
    private var batch = 0
    private var size = 0
    private var offset = 0
    val running get() = size > 0
    /** Index of the sentence being read in the current batch, or null when nothing is playing. */
    var current: Int? = null
        private set

    /** Starts a new batch of [count] sentences and returns their utterance ids in order. */
    fun start(count: Int, first: Int = 0): List<String> {
        offset = first
        batch++; size = count; current = null
        return List(count) { "english-tales-$batch-$it" }
    }
    private fun index(id: String?): Int? {
        val prefix = "english-tales-$batch-"
        return if (size > 0 && id != null && id.startsWith(prefix)) id.removePrefix(prefix).toIntOrNull()?.takeIf { it in 0 until size } else null
    }
    fun owns(id: String?) = index(id) != null
    /** The engine began [id]; returns true when it belongs to the current batch. */
    fun started(id: String?): Boolean = index(id)?.also { current = offset + it } != null
    /** The engine finished [id] normally; returns true when that ends the batch. */
    fun done(id: String?): Boolean = index(id) == size - 1 && size > 0 && finish()
    /** Stopped, failed or flushed: the batch ends whatever sentence it was on. */
    fun finish(): Boolean { size = 0; current = null; return true }
}
