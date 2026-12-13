package com.yurken.englishtales.ui

import android.graphics.Paint
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import com.yurken.englishtales.data.*
import kotlin.math.*

private val seaInk = Color(0xFF143453)
private val numberPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
    color = seaInk.toArgb()
    textAlign = Paint.Align.CENTER
    textSize = 18f
    isFakeBoldText = true
}

private fun BoardPoint.offset() = Offset(x * 400, y * 300)

internal fun DrawScope.drawRoute(run: BoardRun, art: SceneArt, t: Float) {
    val game = run.game
    val home = requireNotNull(game.origin).offset()
    val points = listOf(home) + run.answer.map { requireNotNull(game.items.getValue(it).at).offset() } + home
    sprite(art.getValue(game.background), 200f, 150f, 400f)
    val trail = PathEffect.dashPathEffect(floatArrayOf(7f, 8f))
    for (i in run.answer.indices) {
        drawLine(seaInk, points[i], points[i + 1], 8f, StrokeCap.Round)
        drawLine(Color.White, points[i], points[i + 1], 3.5f, StrokeCap.Round, trail)
    }
    val time = t * (points.size - 1)
    val leg = min(time.toInt(), points.size - 2)
    val fraction = FastOutSlowInEasing.transform(time - leg)
    for ((id, item) in game.items) {
        val center = requireNotNull(item.at).offset()
        sprite(art.getValue(id), center.x, center.y, 112f)
        val i = run.answer.indexOf(id)
        val waiting = run.feedback?.waiting?.contains(id) == true
        if (i < 0 && !waiting) continue
        val progress = if (run.editing || waiting) 1f else ((time - i - .75f) * 3).coerceIn(0f, 1f)
        if (progress <= 0) continue
        val wrong = run.feedback?.marked?.contains(i) == true
        val y = min(270f, center.y + 50) - (1 - progress).pow(2) * 48
        translate(center.x, y) {
            scale(.6f + .4f * progress, Offset.Zero) {
                val width = if (waiting || run.editing) 40f else 54f
                val left = Offset(-width / 2, -16f)
                val bounds = Size(width, 32f)
                val radius = CornerRadius(16f)
                drawRoundRect(if (wrong) Color(0xFFFFBF54) else Color.White, left, bounds, radius)
                if (waiting) drawRoundRect(seaInk, left, bounds, radius, style = Stroke(2f, pathEffect = trail))
                if (!run.editing) {
                    val x = if (waiting) -9f else -19f
                    drawRect(seaInk, Offset(x, -6f), Size(18f, 13f), style = Stroke(2f))
                    drawLine(seaInk, Offset(x, -6f), Offset(x + 9, 1f), 2f)
                    drawLine(seaInk, Offset(x + 18, -6f), Offset(x + 9, 1f), 2f)
                }
                if (!waiting) drawContext.canvas.nativeCanvas.drawText((i + 1).toString(), if (run.editing) 0f else 12f, 6f, numberPaint)
            }
        }
    }
    val courier = lerp(points[leg], points[leg + 1], fraction)
    rotate(sin(PI.toFloat() * fraction) * (if (leg % 2 == 0) 12 else -12), courier) {
        sprite(art.getValue(game.actors.getValue(game.mascot).image(run.pose)), courier.x, courier.y, 68f)
    }
}
