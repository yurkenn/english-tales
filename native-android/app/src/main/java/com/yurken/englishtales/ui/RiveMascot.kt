package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.rive.Fit
import app.rive.Result
import app.rive.Rive
import app.rive.RiveFileSource
import app.rive.RivePointerInputMode
import app.rive.rememberRiveFile
import app.rive.rememberRiveWorkerOrNull
import app.rive.rememberViewModelInstanceResult
import app.rive.runtime.kotlin.core.Rive as RiveRuntime
import com.yurken.englishtales.R

/** One-shot moves in tali.riv. Each plays once and returns to the idle loop. */
internal enum class TaliMove(val trigger: String) { Wave("wave"), Happy("happy"), Sad("sad") }

/**
 * Pilot: the animated mascot (source: native-android/art/rive/tali).
 * The still [TalesMascot] shows while the animation loads, when Rive cannot start on the device,
 * and when the system animations are turned off.
 * [move] plays on first appearance and again whenever [moveKey] changes.
 */
@Composable
internal fun RiveMascot(modifier: Modifier = Modifier, move: TaliMove = TaliMove.Wave, moveKey: Int = 0,
    fallback: MascotMood = MascotMood.Welcome, description: String? = null) {
    if (reduceMotion()) return TalesMascot(fallback, modifier, description)
    val context = LocalContext.current
    // The library does not load its native code by itself; without this call every Rive view stays empty.
    val started = remember { runCatching { RiveRuntime.init(context.applicationContext) }.isSuccess }
    val worker = if (started) rememberRiveWorkerOrNull() else null
    if (worker == null) return TalesMascot(fallback, modifier, description, animate = true)
    val loaded = rememberRiveFile(RiveFileSource.RawRes.from(R.raw.tali), worker)
    val file = (loaded as? Result.Success)?.value
    val mood = file?.let { (rememberViewModelInstanceResult(it) as? Result.Success)?.value }
    if (file == null || mood == null) return TalesMascot(fallback, modifier, description)
    // A move fired before the first drawn frame is lost, so wait until Tali is on screen.
    var visible by remember(mood) { mutableStateOf(false) }
    LaunchedEffect(mood, visible, move, moveKey) { if (visible) mood.fireTrigger(move.trigger) }
    BoxWithConstraints(modifier.clearAndSetSemantics { description?.let { contentDescription = it } },
        contentAlignment = Alignment.Center) {
        // The first Rive frame arrives a moment after the view does; the picture covers that gap.
        if (!visible) TalesMascot(fallback, Modifier.fillMaxSize())
        // The stage is larger than the old picture so jumps are not cut off; this keeps Tali the same size in the same place.
        val stage = minOf(maxWidth, maxHeight) * (STAGE / PICTURE)
        Box(Modifier.requiredSize(stage).offset(y = stage * (-36f / STAGE))) {
            Rive(file, Modifier.fillMaxSize(), viewModelInstance = mood, fit = Fit.Contain(),
                pointerInputMode = RivePointerInputMode.PassThrough, onBitmapAvailable = { visible = true })
        }
    }
}

private const val STAGE = 600f
private const val PICTURE = 512f
