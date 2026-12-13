package com.yurken.englishtales.data

import kotlin.math.abs

internal data class BoardFeedback(
    val kind: String, val text: SceneText, val name: SceneText? = null, val count: Int = 0,
    val marked: List<Int> = emptyList(), val waiting: List<String> = emptyList()
) {
    val correct get() = kind == "success"
    fun message(language: String) = text[language].replace("{n}", count.toString()).replace("{name}", name?.get(language).orEmpty())
}

private class Difference(answer: List<String>, target: List<String>) {
    val missing = target.toMutableList()
    val extra = answer.indices.filterNot { missing.remove(answer[it]) }
    val misplaced = answer.indices.filter { answer[it] != target.getOrNull(it) }
    val delta = target.size - answer.size
}

/** Score exact constructions. Only then choose the closest valid alternative to explain a miss. */
internal fun BoardRound.judge(index: Int, answer: List<String>): BoardFeedback {
    require(legal(answer))
    val step = steps[index]
    if (answer in step.accepted) return BoardFeedback("success", step.success)
    if (board == Board.FILM) return BoardFeedback("frame", requireNotNull(step.reactions[answer.single().toInt() - 1]))
    val diff = step.accepted.map { Difference(answer, it) }.minBy {
        (it.missing.size + it.extra.size) * (limit + 1) + it.misplaced.size
    }
    val waiting = diff.missing.filter { id -> step.accepted.all { id in it } }
    fun miss(kind: String, id: String? = null, marked: List<Int> = diff.extra) =
        BoardFeedback(kind, ui.getValue(kind), id?.let { items.getValue(it).name }, abs(diff.delta), marked, waiting)
    if (board == Board.STACK) return when {
        diff.delta > 0 -> miss("short")
        diff.delta < 0 -> miss("extra")
        diff.extra.isNotEmpty() -> miss("swap", diff.missing.first())
        else -> miss("layer", marked = diff.misplaced)
    }
    return when {
        step.exclusive.isNotEmpty() && answer.containsAll(step.exclusive) ->
            miss("both", marked = answer.indices.filter { answer[it] in step.exclusive })
        diff.extra.isNotEmpty() -> miss("extra", answer[diff.extra.first()])
        diff.missing.isNotEmpty() -> miss("missing", diff.missing.first())
        0 in diff.misplaced -> miss("first", answer.first(), diff.misplaced)
        answer.lastIndex in diff.misplaced -> miss("last", answer.last(), diff.misplaced)
        else -> miss("sequence", answer[diff.misplaced.first()], diff.misplaced)
    }
}

internal data class BoardAttempt(val answer: List<String>, val misses: Int)

/** Keep the submitted construction visible through feedback and editable after retry. */
internal class BoardRun private constructor(
    val game: BoardRound, val history: List<BoardAttempt>, val answer: List<String>,
    val misses: Int, val feedback: BoardFeedback?
) {
    constructor(game: BoardRound) : this(game, emptyList(), game.steps.first().start, 0, null)

    val index get() = history.size
    val finished get() = index == game.steps.size
    val step get() = game.steps[index]
    val hit get() = feedback?.correct == true
    val answered get() = index + if (hit) 1 else 0
    val stars get() = history.count { it.misses == 0 } + if (hit && misses == 0) 1 else 0
    val editing get() = !finished && feedback == null
    val hint get() = misses >= 2 && !hit
    val frame get() = answer.single().toInt()

    fun edit(value: List<String>): BoardRun {
        if (!editing || answer == value || !(game.legal(value) || value == step.start)) return this
        return BoardRun(game, history, value, misses, null)
    }

    fun submit(): BoardRun {
        if (!editing || answer.isEmpty()) return this
        val result = game.judge(index, answer)
        return BoardRun(game, history, answer, if (result.correct) misses else minOf(2, misses + 1), result)
    }

    fun advance(): BoardRun {
        if (feedback == null) return this
        if (!hit) return BoardRun(game, history, answer, misses, null)
        return BoardRun(game, history + BoardAttempt(answer, misses), game.steps.getOrNull(index + 1)?.start.orEmpty(), 0, null)
    }

    // Bounded even after unlimited retries. Never persist a score or an unchecked verdict.
    fun encode(): String {
        fun row(misses: Int, answer: List<String>) = "$misses:" + answer.joinToString(",")
        return (history.map { row(it.misses, it.answer) } + row(misses, answer) + (feedback != null)).joinToString("|")
    }

    companion object {
        fun restore(game: BoardRound, checkpoint: String): BoardRun? = runCatching {
            val parts = checkpoint.split('|')
            require(parts.size in 2..5)
            val rows = parts.dropLast(1).map { part ->
                val raw = part.substringAfter(':')
                BoardAttempt(if (raw.isEmpty()) emptyList() else raw.split(','), part.substringBefore(':').toInt().also { require(it in 0..2) })
            }
            val history = rows.dropLast(1)
            require(history.withIndex().all { (i, row) -> row.answer in game.steps[i].accepted })
            val (answer, misses) = rows.last()
            val feedback = if (parts.last().toBooleanStrict()) game.judge(history.size, answer) else null
            require(feedback?.correct != false || misses > 0)
            val run = BoardRun(game, history, answer, misses, feedback)
            require(if (run.finished) answer.isEmpty() && misses == 0 else game.legal(answer) || answer == run.step.start)
            require(run.encode() == checkpoint)
            run
        }.getOrNull()
    }
}
