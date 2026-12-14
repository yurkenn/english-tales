package com.yurken.englishtales.ui

import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.os.SystemClock
import android.view.Surface
import android.view.TextureView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.BiasAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.viewinterop.AndroidView
import com.yurken.englishtales.data.*
import kotlinx.coroutines.CancellationException
import kotlin.math.abs

internal class SceneVideoPlayer(context: Context, private val episode: SceneEpisode) : TextureView.SurfaceTextureListener {
    private val assets = context.assets
    private val focus = SystemNarrationFocus(context)
    private var media: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var seeking = false
    private var seekTarget: Int? = null
    private var playing = false
    private var sound = false
    private var cursor: Int? = 0
    private var active: Any? = null
    private var remaining = 0L
    private var rendered by mutableStateOf(false)
    private var frozen by mutableStateOf<String?>(null)
    var failed by mutableStateOf(false)
        private set

    fun prepare() {
        try {
            val video = requireNotNull(episode.video)
            val player = MediaPlayer()
            media = player
            player.setAudioAttributes(NarrationFocus.attributes)
            player.setSurface(surface)
            assets.openFd("scenes/${episode.id}/${video.file}").use {
                player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            player.setOnPreparedListener {
                // Containers round the length differently, so allow a few frames.
                if (it.duration < video.durationMs - 250) fail() else prepared = true
            }
            player.setOnSeekCompleteListener {
                seeking = false
                cursor = seekTarget
            }
            player.setOnErrorListener { _, _, _ -> fail(); true }
            focus.onLoss = {
                media?.setVolume(0f, 0f)
                focus.abandon()
            }
            player.prepareAsync()
        } catch (_: Exception) { fail() }
    }

    private fun fail() {
        failed = true
        release()
    }

    fun release() {
        focus.abandon()
        media?.release()
        media = null
        playing = false
        surface?.release()
        surface = null
    }

    fun volume(enabled: Boolean) {
        sound = enabled
        val gain = if (playing && enabled && focus.request()) 1f else {
            focus.abandon()
            0f
        }
        if (prepared) media?.setVolume(gain, gain)
    }

    fun pause() {
        if (playing) {
            media?.pause()
            playing = false
        }
        focus.abandon()
    }

    // Keep the decoder running through an automatic cut. Only seek on a jump or replay.
    suspend fun play(token: Any, node: SceneNode, continuous: Boolean, advance: () -> Unit) {
        val player = media ?: return
        val clip = node.video as? VideoFrame.Clip
        if (clip == null) {
            pause()
            frozen = (node.video as VideoFrame.Still).file
            active = null
            return
        }
        try {
            val fresh = token !== active
            if (fresh) {
                remaining = requireNotNull(node.durationMs).toLong()
                if (seeking || cursor != clip.from) {
                    pause()
                    rendered = false
                }
            }
            val start = SystemClock.elapsedRealtime()
            suspend fun awaitReady(ready: () -> Boolean) {
                while (!ready()) {
                    check(!failed && SystemClock.elapsedRealtime() - start < 5000)
                    withFrameNanos { }
                }
            }
            awaitReady { prepared && surface != null && !seeking }
            if (fresh && cursor != clip.from) {
                seeking = true
                seekTarget = clip.from
                player.seekTo(clip.from)
                awaitReady { !seeking }
            }
            if (fresh) {
                active = token
                cursor = null
            }
            // A retry returns to a question whose still belongs to another moment of the video.
            val still = (node.next?.let { episode.nodes.getValue(it).video } as? VideoFrame.Still)
                ?.takeIf { it.at in clip.from until clip.to }
            val flow = continuous && node.durationMs == clip.to - clip.from
            val stop = when {
                flow -> clip.to
                still != null -> clip.to - 24
                else -> clip.to - 60
            }
            var tick = SystemClock.elapsedRealtime()
            if (cursor != clip.to) {
                if (!playing) {
                    playing = true
                    volume(sound)
                    player.start()
                }
                awaitReady { rendered }
                frozen = null
                var last = -1
                var changed = tick
                while (!failed) {
                    val position = player.currentPosition
                    val now = SystemClock.elapsedRealtime()
                    remaining -= now - tick
                    tick = now
                    if (last != position) {
                        last = position
                        changed = now
                    }
                    check(now - changed < 5000)
                    // Put the exact still over the texture as its final frame arrives.
                    if (still != null && position >= still.at - 16) frozen = still.file
                    if (position >= stop) {
                        cursor = clip.to
                        if (flow) {
                            advance()
                            return
                        }
                        frozen = still?.file
                        pause()
                        // The decoder may already show the next shot. The last frame of every segment is a key frame.
                        if (still == null) {
                            seeking = true
                            seekTarget = clip.to
                            player.seekTo(clip.to - 20)
                        }
                        break
                    }
                    withFrameNanos { }
                }
            }
            while (!failed && remaining > 0) {
                withFrameNanos { }
                val now = SystemClock.elapsedRealtime()
                remaining -= now - tick
                tick = now
            }
            if (!failed) advance()
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) { fail() }
    }

    fun placeholder(node: SceneNode): String? {
        val frame = node.video
        if (frame is VideoFrame.Still) return frame.file
        if (failed && frame is VideoFrame.Clip) {
            return episode.questions.map { it.video as VideoFrame.Still }.minBy { abs(it.at - frame.from) }.file
        }
        return frozen ?: episode.video?.cover?.takeUnless { rendered }
    }

    override fun onSurfaceTextureAvailable(texture: SurfaceTexture, width: Int, height: Int) {
        surface = Surface(texture)
        media?.setSurface(surface)
    }

    override fun onSurfaceTextureDestroyed(texture: SurfaceTexture): Boolean {
        media?.setSurface(null)
        surface?.release()
        surface = null
        rendered = false
        return true
    }

    override fun onSurfaceTextureUpdated(texture: SurfaceTexture) {
        if (!seeking && playing) rendered = true
    }

    override fun onSurfaceTextureSizeChanged(texture: SurfaceTexture, width: Int, height: Int) = Unit
}

@Composable
internal fun VideoStill(image: ImageBitmap, modifier: Modifier, description: String? = null) {
    Image(image, description, modifier, alignment = BiasAlignment(0f, .24f), contentScale = ContentScale.Crop)
}

@Composable
internal fun VideoStage(player: SceneVideoPlayer, node: SceneNode, art: SceneArt, modifier: Modifier) {
    Box(modifier.clipToBounds()) {
        if (!player.failed) AndroidView(factory = { context ->
            TextureView(context).apply {
                surfaceTextureListener = player
                addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                    if (width > 0 && height > 0) {
                        val ratio = width * 1.25f / height
                        setTransform(Matrix().apply {
                            setScale(maxOf(1f, 1f / ratio), maxOf(1f, ratio), width * .5f, height * .62f)
                        })
                    }
                }
            }
        }, modifier = Modifier.fillMaxSize())
        player.placeholder(node)?.let { VideoStill(art.getValue(it), Modifier.fillMaxSize()) }
    }
}
