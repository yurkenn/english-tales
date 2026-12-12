package com.yurken.englishtales.ui

import android.speech.tts.UtteranceProgressListener
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.test.platform.app.InstrumentationRegistry
import com.yurken.englishtales.R
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Real MediaPlayer and test APK tones. No installed voice or audio focus competition required. */
class RecordedNarrationTest {
    @get:Rule val rule = createAndroidComposeRule<ComponentActivity>()
    private val assets = InstrumentationRegistry.getInstrumentation().context.assets
    private val pack = assets.open("voice/test-index.json").bufferedReader().use { VoicePack.parse(it.readText()) }
    private lateinit var narrator: Narrator
    private val opened = mutableListOf<String>()
    private val focus = Focus()
    private val speech = TestSpeech()

    private class Focus : NarrationFocus {
        override var onLoss: () -> Unit = {}
        var requests = 0
        var abandons = 0
        override fun request(): Boolean { requests++; return true }
        override fun abandon() { abandons++ }
    }

    private class TestSpeech : Speech {
        lateinit var listener: UtteranceProgressListener
        lateinit var ready: (Int?) -> Unit
        val texts = mutableListOf<String>()
        val ids = mutableListOf<String>()
        var pitch: Float? = null
        override fun initialize(listener: UtteranceProgressListener, ready: (Int?) -> Unit) {
            this.listener = listener
            this.ready = ready
        }
        override fun speak(text: String, id: String, flush: Boolean, pitch: Float?): Boolean {
            texts += text
            ids += id
            this.pitch = pitch
            listener.onStart(id)
            return true
        }
        override fun stop() = Unit
        override fun close() = Unit
    }

    private fun setup(voice: Boolean? = true) {
        rule.setContent {
            narrator = rememberNarrator { context ->
                Narrator(context, focus, pack, speech) { path ->
                    opened += path
                    assets.openFd(path)
                }
            }
        }
        rule.runOnIdle {
            if (voice != null) speech.ready(if (voice) null else R.string.cihazin_seslendirme_motoru_baslatilamadi)
        }
    }

    private fun playing(index: Int) = rule.waitUntil(6000) { narrator.speaking && narrator.spokenIndex == index }
    private fun idle() {
        rule.waitUntil(6000) { !narrator.preparing && !narrator.speaking }
        InstrumentationRegistry.getInstrumentation().runOnMainSync { assertNull(narrator.spokenIndex) }
    }

    @Test fun backToBackClipsInOrderEvenWhenEngineNeverInitializes() {
        setup(null)
        rule.runOnIdle {
            assertEquals(true, narrator.available(listOf("first", "middle")))
            assertNull(narrator.available(listOf("first", "unknown")))
            narrator.speakAll(listOf("middle", "first"))
        }
        playing(0)
        rule.runOnIdle { assertEquals(listOf("voice/middle.m4a"), opened) }
        playing(1)
        idle()
        assertEquals(listOf("voice/middle.m4a", "voice/first.m4a"), opened)
        assertNull(narrator.error)
        assertTrue(speech.texts.isEmpty())
        assertEquals(1, focus.requests)
        assertEquals(1, focus.abandons)
    }

    @Test fun missingEngineAndSceneActorLookup() {
        setup(false)
        rule.runOnIdle {
            assertEquals(true, narrator.available(listOf("first"), "ece"))
            assertEquals(false, narrator.available(listOf("first"), "can"))
            narrator.speakScene("first", "ece", 1.1f)
        }
        playing(0)
        idle()
        assertNull(narrator.error)
        rule.runOnIdle { narrator.speakScene("first", "can", 0.9f) }
        idle()
        assertNotNull(narrator.error)
        rule.runOnIdle { narrator.speak("middle") }
        playing(0)
        assertNull(narrator.error)
    }

    @Test fun mixedOrderHighlightsAndOneFocusLease() {
        setup()
        rule.runOnIdle { narrator.speakAll(listOf("before", "middle", "after", "last", "first")) }
        playing(0)
        rule.runOnIdle {
            assertEquals(listOf("before"), speech.texts)
            speech.listener.onDone(speech.ids.single())
        }
        playing(1)
        rule.runOnIdle { assertEquals(listOf("before"), speech.texts) }
        playing(3)
        rule.runOnIdle {
            assertEquals(listOf("before", "after", "last"), speech.texts)
            speech.listener.onDone(speech.ids[1])
            speech.listener.onDone(speech.ids[2])
        }
        playing(4)
        idle()
        assertNull(narrator.error)
        assertEquals(1, focus.requests)
        assertEquals(1, focus.abandons)
    }

    @Test fun brokenClipFallsBackOnceAndContinues() {
        setup()
        rule.runOnIdle { narrator.speakAll(listOf("broken", "first")) }
        playing(0)
        rule.runOnIdle {
            assertEquals(listOf("broken"), speech.texts)
            speech.listener.onDone(speech.ids.single())
        }
        playing(1)
        idle()
        assertNull(narrator.error)
        assertEquals(1, speech.texts.size)
    }

    @Test fun missingEnglishDataDuringAClipDoesNotInterruptIt() {
        setup(null)
        rule.runOnIdle { narrator.speakAll(listOf("middle", "first")) }
        playing(0)
        rule.runOnIdle { speech.ready(R.string.cihazin_ingilizce_ses_verisi_hazir) }
        playing(1)
        idle()
        assertNull(narrator.error)
        assertTrue(speech.texts.isEmpty())
    }

    @Test fun closeWhilePreparingDiscardsTheWholeBatch() {
        setup(null)
        rule.runOnIdle {
            narrator.speakAll(listOf("middle", "never"))
            assertTrue(narrator.preparing)
            narrator.close()
            speech.ready(null)
            narrator.speak("never")
        }
        idle()
        assertTrue(speech.texts.isEmpty())
        assertEquals(1, focus.abandons)
    }

    @Test fun brokenClipWithoutVoiceEndsWithAnError() {
        setup(false)
        rule.runOnIdle { narrator.speak("broken") }
        idle()
        assertNotNull(narrator.error)
        assertEquals(1, focus.abandons)
    }

    private fun interrupt(action: () -> Unit) {
        setup()
        rule.runOnIdle { narrator.speakAll(listOf("middle", "never")) }
        playing(0)
        action()
        idle()
        assertEquals(1, focus.abandons)
        assertTrue(speech.texts.isEmpty())
    }

    @Test fun stopMidClip() = interrupt { rule.runOnIdle { narrator.stop() } }
    @Test fun lossMidClip() = interrupt { focus.onLoss() }
    @Test fun backgroundMidClip() = interrupt { rule.activityRule.scenario.moveToState(Lifecycle.State.CREATED) }

    @Test fun rapidReplacementIgnoresOldPlaybackAndUtteranceCallbacks() {
        setup()
        rule.runOnIdle { narrator.speakAll(listOf("middle", "never")) }
        playing(0)
        rule.runOnIdle {
            narrator.speak("middle")
            narrator.speak("stale")
            narrator.speak("first")
            narrator.speakScene("first", "can", 0.9f)
            speech.listener.onDone(speech.ids.first())
        }
        rule.waitForIdle()
        rule.runOnIdle {
            assertEquals(listOf("stale", "first"), speech.texts)
            assertEquals(0.9f, speech.pitch)
            assertTrue(narrator.speaking)
            speech.listener.onDone(speech.ids.last())
        }
        idle()
        assertNull(narrator.error)
    }
}
