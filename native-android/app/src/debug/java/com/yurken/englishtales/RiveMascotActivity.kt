package com.yurken.englishtales

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.yurken.englishtales.ui.*

/** Debug-only host for the Rive pilot: `am start -n …/.RiveMascotActivity --es move happy`. */
class RiveMascotActivity : ComponentActivity() {
    private var move by mutableStateOf(TaliMove.Wave)
    private var moveKey by mutableIntStateOf(0)
    private var plain by mutableStateOf(false)
    private fun read(intent: Intent) {
        move = TaliMove.entries.firstOrNull { it.trigger == intent.getStringExtra("move") } ?: TaliMove.Wave
        moveKey++
        plain = intent.getBooleanExtra("plain", false)
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        read(intent)
        setContent { EnglishTalesTheme {
            Box(Modifier.fillMaxSize().background(TaleBackground), contentAlignment = Alignment.Center) {
                if (plain) PlainRive() else RiveMascot(Modifier.size(300.dp), move, moveKey)
            }
        } }
    }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); read(intent) }
}

/** The shortest documented use of the library, to see what the file itself shows (for example a Rive splash). */
@Composable
private fun PlainRive() {
    val context = androidx.compose.ui.platform.LocalContext.current
    remember { app.rive.runtime.kotlin.core.Rive.init(context.applicationContext) }
    val worker = app.rive.rememberRiveWorker()
    val loaded = app.rive.rememberRiveFile(app.rive.RiveFileSource.RawRes.from(R.raw.tali), worker)
    if (loaded is app.rive.Result.Error) android.util.Log.e("TaliPilot", "load failed", loaded.throwable)
    val file = (loaded as? app.rive.Result.Success)?.value ?: return
    LaunchedEffect(file) { android.util.Log.i("TaliPilot", "artboards=${file.getArtboardNames()} viewModels=${file.getViewModelNames()}") }
    app.rive.Rive(file, Modifier.size(300.dp))
}
