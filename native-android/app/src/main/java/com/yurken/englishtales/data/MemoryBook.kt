package com.yurken.englishtales.data

internal const val WEEK_MS = 7 * LearningPolicy.DAY_MS
internal fun weekPassed(at: Long?, now: Long) = at != null && at > 0 && now >= at && now - at >= WEEK_MS

internal enum class MemoryAccess { Waiting, Open, Sample, Plans }

internal fun memoryAccess(enabled: Boolean, ready: Boolean, policy: Boolean, verified: Boolean, used: Boolean) = when {
    !enabled -> MemoryAccess.Open
    !ready -> MemoryAccess.Waiting
    !policy || verified -> MemoryAccess.Open
    used -> MemoryAccess.Plans
    else -> MemoryAccess.Sample
}

internal data class TrailStory(val id: String, val revision: String, val baseline: Int, val done: Boolean = false)
internal data class Trail(val words: List<String>, val stories: List<TrailStory>, val sample: Boolean)
internal data class Lookup(val id: String, val line: String, val at: Long)

internal data class MemoryQuestion(val story: String, val word: String, val gap: GapQuestion, val listen: ListeningQuestion?) {
    val prompt get() = gap.prompt
    fun options(audio: Boolean) = if (audio) checkNotNull(listen).options else gap.options.map { it.label }
    fun correct(audio: Boolean) = if (audio) checkNotNull(listen).let { it.options.indexOf(it.answer) }
        else gap.options.indexOfFirst { it.wordId == prompt.wordId }
}

internal data class Recall(
    val id: String, val word: String, val meaning: String, val story: String, val revision: String,
    val line: String, val text: String, val listened: Boolean, val right: Boolean,
)
internal data class Comparison(val common: Int, val before: Int, val now: Int)
internal data class MemoryResult(val at: Long, val language: String, val answers: List<Recall>) {
    fun compare(previous: MemoryResult?): Comparison? {
        if (previous == null || previous.language != language) return null
        val old = previous.answers.associateBy { it.id }
        val common = answers.distinctBy { it.id }.filter { a ->
            val b = old[a.id]
            b != null && a.word == b.word && a.meaning == b.meaning && a.listened == b.listened
        }
        return if (common.isEmpty()) null else Comparison(common.size, common.count { old.getValue(it.id).right }, common.count { it.right })
    }
}

internal data class Attempt(val index: Int, val audio: Boolean)
internal data class CheckRun(
    val start: Long, val language: String, val sample: Boolean, val questions: List<MemoryQuestion>,
    val attempts: List<Attempt> = emptyList(), val index: Int = 0,
) {
    val question get() = questions[index]
    val checked get() = attempts.getOrNull(index)
    fun result(now: Long) = MemoryResult(maxOf(now, start), language, questions.zip(attempts).map { (q, a) ->
        val p = q.prompt
        Recall(p.wordId, q.word, p.translation, q.story, p.revisionId, p.sentenceId, p.sentence, a.audio, q.correct(a.audio) == a.index)
    })
}

/** The actor compares the captured owner and book before every write, including a delayed tap. */
internal data class MemoryBook(
    val owner: String, val sampledTrail: Boolean = false, val sampledCheck: Boolean = false,
    val trail: Trail? = null, val run: CheckRun? = null, val history: List<MemoryResult> = emptyList(),
    val lookups: List<Lookup> = emptyList(),
) {
    fun accepts(activeOwner: String, expected: MemoryBook) = owner == activeOwner && this == expected

    fun lookup(id: String, line: String, at: Long): MemoryBook {
        val first = lookups.firstOrNull { it.id == id }?.at ?: at
        return copy(lookups = (listOf(Lookup(id, line, first)) + lookups.filterNot { it.id == id }).take(256))
    }

    fun list(value: Trail): MemoryBook {
        if (value.sample && sampledTrail || value.words.size !in 1..5 || value.stories.size !in 1..3 ||
            value.words.distinct().size != value.words.size || value.stories.distinctBy { it.id }.size != value.stories.size) return this
        return copy(trail = value, sampledTrail = sampledTrail || value.sample)
    }

    fun mark(finishes: Map<String, Int>): MemoryBook {
        val current = trail ?: return this
        return copy(trail = current.copy(stories = current.stories.map {
            if ((finishes[it.revision] ?: 0) > it.baseline) it.copy(done = true) else it
        }))
    }

    // Access governs creation only. An admitted run owns its questions through the final answer.
    fun checkAccess(access: MemoryAccess) = if (run != null) MemoryAccess.Open else access

    fun due(now: Long) = history.isEmpty() || weekPassed(history.first().at, now)

    fun start(now: Long, language: String, sample: Boolean, questions: List<MemoryQuestion>): MemoryBook {
        if (run != null || now <= 0 || !due(now) || sample && sampledCheck || questions.size !in 6..10 ||
            questions.distinctBy { it.prompt.wordId }.size != questions.size) return this
        return copy(run = CheckRun(now, language, sample, questions), sampledCheck = sampledCheck || sample)
    }

    /** Commit on Check, before showing the answer. A resumed feedback screen can only advance. */
    fun answer(index: Int, attempt: Attempt): MemoryBook {
        val current = run ?: return this
        if (index != current.index || current.checked != null || attempt.audio && current.question.listen == null ||
            attempt.index !in current.question.options(attempt.audio).indices) return this
        return copy(run = current.copy(attempts = current.attempts + attempt))
    }

    fun next(index: Int, now: Long): MemoryBook {
        val current = run ?: return this
        if (index != current.index || current.checked == null) return this
        if (index < current.questions.lastIndex) return copy(run = current.copy(index = index + 1))
        return copy(run = null, history = (listOf(current.result(now)) + history).take(12))
    }
}
