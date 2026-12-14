package com.yurken.englishtales.data

import android.content.Context
import androidx.core.content.edit
import com.yurken.englishtales.R

/**
 * One line of the "Pip's mistake" game: Pip says [before] + [wrong] + [after], Tali corrects it to [right].
 * [decoys] are believable wrong fixes; [rule] is the short explanation in the learner's language.
 */
data class PipMistake(val id: String, val before: String, val wrong: String, val right: String, val after: String,
    val decoys: List<String>, val rule: Int) {
    val sentence get() = before + wrong + after
    val corrected get() = before + right + after
    val options get() = decoys + right
}

/** A word of Pip's sentence as a tappable chip; punctuation-only pieces are shown but not tappable. */
data class PipChip(val text: String, val mistake: Boolean) {
    val tappable get() = text.any { it.isLetterOrDigit() }
}

object PipMistakes {
    const val ROUND = 6

    /** Winter / New Year lines, the same mistakes as the Tali & Pip videos. */
    val all = listOf(
        PipMistake("bored", "I am so ", "boring", "bored", ". When is midnight?", listOf("bore", "boredom"), R.string.pip_rule_bored),
        PipMistake("snowing", "Look, Tali! It's ", "raining snow", "snowing", "!", listOf("snowy", "raining snows"), R.string.pip_rule_snowing),
        PipMistake("wish", "I ", "did", "made", " a wish at midnight.", listOf("said", "took"), R.string.pip_rule_wish),
        PipMistake("excited", "A present for me? I'm so ", "exciting", "excited", "!", listOf("excite", "excitement"), R.string.pip_rule_excited),
        PipMistake("lend", "I'm cold. Can you ", "borrow", "lend", " me your scarf?", listOf("borrowing", "lent"), R.string.pip_rule_lend),
        PipMistake("funny", "Our snowman has a carrot nose. He looks so ", "fun", "funny", "!", listOf("funs", "fan"), R.string.pip_rule_funny),
        PipMistake("homework", "I can't play now. I must ", "make", "do", " my homework.", listOf("doing", "have"), R.string.pip_rule_homework),
        PipMistake("agree", "Hot cocoa? I ", "am agree", "agree", "!", listOf("am agreeing", "agreed am"), R.string.pip_rule_agree),
        PipMistake("light", "It's dark in the café. Please ", "open", "turn on", " the lights.", listOf("close", "make"), R.string.pip_rule_light),
        PipMistake("tell", "Tali, ", "say", "tell", " me a winter story!", listOf("speak", "talk"), R.string.pip_rule_tell),
        PipMistake("wait", "Brr! I'm ", "waiting", "waiting for", " the bus in the snow.", listOf("waiting to", "wait"), R.string.pip_rule_wait),
        PipMistake("many", "How ", "much", "many", " people are at the party?", listOf("lot", "more"), R.string.pip_rule_many),
        PipMistake("listen", "Tali, ", "listen", "listen to", " me! The bells are ringing!", listOf("hear", "listening"), R.string.pip_rule_listen),
        PipMistake("age", "My little brother ", "has", "is", " six years old.", listOf("have", "does"), R.string.pip_rule_age),
    )

    /** Pip's sentence split into chips; the mistake stays one chip even when it is two words. */
    fun chips(line: PipMistake): List<PipChip> {
        fun words(text: String) = text.split(' ').filter { it.isNotEmpty() }.map { PipChip(it, false) }
        return words(line.before) + PipChip(line.wrong, true) + words(line.after)
    }

    fun round(random: kotlin.random.Random = kotlin.random.Random.Default) = all.shuffled(random).take(ROUND)
}

/** Best stars of the Pip game on this device, kept per learner like the animated stories. */
internal class PipResults(context: Context, private val owner: String) {
    private val prefs = context.getSharedPreferences("pip_results", Context.MODE_PRIVATE)
    fun best() = prefs.getInt("$owner:best", -1).takeIf { it >= 0 }
    fun save(stars: Int) = prefs.edit { putInt("$owner:best", maxOf(stars, best() ?: 0)) }
}
