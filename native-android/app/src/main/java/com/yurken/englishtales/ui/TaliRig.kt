package com.yurken.englishtales.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.sin

/** The movable values of Tali's drawing, as indexes into [TaliRig.pose]. Positions are in the 512-unit space of the mascot pictures. */
internal object Tali {
    const val BodyX = 0; const val BodyY = 1; const val Tilt = 2; const val ScaleX = 3; const val ScaleY = 4
    const val FaceX = 5; const val FaceY = 6; const val Lid = 7; const val HappyEyes = 8; const val PupilX = 9; const val PupilY = 10
    const val BrowLeftY = 11; const val BrowLeftTurn = 12; const val BrowRightY = 13; const val BrowRightTurn = 14
    const val MouthWidth = 15; const val LipTop = 16; const val LipBottom = 17; const val Cheek = 18
    const val HandLeftX = 19; const val HandLeftY = 20; const val BendLeft = 21; const val WristLeft = 22
    const val HandRightX = 23; const val HandRightY = 24; const val BendRight = 25; const val WristRight = 26
    const val FootLeftX = 27; const val FootLeftY = 28; const val FootRightX = 29; const val FootRightY = 30
    const val Sit = 31; const val Prop = 32; const val Zoom = 33
    const val Count = 34
}

private const val Turn = (PI / 180).toFloat()
private val Pi = PI.toFloat()

/** A repeatable pseudo-random number in 0..1, so glances, blinks and confetti need no stored state. */
internal fun taliHash(n: Int): Float {
    var x = n * 374761393 + 668265263
    x = (x xor (x ushr 13)) * 1274126177
    return ((x xor (x ushr 16)) ushr 1) / 2147483647f
}

internal fun mix(a: Float, b: Float, t: Float) = a + (b - a) * t
internal fun ease(from: Float, to: Float, x: Float): Float {
    val t = ((x - from) / (to - from)).coerceIn(0f, 1f)
    return t * t * (3f - 2f * t)
}
/** Rises over [edge] after [from] and falls over [edge] before [to]. */
internal fun window(x: Float, from: Float, to: Float, edge: Float) = ease(from, from + edge, x) * (1f - ease(to - edge, to, x))

/**
 * Tali's puppeteer, free of Compose: every value in [pose] is a spring chasing what the current mood wants, so a
 * change of mood is never a jump cut and every move overshoots a little. All arrays are reused between frames.
 */
internal class TaliRig(mood: MascotMood, lively: Boolean = true) {
    var mood = mood
        private set
    /** Seconds since the rig began, and since the current mood began. */
    var time = 0f
        private set
    var moodTime = if (lively) 0f else CalmStart
        private set
    /** How far the bookmark is bent by the cover's movement, in degrees. */
    var ribbon = 0f
        private set
    val pose = FloatArray(Tali.Count)
    private val speed = FloatArray(Tali.Count)
    private val goal = FloatArray(Tali.Count)
    private var ribbonSpeed = 0f

    init { aim(pose) }

    /** Starts acting out [mood]; [again] replays the mood Tali is already in. */
    fun change(mood: MascotMood, lively: Boolean = true, again: Boolean = false) {
        if (mood == this.mood && !again) return
        this.mood = mood
        moodTime = if (lively) 0f else CalmStart
    }

    fun step(seconds: Float) {
        // A long pause (a dropped frame, a paused screen) must not fling the springs.
        val total = seconds.coerceIn(0f, 0.1f)
        if (total == 0f) return
        val steps = ceil(total / 0.008f).toInt()
        val dt = total / steps
        repeat(steps) {
            time += dt
            moodTime += dt
            aim(goal)
            for (i in 0 until Tali.Count) {
                val w = Stiffness[i]
                speed[i] += (w * w * (goal[i] - pose[i]) - 2f * Damping[i] * w * speed[i]) * dt
                pose[i] += speed[i] * dt
            }
            // The bookmark lags behind the cover.
            val push = -speed[Tali.BodyY] * 0.16f - speed[Tali.Tilt] * 0.5f - speed[Tali.BodyX] * 0.2f + 3f * sin(time * 1.7f)
            ribbonSpeed += (190f * (push * 0.22f - ribbon) - 11f * ribbonSpeed) * dt
            ribbon = (ribbon + ribbonSpeed * dt).coerceIn(-26f, 38f)
        }
    }

    /** Seconds into the mood's big move, or [Resting]. It plays three times, then only now and then, so a screen left open stays calm. */
    fun beat(period: Float): Float {
        val k = floor(moodTime / period).toInt()
        return if (k < 3 || k % 4 == 0) moodTime - k * period else Resting
    }

    /** One hop with a crouch before and a springy landing after; [u] is the time since it began. */
    private fun hop(p: FloatArray, u: Float, height: Float) {
        if (u < 0f || u > 1.15f) return
        val crouch = 0.17f
        val air = 0.46f
        if (u < crouch) {
            val q = sin(u / crouch * Pi / 2f)
            p[Tali.BodyY] += 20f * q; p[Tali.ScaleY] -= 0.10f * q; p[Tali.ScaleX] += 0.08f * q
        } else if (u < crouch + air) {
            val q = (u - crouch) / air
            val up = 4f * q * (1f - q)
            val stretch = abs(1f - 2f * q)
            p[Tali.BodyY] -= height * up
            p[Tali.FootLeftY] -= height * up * 0.92f; p[Tali.FootRightY] -= height * up * 0.92f
            p[Tali.FootLeftX] -= 6f * up; p[Tali.FootRightX] += 6f * up
            p[Tali.ScaleY] += 0.10f * stretch; p[Tali.ScaleX] -= 0.07f * stretch
        } else {
            val q = u - crouch - air
            val e = exp(-q * 8f) * cos(q * 21f)
            p[Tali.BodyY] += 18f * e; p[Tali.ScaleY] -= 0.12f * e; p[Tali.ScaleX] += 0.10f * e
        }
    }

    private fun handLeft(p: FloatArray, x: Float, y: Float, bend: Float, wrist: Float = 0f) {
        p[Tali.HandLeftX] = x; p[Tali.HandLeftY] = y; p[Tali.BendLeft] = bend; p[Tali.WristLeft] = wrist
    }
    private fun handRight(p: FloatArray, x: Float, y: Float, bend: Float, wrist: Float = 0f) {
        p[Tali.HandRightX] = x; p[Tali.HandRightY] = y; p[Tali.BendRight] = bend; p[Tali.WristRight] = wrist
    }
    private fun mouth(p: FloatArray, width: Float, top: Float, bottom: Float) {
        p[Tali.MouthWidth] = width; p[Tali.LipTop] = top; p[Tali.LipBottom] = bottom
    }
    private fun look(p: FloatArray, x: Float, y: Float) { p[Tali.PupilX] = x; p[Tali.PupilY] = y }
    private fun brows(p: FloatArray, leftY: Float, leftTurn: Float, rightY: Float, rightTurn: Float) {
        p[Tali.BrowLeftY] = leftY; p[Tali.BrowLeftTurn] = leftTurn; p[Tali.BrowRightY] = rightY; p[Tali.BrowRightTurn] = rightTurn
    }

    /** Writes where the mood wants every value right now. */
    private fun aim(p: FloatArray) {
        val now = time
        val t = moodTime
        val breath = sin(now * 2.3f)
        p.fill(0f)
        p[Tali.BodyY] = -1.5f * breath
        p[Tali.Tilt] = 1.1f * sin(now * 0.95f)
        p[Tali.ScaleX] = 1f - 0.008f * breath
        p[Tali.ScaleY] = 1f + 0.013f * breath
        p[Tali.FaceY] = -1.2f * breath
        p[Tali.Cheek] = 1f
        p[Tali.Zoom] = 1f
        mouth(p, 26f, 9f, 44f)
        handLeft(p, 56f, 402f + 2f * breath, 22f)
        handRight(p, 468f, 418f + 2f * breath, -16f)
        // The eyes wander in quick glances rather than sliding.
        val glance = floor(now / 1.9f).toInt()
        val side = taliHash(glance * 3)
        look(p, 14f + (if (side > 0.8f) -22f else if (side > 0.55f) -6f else 0f), -3f + (taliHash(glance * 3 + 1) - 0.5f) * 9f)
        p[Tali.FaceX] = (p[Tali.PupilX] - 14f) * 0.12f

        when (mood) {
            MascotMood.Idle -> p[Tali.Tilt] += 3f * (sin(now * 0.5f) * 3f - 2f).coerceIn(0f, 1f)
            MascotMood.Welcome -> wave(p)
            MascotMood.Happy -> happy(p, t, now)
            MascotMood.Celebrate -> celebrate(p, t)
            MascotMood.Proud -> proud(p, now)
            MascotMood.Thinking -> think(p, t, now, breath)
            MascotMood.Reading -> read(p, t, now)
            MascotMood.Sleepy -> sleepy(p, t, now)
            MascotMood.Support -> encourage(p, t)
            // A short "oh no", then straight back to cheering the learner on.
            MascotMood.Sad -> if (t < SadSeconds) sad(p, t, now, breath) else encourage(p, t - SadSeconds)
        }
        if (p[Tali.HappyEyes] < 0.5f) p[Tali.Lid] = max(p[Tali.Lid], blink(now))
    }

    private fun wave(p: FloatArray) {
        val c = beat(5.2f)
        val on = window(c, 0f, 2.6f, 0.22f)
        val swing = sin(c * 13.5f) * on
        handLeft(p, mix(52f, 34f, on) + 17f * swing, mix(402f, 236f, on) - 4f * abs(swing), mix(22f, 26f, on), 16f * swing)
        p[Tali.Tilt] += -4f * on + 1.6f * swing
        p[Tali.BodyY] -= 3f * abs(swing)
        p[Tali.Prop] = on
        p[Tali.BrowLeftY] = -7f * on; p[Tali.BrowRightY] = -7f * on
        p[Tali.LipBottom] = 44f + 8f * on
        look(p, mix(p[Tali.PupilX], 14f, on), mix(p[Tali.PupilY], -3f, on))
        hop(p, c - 0.05f, 20f)
    }

    private fun happy(p: FloatArray, t: Float, now: Float) {
        val c = beat(3.4f)
        val on = c < 2.3f
        mouth(p, 28f, 8f, 54f)
        p[Tali.Cheek] = 1.18f
        brows(p, -9f, 0f, -9f, 0f)
        if (!on) {
            handLeft(p, 46f, 350f, 22f)
            handRight(p, 484f, 372f, -20f)
            return
        }
        val shake = sin(t * 16f)
        p[Tali.HappyEyes] = 1f
        handLeft(p, 44f + 5f * shake, 218f, 22f, 10f * shake)
        handRight(p, 486f + 5f * shake, 262f, -24f, 10f * shake)
        if (c < 1.9f) p[Tali.Tilt] += 5f * sin(c * 6.8f)
        hop(p, c, 66f)
        hop(p, c - 0.92f, 34f)
    }

    private fun celebrate(p: FloatArray, t: Float) {
        val c = beat(CelebrateSeconds)
        p[Tali.Cheek] = 1.2f
        p[Tali.Prop] = 1f
        brows(p, -10f, 0f, -10f, 0f)
        if (c == Resting) {
            mouth(p, 28f, 8f, 52f)
            handLeft(p, 42f, 300f, 22f)
            handRight(p, 488f, 326f, -24f)
            return
        }
        val shake = sin(t * 15f)
        p[Tali.HappyEyes] = 1f
        mouth(p, 30f, 8f, 58f)
        handLeft(p, 40f + 8f * shake, 200f, 20f, 14f * shake)
        handRight(p, 490f - 8f * shake, 236f, -24f, -14f * shake)
        p[Tali.Tilt] += -9f * ease(0.2f, 0.62f, c) * (1f - ease(0.62f, 0.75f, c)) + 4f * sin(t * 3.2f)
        hop(p, c - 0.02f, 92f)
        hop(p, c - 1.02f, 40f)
        // A little dance on the spot before the next jump.
        if (c > 1.75f) {
            val step = sin((c - 1.75f) * 11f)
            p[Tali.BodyX] += 7f * step
            p[Tali.Tilt] += 3f * step
            p[Tali.FootLeftY] -= 14f * step.coerceIn(0f, 1f)
            p[Tali.FootRightY] -= 14f * (-step).coerceIn(0f, 1f)
        }
    }

    private fun proud(p: FloatArray, now: Float) {
        val c = beat(3.8f)
        val pump = window(c, 0.1f, 1.15f, 0.12f) * max(0f, sin((c - 0.1f) * 9f))
        p[Tali.Zoom] = 0.8f
        p[Tali.Prop] = 1f
        p[Tali.Tilt] = -2f + 1.4f * sin(now * 1.2f)
        p[Tali.ScaleY] += 0.02f
        p[Tali.FaceY] = -5f
        mouth(p, 26f, 9f, 50f)
        look(p, 14f, -5f)
        brows(p, -8f, 0f, -8f, 0f)
        handLeft(p, 24f, 252f - 44f * pump, 12f)
        handRight(p, 446f, 410f, -46f, 60f)
        hop(p, c - 0.1f, 24f)
        if (c > 1.3f && c < 2.7f) p[Tali.HappyEyes] = 1f
    }

    private fun think(p: FloatArray, t: Float, now: Float, breath: Float) {
        val up = sin(now * 0.8f) > -0.35f
        val tap = max(0f, sin(t * 7f)) * window(t % 3.8f, 1f, 2.8f, 0.3f)
        p[Tali.Tilt] = 3f + 2f * sin(now * 1.1f)
        p[Tali.FaceX] = if (up) -2f else 3f
        p[Tali.FaceY] = -4f - breath
        p[Tali.Prop] = 1f
        look(p, if (up) -7f else 17f, -17f)
        if (up) brows(p, -4f, -4f, -9f, 14f) else brows(p, -9f, -4f, -2f, 0f)
        mouth(p, if (up) 19f else 15f, 17f, 20f)
        handLeft(p, 200f + 2f * sin(now * 1.1f), 362f - 7f * tap, 38f, 14f)
        handRight(p, 448f, 424f, -46f, 70f)
    }

    private fun read(p: FloatArray, t: Float, now: Float) {
        // Two lines, then the page turns.
        val c = (t % PageSeconds) / PageSeconds
        val x = mix(-13f, 13f, (c * 2f) % 1f)
        p[Tali.Tilt] = 1.4f * sin(now * 1.1f)
        p[Tali.Sit] = 1f
        p[Tali.Prop] = 1f
        p[Tali.Lid] = 0.12f
        p[Tali.FaceX] = x * 0.16f
        p[Tali.FaceY] = 9f
        look(p, x, if (c > 0.5f) 18f else 15f)
        brows(p, -3f, 0f, -3f, 0f)
        mouth(p, 24f, 21f, 24f)
        handLeft(p, 120f, 398f, 44f, 20f)
        handRight(p, 350f, 410f, -40f, -20f)
        // Now and then the story is funny.
        if (t % 9f > 7.6f) { p[Tali.HappyEyes] = 1f; mouth(p, 24f, 9f, 44f) }
    }

    private fun sleepy(p: FloatArray, t: Float, now: Float) {
        val c = t % 6.4f
        val yawn = window(c, 0.2f, 2.2f, 0.45f)
        val drift = ((c - 3f) / 2.6f).coerceIn(0f, 1f)
        val nod = drift * drift * (1f - ease(5.75f, 5.85f, c))
        p[Tali.Lid] = mix(mix(0.5f, 0.8f, nod), 1f, yawn)
        p[Tali.Cheek] = 0.9f
        p[Tali.Prop] = 1f
        p[Tali.Tilt] = 1.8f * sin(now) + 7f * nod - 3f * yawn
        p[Tali.FaceY] = 7f * nod - 5f * yawn
        p[Tali.ScaleY] += 0.035f * yawn - 0.02f * nod
        p[Tali.BodyY] += 5f * nod
        look(p, 8f, 8f)
        brows(p, -12f * yawn, 0f, -12f * yawn, 0f)
        mouth(p, mix(17f, 19f, yawn), mix(12f, -34f, yawn), mix(15f, 62f, yawn))
        handLeft(p, mix(62f, 42f, yawn), mix(414f, 190f, yawn), mix(16f, 18f, yawn))
        handRight(p, mix(464f, 478f, yawn), mix(426f, 216f, yawn), mix(-10f, -26f, yawn))
        // The nod wakes itself up.
        if (c > 5.75f && c < 5.95f) { p[Tali.BodyY] -= 8f; p[Tali.Lid] = 0.2f }
    }

    private fun sad(p: FloatArray, t: Float, now: Float, breath: Float) {
        val sniff = window(t, 1.1f, 1.9f, 0.2f)
        p[Tali.Tilt] = -5f + 1.2f * sin(now * 1.3f)
        p[Tali.BodyX] = 1.6f * sin(now * 30f) * sniff
        p[Tali.BodyY] = 9f - 2f * breath - 4f * sniff
        p[Tali.ScaleX] = 1.015f
        p[Tali.ScaleY] = 0.965f + 0.012f * breath
        p[Tali.FaceY] = 8f
        p[Tali.Lid] = 0.2f
        p[Tali.Cheek] = 0.75f
        p[Tali.Prop] = 1f
        look(p, 5f, 13f)
        brows(p, 1f, -24f, -1f, 8f)
        mouth(p, 20f, -17f, -15f)
        handLeft(p, 66f, 418f, 10f)
        handRight(p, 460f, 430f, -8f)
    }

    private fun encourage(p: FloatArray, t: Float) {
        val c = t % 4.2f
        val nod = window(c, 0.1f, 1.5f, 0.2f) * sin(c * 9f)
        p[Tali.BodyY] += 5f * nod
        p[Tali.FaceY] += 5f * nod
        p[Tali.Tilt] += -3f + 1.5f * nod
        look(p, 16f, -3f)
        brows(p, -5f, 0f, -2f, -4f)
        mouth(p, 26f, 23f, 27f)
        handLeft(p, 26f + 4f * nod, 318f - 6f * nod, -30f, -4f)
        handRight(p, 446f, 424f, -44f, 70f)
        if (c > 2.2f && c < 2.9f) p[Tali.HappyEyes] = 1f
    }

    companion object {
        const val Resting = 99f
        const val CelebrateSeconds = 2.9f
        const val PageSeconds = 3f
        const val SadSeconds = 2f
        /** Where a mood starts when nothing happened to cheer about: past the opening moves. */
        private const val CalmStart = 16f

        /** 1 while the eyes are shut: once every 3 to 6 seconds, sometimes twice in a row. */
        fun blink(now: Float): Float {
            val k = floor(now / 4.5f).toInt()
            val d = now - k * 4.5f - 0.8f - taliHash(k) * 1.5f
            return if (d in 0f..0.17f || (taliHash(k + 77) > 0.75f && d in 0.3f..0.45f)) 1f else 0f
        }

        private val Stiffness = FloatArray(Tali.Count) { 15f }.also {
            for (i in intArrayOf(Tali.BodyY, Tali.ScaleX, Tali.ScaleY, Tali.FootLeftY, Tali.FootRightY)) it[i] = 70f
            for (i in intArrayOf(Tali.Lid, Tali.HappyEyes)) it[i] = 48f
            for (i in intArrayOf(Tali.PupilX, Tali.PupilY)) it[i] = 32f
            for (i in intArrayOf(Tali.HandLeftX, Tali.HandLeftY, Tali.HandRightX, Tali.HandRightY)) it[i] = 20f
            for (i in intArrayOf(Tali.BendLeft, Tali.WristLeft, Tali.BendRight, Tali.WristRight)) it[i] = 22f
            for (i in intArrayOf(Tali.MouthWidth, Tali.LipTop, Tali.LipBottom)) it[i] = 24f
            it[Tali.Prop] = 13f
        }
        private val Damping = FloatArray(Tali.Count) { 0.6f }.also {
            for (i in intArrayOf(Tali.BodyY, Tali.ScaleX, Tali.ScaleY, Tali.FootLeftY, Tali.FootRightY, Tali.Lid, Tali.HappyEyes)) it[i] = 1f
            for (i in intArrayOf(Tali.PupilX, Tali.PupilY)) it[i] = 0.8f
            for (i in intArrayOf(Tali.Sit, Tali.Zoom)) it[i] = 0.9f
            it[Tali.Prop] = 0.5f
        }
    }
}

internal fun radians(degrees: Float) = degrees * Turn
