package com.yurken.englishtales.ui

import com.google.gson.Strictness
import com.google.gson.stream.JsonReader
import com.google.gson.stream.JsonToken

internal const val NARRATOR = "narrator"

internal class VoicePack private constructor(private val clips: Map<Pair<String, String>, VoiceClip>) {
    val empty get() = clips.isEmpty()
    operator fun get(speaker: String, text: String) = clips[speaker to text]

    /** A complete recording set doesn't need to wait for the system voice probe. */
    fun available(texts: List<String>, englishVoice: Boolean?, speaker: String = NARRATOR): Boolean? =
        if (texts.isNotEmpty() && texts.all { get(speaker, it) != null }) true else englishVoice

    companion object {
        val EMPTY = VoicePack(emptyMap())
        private val speakerId = Regex("[a-zA-Z0-9_-]+")
        private val filename = Regex("[a-zA-Z0-9_-]+\\.m4a")

        fun parse(json: String): VoicePack = try {
            val clips = mutableMapOf<Pair<String, String>, VoiceClip>()
            val files = mutableSetOf<String>()
            val reader = JsonReader(json.reader()).apply { strictness = Strictness.STRICT }
            with(reader) {
                fields("schemaVersion", "entries") { key ->
                    if (key == "schemaVersion") require(integer() == 1)
                    else {
                        beginArray()
                        while (hasNext()) {
                            val (id, clip) = entry()
                            require(files.add(clip.file) && clips.put(id, clip) == null)
                        }
                        endArray()
                    }
                }
                require(peek() == JsonToken.END_DOCUMENT)
            }
            VoicePack(clips)
        } catch (e: Exception) {
            throw IllegalArgumentException("Invalid voice index", e)
        }

        private fun JsonReader.entry(): Pair<Pair<String, String>, VoiceClip> {
            var speaker = ""
            var text = ""
            var file = ""
            fields("speaker", "text", "file") { name ->
                when (name) {
                    "speaker" -> speaker = string()
                    "text" -> text = string()
                    "file" -> file = string()
                }
            }
            require(speakerId.matches(speaker) && filename.matches(file) && text.isNotBlank())
            return (speaker to text) to VoiceClip(file)
        }

        private fun JsonReader.string(): String {
            require(peek() == JsonToken.STRING)
            return nextString()
        }

        private fun JsonReader.fields(vararg names: String, read: (String) -> Unit) {
            val remaining = names.toMutableSet()
            beginObject()
            while (hasNext()) {
                val name = nextName()
                require(remaining.remove(name))
                read(name)
            }
            endObject()
            require(remaining.isEmpty())
        }

        private fun JsonReader.integer(): Int {
            require(peek() == JsonToken.NUMBER)
            return nextString().toInt()
        }
    }
}

internal data class VoiceClip(val file: String)
