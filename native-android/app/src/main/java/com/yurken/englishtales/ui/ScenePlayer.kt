package com.yurken.englishtales.ui

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.yurken.englishtales.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

@Composable
internal fun SceneGame(id: String, owner: String, padding: PaddingValues, exit: () -> Unit) {
    val context = LocalContext.current
    val results = remember(owner) { SceneResults(context, owner) }
    val loaded by produceState<Pair<SceneContent, SceneArt>?>(null, id) {
        value = withContext(Dispatchers.IO) {
            with(context.assets) {
                if (id.startsWith(BOARD_PREFIX)) {
                    val game = boardRound(id.removePrefix(BOARD_PREFIX))
                    game to boardArt(game)
                } else {
                    val episode = sceneEpisode(id)
                    episode to sceneArt(episode)
                }
            }
        }
    }
    val ready = loaded
    if (ready == null) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { TaleLoading() }
        return
    }
    val (episode, art) = ready
    key(owner, episode.id, episode.revision) {
        if (episode is BoardRound) {
            BoardPlayer(remember { results.resume(episode) ?: BoardRun(episode) }, art, padding, results) {
                results.dismissResult(episode)
                exit()
            }
        } else if (episode is SceneEpisode) {
            val initial = remember { results.resume(episode) ?: SceneRun(episode) }
            ScenePlayer(initial, art, padding, results.sound, results::save, { results.sound = it }) {
                results.dismissResult(episode)
                exit()
            }
        }
    }
}

@Composable
private fun touchExploration(): State<Boolean> {
    val manager = LocalContext.current.getSystemService(Context.ACCESSIBILITY_SERVICE) as AccessibilityManager
    val enabled = remember(manager) { mutableStateOf(manager.isTouchExplorationEnabled) }
    DisposableEffect(manager) {
        val listener = AccessibilityManager.TouchExplorationStateChangeListener { enabled.value = it }
        manager.addTouchExplorationStateChangeListener(listener)
        onDispose { manager.removeTouchExplorationStateChangeListener(listener) }
    }
    return enabled
}

@Composable
internal fun sceneReducedMotion(): Boolean {
    val initial = reduceMotion()
    val resolver = LocalContext.current.contentResolver
    var disabled by remember { mutableStateOf(initial) }
    DisposableEffect(resolver) {
        val scale = Settings.Global.ANIMATOR_DURATION_SCALE
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) {
                disabled = Settings.Global.getFloat(resolver, scale, 1f) == 0f
            }
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(scale), false, observer)
        onDispose { resolver.unregisterContentObserver(observer) }
    }
    return disabled
}

@Composable
internal fun ScenePlayer(initial: SceneRun, art: SceneArt, padding: PaddingValues, initialSound: Boolean,
    save: (SceneRun) -> Unit, saveSound: (Boolean) -> Unit, still: Boolean = sceneReducedMotion(), exit: () -> Unit) {
    val episode = initial.episode
    val saver = remember(episode) { Saver<SceneRun, String>({ it.encode() }, { SceneRun.restore(episode, it) }) }
    var run by rememberSaveable(stateSaver = saver) { mutableStateOf(initial) }
    var paused by rememberSaveable { mutableStateOf(false) }
    var sound by rememberSaveable { mutableStateOf(initialSound) }
    var replay by rememberSaveable { mutableIntStateOf(0) }
    var replayCue by rememberSaveable { mutableStateOf(false) }
    var leaving by remember { mutableStateOf(false) }
    val narrator = rememberNarrator()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    var resumed by remember(lifecycle) { mutableStateOf(lifecycle.currentState == Lifecycle.State.RESUMED) }
    val exploration by touchExploration()
    fun close() {
        leaving = true
        narrator.stop()
        exit()
    }
    BackHandler { close() }
    fun move(next: SceneRun) {
        if (leaving || paused || lifecycle.currentState != Lifecycle.State.RESUMED || next === run) return
        narrator.stop()
        run = next
        save(next)
    }
    val current = run
    val node = if (replayCue) current.cue else current.node
    if (node == null) {
        SceneResult(current, art, padding, { close() }, { move(SceneRun(episode)) })
        return
    }
    key(current.seed, node.id, replay) {
        val clock = rememberSaveable(saver = Saver<ForegroundLearningClock, Long>({ it.totalMillis() },
            { ForegroundLearningClock(it, SystemClock::elapsedRealtime) })) {
            ForegroundLearningClock(0L, SystemClock::elapsedRealtime)
        }
        DisposableEffect(lifecycle, paused, clock) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) {
                    resumed = true
                    if (!paused) clock.resume()
                } else if (event == Lifecycle.Event.ON_PAUSE) {
                    resumed = false
                    clock.pause()
                    narrator.stop()
                }
            }
            lifecycle.addObserver(observer)
            onDispose { lifecycle.removeObserver(observer); clock.pause() }
        }
        val running = resumed && !paused && !leaving
        DisposableEffect(narrator, running, sound) {
            if (running && sound) narrator.speakScene(node.line.text["en"], node.speaker, node.actor?.pitch ?: 1f)
            onDispose { narrator.stop() }
        }
        fun advance() {
            if (current !== run || !running || paused || !resumed || leaving) return
            if (replayCue) {
                narrator.stop()
                replayCue = false
            } else move(current.advance())
        }
        val automatic = sceneCanAdvance(resumed, paused, still, exploration)
        var durationOver by remember { mutableStateOf(false) }
        LaunchedEffect(running) {
            val duration = node.durationMs ?: return@LaunchedEffect
            if (running) {
                delay((duration - clock.totalMillis()).coerceAtLeast(0))
                durationOver = true
            }
        }
        LaunchedEffect(automatic, durationOver) {
            if (!automatic || !durationOver) return@LaunchedEffect
            // A missing engine may never return its initialization callback.
            withTimeoutOrNull(2000) { snapshotFlow { narrator.preparing }.first { !it } }
            // Nor does every engine report that a line has ended.
            withTimeoutOrNull(8000) { snapshotFlow { narrator.speaking }.first { !it } }
            if (lifecycle.currentState == Lifecycle.State.RESUMED && !exploration) advance()
        }
        ScenePresentation(current, node, art, padding, still, running, clock.totalMillis(),
            speaking = narrator.speaking || (!durationOver && (!sound || narrator.available(listOf(node.line.text["en"]), node.speaker) == false)),
            paused = paused, sound = sound, close = ::close, toggleSound = {
                if (sound) narrator.stop()
                sound = !sound
                saveSound(sound)
            }, replay = {
                narrator.stop()
                replayCue = current.options.isNotEmpty() && current.cue != null
                replay++
            }, pause = {
                if (!paused) { clock.pause(); narrator.stop() }
                paused = !paused
            }, advance = ::advance, choose = { if (current === run) move(current.choose(it)) })
    }
}
