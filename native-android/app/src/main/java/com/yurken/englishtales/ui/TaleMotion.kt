package com.yurken.englishtales.ui

import android.provider.Settings
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin
import kotlin.random.Random

/** Durations shared by every screen, so motion feels like one system. */
object TaleMotion {
    const val quick = 160
    const val standard = 260
    const val emphasized = 420
    const val stagger = 45L
    val spring: SpringSpec<Float> = spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMediumLow)
}

/** True when the learner turned animations off in the system settings; decorative motion is then skipped. */
@Composable
internal fun reduceMotion(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        runCatching { Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f }.getOrDefault(false)
    }
}

/** Fades and lifts an element in on first appearance; [index] staggers siblings in a list. */
fun Modifier.appearIn(index: Int = 0): Modifier = composed {
    val still = reduceMotion()
    val progress = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) {
        if (!still) {
            delay(TaleMotion.stagger * index.coerceAtMost(8))
            progress.animateTo(1f, tween(TaleMotion.emphasized, easing = FastOutSlowInEasing))
        }
    }
    graphicsLayer {
        alpha = progress.value
        translationY = (1f - progress.value) * 18f * density
    }
}

/** Shakes sideways each time [trigger] grows; used for wrong answers. */
fun Modifier.shakeOn(trigger: Int): Modifier = composed {
    val offset = remember { Animatable(0f) }
    val still = reduceMotion()
    LaunchedEffect(trigger) {
        if (trigger > 0 && !still) {
            for (x in listOf(-10f, 9f, -7f, 5f, -3f, 0f)) offset.animateTo(x, tween(45))
        }
    }
    graphicsLayer { translationX = offset.value * density }
}

/** A short scale "pop" each time [trigger] grows; used for correct answers and rewards. */
fun Modifier.popOn(trigger: Int): Modifier = composed {
    val scale = remember { Animatable(1f) }
    val still = reduceMotion()
    LaunchedEffect(trigger) {
        if (trigger > 0 && !still) {
            scale.animateTo(1.08f, tween(110))
            scale.animateTo(1f, TaleMotion.spring)
        }
    }
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Counts up to [value] the first time and on every change, like a score board. */
@Composable
fun AnimatedCounter(value: Int, modifier: Modifier = Modifier, style: TextStyle = LocalTextStyle.current, color: Color = Color.Unspecified, prefix: String = "") {
    val still = reduceMotion()
    val animated = remember { Animatable(if (still) value.toFloat() else 0f) }
    LaunchedEffect(value) { animated.animateTo(value.toFloat(), tween(if (still) 0 else 700, easing = FastOutSlowInEasing)) }
    // The final value is announced; screen readers should not hear every intermediate number.
    Text(prefix + animated.value.toInt(), modifier, style = style, color = color)
}

private class Particle(val angle: Float, val reach: Float, val turn: Float, val spin: Float, val color: Color, val size: Float, val sway: Float, val shape: Int, val late: Float)

/** A one-shot burst of brand-colored paper, streamers and stars from the top centre that flutters down; purely decorative. */
@Composable
fun ConfettiBurst(modifier: Modifier = Modifier, key: Any = Unit, pieces: Int = 70, delayMillis: Int = 0) {
    if (reduceMotion()) return
    val colors = LocalTaleColors.current.let { listOf(TaleYellow, it.blue, it.purple, it.success, it.warm) }
    val particles = remember(key) {
        val random = Random(key.hashCode())
        List(pieces) {
            Particle(angle = (PI * (0.04 + random.nextDouble() * 0.92)).toFloat(), reach = 0.35f + random.nextFloat() * 0.75f,
                turn = random.nextFloat() * 360f, spin = random.nextFloat() * 900f - 450f, color = colors[random.nextInt(colors.size)],
                size = 5f + random.nextFloat() * 5f, sway = random.nextFloat() * 6.28f, shape = random.nextInt(6), late = random.nextFloat() * 0.06f)
        }
    }
    val time = remember(key) { Animatable(0f) }
    LaunchedEffect(key) { delay(delayMillis.toLong()); time.animateTo(1f, tween(2_600, easing = LinearEasing)) }
    val star = remember { confettiStar() }
    // Only the draw phase follows the clock, so the burst never recomposes the screen around it.
    Canvas(modifier.fillMaxSize()) {
        if (time.value <= 0f || time.value >= 1f) return@Canvas
        val origin = Offset(size.width / 2f, size.height * 0.2f)
        particles.forEach { p ->
            val t = (time.value - p.late) / (1f - p.late)
            if (t <= 0f) return@forEach
            // Air drag: a fast pop that brakes, then a slow flutter down.
            val thrown = (1f - exp(-7f * t)) * p.reach * size.minDimension * 0.62f
            val x = origin.x + cos(p.angle) * thrown + sin(t * 9f + p.sway) * 14f * density * t
            val y = origin.y - sin(p.angle) * thrown * 0.8f + size.height * 0.85f * t * t * (0.5f + p.sway * 0.12f)
            val fade = ((1f - t) / 0.3f).coerceIn(0f, 1f)
            val grow = p.size * density * 0.62f
            withTransform({ translate(x, y); rotate(p.turn + p.spin * t, Offset.Zero) }) {
                // Paper shows its thin side as it tumbles.
                val flip = abs(cos(t * 14f + p.sway)).coerceAtLeast(0.15f)
                when (p.shape) {
                    0 -> drawCircle(p.color, grow * 0.8f, Offset.Zero, fade)
                    1 -> scale(grow / 5f, grow / 5f, Offset.Zero) { drawPath(star, p.color, fade) }
                    2 -> drawRoundRect(p.color, Offset(-grow * 0.35f, -grow * 1.9f * flip), Size(grow * 0.7f, grow * 3.8f * flip), CornerRadius(grow * 0.35f), alpha = fade)
                    else -> drawRect(p.color, Offset(-grow, -grow * 0.65f * flip), Size(grow * 2f, grow * 1.3f * flip), fade)
                }
            }
        }
    }
}

/** A five-point star about ten units wide. */
private fun confettiStar() = Path().apply {
    for (i in 0 until 10) {
        val r = if (i % 2 == 0) 6f else 2.7f
        val a = (-PI / 2 + i * PI / 5).toFloat()
        if (i == 0) moveTo(cos(a) * r, sin(a) * r) else lineTo(cos(a) * r, sin(a) * r)
    }
    close()
}

/** Gently breathes while [active]; for play buttons during narration. Stops completely when inactive. */
fun Modifier.pulseWhile(active: Boolean): Modifier = composed {
    val still = reduceMotion()
    // An explicit infinite transition participates in Compose's infinite-animation
    // policy. A manual animateTo loop continually schedules finite animations,
    // keeping the loading screen busy while tests wait for IO to complete.
    val scale = if (active && !still) {
        val transition = rememberInfiniteTransition(label = "pulse")
        transition.animateFloat(
            initialValue = 1f, targetValue = 1.06f,
            animationSpec = infiniteRepeatable(tween(520, easing = FastOutSlowInEasing), RepeatMode.Reverse),
            label = "pulseScale"
        )
    } else rememberUpdatedState(1f)
    graphicsLayer { scaleX = scale.value; scaleY = scale.value }
}

/** Screen-to-screen transitions for the navigation host. */
internal val taleEnter: EnterTransition = fadeIn(tween(TaleMotion.standard)) + slideInHorizontally(tween(TaleMotion.standard, easing = FastOutSlowInEasing)) { it / 8 }
internal val taleExit: ExitTransition = fadeOut(tween(TaleMotion.quick))
internal val talepopEnter: EnterTransition = fadeIn(tween(TaleMotion.standard)) + slideInHorizontally(tween(TaleMotion.standard, easing = FastOutSlowInEasing)) { -it / 8 }
internal val talePopExit: ExitTransition = fadeOut(tween(TaleMotion.quick)) + slideOutHorizontally(tween(TaleMotion.standard)) { it / 8 }

/** Cross-fades between tabs or steps with a slight lift. */
@Composable
internal fun <T> TaleSwitch(target: T, modifier: Modifier = Modifier, content: @Composable (T) -> Unit) {
    AnimatedContent(target, modifier, transitionSpec = {
        (fadeIn(tween(TaleMotion.standard)) + slideInVertically(tween(TaleMotion.standard)) { it / 24 }) togetherWith fadeOut(tween(TaleMotion.quick))
    }, label = "switch") { content(it) }
}


/** Scales the element down a little while pressed and runs [onClick]; keeps the platform ripple. */
fun Modifier.pressScale(enabled: Boolean = true, role: Role = Role.Button, onClick: () -> Unit): Modifier = composed {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed && enabled) 0.97f else 1f, spring(stiffness = Spring.StiffnessMedium), label = "press")
    graphicsLayer { scaleX = scale; scaleY = scale }
        .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled, role = role, onClick = onClick)
}
