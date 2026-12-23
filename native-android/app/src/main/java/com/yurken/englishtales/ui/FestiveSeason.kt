package com.yurken.englishtales.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.yurken.englishtales.R
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/**
 * The winter holidays: from 15 December to 7 January the app puts on its New Year look (snow on the home card, a
 * string of lights, a countdown and a hat on Tali). The rest of the year nothing changes, so it switches itself off.
 */
internal data class FestiveSeason(val today: LocalDate) {
    /** The year that starts (or has just started) this season. */
    val newYear: Int = if (today.monthValue == 12) today.year + 1 else today.year
    val on: Boolean = (today.monthValue == 12 && today.dayOfMonth >= 15) || (today.monthValue == 1 && today.dayOfMonth <= 7)
    /** Days left until 1 January (1 on New Year's Eve), 0 from 1 January on. */
    val daysToNewYear: Int = if (today.monthValue == 12) ChronoUnit.DAYS.between(today, LocalDate.of(newYear, 1, 1)).toInt() else 0
    /** The first three days of the year: Tali celebrates on the home card. */
    val newYearDays: Boolean = on && today.monthValue == 1 && today.dayOfMonth <= 3

    companion object {
        fun now() = FestiveSeason(LocalDate.now())
    }
}

/** Read once per screen; tests provide a fixed day. */
internal val LocalFestiveSeason = staticCompositionLocalOf { FestiveSeason.now() }

/** "8 days to the New Year", "The New Year starts tonight!" or "Happy New Year 2027!", in a small bright pill. */
@Composable
internal fun NewYearPill(season: FestiveSeason, modifier: Modifier = Modifier) {
    val text = when {
        season.daysToNewYear > 1 -> pluralStringResource(R.plurals.festive_days_to_new_year, season.daysToNewYear, season.daysToNewYear)
        season.daysToNewYear == 1 -> stringResource(R.string.festive_new_years_eve)
        else -> stringResource(R.string.festive_happy_new_year, season.newYear)
    }
    Row(modifier.background(TaleYellow, RoundedCornerShape(50)).padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = TaleOnYellow, fontSize = 12.sp, lineHeight = 15.sp, fontWeight = FontWeight.ExtraBold)
    }
}

private val BulbColors = listOf(Color(0xFFFF6B6B), Color(0xFFFFCE4A), Color(0xFF5BD68A), Color(0xFF5AB8FF), Color(0xFFD38BFF))

/** Slow snow and a twinkling string of lights hanging along the top edge. Decorative; still when animations are off. */
@Composable
internal fun FestiveDecor(modifier: Modifier, lights: Boolean = true) {
    val still = reduceMotion()
    val clock = remember { mutableFloatStateOf(0f) }
    if (!still) LaunchedEffect(Unit) {
        var start = 0L
        var last = 0L
        while (true) androidx.compose.animation.core.withInfiniteAnimationFrameNanos { now ->
            if (start == 0L) start = now
            // Snow this slow looks the same at 30 pictures a second and costs half.
            if (now - last >= 33_000_000L) { clock.floatValue = (now - start) / 1_000_000_000f; last = now }
        }
    }
    val flakes = remember { Random(27).let { r -> List(26) { floatArrayOf(r.nextFloat(), r.nextFloat(), 1.2f + r.nextFloat() * 2.2f, .05f + r.nextFloat() * .07f, r.nextFloat() * 6.3f) } } }
    val wire = remember { Path() }
    Canvas(modifier) {
        val t = clock.floatValue
        for (f in flakes) {
            val y = (f[1] + t * f[3]).let { it - floor(it) }
            val x = f[0] * size.width + sin(t * .8f + f[4]) * 6.dp.toPx()
            drawCircle(Color.White.copy(alpha = .55f + .3f * (f[2] - 1.2f) / 2.2f), f[2] * density, Offset(x, y * size.height))
        }
        if (!lights) return@Canvas
        val sag = 7.dp.toPx()
        val top = 3.dp.toPx()
        val loops = 4
        val span = size.width / loops
        wire.reset()
        wire.moveTo(0f, top)
        for (i in 0 until loops) wire.quadraticTo(span * (i + .5f), top + sag * 2f, span * (i + 1), top)
        drawPath(wire, Color(0xFF14264D).copy(alpha = .55f), style = Stroke(1.5.dp.toPx(), cap = StrokeCap.Round))
        val bulbs = loops * 4
        for (i in 0 until bulbs) {
            val u = (i + .5f) / bulbs
            val local = (u * loops) - floor(u * loops)
            // Each loop of wire is a parabola that dips [sag] below the hooks, so the bulbs sit right on it.
            val y = top + sag * 4f * local * (1f - local)
            val x = u * size.width
            val glow = if (still) 1f else .55f + .45f * (.5f + .5f * sin(t * 2.4f + i * 1.7f))
            val color = BulbColors[i % BulbColors.size]
            drawCircle(color.copy(alpha = .28f * glow), 6.dp.toPx(), Offset(x, y + 4.dp.toPx()))
            drawCircle(color.copy(alpha = .6f + .4f * glow), 3.2.dp.toPx(), Offset(x, y + 4.dp.toPx()))
        }
    }
}
