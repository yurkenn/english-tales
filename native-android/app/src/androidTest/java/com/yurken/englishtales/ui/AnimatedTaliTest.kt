package com.yurken.englishtales.ui

import androidx.compose.foundation.layout.*
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class AnimatedTaliTest {
    @get:Rule val compose = createComposeRule()

    /** The welcome page gives the mascot a height only; a drawing without its own size would come out 0 wide. */
    @Test fun heightAloneGivesItASize() {
        compose.setContent {
            Box(Modifier.size(200.dp)) { AnimatedTali(MascotMood.Welcome, Modifier.fillMaxHeight().testTag("tali")) }
        }
        val box = compose.onNodeWithTag("tali").getUnclippedBoundsInRoot()
        assertTrue("from ${box.left} to ${box.right}", box.right - box.left > 100.dp)
    }

    /** An endless animation must not keep screens (and the tests on them) from ever settling. */
    @Test fun everyMoodLetsTheScreenSettle() {
        val mood = mutableStateOf(MascotMood.Idle)
        compose.setContent { AnimatedTali(mood.value, Modifier.size(96.dp).testTag("tali"), description = "Tali") }
        for (next in MascotMood.entries) {
            compose.runOnIdle { mood.value = next }
            compose.waitForIdle()
            compose.onNodeWithContentDescription("Tali").assertExists()
        }
    }

    /** A picture that only decorates stays silent for screen readers. */
    @Test fun decorativeMascotHasNoDescription() {
        compose.setContent { AnimatedTali(MascotMood.Happy, Modifier.size(96.dp).testTag("tali")) }
        compose.onNodeWithTag("tali").assert(SemanticsMatcher.keyNotDefined(androidx.compose.ui.semantics.SemanticsProperties.ContentDescription))
    }
}
