package com.yurken.englishtales.data

import android.content.Context
import androidx.core.content.edit
import kotlin.random.Random

/**
 * One letter of the wheel: the learner types [word] from its [meaning]. [starts] is false when the letter is only
 * somewhere inside the word, which is how letters with no word of their own (X) still get a turn.
 */
data class WheelClue(val letter: Char, val word: String, val meaning: String, val example: String?, val starts: Boolean) {
    /** The first letter is given away when the word starts with the wheel's letter. */
    val given get() = if (starts) 1 else 0
}

enum class WheelMark { Open, Passed, Right, Wrong }

/** The A to Z word wheel: one word per letter, in order; a pass comes round again while there is time. */
object LetterWheel {
    const val SECONDS = 240
    val LEVELS = listOf("A1", "A2", "B1", "B2")

    /** One plain word that fits the answer tiles on a small phone. */
    fun playable(word: String) = word.length in 3..9 && word.all { it in 'a'..'z' }

    /**
     * A fresh wheel from [pool] (level to its words). Each letter takes a word of [level] when it has one, else of the
     * nearest level, else a word that only contains the letter. [meaning] gives the clue and the example, or null.
     */
    fun round(pool: Map<String, List<String>>, level: String, random: Random = Random.Default,
        meaning: (String) -> Pair<String, String?>?): List<WheelClue> {
        val at = LEVELS.indexOf(level).coerceAtLeast(0)
        val levels = LEVELS.indices.sortedBy { kotlin.math.abs(it - at) * 2 + if (it > at) 1 else 0 }
            .map { pool[LEVELS[it]].orEmpty().filter(::playable).shuffled(random) }
        val used = HashSet<String>()
        fun pick(letter: Char, starts: Boolean): WheelClue? {
            for (words in levels) for (word in words) {
                if (word in used || !(if (starts) word[0] == letter else letter in word)) continue
                val (gloss, example) = meaning(word) ?: continue
                // A loan word that reads the same in both languages is no question.
                if (gloss.isBlank() || gloss.trim().equals(word, ignoreCase = true)) continue
                used += word
                return WheelClue(letter, word, gloss.trim(), example?.let { gap(it, word) }, starts)
            }
            return null
        }
        return ('a'..'z').mapNotNull { pick(it, true) ?: pick(it, false) }
    }

    /** The example with the answer left out, or null when the sentence uses another form of the word. */
    fun gap(example: String, word: String): String? {
        val whole = Regex("\\b${Regex.escape(word)}\\b", RegexOption.IGNORE_CASE)
        return if (whole.containsMatchIn(example)) whole.replace(example, "_____") else null
    }

    /** The next letter still to answer after [from], going round the wheel; null when every letter has its verdict. */
    fun next(marks: List<WheelMark>, from: Int): Int? =
        (1..marks.size).map { (from + it) % marks.size }.firstOrNull { marks[it] == WheelMark.Open || marks[it] == WheelMark.Passed }

    fun correct(clue: WheelClue, typed: String) = typed.trim().equals(clue.word, ignoreCase = true)

    /** Any right answer earns a star; most of the wheel earns two; a nearly full wheel earns three. */
    fun stars(right: Int, total: Int) = when {
        right <= 0 || total <= 0 -> 0
        right * 100 >= total * 85 -> 3
        right * 100 >= total * 50 -> 2
        else -> 1
    }

    fun encode(clues: List<WheelClue>) = clues.joinToString(",") { "${it.letter}${if (it.starts) '+' else '-'}${it.word}" }

    /** Rebuilds a saved wheel; a word whose meaning is gone (another language was picked) leaves the wheel. */
    fun decode(saved: String, meaning: (String) -> Pair<String, String?>?) = saved.split(',').filter { it.length > 2 }.mapNotNull { item ->
        val word = item.drop(2)
        meaning(word)?.let { (gloss, example) -> WheelClue(item[0], word, gloss.trim(), example?.let { gap(it, word) }, item[1] == '+') }
    }
}

/** Best wheel on this device, kept per learner like the other local games. */
internal class WheelResults(context: Context, private val owner: String) {
    private val prefs = context.getSharedPreferences("wheel_results", Context.MODE_PRIVATE)
    fun best() = prefs.getInt("$owner:stars", -1).takeIf { it >= 0 }
    fun record() = prefs.getInt("$owner:right", 0)
    fun level() = prefs.getString("$owner:level", null)
    fun pick(level: String) = prefs.edit { putString("$owner:level", level) }
    fun save(right: Int, stars: Int) = prefs.edit {
        putInt("$owner:stars", maxOf(stars, best() ?: 0))
        putInt("$owner:right", maxOf(right, record()))
    }
}
