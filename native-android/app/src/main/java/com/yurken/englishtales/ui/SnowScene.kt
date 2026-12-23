package com.yurken.englishtales.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin
import kotlin.random.Random

/** The winter evening of the Snow Ladder. It looks the same in the light and the dark theme. */
internal object SnowColors {
    val skyTop = Color(0xFF16204F)
    val skyMid = Color(0xFF4A3F8F)
    val skyLow = Color(0xFFE58E8B)
    val farHill = Color(0xFF7C6FB0)
    val nearHill = Color(0xFFB9C3EE)
    val snow = Color(0xFFF7FAFF)
    val ice = Color(0xFFBFE3FA)
    val iceEdge = Color(0xFF7FB6E0)
    val iceDeep = Color(0xFF4C86BD)
    val ink = Color(0xFF14264D)
    val glow = Color(0xFFFFD66B)
    val bulbs = listOf(Color(0xFFFF6B6B), Color(0xFFFFCE4A), Color(0xFF5BD68A), Color(0xFF5AB8FF), Color(0xFFD38BFF))
}

private class Flake(val x: Float, val y: Float, val size: Float, val speed: Float, val sway: Float, val phase: Float)

/** Seconds since the scene appeared; stands still when the device turns animations off. Read it while drawing only. */
@Composable
internal fun rememberSnowClock(): FloatState {
    val clock = remember { mutableFloatStateOf(0f) }
    if (!reduceMotion()) LaunchedEffect(Unit) {
        var start = 0L
        while (true) withInfiniteAnimationFrameNanos { now ->
            if (start == 0L) start = now
            clock.floatValue = (now - start) / 1_000_000_000f
        }
    }
    return clock
}

private fun wrap(value: Float) = value - floor(value)

/** Evening sky, northern lights, two rows of hills with a lit cabin on top, and falling snow. [climb] (0..1) moves the hills; [heat] (0..1) is how hot the combo is. */
@Composable
internal fun SnowBackdrop(modifier: Modifier, clock: FloatState, heat: () -> Float = { 0f }, climb: () -> Float) {
    val stars = remember { Random(11).let { r -> List(46) { Offset(r.nextFloat(), r.nextFloat() * .62f) to r.nextFloat() } } }
    val sky = remember { Brush.verticalGradient(0f to SnowColors.skyTop, .55f to SnowColors.skyMid, 1f to SnowColors.skyLow) }
    Canvas(modifier) {
        val t = clock.floatValue
        drawRect(sky)
        for ((at, seed) in stars) {
            val light = .35f + .65f * (.5f + .5f * sin(t * (1f + seed * 2f) + seed * 20f))
            drawCircle(Color.White.copy(alpha = light), (.8f + seed * 1.2f) * density, Offset(at.x * size.width, at.y * size.height))
        }
        moon(t)
        northernLights(t, heat().coerceIn(0f, 1f))
        shootingStar(t, 9f, 0)
        // A hot combo makes it rain stars.
        if (heat() > .3f) shootingStar(t, 2.6f, 1)
        if (heat() > .7f) shootingStar(t, 1.7f, 2)
        val done = climb().coerceIn(0f, 1f)
        hills(SnowColors.farHill, size.height * (.60f + .10f * done), size.height * .10f, 1.3f, .7f)
        cabin(Offset(size.width * .90f, size.height * (.60f + .10f * done) - size.height * .055f), t)
        hills(SnowColors.nearHill, size.height * (.78f + .16f * done), size.height * .07f, 1.9f, 2.4f)
        val ground = size.height * (.80f + .16f * done)
        for ((x, tall) in pines) pine(Offset(size.width * x, ground + tall * size.height * .12f), size.height * tall)
    }
}

/** Where the snowy pines stand (part of the width) and how tall they are (part of the height). */
private val pines = listOf(.02f to .20f, .12f to .14f, .88f to .15f, .98f to .22f)

private fun DrawScope.pine(foot: Offset, tall: Float) {
    drawRect(Color(0xFF4A3550), Offset(foot.x - tall * .04f, foot.y - tall * .14f), Size(tall * .08f, tall * .14f))
    repeat(3) { i ->
        val bottom = foot.y - tall * (.10f + .26f * i)
        val half = tall * (.30f - .07f * i)
        val top = bottom - tall * .38f
        fun tier(down: Float) = Path().apply {
            val w = half * down
            moveTo(foot.x, top); lineTo(foot.x + w, top + (bottom - top) * down)
            quadraticTo(foot.x, top + (bottom - top) * down * .82f, foot.x - w, top + (bottom - top) * down); close()
        }
        drawPath(tier(1f), Color(0xFF2C5C74))
        drawPath(tier(.55f), SnowColors.snow)
    }
}

private fun DrawScope.moon(t: Float) {
    val at = Offset(size.width * .16f, size.height * .27f)
    val r = size.width * .06f
    drawCircle(Brush.radialGradient(listOf(Color(0xFFFFF3CF).copy(alpha = .40f + .06f * sin(t * .9f)), Color.Transparent), at, r * 3.4f), r * 3.4f, at)
    drawCircle(Color(0xFFFFF3CF), r, at)
    drawCircle(Color(0xFFEBDCB4), r * .22f, at + Offset(-r * .35f, -r * .2f))
    drawCircle(Color(0xFFEBDCB4), r * .15f, at + Offset(r * .3f, r * .35f))
}

/** One star that crosses the sky every [period] seconds, each time on another path. */
private fun DrawScope.shootingStar(t: Float, period: Float, lane: Int) {
    val turn = t / period + lane * .37f + .5f
    val age = wrap(turn) * period / .9f
    if (t == 0f || age >= 1f) return
    val random = Random(floor(turn).toInt() * 13 + lane)
    val from = Offset(size.width * (.35f + .65f * random.nextFloat()), size.height * (.04f + .22f * random.nextFloat()))
    val way = Offset(-size.width * .55f, size.height * .20f)
    val head = from + way * age
    val tail = from + way * (age - .28f).coerceAtLeast(0f)
    val alpha = sin(age * PI.toFloat())
    drawLine(Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = alpha)), tail, head), tail, head, 2.5f * density, StrokeCap.Round)
    sparkle(head, 6f * density, Color.White.copy(alpha = alpha))
}

private fun DrawScope.northernLights(t: Float, heat: Float) {
    val tints = listOf(Color(0xFF63F2C0), Color(0xFF7FC8FF), Color(0xFFD38BFF)).take(if (heat > .3f) 3 else 2)
    tints.forEachIndexed { band, tint ->
        val path = Path()
        val base = size.height * (.20f + band * .09f)
        val steps = 24
        fun wave(i: Int) = sin(i * .42f + t * .35f + band * 2f) * size.height * .035f + sin(i * .17f - t * .2f) * size.height * .03f
        path.moveTo(0f, base + wave(0))
        for (i in 1..steps) path.lineTo(size.width * i / steps, base + wave(i))
        val tall = size.height * .16f
        for (i in steps downTo 0) path.lineTo(size.width * i / steps, base + wave(i) - tall)
        path.close()
        drawPath(path, Brush.verticalGradient(listOf(Color.Transparent, tint.copy(alpha = .30f + .35f * heat), Color.Transparent), base - tall, base + size.height * .05f))
    }
}

private fun DrawScope.hills(color: Color, base: Float, height: Float, waves: Float, shift: Float) {
    val path = Path().apply {
        moveTo(0f, size.height)
        for (i in 0..32) {
            val x = i / 32f
            lineTo(size.width * x, base - height * (.5f + .5f * sin(x * waves * 2f * PI.toFloat() + shift)))
        }
        lineTo(size.width, size.height); close()
    }
    drawPath(path, color)
}

private fun DrawScope.cabin(at: Offset, t: Float) {
    val u = size.width * .05f
    val flicker = .85f + .15f * sin(t * 5f) * sin(t * 3.1f)
    drawCircle(Brush.radialGradient(listOf(SnowColors.glow.copy(alpha = .45f * flicker), Color.Transparent), at, u * 2.6f), u * 2.6f, at)
    // Smoke curls out of the chimney.
    repeat(4) { i ->
        val age = wrap(t * .22f + i / 4f)
        drawCircle(Color.White.copy(alpha = .30f * (1f - age)), u * (.14f + .34f * age), Offset(at.x + u * .7f + sin(age * 6f + i) * u * .25f, at.y - u * (1.5f + 2.2f * age)))
    }
    drawRect(Color(0xFF5A3B52), Offset(at.x + u * .55f, at.y - u * 1.45f), Size(u * .3f, u * .7f))
    drawRect(Color(0xFF5A3B52), Offset(at.x - u, at.y - u * .55f), Size(u * 2f, u * 1.3f))
    drawRect(SnowColors.glow.copy(alpha = flicker), Offset(at.x - u * .65f, at.y - u * .25f), Size(u * .5f, u * .5f))
    drawRect(SnowColors.glow.copy(alpha = flicker), Offset(at.x + u * .15f, at.y - u * .25f), Size(u * .5f, u * .5f))
    drawPath(Path().apply { moveTo(at.x - u * 1.35f, at.y - u * .45f); lineTo(at.x, at.y - u * 1.5f); lineTo(at.x + u * 1.35f, at.y - u * .45f); close() }, SnowColors.snow)
}

/** Three depths of falling snow, drawn over the scene. */
@Composable
internal fun SnowFall(modifier: Modifier, clock: FloatState) {
    val flakes = remember { Random(5).let { r -> List(60) { i ->
        val depth = 1 + i % 3
        Flake(r.nextFloat(), r.nextFloat(), depth * .8f + r.nextFloat(), .025f + depth * .02f, .01f + r.nextFloat() * .02f, r.nextFloat() * 6.28f)
    } } }
    Canvas(modifier) {
        val t = clock.floatValue
        for (flake in flakes) {
            val x = wrap(flake.x + sin(t * .8f + flake.phase) * flake.sway) * size.width
            val y = wrap(flake.y + t * flake.speed) * size.height
            drawCircle(Color.White.copy(alpha = .35f + flake.size * .15f), flake.size * density, Offset(x, y))
        }
    }
}

/** A string of lights with one bulb for each climb; [lit] of them shine. */
@Composable
internal fun SnowLights(total: Int, lit: Int, clock: FloatState, modifier: Modifier) {
    Canvas(modifier) {
        val t = clock.floatValue
        val sag = size.height * .45f
        fun at(x: Float) = Offset(size.width * x, size.height * .12f + sag * 4f * x * (1f - x))
        val wire = Path().apply { moveTo(at(0f).x, at(0f).y); for (i in 1..20) at(i / 20f).let { lineTo(it.x, it.y) } }
        drawPath(wire, SnowColors.ink.copy(alpha = .8f), style = Stroke(1.5f * density))
        repeat(total) { i ->
            val hook = at((i + .5f) / total)
            val center = hook.copy(y = hook.y + 7f * density)
            val tint = SnowColors.bulbs[i % SnowColors.bulbs.size]
            if (i < lit) {
                val shine = .75f + .25f * sin(t * 3f + i * 1.7f)
                drawCircle(Brush.radialGradient(listOf(tint.copy(alpha = .7f * shine), Color.Transparent), center, 16f * density), 16f * density, center)
            }
            drawCircle(if (i < lit) tint else SnowColors.farHill, 5f * density, center)
        }
    }
}

/** A shelf of ice with a soft snow cap; the words stand on it. */
internal fun DrawScope.iceShelf(solid: Boolean, seed: Int) {
    val r = CornerRadius(10f * density)
    val alpha = if (solid) 1f else .45f
    drawRoundRect(Brush.verticalGradient(listOf(SnowColors.ice, SnowColors.iceDeep)), size = size, cornerRadius = r, alpha = alpha)
    val bumps = 7
    val cap = Path().apply {
        moveTo(0f, 0f); lineTo(size.width, 0f)
        val w = size.width / bumps
        for (i in bumps - 1 downTo 0) {
            val drop = size.height * (.35f + .35f * ((seed * 31 + i * 17) % 10) / 10f)
            quadraticTo(w * i + w / 2f, drop * 2f, w * i, size.height * .18f)
        }
        close()
    }
    drawPath(cap, SnowColors.snow, alpha = alpha)
}

/** Cracks over a wrong letter. */
internal fun DrawScope.iceCracks() {
    val lines = listOf(listOf(.1f to 0f, .38f to .3f, .5f to .52f, .8f to 1f), listOf(.5f to .52f, .75f to .4f, 1f to .22f), listOf(.38f to .3f, .16f to .55f, 0f to .68f))
    for (line in lines) line.zipWithNext { a, b ->
        drawLine(Color.White, Offset(a.first * size.width, a.second * size.height), Offset(b.first * size.width, b.second * size.height), 2.5f * density, StrokeCap.Round)
    }
}

/** Snow dust that puffs out once each time [trigger] grows. */
@Composable
internal fun SnowPuff(trigger: Int, modifier: Modifier) {
    if (reduceMotion()) return
    val time = remember { Animatable(1f) }
    LaunchedEffect(trigger) { if (trigger > 0) { time.snapTo(0f); time.animateTo(1f, tween(900, easing = LinearEasing)) } }
    val bits = remember { Random(3).let { r -> List(34) { Offset(r.nextFloat() * 2f - 1f, r.nextFloat()) to (1.5f + r.nextFloat() * 3.5f) } } }
    Canvas(modifier) {
        val t = time.value
        if (t >= 1f) return@Canvas
        val out = 1f - (1f - t) * (1f - t)
        for ((aim, big) in bits) {
            val x = size.width / 2f + aim.x * size.width * (.25f + .3f * out)
            val y = size.height * .6f - aim.y * 60f * density * out + 70f * density * t * t
            drawCircle(Color.White.copy(alpha = (1f - t) * .95f), big * density, Offset(x, y))
        }
    }
}

/** Fireworks for New Year and for a climb with three stars, one after another, for as long as the summit is on screen. */
@Composable
internal fun SnowFireworks(clock: FloatState, modifier: Modifier) {
    if (reduceMotion()) return
    Canvas(modifier) {
        repeat(3) { lane ->
            val life = 2.4f
            val t = clock.floatValue + lane * .8f
            val shot = floor(t / life).toInt()
            val age = wrap(t / life)
            val random = Random(shot * 7 + lane)
            val center = Offset(size.width * (.15f + .7f * random.nextFloat()), size.height * (.10f + .25f * random.nextFloat()))
            val tint = SnowColors.bulbs[(shot + lane).mod(SnowColors.bulbs.size)]
            if (age < .25f) {
                val rise = age / .25f
                drawCircle(Color.White, 2f * density, Offset(center.x, size.height + (center.y - size.height) * rise))
            } else {
                val open = (age - .25f) / .75f
                val reach = size.width * .2f * (1f - (1f - open) * (1f - open))
                repeat(22) { i ->
                    val angle = 2f * PI.toFloat() * i / 22f
                    val far = if (i % 2 == 0) reach else reach * .6f
                    val end = Offset(center.x + cos(angle) * far, center.y + sin(angle) * far + 40f * density * open * open)
                    drawCircle(tint.copy(alpha = 1f - open), (3.2f - 1.6f * open) * density, end)
                }
            }
        }
    }
}

/** The snowflake that pays for hints. */
@Composable
internal fun SnowflakeIcon(tint: Color, modifier: Modifier) {
    Canvas(modifier) {
        val r = size.minDimension / 2f * .9f
        val width = size.minDimension * .09f
        repeat(6) { i ->
            val a = PI.toFloat() / 3f * i
            fun point(far: Float, turn: Float = 0f, from: Offset = center) = Offset(from.x + cos(a + turn) * far, from.y + sin(a + turn) * far)
            drawLine(tint, center, point(r), width, StrokeCap.Round)
            val fork = point(r * .55f)
            drawLine(tint, fork, point(r * .35f, .9f, fork), width, StrokeCap.Round)
            drawLine(tint, fork, point(r * .35f, -.9f, fork), width, StrokeCap.Round)
        }
    }
}
