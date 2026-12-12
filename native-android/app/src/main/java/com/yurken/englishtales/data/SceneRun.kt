package com.yurken.englishtales.data

import kotlin.random.Random

/** The checkpoint contains decisions, never a trusted score or a shuffled answer index. */
internal class SceneRun private constructor(
    val episode: SceneEpisode, val seed: Int, val node: SceneNode?, val answered: Int,
    val stars: Int, val tried: Set<String>, private val history: List<String>, val cue: SceneNode?
) {
    constructor(episode: SceneEpisode, seed: Int = Random.nextInt()) :
        this(episode, seed, episode.nodes.getValue(episode.start), 0, 0, emptySet(), emptyList(), null)

    val options = node?.choices.orEmpty().shuffled(Random(seed xor (node?.id?.hashCode() ?: 0)))
    val finished get() = node == null

    fun advance(): SceneRun {
        if (node == null || node.choices.isNotEmpty()) return this
        val next = node.next?.let(episode.nodes::getValue)
        val prompt = if (tried.isEmpty() && !next?.choices.isNullOrEmpty()) node else cue
        return SceneRun(episode, seed, next, answered, stars, tried, history, prompt)
    }

    fun choose(id: String): SceneRun {
        val option = options.singleOrNull { it.id == id && id !in tried } ?: return this
        val hit = option.correct
        return SceneRun(episode, seed, episode.nodes.getValue(option.next),
            if (hit) answered + 1 else answered, if (hit && tried.isEmpty()) stars + 1 else stars,
            if (hit) emptySet() else tried + id, history + id, if (hit) null else cue)
    }

    fun encode() = (listOf(seed.toString(), node?.id.orEmpty()) + history).joinToString("|")

    companion object {
        fun restore(episode: SceneEpisode, checkpoint: String): SceneRun? = runCatching {
            val parts = checkpoint.split('|')
            var run = SceneRun(episode, parts[0].toInt())
            for (decision in parts.drop(2)) {
                while (!run.finished && run.options.isEmpty()) run = run.advance()
                run = run.choose(decision).also { require(it !== run) }
            }
            while (run.node?.id.orEmpty() != parts[1]) {
                run = run.advance().also { require(it !== run) }
            }
            run
        }.getOrNull()
    }
}

internal fun sceneCanAdvance(resumed: Boolean, paused: Boolean, still: Boolean, touchExploration: Boolean) =
    resumed && !paused && !still && !touchExploration
