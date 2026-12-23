package com.yurken.englishtales.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** Where the letters and the ice tiles are on screen, so a letter can fly from the rack to its place. */
internal class SnowSpots {
    var scene: LayoutCoordinates? = null
    private val spots = mutableMapOf<Any, LayoutCoordinates>()
    fun put(key: Any, at: LayoutCoordinates) { spots[key] = at }
    fun center(key: Any): Offset? {
        val root = scene?.takeIf { it.isAttached } ?: return null
        return spots[key]?.takeIf { it.isAttached }?.let { root.localBoundingBoxOf(it, clipBounds = false).center }
    }
}

internal fun Modifier.spot(spots: SnowSpots, key: Any) = onGloballyPositioned { spots.put(key, it) }

/** A letter on its way from the rack to place [at]. */
internal class SnowFlight(val letter: Char, val at: Int, val from: Offset, val to: Offset, val quick: Boolean)

/** A tile that breaks loose at [from] and tumbles down. */
internal class SnowTumble(val letter: Char, val from: Offset, val wrong: Boolean)

/** The letter spins along an arc with sparkles behind it; [landed] is called when it reaches its place. */
@Composable
internal fun SnowFlightLayer(flight: SnowFlight?, tile: Dp, landed: (SnowFlight) -> Unit) {
    val time = remember(flight) { Animatable(0f) }
    val land by rememberUpdatedState(landed)
    LaunchedEffect(flight) { if (flight != null) { time.animateTo(1f, tween(360, easing = FastOutSlowInEasing)); land(flight) } }
    if (flight == null) return
    fun at(t: Float, lift: Float) = Offset(flight.from.x + (flight.to.x - flight.from.x) * t, flight.from.y + (flight.to.y - flight.from.y) * t - sin(t * PI.toFloat()) * lift)
    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        Canvas(Modifier.fillMaxSize()) {
            repeat(9) { i ->
                val t = time.value - i * .05f
                if (t > 0f) sparkle(at(t, 60f * density) + Offset(sin(i * 2.4f) * 7f, cos(i * 1.7f) * 7f) * density, (7f - i * .6f) * density, SnowColors.glow.copy(alpha = 1f - i * .1f))
            }
        }
        IceTile(flight.letter, tile, SnowColors.snow, SnowColors.glow, Modifier.graphicsLayer {
            val p = at(time.value, 60f * density)
            translationX = p.x - size.width / 2f; translationY = p.y - size.height / 2f
            rotationZ = 360f * time.value * if (flight.to.x < flight.from.x) -1f else 1f
            val s = 1f + .35f * sin(time.value * PI.toFloat())
            scaleX = s; scaleY = s
        })
    }
}

@Composable
internal fun SnowTumbleLayer(tumble: SnowTumble?, tile: Dp) {
    if (tumble == null || reduceMotion()) return
    val time = remember(tumble) { Animatable(0f) }
    LaunchedEffect(tumble) { time.animateTo(1f, tween(850, easing = LinearEasing)) }
    if (time.value >= 1f) return
    Box(Modifier.fillMaxSize().clearAndSetSemantics {}) {
        IceTile(tumble.letter, tile, if (tumble.wrong) TaleRed else SnowColors.ice, SnowColors.iceEdge, Modifier.graphicsLayer {
            val t = time.value
            translationX = tumble.from.x - size.width / 2f + 46f * density * t
            translationY = tumble.from.y - size.height / 2f - 90f * density * t + 420f * density * t * t
            rotationZ = 260f * t
            alpha = ((1f - t) / .35f).coerceIn(0f, 1f)
        }, ink = if (tumble.wrong) Color.White else SnowColors.ink, cracked = tumble.wrong)
    }
}

/** The points of the last word pop up over it, then fly [across] and [up] into the score. */
@Composable
internal fun SnowGain(points: Int, key: Int, across: Dp, up: Dp, modifier: Modifier) {
    if (key == 0 || points == 0 || reduceMotion()) return
    val time = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { time.animateTo(1f, tween(900, easing = LinearEasing)) }
    if (time.value >= 1f) return
    Text("+$points", modifier.clearAndSetSemantics {}.graphicsLayer {
        val t = time.value
        val pop = (t / .18f).coerceAtMost(1f)
        val fly = ((t - .45f) / .55f).coerceIn(0f, 1f).let { it * it }
        val s = (.4f + .8f * pop) * (if (points >= 200) 1.3f else 1f) * (1f - .55f * fly)
        scaleX = s; scaleY = s
        translationX = across.toPx() * fly; translationY = -up.toPx() * fly
        alpha = ((1f - fly) / .2f).coerceIn(0f, 1f)
    }, color = SnowColors.glow, fontFamily = TaleDisplay, fontWeight = FontWeight.ExtraBold, fontSize = 30.sp, maxLines = 1, softWrap = false,
        style = androidx.compose.ui.text.TextStyle(shadow = androidx.compose.ui.graphics.Shadow(SnowColors.skyTop, Offset(0f, 4f), 10f)))
}

@Composable
private fun HeartShape(tint: Color, modifier: Modifier) = Canvas(modifier) {
    val w = size.width
    val h = size.height
    drawPath(Path().apply {
        moveTo(w * .5f, h * .92f)
        cubicTo(w * -.12f, h * .50f, w * .10f, h * .06f, w * .32f, h * .10f)
        cubicTo(w * .42f, h * .11f, w * .48f, h * .19f, w * .5f, h * .26f)
        cubicTo(w * .52f, h * .19f, w * .58f, h * .11f, w * .68f, h * .10f)
        cubicTo(w * .90f, h * .06f, w * 1.12f, h * .50f, w * .5f, h * .92f); close()
    }, tint)
}

/** A heart that breaks in two when it is lost and grows back when lives return. */
@Composable
internal fun SnowHeart(full: Boolean, tint: Color, modifier: Modifier) {
    val still = reduceMotion()
    val grown = remember { Animatable(if (full) 1f else 0f) }
    val halves = remember { Animatable(1f) }
    LaunchedEffect(full) {
        if (full) { if (still) grown.snapTo(1f) else grown.animateTo(1f, spring(dampingRatio = .4f, stiffness = Spring.StiffnessMediumLow)) }
        else if (grown.value > 0f) {
            grown.snapTo(0f)
            if (!still) { halves.snapTo(0f); halves.animateTo(1f, tween(900, easing = LinearEasing)) }
        }
    }
    Box(modifier) {
        HeartShape(Color.White.copy(alpha = .28f), Modifier.fillMaxSize())
        HeartShape(tint, Modifier.fillMaxSize().graphicsLayer { scaleX = grown.value; scaleY = grown.value })
        if (halves.value < 1f) for (side in listOf(-1f, 1f)) HeartShape(tint, Modifier.fillMaxSize().graphicsLayer {
            val t = halves.value
            val swell = 1f + .9f * sin((t / .3f).coerceAtMost(1f) * PI.toFloat() / 2f)
            scaleX = swell; scaleY = swell
            translationX = side * 16f * density * t; translationY = 60f * density * t * t
            rotationZ = side * 70f * t; alpha = ((1f - t) / .5f).coerceIn(0f, 1f)
        }.drawWithContent {
            val half = size.width / 2f
            clipRect(if (side < 0) 0f else half, 0f, if (side < 0) half else size.width, size.height) { this@drawWithContent.drawContent() }
        })
    }
}

/** A lump of snow drops on Tali's head after a wrong answer and slides off. */
@Composable
internal fun SnowPlop(trigger: Int, modifier: Modifier) {
    if (reduceMotion()) return
    val time = remember { Animatable(1f) }
    LaunchedEffect(trigger) { if (trigger > 0) { time.snapTo(0f); time.animateTo(1f, tween(1_500, easing = LinearEasing)) } }
    Canvas(modifier) {
        val t = time.value
        if (t >= 1f) return@Canvas
        val head = Offset(size.width / 2f, size.height * .16f)
        if (t < .18f) {
            val fall = t / .18f
            drawCircle(SnowColors.snow, size.width * .2f, head.copy(y = head.y - size.height * 1.8f * (1f - fall * fall)))
            return@Canvas
        }
        val after = (t - .18f) / .82f
        repeat(10) { i ->
            val a = PI.toFloat() * (i + .5f) / 10f
            val far = size.width * .75f * after.coerceAtMost(.6f) / .6f
            drawCircle(SnowColors.snow.copy(alpha = (1f - after / .6f).coerceIn(0f, 1f)), (2f + i % 3) * density,
                Offset(head.x + cos(a) * far, head.y - sin(a) * far * .6f + size.height * .7f * after * after))
        }
        // The cap wobbles, then slips down one side.
        val slip = ((after - .5f) / .5f).coerceIn(0f, 1f)
        val at = head + Offset(size.width * .5f * slip * slip + sin(after * 24f) * 2f * density * (1f - after), size.height * .75f * slip * slip)
        val fade = 1f - slip * slip
        val wide = size.width * .30f
        drawPath(Path().apply {
            moveTo(at.x - wide, at.y + wide * .35f)
            cubicTo(at.x - wide, at.y - wide * .75f, at.x + wide, at.y - wide * .75f, at.x + wide, at.y + wide * .35f)
            quadraticTo(at.x + wide * .7f, at.y + wide * .75f, at.x + wide * .35f, at.y + wide * .3f)
            quadraticTo(at.x, at.y + wide * .65f, at.x - wide * .4f, at.y + wide * .3f)
            quadraticTo(at.x - wide * .7f, at.y + wide * .7f, at.x - wide, at.y + wide * .35f); close()
        }, SnowColors.snow, alpha = fade)
    }
}

/** Stars that burst from a gift when Tali reaches it. */
@Composable
internal fun SnowStarBurst(trigger: Int, modifier: Modifier) {
    if (reduceMotion()) return
    val time = remember { Animatable(1f) }
    LaunchedEffect(trigger) { if (trigger > 0) { time.snapTo(0f); time.animateTo(1f, tween(1_000, easing = LinearEasing)) } }
    Canvas(modifier) {
        val t = time.value
        if (t >= 1f) return@Canvas
        val out = 1f - (1f - t) * (1f - t)
        repeat(14) { i ->
            val a = 2f * PI.toFloat() * i / 14f
            val far = size.width * (if (i % 2 == 0) .95f else .6f) * out
            sparkle(Offset(center.x + cos(a) * far, center.y - sin(a) * far + 30f * density * t * t), (if (i % 2 == 0) 9f else 6f) * density * (1f - t * .6f),
                SnowColors.bulbs[i % SnowColors.bulbs.size].copy(alpha = 1f - t))
        }
    }
}

/** A four-pointed glint. */
internal fun DrawScope.sparkle(at: Offset, r: Float, tint: Color) {
    val n = r * .28f
    drawPath(Path().apply {
        moveTo(at.x, at.y - r); lineTo(at.x + n, at.y - n); lineTo(at.x + r, at.y); lineTo(at.x + n, at.y + n)
        lineTo(at.x, at.y + r); lineTo(at.x - n, at.y + n); lineTo(at.x - r, at.y); lineTo(at.x - n, at.y - n); close()
    }, tint)
}

/** A wrapped present standing on the bottom edge; it gives a small hop now and then. */
internal fun DrawScope.gift(t: Float, seed: Int) {
    val beat = (t * .6f + seed * .37f) % 1f
    val hop = if (beat < .2f) sin(beat / .2f * PI.toFloat()) * size.height * .10f else 0f
    val w = size.width * .56f
    val h = size.height * .42f
    val left = (size.width - w) / 2f
    val top = size.height - h - hop
    val paper = SnowColors.bulbs[seed % SnowColors.bulbs.size]
    val r = CornerRadius(4f * density)
    drawRoundRect(paper, Offset(left, top), Size(w, h), r)
    drawRoundRect(Color.Black.copy(alpha = .14f), Offset(left, top + h * .22f), Size(w, h * .12f))
    drawRoundRect(paper, Offset(left - w * .06f, top - h * .05f), Size(w * 1.12f, h * .30f), r)
    drawRect(SnowColors.snow, Offset(center.x - w * .08f, top - h * .05f), Size(w * .16f, h * 1.05f))
    for (side in listOf(-1f, 1f)) drawOval(SnowColors.snow, Rect(Offset(center.x + side * w * .17f, top - h * .20f), w * .15f).let { Offset(it.left, it.top + h * .04f) },
        Size(w * .30f, h * .26f), style = Stroke(3f * density))
}

/** A tent where the climb can be taken up again; its lamp and fire are [lit] once Tali has been there. */
internal fun DrawScope.campTent(t: Float, lit: Boolean) {
    val w = size.width
    val h = size.height
    val flicker = .8f + .2f * sin(t * 7f) * sin(t * 4.3f)
    if (lit) drawCircle(androidx.compose.ui.graphics.Brush.radialGradient(listOf(SnowColors.glow.copy(alpha = .55f * flicker), Color.Transparent), Offset(w * .5f, h * .7f), w * .6f), w * .6f, Offset(w * .5f, h * .7f))
    drawPath(Path().apply { moveTo(w * .5f, h * .22f); lineTo(w * .98f, h); lineTo(w * .02f, h); close() }, Color(0xFFE4574F))
    drawPath(Path().apply { moveTo(w * .5f, h * .22f); lineTo(w * .98f, h); lineTo(w * .72f, h); close() }, Color(0xFFB93E44))
    drawPath(Path().apply { moveTo(w * .47f, h * .48f); lineTo(w * .64f, h); lineTo(w * .30f, h); close() }, if (lit) SnowColors.glow.copy(alpha = flicker) else SnowColors.ink)
    // Snow on the ridge.
    drawPath(Path().apply { moveTo(w * .5f, h * .18f); lineTo(w * .64f, h * .45f); quadraticTo(w * .5f, h * .36f, w * .36f, h * .45f); close() }, SnowColors.snow)
}

/** The flag that waits on the last shelf. */
internal fun DrawScope.summitFlag(t: Float) {
    val x = size.width * .5f
    drawLine(Color(0xFF5A3B52), Offset(x, size.height), Offset(x, 0f), 3.5f * density, StrokeCap.Round)
    val w = size.width * .48f
    val h = size.height * .34f
    fun wave(i: Int) = sin(t * 4f + i * .7f) * h * .10f * i / 8f
    drawPath(Path().apply {
        moveTo(x, h * .05f)
        for (i in 1..8) lineTo(x + w * i / 8f, h * .05f + wave(i) + h * .06f * i)
        for (i in 8 downTo 0) lineTo(x + w * i / 8f, h * 1.05f + wave(i) - h * .06f * i)
        close()
    }, Color(0xFFFF6B6B))
    sparkle(Offset(x + w * .4f, h * .55f + wave(3)), h * .28f, SnowColors.glow)
}
