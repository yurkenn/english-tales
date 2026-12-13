package com.yurken.englishtales.ui

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.content.res.AssetManager
import android.media.MediaPlayer
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import com.yurken.englishtales.R
import java.util.Locale

/** The platform engine can be absent, and can call back synchronously during construction. */
internal interface Speech {
    fun initialize(listener: UtteranceProgressListener, ready: (errorResource: Int?) -> Unit)
    fun speak(text: String, id: String, flush: Boolean, pitch: Float?): Boolean
    fun stop()
    fun close()
}

private class DeviceSpeech(private val context: Context) : Speech {
    private var engine: TextToSpeech? = null
    override fun initialize(listener: UtteranceProgressListener, ready: (Int?) -> Unit) {
        engine = TextToSpeech(context) { status ->
            Handler(Looper.getMainLooper()).post {
                val tts = engine ?: return@post
                ready(try {
                    if (status != TextToSpeech.SUCCESS) R.string.cihazin_seslendirme_motoru_baslatilamadi
                    else {
                        tts.setAudioAttributes(NarrationFocus.attributes)
                        tts.setOnUtteranceProgressListener(listener)
                        if (tts.setLanguage(Locale.US) < 0) R.string.cihazin_ingilizce_ses_verisi_hazir else null
                    }
                } catch (_: Exception) { R.string.cihazin_seslendirme_motoru_baslatilamadi })
            }
        }
    }

    override fun speak(text: String, id: String, flush: Boolean, pitch: Float?): Boolean {
        val tts = engine ?: return false
        if (flush && pitch != null) tts.setPitch(pitch)
        return tts.speak(text, if (flush) TextToSpeech.QUEUE_FLUSH else TextToSpeech.QUEUE_ADD, null, id) == TextToSpeech.SUCCESS
    }
    override fun stop() { runCatching { engine?.stop() } }
    override fun close() { runCatching { engine?.shutdown() }; engine = null }
}

private object BundledVoice {
    @Volatile private var cached: VoicePack? = null
    fun load(assets: AssetManager): VoicePack = cached ?: try {
        assets.open("voice/index.json").bufferedReader().use { VoicePack.parse(it.readText()) }
    } catch (_: Exception) { VoicePack.EMPTY }.also { cached = it }
}

internal open class Narrator(
    context: Context,
    private val focus: NarrationFocus = SystemNarrationFocus(context),
    private val pack: VoicePack = BundledVoice.load(context.assets),
    private val speech: Speech = DeviceSpeech(context),
    private val openClip: (String) -> AssetFileDescriptor = { context.assets.openFd(it) },
) {
    private val appContext = context.applicationContext
    private val main = Handler(Looper.getMainLooper())
    private val queue = NarrationQueue()
    private val remaining = ArrayDeque<NarrationPart>()
    private var active: NarrationPart? = null
    private var scenePitch: Float? = null
    private var player: MediaPlayer? = null
    private var closed = false
    private var waitingForVoice = false
    private var voiceError = R.string.cihazin_seslendirme_motoru_baslatilamadi
    private var focused = false
    var englishVoice by mutableStateOf<Boolean?>(null)
        private set
    var preparing by mutableStateOf(false)
        private set
    var speaking by mutableStateOf(false)
        private set
    var spokenIndex by mutableStateOf<Int?>(null)
        private set
    var error by mutableStateOf<String?>(null)
        private set

    val hasRecordings get() = !pack.empty
    fun available(texts: List<String>, speaker: String = NARRATOR) = pack.available(texts, englishVoice, speaker)

    private val listener = object : UtteranceProgressListener() {
        override fun onStart(id: String?) { main.post {
            if (queue.started(id)) spokenIndex = queue.current
        } }
        override fun onDone(id: String?) { main.post { if (queue.done(id)) next() } }
        override fun onStop(id: String?, interrupted: Boolean) { main.post { if (queue.owns(id)) end() } }
        @Deprecated("Required callback for older Android engines")
        override fun onError(id: String?) { main.post { if (queue.owns(id)) end(R.string.seslendirme_tamamlanamadi) } }
    }

    init {
        focus.onLoss = { main.post { if (!closed) stop() } }
        try {
            speech.initialize(listener, ::voiceReady)
        } catch (_: Exception) { voiceReady(voiceError) }
    }

    private fun voiceReady(failure: Int?) {
        if (closed) return
        englishVoice = failure == null
        if (failure != null) voiceError = failure
        if (waitingForVoice) synthesize()
        else if (failure != null && pack.empty) error = appContext.getString(failure)
    }

    fun speak(text: String) = speakAll(listOf(text))
    fun speakScene(text: String, speaker: String, pitch: Float) = begin(listOf(text), speaker, pitch)
    open fun speakAll(texts: List<String>) = begin(texts, NARRATOR, null)

    private fun begin(texts: List<String>, speaker: String, pitch: Float?) {
        if (closed || texts.isEmpty()) return
        if (active != null) reset()
        error = null
        scenePitch = pitch
        remaining.addAll(pack.plan(texts.toList(), speaker))
        next()
    }

    private fun next() {
        releaseClip()
        val part = remaining.removeFirstOrNull() ?: return end()
        active = part
        val clip = part.clip ?: return synthesize()
        if (!acquire()) return
        preparing = true
        speaking = false
        spokenIndex = null
        main.postDelayed(timeout, 5000)
        try {
            val media = MediaPlayer()
            player = media
            media.setAudioAttributes(NarrationFocus.attributes)
            media.setOnErrorListener { failed, _, _ ->
                if (player === failed) synthesize()
                true
            }
            media.setOnCompletionListener { if (player === it) next() }
            media.setOnPreparedListener {
                if (player !== it) return@setOnPreparedListener
                try {
                    it.start()
                    main.removeCallbacks(timeout)
                    main.postDelayed(timeout, it.duration + 3000L)
                    preparing = false
                    speaking = true
                    spokenIndex = part.first
                } catch (_: Exception) { synthesize() }
            }
            openClip("voice/${clip.file}").use { fd ->
                media.setDataSource(fd.fileDescriptor, fd.startOffset, fd.length)
            }
            media.prepareAsync()
        } catch (_: Exception) {
            synthesize()
        }
    }

    // A broken player can fail without sending onError. Retry the same text once via TTS.
    private val timeout = Runnable {
        when {
            waitingForVoice -> end(voiceError)
            player != null -> synthesize()
            else -> end(R.string.seslendirme_tamamlanamadi)
        }
    }

    private fun synthesize() {
        releaseClip()
        val part = active ?: return
        waitingForVoice = englishVoice == null
        if (waitingForVoice) {
            preparing = true
            speaking = false
            spokenIndex = null
            if (!pack.empty) main.postDelayed(timeout, 5000)
            return
        }
        if (englishVoice == false) return end(voiceError)
        if (!acquire()) return
        val ids = queue.start(part.texts.size, part.first)
        val accepted = try {
            part.texts.indices.all { i -> speech.speak(part.texts[i], ids[i], i == 0, scenePitch) }
        } catch (_: Exception) { false }
        if (!accepted) return end(R.string.seslendirme_baslatilamadi)
        // A fallback must also terminate if a faulty engine accepts it but never calls back.
        if (part.clip != null) main.postDelayed(timeout, 10_000L + part.texts.single().length * 200L)
        preparing = false
        speaking = true
        spokenIndex = part.first
    }

    private fun acquire(): Boolean {
        if (!focused) focused = focus.request()
        if (!focused) end(R.string.ses_su_anda_baska_bir)
        return focused
    }

    private fun releaseClip() {
        main.removeCallbacks(timeout)
        val old = player
        player = null
        old?.release()
    }

    private fun reset() {
        val queueActive = queue.running
        queue.finish()
        remaining.clear()
        active = null
        waitingForVoice = false
        releaseClip()
        preparing = false
        speaking = false
        spokenIndex = null
        if (queueActive) speech.stop()
    }

    private fun end(failure: Int? = null) {
        reset()
        if (failure != null) error = appContext.getString(failure)
        focused = false
        focus.abandon()
    }

    open fun stop() { if (!closed) end() }
    fun close() {
        if (closed) return
        closed = true
        end()
        speech.close()
        main.removeCallbacksAndMessages(null)
    }
}

/** One narrator per screen: released on dispose and silenced when the app leaves the foreground. */
@Composable
internal fun rememberNarrator(factory: (Context) -> Narrator = ::Narrator): Narrator {
    val context = LocalContext.current
    val narrator = remember(context) { factory(context) }
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    DisposableEffect(narrator, lifecycle) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event -> if (event == androidx.lifecycle.Lifecycle.Event.ON_STOP) narrator.stop() }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer); narrator.close() }
    }
    return narrator
}
