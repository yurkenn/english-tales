package com.yurken.englishtales.ui

import org.junit.Assert.*
import org.junit.Test

class TaliRigTest {
    private fun TaliRig.run(seconds: Float, each: (TaliRig) -> Unit = {}) {
        val until = time + seconds
        while (time < until) { step(1f / 60f); each(this) }
    }

    @Test fun everyMoodStaysOnThePageHoweverItIsReached() {
        for (from in MascotMood.entries) for (to in MascotMood.entries) {
            val rig = TaliRig(from)
            rig.run(0.7f)
            rig.change(to)
            rig.run(12f) {
                for (i in it.pose.indices) assertTrue("$from to $to: value $i is ${it.pose[i]}", it.pose[i].isFinite())
                for (hand in intArrayOf(Tali.HandLeftX, Tali.HandLeftY, Tali.HandRightX, Tali.HandRightY))
                    assertTrue("$from to $to: hand $hand at ${it.pose[hand]}", it.pose[hand] in -40f..552f)
                assertTrue("$from to $to: tilt ${it.pose[Tali.Tilt]}", it.pose[Tali.Tilt] in -30f..30f)
                assertTrue("$from to $to: height ${it.pose[Tali.ScaleY]}", it.pose[Tali.ScaleY] in 0.7f..1.3f)
            }
        }
    }

    @Test fun aLongPauseDoesNotFlingTheSprings() {
        val rig = TaliRig(MascotMood.Celebrate)
        repeat(50) { rig.step(30f); assertTrue(rig.pose.all { it.isFinite() && it in -600f..700f }) }
        assertTrue("time must not jump ahead either", rig.time <= 5.1f)
    }

    @Test fun blinksComeEveryThreeToSixSecondsAndAreShort() {
        val starts = mutableListOf<Float>()
        var shut = false
        var t = 0f
        while (t < 300f) {
            val now = TaliRig.blink(t) > 0f
            // A double blink counts as one.
            if (now && !shut && (starts.isEmpty() || t - starts.last() > 0.6f)) starts += t
            shut = now
            t += 0.01f
        }
        assertTrue(starts.size > 50)
        starts.zipWithNext { a, b -> assertTrue("gap ${b - a}", b - a in 2.9f..6.1f) }
    }

    @Test fun happyLeavesTheGround() {
        val rig = TaliRig(MascotMood.Idle)
        rig.run(1f)
        rig.change(MascotMood.Happy)
        var highest = 0f
        rig.run(1.2f) { highest = minOf(highest, it.pose[Tali.FootLeftY]) }
        assertTrue("highest $highest", highest < -40f)
    }

    @Test fun sadnessTurnsIntoEncouragement() {
        val rig = TaliRig(MascotMood.Sad)
        rig.run(1.5f)
        assertTrue("the mouth turns down first", rig.pose[Tali.LipBottom] < 0f)
        rig.run(2f)
        assertTrue("and then smiles again", rig.pose[Tali.LipBottom] > 15f)
    }

    @Test fun bigMovesCalmDownAndCanBeReplayed() {
        val rig = TaliRig(MascotMood.Celebrate)
        rig.run(0.2f)
        assertNotEquals(TaliRig.Resting, rig.beat(TaliRig.CelebrateSeconds))
        rig.run(TaliRig.CelebrateSeconds * 3.2f)
        assertEquals(TaliRig.Resting, rig.beat(TaliRig.CelebrateSeconds))
        rig.change(MascotMood.Celebrate)
        assertEquals("the same mood again changes nothing", TaliRig.Resting, rig.beat(TaliRig.CelebrateSeconds))
        rig.change(MascotMood.Celebrate, again = true)
        assertNotEquals(TaliRig.Resting, rig.beat(TaliRig.CelebrateSeconds))
    }

    @Test fun freshAnswerReportsOnlyAnAnswerGivenJustNow() {
        val combo = ComboState()
        assertNull(combo.freshAnswer())
        combo.record(true)
        assertEquals(true, combo.freshAnswer())
        combo.record(false)
        assertEquals(false, combo.freshAnswer())
        assertEquals(2, combo.answers)
    }
}
