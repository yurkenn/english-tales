package com.yurken.englishtales.ui

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Slider
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.*
import com.yurken.englishtales.data.*
import kotlin.math.*

// The stage follows the finger between exposures. Only whole frames enter the checkpoint.
internal fun Modifier.scrub(game: BoardRound, position: MutableFloatState, seek: (Int) -> Unit) =
    traceBoard(position, release = { position.floatValue = 0f }) { x, _ ->
        val frame = (.5f + x * game.frames.size).coerceIn(1f, game.frames.size.toFloat())
        position.floatValue = frame
        seek(frame.roundToInt())
    }

@Composable
internal fun FilmControls(run: BoardRun, art: SceneArt, lang: String, position: MutableFloatState, seek: (Int) -> Unit) {
    val game = run.game
    val n = game.frames.size
    val label = game.summary(run.answer, lang)
    val accent = TaleYellow
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Canvas(Modifier.fillMaxWidth().height(48.dp).scrub(game, position, seek)) {
            val w = size.width / n
            repeat(n) { i ->
                val left = i * w
                clipRect(left + 1, 0f, left + w - 1, size.height) {
                    translate(left, 0f) {
                        scale(w / 400, size.height / 300, Offset.Zero) { drawFilm(game, art, i + 1f) }
                    }
                }
                if (i + 1 == run.frame) drawRect(accent, Offset(left, 0f), Size(w, size.height), style = Stroke(3.dp.toPx()))
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            ReferenceIconButton("prev", game.ui.getValue("back")[lang], { seek(run.frame - 1) },
                if (run.frame > 1) TaleBlue else TaleMuted)
            Slider(value = run.frame.toFloat(), onValueChange = { seek(it.roundToInt()) },
                valueRange = 1f..n.toFloat(), steps = n - 2, modifier = Modifier.weight(1f).heightIn(min = 48.dp)
                    .semantics {
                        contentDescription = game.ui.getValue("frame")[lang]
                        stateDescription = label
                    })
            ReferenceIconButton("next", game.ui.getValue("forward")[lang], { seek(run.frame + 1) },
                if (run.frame < n) TaleBlue else TaleMuted)
        }
    }
}

internal fun DrawScope.drawPhoto(game: BoardRound, art: SceneArt, frame: Float, editing: Boolean, t: Float) {
    if (editing) {
        drawFilm(game, art, frame)
        for (x in listOf(28f, 372f)) for (y in listOf(22f, 278f)) {
            val corner = Offset(x, y)
            drawLine(Color.White, corner, Offset(x + if (x < 200) 23 else -23, y), 4f)
            drawLine(Color.White, corner, Offset(x, y + if (y < 150) 23 else -23), 4f)
        }
        return
    }
    drawRect(Color(0xFF15304A), Offset.Zero, Size(400f, 300f))
    val center = Offset(200f, 150f)
    val ease = FastOutSlowInEasing.transform(t)
    val overshoot = sin(ease * PI.toFloat())
    withTransform({
        scale(1f - .14f * ease - .065f * overshoot, pivot = center)
        rotate(-2 * ease - 2 * overshoot, center)
    }) {
        drawRect(Color.White, Offset(-7f, -7f), Size(414f, 322f))
        clipRect(0f, 0f, 400f, 300f) {
            drawFilm(game, art, frame)
            drawRect(Color.White.copy(alpha = (1f - t).pow(2)), Offset.Zero, Size(400f, 300f))
        }
    }
}

private fun DrawScope.drawFilm(game: BoardRound, art: SceneArt, frame: Float) {
    val a = game.frames[frame.toInt() - 1]
    val b = game.frames[ceil(frame).toInt() - 1]
    fun mix(start: Float, end: Float) = start + (end - start) * (frame % 1f)
    sprite(art.getValue(game.background), 200f, 150f, 400f)
    drawRect(Color(0xFF130F51).copy(alpha = mix(a.shade, b.shade)), Offset.Zero, Size(400f, 300f))
    a.layers.forEachIndexed { i, from ->
        val to = b.layers[i]
        if (from.visible || to.visible) {
            sprite(art.getValue(from.image), mix(from.center.x, to.center.x) * 400,
                mix(from.center.y, to.center.y) * 300, mix(from.width, to.width) * 400,
                mix(if (from.visible) 1f else 0f, if (to.visible) 1f else 0f))
        }
    }
}
