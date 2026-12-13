package com.yurken.englishtales.data

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream

/** Small bounded records, never JVM object serialization. Results retain source identity even after retirement. */
internal object MemoryCodec {
    private const val VERSION = 1
    const val MAX_BYTES = 1_048_576

    fun encode(book: MemoryBook): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use {
            with(it) {
                writeInt(VERSION)
                writeUTF(book.owner)
                writeBoolean(book.sampledTrail)
                writeBoolean(book.sampledCheck)
                writeBoolean(book.trail != null)
                book.trail?.let { trail ->
                    writeBoolean(trail.sample)
                    writeInt(trail.words.size)
                    trail.words.forEach(::writeUTF)
                    writeInt(trail.stories.size)
                    trail.stories.forEach { row ->
                        writeUTF(row.id)
                        writeUTF(row.revision)
                        writeInt(row.baseline)
                        writeBoolean(row.done)
                    }
                }
                writeBoolean(book.run != null)
                book.run?.let { run ->
                    writeLong(run.start)
                    writeUTF(run.language)
                    writeBoolean(run.sample)
                    writeInt(run.index)
                    writeInt(run.questions.size)
                    run.questions.forEach { q ->
                        val p = q.prompt
                        listOf(q.story, q.word, p.wordId, p.word, p.translation, p.sentence, p.storyTitle,
                            p.revisionId, p.sentenceId, p.level).forEach(::writeUTF)
                        writeInt(p.start)
                        writeInt(p.end)
                        q.gap.options.forEach { option -> writeUTF(option.wordId); writeUTF(option.label) }
                        writeBoolean(q.listen != null)
                        q.listen?.options?.forEach(::writeUTF)
                    }
                    writeInt(run.attempts.size)
                    run.attempts.forEach { a -> writeInt(a.index); writeBoolean(a.audio) }
                }
                writeInt(book.history.size)
                book.history.forEach { result ->
                    writeLong(result.at)
                    writeUTF(result.language)
                    writeInt(result.answers.size)
                    result.answers.forEach { a ->
                        listOf(a.id, a.word, a.meaning, a.story, a.revision, a.line, a.text).forEach(::writeUTF)
                        writeBoolean(a.listened)
                        writeBoolean(a.right)
                    }
                }
                writeInt(book.lookups.size)
                book.lookups.forEach { row -> writeUTF(row.id); writeUTF(row.line); writeLong(row.at) }
            }
        }
        check(bytes.size() <= MAX_BYTES)
        return bytes.toByteArray()
    }

    // The owner and sample flags form the stable prefix, even when the payload version changes.
    // Never parse an unbounded preference or borrow flags from a different owner.
    fun recover(owner: String, raw: String?, decodeBase64: (String) -> ByteArray): MemoryBook {
        val empty = MemoryBook(owner)
        if (raw == null) return empty
        if (raw.length <= (MAX_BYTES + 2) / 3 * 4) {
            runCatching { decode(owner, decodeBase64(raw)) }.getOrNull()?.let { return it }
        }
        // V1 uses modified UTF. Owners are ASCII UUIDs or "guest".
        val length = ((8 + owner.length + 2) / 3) * 4
        val prefix = raw.take(length).takeWhile { it.isLetterOrDigit() || it == '+' || it == '/' }
        return runCatching {
            val bytes = decodeBase64(if (prefix.length % 4 == 1) prefix.dropLast(1) else prefix)
            DataInputStream(bytes.inputStream()).use {
                it.readInt()
                if (it.readUTF() != owner) return empty
                MemoryBook(owner, sampledTrail = it.read() == 1, sampledCheck = it.read() == 1)
            }
        }.getOrDefault(empty)
    }

    fun decode(owner: String, bytes: ByteArray): MemoryBook = DataInputStream(bytes.inputStream()).use {
        with(it) {
            check(bytes.size <= MAX_BYTES && readInt() == VERSION && readUTF() == owner)
            fun size(range: IntRange) = readInt().also { n -> check(n in range) }
            val trailUsed = readBoolean()
            val checkUsed = readBoolean()
            val trail = if (!readBoolean()) null else {
                val sample = readBoolean()
                Trail(List(size(1..5)) { readUTF() }, List(size(1..3)) {
                    TrailStory(readUTF(), readUTF(), readInt(), readBoolean())
                }, sample)
            }
            val run = if (!readBoolean()) null else {
                val start = readLong()
                val language = readUTF()
                val sample = readBoolean()
                val index = readInt()
                val questions = List(size(6..10)) {
                    val story = readUTF()
                    val word = readUTF()
                    val id = readUTF()
                    val label = readUTF()
                    val meaning = readUTF()
                    val line = readUTF()
                    val title = readUTF()
                    val revision = readUTF()
                    val sentence = readUTF()
                    val level = readUTF()
                    val prompt = GapPrompt(id, label, meaning, line, readInt(), readInt(), title, revision, sentence, level)
                    check(prompt.answer == label)
                    val gap = GapQuestion(prompt, List(4) { GapOption(readUTF(), readUTF()) })
                    val listen = if (readBoolean()) ListeningQuestion(id, word, meaning.trim(), List(4) { readUTF() }) else null
                    MemoryQuestion(story, word, gap, listen)
                }
                check(index in questions.indices && questions.distinctBy { q -> q.prompt.wordId }.size == questions.size)
                check(questions.all { q -> q.correct(false) >= 0 && (q.listen == null || q.correct(true) >= 0) })
                val attempts = List(size(index..index + 1)) { i ->
                    Attempt(size(0..3), readBoolean()).also { a -> check(!a.audio || questions[i].listen != null) }
                }
                CheckRun(start, language, sample, questions, attempts, index)
            }
            val history = List(size(0..12)) {
                MemoryResult(readLong(), readUTF(), List(size(6..10)) {
                    Recall(readUTF(), readUTF(), readUTF(), readUTF(), readUTF(), readUTF(), readUTF(), readBoolean(), readBoolean())
                })
            }
            val lookups = List(size(0..256)) { Lookup(readUTF(), readUTF(), readLong()) }
            check(available() == 0)
            MemoryBook(owner, trailUsed, checkUsed, trail, run, history, lookups)
        }
    }
}
