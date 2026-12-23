package com.yurken.englishtales.data

import android.content.Context
import androidx.core.content.edit
import com.google.gson.JsonParser
import java.util.Calendar
import kotlin.random.Random

enum class SnowMove { Change, Add, Drop }

/** One climb: [to] is [from] with a single letter changed, added or dropped at [at] (a place in the longer word). */
data class SnowStep(val from: String, val to: String) {
    val move = when {
        from.length == to.length -> SnowMove.Change
        from.length < to.length -> SnowMove.Add
        else -> SnowMove.Drop
    }
    val at = from.zip(to).indexOfFirst { (a, b) -> a != b }.let { if (it < 0) minOf(from.length, to.length) else it }
    /** The letter to choose; dropping a letter needs none. */
    val letter get() = if (move == SnowMove.Drop) null else to[at]

    /** The word made by acting at [place] with [letter]. */
    fun attempt(place: Int, letter: Char?): String = when (move) {
        SnowMove.Change -> from.replaceRange(place, place + 1, letter.toString())
        SnowMove.Add -> from.substring(0, place) + letter + from.substring(place)
        SnowMove.Drop -> from.removeRange(place, place + 1)
    }
}

enum class SnowHint { Meaning, Place, Letter }

/** How a level plays. A [guided] climb shows where the letter goes; an [english] one asks with an English clue. */
enum class SnowLevel(val guided: Boolean, val english: Boolean, val letters: Int) {
    A1(true, false, 3), A2(true, false, 6), B1(false, true, 8), B2(false, true, 12);

    /** The help still left to buy for a step, in the order it is given. [translated]: a meaning in the learner's language exists. */
    fun hints(step: SnowStep, translated: Boolean): List<SnowHint> = buildList {
        if (english && translated) add(SnowHint.Meaning)
        if (!guided || step.move == SnowMove.Drop) add(SnowHint.Place)
        if (step.move != SnowMove.Drop) add(SnowHint.Letter)
    }

    companion object {
        fun of(level: String) = entries.firstOrNull { it.name == level } ?: A1
    }
}

class SnowLadders(val clues: Map<String, String>, val stages: Map<SnowLevel, List<List<String>>>) {
    companion object {
        fun parse(json: String): SnowLadders {
            val root = JsonParser.parseString(json).asJsonObject
            require(root["schemaVersion"].asInt == 1) { "Unsupported ladder schema" }
            return SnowLadders(root["clues"].asJsonObject.entrySet().associate { it.key to it.value.asString },
                root["levels"].asJsonObject.entrySet().associate { (level, stages) ->
                    SnowLevel.valueOf(level) to stages.asJsonArray.map { path -> path.asJsonArray.map { it.asString } }
                })
        }

        /** The letters to choose from, the right one among them, always the same for one step. */
        fun letters(step: SnowStep, count: Int): List<Char> {
            val right = step.letter ?: return emptyList()
            val random = Random((step.from + step.to).hashCode())
            // Common letters first: a rack full of X and Q gives the answer away.
            val old = if (step.move == SnowMove.Change) step.from[step.at] else null
            val others = "aeiourstlndhmpwbcfgky".filter { it != right && it != old }.toList().shuffled(random).toMutableList()
            val vowels = others.filter { it in VOWELS }
            // Keep a vowel and a consonant beside the answer, so its kind is not a clue by itself.
            val twin = if (right in VOWELS) vowels.first() else others.first { it !in VOWELS }
            others.remove(twin)
            return (listOf(right, twin) + others.take(count - 2)).shuffled(random)
        }
        private const val VOWELS = "aeiou"
    }
}

/** A climb in progress. Pure state: every answer gives the next one. */
data class SnowRun(val words: List<String>, val step: Int = 0, val misses: Int = 0, val hints: Int = 0, val score: Int = 0,
    val stepMisses: Int = 0, val stepHints: Int = 0, val lives: Int = LIVES) {
    val climbs get() = words.size - 1
    val finished get() = step >= climbs
    /** No lives left: the climb starts over, or goes on from here after [revive]. */
    val out get() = lives <= 0
    val current get() = SnowStep(words[step], words[step + 1])
    val stars get() = when (misses + hints) { 0 -> 3; 1, 2 -> 2; else -> 1 }

    /** Points for a right answer now; [combo] counts this answer too. */
    fun points(combo: Int, quick: Boolean) =
        if (stepMisses + stepHints > 0) HELPED else CLIMB * multiplier(combo) + if (quick) QUICK else 0

    fun right(combo: Int, quick: Boolean) = copy(step = step + 1, score = score + points(combo, quick), stepMisses = 0, stepHints = 0)
    /** A wrong answer costs a life, unless the learner has [unlimited] ones (Premium). */
    fun wrong(unlimited: Boolean = false) = copy(misses = misses + 1, stepMisses = stepMisses + 1, lives = if (unlimited) lives else (lives - 1).coerceAtLeast(0))
    fun revive() = copy(lives = LIVES)
    fun hint() = copy(hints = hints + 1, stepHints = stepHints + 1)

    fun encode() = (listOf(words.joinToString(",")) + listOf(step, misses, hints, score, stepMisses, stepHints, lives)).joinToString("|")

    companion object {
        const val LIVES = 3
        /** A saved climb, or null when it is broken or was made for other words. */
        fun decode(text: String, words: List<String>? = null): SnowRun? = runCatching {
            val parts = text.split('|')
            val saved = parts[0].split(',')
            val n = parts.drop(1).map(String::toInt)
            SnowRun(saved, n[0], n[1], n[2], n[3], n[4], n[5], n[6]).takeIf { (words == null || words == saved) && it.step in 0..it.climbs }
        }.getOrNull()
        const val CLIMB = 100
        const val HELPED = 50
        const val QUICK = 25
        const val QUICK_MILLIS = 8_000L
        fun multiplier(combo: Int) = when { combo >= 8 -> 4; combo >= 5 -> 3; combo >= 3 -> 2; else -> 1 }
    }
}

/** Stars, points and snowflakes on this device, kept per learner. */
internal class SnowResults(context: Context, private val owner: String) {
    private val prefs = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    private fun key(level: SnowLevel, stage: Int) = "$owner:${level.name}:$stage"
    val flakes get() = prefs.getInt("$owner:flakes", START_FLAKES)
    fun spendFlake() = prefs.edit { putInt("$owner:flakes", (flakes - 1).coerceAtLeast(0)) }
    fun stars(level: SnowLevel, stage: Int) = prefs.getInt("${key(level, stage)}:stars", 0)
    /** The next climb opens once the one before it is finished. */
    fun open(level: SnowLevel, stage: Int) = stage == 0 || stars(level, stage - 1) > 0
    /** The best stars of any climb, or null before the first one. */
    fun best() = SnowLevel.entries.maxOf { level -> prefs.all.keys.filter { it.startsWith("$owner:${level.name}:") && it.endsWith(":stars") }
        .maxOfOrNull { prefs.getInt(it, 0) } ?: 0 }.takeIf { it > 0 }

    /** An unfinished climb waits where it was left, with the lives it had. */
    fun resume(level: SnowLevel, stage: Int, words: List<String>) =
        prefs.getString("${key(level, stage)}:run", null)?.let { SnowRun.decode(it, words) }?.takeIf { !it.finished }
    fun keep(level: SnowLevel, stage: Int, run: SnowRun?) = prefs.edit {
        val name = "${key(level, stage)}:run"
        if (run == null || run.finished || run == SnowRun(run.words)) remove(name) else putString(name, run.encode())
    }

    /** Saves a finished climb and returns the snowflakes won: one, and one more for every new star. */
    fun save(level: SnowLevel, stage: Int, run: SnowRun): Int {
        val before = stars(level, stage)
        val won = 1 + (run.stars - before).coerceAtLeast(0)
        prefs.edit {
            putInt("${key(level, stage)}:stars", maxOf(before, run.stars))
            putInt("$owner:flakes", flakes + won)
        }
        return won
    }

    companion object {
        const val FILE = "snow_ladder"
        const val START_FLAKES = 5
    }
}

object SnowSeason {
    /** The year to celebrate from 31 December to 7 January, or null on any other day. */
    fun newYear(now: Calendar = Calendar.getInstance()): Int? {
        val day = now.get(Calendar.DAY_OF_MONTH)
        return when {
            now.get(Calendar.MONTH) == Calendar.DECEMBER && day == 31 -> now.get(Calendar.YEAR) + 1
            now.get(Calendar.MONTH) == Calendar.JANUARY && day <= 7 -> now.get(Calendar.YEAR)
            else -> null
        }
    }
}
