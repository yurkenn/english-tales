package com.yurken.englishtales.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.input.pointer.pointerInput
import com.yurken.englishtales.data.*
import kotlin.math.*

internal fun DrawScope.sprite(image: ImageBitmap, x: Float, y: Float, width: Float, alpha: Float = 1f) {
    val ratio = width / image.width
    translate(x - width / 2, y - image.height * ratio / 2) {
        scale(ratio, Offset.Zero) { drawImage(image, alpha = alpha) }
    }
}

internal fun Modifier.traceBoard(key: Any, release: () -> Unit = {}, trace: (Float, Float) -> Unit) = pointerInput(key) {
    awaitEachGesture {
        val down = awaitFirstDown()
        down.consume()
        trace(down.position.x / size.width, down.position.y / size.height)
        try {
            do {
                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                change.consume()
                trace(change.position.x / size.width, change.position.y / size.height)
            } while (change.pressed)
        } finally {
            release()
        }
    }
}

@Composable
internal fun BoardStage(run: BoardRun, art: SceneArt, modifier: Modifier, still: Boolean,
    add: ((String) -> Unit)? = null, seek: ((Int) -> Unit)? = null, scrub: MutableFloatState? = null) {
    val game = run.game
    val touch = if (!run.editing) modifier else when {
        game.board == Board.ROUTE && add != null -> modifier.traceBoard(game) { x, y ->
            game.items.values.firstOrNull {
                val p = requireNotNull(it.at)
                abs(x - p.x) <= .14f && abs(y - p.y) <= .19f
            }?.let { add(it.id) }
        }
        game.board == Board.FILM && seek != null && scrub != null -> modifier.scrub(game, scrub, seek)
        else -> modifier
    }
    // Only the physical stage uses this coordinate system. Labels and actions are native controls.
    val progress = remember(run.index, run.feedback, still) { Animatable(if (still || run.editing) 1f else 0f) }
    LaunchedEffect(progress) {
        if (progress.value < 1f) {
            val duration = when (game.board) {
                Board.ROUTE -> 460 * (run.answer.size + 1)
                Board.STACK -> 820
                Board.FILM -> 600
            }
            progress.animateTo(1f, tween(duration, easing = LinearEasing))
        }
    }
    // Separate clocks let several rapidly tapped scoops fall in succession.
    val drops = if (game.board == Board.STACK) run.answer.mapIndexed { i, id ->
        key(run.index, i, id) {
            val drop = remember(still) { Animatable(if (still || !run.editing) 1f else 0f) }
            LaunchedEffect(drop) { if (drop.value < 1f) drop.animateTo(1f, tween(410, easing = LinearEasing)) }
            drop
        }
    } else emptyList()
    val film = if (game.board == Board.FILM) key(run.index) {
        animateFloatAsState(run.frame.toFloat(), if (still || !run.editing) snap() else tween(105, easing = LinearEasing), label = "film")
    } else null
    Canvas(touch.clipToBounds()) {
        scale(size.width / 400, size.height / 300, Offset.Zero) {
            val t = progress.value
            when (game.board) {
                Board.STACK -> drawStack(run, art, t) { drops[it].value }
                Board.FILM -> {
                    val finger = scrub?.floatValue ?: 0f
                    val exposure = when {
                        still || !run.editing -> run.frame.toFloat()
                        finger > 0f -> finger
                        else -> requireNotNull(film).value
                    }
                    drawPhoto(game, art, exposure, run.editing, t)
                }
                Board.ROUTE -> drawRoute(run, art, t)
            }
        }
    }
}

private fun DrawScope.drawStack(run: BoardRun, art: SceneArt, t: Float, drop: (Int) -> Float) {
    val g = run.game
    val kind = run.feedback?.kind
    val marked = run.feedback?.marked?.firstOrNull()
    val bounce = if (run.hit) sin(t * PI.toFloat()) else 0f
    val bg = art.getValue(g.background)
    sprite(bg, 200f, 150f, 400f)
    g.hosts.forEachIndexed { i, id ->
        val image = art.getValue(g.actors.getValue(id).image(run.pose))
        sprite(image, if (i == 0) 74f else 326f, 229.5f - 70f * image.height / image.width, 140f)
    }
    clipRect(0f, 228f, 400f, 300f) { sprite(bg, 200f, 150f, 400f) }
    val mascot = art.getValue(g.actors.getValue(g.mascot).image(run.pose))
    sprite(mascot, 296f, 288f - 36f * mascot.height / mascot.width - bounce * 16, 72f)
    drawOval(Color(0x40A35924), Offset(156f, 279f), Size(88f, 12f))
    withTransform({
        translate(0f, -bounce * 16)
        if (kind == "extra") rotate(-16 * FastOutSlowInEasing.transform(t), Offset(200f, 285f))
    }) {
        sprite(art.getValue(requireNotNull(g.base)), 200f, 239f, 116f)
        run.answer.forEachIndexed { i, id ->
            val value = if (run.editing) drop(i) else 1f
            val falling = (1f - value / .65f).coerceAtLeast(0f)
            val squash = if (value < .65f) 0f else .18f * sin((value - .65f) / .35f * PI.toFloat())
            var x = 200f
            var y = 164f - 42f * i - 96 * falling * (2 - falling) + squash * 45
            var angle = 0f
            if (kind == "swap" && marked != null) {
                if (i == marked) {
                    x -= 115 * (1 - (1 - t).pow(3))
                    y += (69 + 42 * i) * t * t - sin(t * PI.toFloat()) * 34
                    angle = -105 * t
                } else if (i > marked) y += 42 * ((t - .34f) / .45f).coerceIn(0f, 1f).pow(2)
            } else if (kind == "layer" && i == marked) {
                x += 46 * t
                y += 7 * t
                angle = 23 * t
            }
            withTransform({
                rotate(angle, Offset(x, y))
                scale(1 + squash, 1 - squash, Offset(x, y))
            }) { sprite(art.getValue(id), x, y, 104f) }
        }
        if (kind == "short") repeat(requireNotNull(run.feedback).count) {
            val center = Offset(200f, 159f - 42 * (it + run.answer.size))
            drawCircle(Color.White.copy(alpha = .58f * t), 40f, center)
            drawCircle(Color(0xFF006CA8), 40f, center, style = Stroke(3f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))))
        }
    }
}
