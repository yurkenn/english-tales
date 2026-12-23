package com.yurken.englishtales.ui

import android.content.res.AssetManager
import android.graphics.BitmapFactory
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.*
import com.yurken.englishtales.data.*
import kotlin.math.min
import kotlin.math.roundToInt

internal fun AssetManager.sceneEpisode(id: String) =
    open("scenes/$id/episode.json").bufferedReader().use { SceneParser.parse(it.readText()) }.also { require(it.id == id) }

internal typealias SceneArt = Map<String, ImageBitmap>

internal fun AssetManager.sceneArt(episode: SceneEpisode, thumbnail: Boolean = false): SceneArt {
    val first = episode.nodes.getValue(episode.start)
    val files = if (!thumbnail) episode.files else if (episode.video != null) setOf(episode.video.cover) else buildSet {
        add(first.background)
        first.hosts.forEach { add(it.actor.image(it.pose)) }
        first.layers.forEach { add(it.file) }
    }
    return decodeArt(files, thumbnail) { "scenes/${episode.art}/$it" }
}

internal const val BOARD_PREFIX = "board:"
private const val CAST = "scenes/the_magic_box"

internal fun AssetManager.boardRound(id: String): BoardRound {
    val actors = open("$CAST/episode.json").bufferedReader().use { SceneParser.cast(it.readText()) }
    return open("boards/$id/round.json").bufferedReader().use {
        BoardParser.parse(it.readText(), actors)
    }.also { require(it.id == id) }
}

internal fun AssetManager.boardArt(game: BoardRound, thumbnail: Boolean = false): SceneArt {
    val actors = buildMap {
        val poses = if (thumbnail) listOf("neutral") else listOf("neutral", "happy", "surprised")
        for (actor in game.actors.values) for (pose in poses) {
            put(actor.image(pose), "$CAST/${actor.image(pose)}")
        }
    }
    return decodeArt(game.files + actors.keys, thumbnail) { actors[it] ?: "boards/${game.id}/$it.webp" }
}

private fun AssetManager.decodeArt(files: Collection<String>, thumbnail: Boolean, path: (String) -> String): SceneArt {
    val options = BitmapFactory.Options().apply { inSampleSize = if (thumbnail) 4 else 1 }
    return files.associateWith { file ->
        open(path(file)).use { stream ->
            requireNotNull(BitmapFactory.decodeStream(stream, null, options)).asImageBitmap()
        }
    }
}

/** Only draw reads the changing frame. A choice, thumbnail or reduced-motion shot is a still. */
@Composable
internal fun SceneStage(node: SceneNode, art: SceneArt, modifier: Modifier, still: Boolean = true,
    running: Boolean = false, elapsed: Long = 0L, speaking: Boolean = false) {
    val end = node.tracks.maxOfOrNull { it.frames.last().ms } ?: 0
    val time = remember(node) { Animatable(elapsed.coerceAtMost(end.toLong()).toFloat()) }
    LaunchedEffect(node, running, still) {
        if (running && !still && time.value < end) {
            time.animateTo(end.toFloat(), tween((end - time.value).roundToInt(), easing = LinearEasing))
        }
    }
    val idle = if (!still && running) rememberInfiniteTransition(label = "sceneIdle") else null
    val breath = idle?.animateFloat(0f, 1f, infiniteRepeatable(tween(1500), RepeatMode.Reverse), label = "breath")
    val mouth = if (speaking) idle?.animateFloat(0f, 1f,
        infiniteRepeatable(tween(310, easing = LinearEasing)), label = "mouth") else null
    Canvas(modifier.clipToBounds()) {
        val w = size.width
        val h = size.height
        val rail = h * 0.89f
        val background = art.getValue(node.background)
        val bgWidth = maxOf(w, rail / 0.94f)
        val bgScale = bgWidth / background.width
        translate((w - bgWidth) / 2, rail - bgWidth * 0.94f) {
            scale(bgScale, Offset.Zero) { drawImage(background) }
        }
        for (host in node.hosts) {
            val width = min(w * (if (node.shot == host.id) 0.61f else 0.50f), h * 0.62f)
            val x = w * (if (host.left) 0.20f else 0.80f)
            val breathing = breath?.value ?: 0f
            val lift = if (host.left) breathing else 1f - breathing
            drawHost(host, art, x, rail, width, if (breath == null) 0f else lift,
                !still && host.id == node.speaker && host.pose == "talk", (mouth?.value ?: 0f) > 0.55f)
        }
        // Rail covers the sprite seams at the waist. Stage coordinates are physical, even in RTL.
        drawRect(Color(0xFFFFDF9A), Offset(0f, rail), Size(w, h - rail))
        drawRect(Color(0xFFED9841), Offset(0f, h * 0.97f), Size(w, h * 0.03f))
        val unit = min(w * (if (node.shot == "prop") 0.395f else 0.335f), h * 0.42f)
        val baseline = h * 0.94f
        drawOval(Color(0x36A54B16), Offset(w / 2 - unit * 0.6f, baseline - unit * 0.05f), Size(unit * 1.2f, unit * 0.1f))
        drawProps(node, art, unit, baseline, if (still) end else time.value.toInt())
    }
}

private fun DrawScope.drawHost(host: SceneHost, art: SceneArt, x: Float, waist: Float, width: Float,
    breath: Float, flap: Boolean, open: Boolean) {
    val actor = host.actor
    val patch = actor.mouth
    val pose = if (flap && (!open || patch.isNotEmpty())) "neutral" else host.pose
    val base = art.getValue(actor.image(pose))
    val sx = width / base.width
    val sy = sx * (1f + breath * 0.009f)
    translate(x - width / 2, waist - base.height * (492f / 504f) * sy) {
        scale(sx, sy, Offset.Zero) {
            drawImage(base)
            // Overlay just the mouth, so lossy WebP differences never shimmer across a face.
            if (flap && open && patch.isNotEmpty()) {
                clipRect(patch[0].toFloat(), patch[1].toFloat(), patch[2].toFloat(), patch[3].toFloat()) {
                    drawImage(art.getValue(actor.image("talk")))
                }
            }
        }
    }
}

internal fun DrawScope.drawProps(node: SceneNode, art: SceneArt, unit: Float, baseline: Float, ms: Int) {
    val center = size.width / 2
    for (layer in node.layers) {
        val track = node.tracks.firstOrNull { layer.id in it.ids }
        val frame = track?.at(ms)
        val group = if (track == null || track.ids.size == 1) listOf(layer) else node.layers.filter { it.id in track.ids }
        val pivotX = (group.minOf { it.x - it.width / 2 } + group.maxOf { it.x + it.width / 2 }) / 2
        val pivot = Offset(center + pivotX * unit, baseline + group.maxOf { it.y } * unit)
        val image = art.getValue(layer.file)
        val width = unit * layer.width
        val factor = width / image.width
        withTransform({
            if (frame != null) {
                translate(frame.x * unit, frame.y * unit)
                rotate(frame.degrees, pivot)
            }
            translate(center + layer.x * unit - width / 2, baseline + layer.y * unit - image.height * factor)
            scale(factor, factor, Offset.Zero)
        }) { drawImage(image) }
    }
}
