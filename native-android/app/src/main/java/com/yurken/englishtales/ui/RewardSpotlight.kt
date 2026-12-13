package com.yurken.englishtales.ui

import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yurken.englishtales.R
import com.yurken.englishtales.data.DailyActivity
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * A full-screen reward moment: slowly turning light rays and twinkling sparkles behind a hero drawing,
 * then a big title, a short line and one button. Used for streak milestones and earned streak freezes.
 */
@Composable
internal fun RewardSpotlight(
    title: String,
    text: String,
    buttonLabel: String,
    glow: Color,
    onDismiss: () -> Unit,
    confettiKey: Any? = null,
    dark: Boolean = false,
    kicker: String? = null,
    inWindow: Boolean = true,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
    hero: @Composable BoxScope.() -> Unit,
) {
    if (inWindow) Dialog(onDismiss, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        RewardSpotlightPage(title, text, buttonLabel, glow, onDismiss, confettiKey, dark, kicker, extra, hero)
    } else RewardSpotlightPage(title, text, buttonLabel, glow, onDismiss, confettiKey, dark, kicker, extra, hero)
}

/** The spotlight's page without its window, so the design gallery can picture it. [dark] is the chest's night-blue stage. */
@Composable
internal fun RewardSpotlightPage(
    title: String,
    text: String,
    buttonLabel: String,
    glow: Color,
    onDismiss: () -> Unit,
    confettiKey: Any? = null,
    dark: Boolean = false,
    kicker: String? = null,
    extra: (@Composable ColumnScope.() -> Unit)? = null,
    hero: @Composable BoxScope.() -> Unit,
) {
    val still = reduceMotion()
    val entrance = remember { Animatable(if (still) 1f else 0f) }
    LaunchedEffect(Unit) { entrance.animateTo(1f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessLow)) }
    val ink = if (dark) Color.White else TaleInk
    Box(Modifier.fillMaxSize().background(if (dark) SpotlightNight else TaleSurface).semantics { paneTitle = title }) {
        Column(Modifier.fillMaxSize().systemBarsPadding().padding(horizontal = 24.dp, vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.weight(0.4f))
            kicker?.let {
                Text(it, fontSize = 13.sp, fontWeight = FontWeight.Black, letterSpacing = 1.sp, color = ink, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().appearIn(0))
                Spacer(Modifier.height(6.dp))
            }
            if (dark) {
                Text(title, fontFamily = TaleDisplay, fontSize = 34.sp, lineHeight = 38.sp, fontWeight = FontWeight.ExtraBold, color = ink, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().appearIn(1))
            }
            Box(Modifier.widthIn(max = 300.dp).fillMaxWidth().aspectRatio(1f), contentAlignment = Alignment.Center) {
                SpotlightRays(glow, Modifier.matchParentSize())
                // A see-through layer cuts off what reaches past it, like the waving Tali, so it turns solid early.
                Box(Modifier.fillMaxSize(0.62f).graphicsLayer { scaleX = entrance.value; scaleY = entrance.value; alpha = (entrance.value * 3f).coerceIn(0f, 1f) },
                    contentAlignment = Alignment.Center, content = hero)
                confettiKey?.let { ConfettiBurst(Modifier.matchParentSize(), it, pieces = 90, delayMillis = if (dark) ChestRattleMillis else 250) }
            }
            if (!dark) {
                Spacer(Modifier.height(12.dp))
                Text(title, fontFamily = TaleDisplay, fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.ExtraBold, color = ink, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth().appearIn(1))
            }
            Spacer(Modifier.height(10.dp))
            Text(text, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold, color = if (dark) Color.White else TaleMuted, textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth().appearIn(2))
            extra?.let { Spacer(Modifier.height(20.dp)); Column(Modifier.widthIn(max = 420.dp).fillMaxWidth().appearIn(3), content = it) }
            Spacer(Modifier.weight(1f))
            if (dark) ChunkyButton(buttonLabel, onDismiss, Modifier.widthIn(max = 420.dp).fillMaxWidth(), color = TaleYellow, onColor = TaleOnYellow)
            else ChunkyButton(buttonLabel, onDismiss, Modifier.widthIn(max = 420.dp).fillMaxWidth(), color = TaleGreen, onColor = TaleOnGreen)
        }
    }
}

/** The chest's night-blue stage; white and yellow text both read on it in either theme. */
internal val SpotlightNight = Color(0xFF0B3D5C)

/** Soft rays fanning out from the centre, turning slowly, with a few sparkles that twinkle in and out. */
@Composable
internal fun SpotlightRays(color: Color, modifier: Modifier = Modifier, rays: Int = 10) {
    val still = reduceMotion()
    val transition = rememberInfiniteTransition(label = "spotlight")
    val turn = if (still) rememberUpdatedState(0f) else transition.animateFloat(0f, 360f, infiniteRepeatable(tween(24_000, easing = LinearEasing)), label = "rayTurn")
    val twinkle = if (still) rememberUpdatedState(0.5f) else transition.animateFloat(0f, 1f, infiniteRepeatable(tween(1_400, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "twinkle")
    Canvas(modifier) {
        val c = Offset(size.width / 2f, size.height / 2f)
        val reach = size.minDimension / 2f
        drawCircle(Brush.radialGradient(listOf(color.copy(alpha = 0.45f), color.copy(alpha = 0f)), c, reach * 0.75f), reach * 0.75f, c)
        rotate(turn.value, c) {
            val half = (PI / rays / 2.6).toFloat()
            repeat(rays) { i ->
                val a = (2 * PI * i / rays).toFloat()
                val path = Path().apply {
                    moveTo(c.x, c.y)
                    lineTo(c.x + cos(a - half) * reach, c.y + sin(a - half) * reach)
                    lineTo(c.x + cos(a + half) * reach, c.y + sin(a + half) * reach)
                    close()
                }
                drawPath(path, Brush.radialGradient(listOf(color.copy(alpha = 0.32f), color.copy(alpha = 0f)), c, reach))
            }
        }
        // Sparkles sit at fixed spots and alternate, so the scene keeps a quiet shimmer.
        listOf(Triple(0.22f, 0.26f, 0f), Triple(0.8f, 0.3f, 0.5f), Triple(0.26f, 0.78f, 0.7f), Triple(0.76f, 0.74f, 0.2f)).forEachIndexed { i, (x, y, phase) ->
            val t = ((twinkle.value + phase) % 1f).let { if (i % 2 == 0) it else 1f - it }
            val s = reach * (0.035f + 0.03f * t)
            val p = Offset(size.width * x, size.height * y)
            rotate(45f, p) { drawRect(Color.White.copy(alpha = 0.35f + 0.55f * t), Offset(p.x - s, p.y - s), Size(s * 2f, s * 2f)) }
        }
    }
}

/** An icy streak-freeze shield, drawn so it scales cleanly; it bobs gently while shown. */
@Composable
internal fun FreezeShield(modifier: Modifier = Modifier) {
    val still = reduceMotion()
    val bob = if (still) rememberUpdatedState(0f) else rememberInfiniteTransition(label = "shield")
        .animateFloat(-1f, 1f, infiniteRepeatable(tween(1_600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "shieldBob")
    Canvas(modifier.graphicsLayer { translationY = bob.value * 6f * density; rotationZ = bob.value * 2f }) {
        val w = size.width; val h = size.height
        val body = Path().apply {
            moveTo(w * 0.14f, h * 0.2f)
            lineTo(w * 0.86f, h * 0.2f)
            cubicTo(w * 0.88f, h * 0.62f, w * 0.72f, h * 0.84f, w * 0.5f, h * 0.96f)
            cubicTo(w * 0.28f, h * 0.84f, w * 0.12f, h * 0.62f, w * 0.14f, h * 0.2f)
            close()
        }
        drawPath(body, Brush.verticalGradient(listOf(Color(0xFFA8F4FF), Color(0xFF3FD0EE), Color(0xFF18B4E0)), 0f, h))
        // A frosted cap with dripping icicles across the top.
        val cap = Path().apply {
            moveTo(w * 0.1f, h * 0.12f)
            quadraticBezierTo(w * 0.5f, h * 0.04f, w * 0.9f, h * 0.12f)
            lineTo(w * 0.9f, h * 0.24f)
            lineTo(w * 0.8f, h * 0.38f); lineTo(w * 0.72f, h * 0.26f)
            lineTo(w * 0.62f, h * 0.34f); lineTo(w * 0.5f, h * 0.24f)
            lineTo(w * 0.4f, h * 0.36f); lineTo(w * 0.3f, h * 0.27f)
            lineTo(w * 0.2f, h * 0.36f); lineTo(w * 0.1f, h * 0.24f)
            close()
        }
        drawPath(cap, Brush.verticalGradient(listOf(Color(0xFFE9FFFF), Color(0xFFBDF6FF)), 0f, h * 0.4f))
        drawLine(Color.White.copy(alpha = 0.9f), Offset(w * 0.36f, h * 0.13f), Offset(w * 0.62f, h * 0.11f), strokeWidth = w * 0.03f, cap = StrokeCap.Round)
        drawCircle(Color.White.copy(alpha = 0.85f), w * 0.025f, Offset(w * 0.24f, h * 0.15f))
        drawPath(body, Color.White.copy(alpha = 0.25f), style = Stroke(w * 0.02f))
    }
}

/** The last seven days as flames: studied days light up one after another, a freeze day shows ice, the rest stay grey. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WeekFlames(week: List<DailyActivity>, frozenDays: Set<String>, modifier: Modifier = Modifier) {
    val still = reduceMotion()
    FlowRow(modifier.fillMaxWidth().background(TaleSurface, RoundedCornerShape(20.dp)).border(1.dp, TaleLine, RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween, verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = if (androidx.compose.ui.platform.LocalDensity.current.fontScale >= 1.5f) 4 else 7) {
        week.forEachIndexed { i, day ->
            val lit = day.sessions > 0
            val frozen = day.day in frozenDays
            val today = i == week.lastIndex
            val pop = remember { Animatable(if (still || !lit) 1f else 0.4f) }
            LaunchedEffect(lit) { if (lit && !still) { kotlinx.coroutines.delay(260L + i * 110L); pop.animateTo(1f, spring(dampingRatio = 0.4f, stiffness = Spring.StiffnessMedium)) } }
            // The design's day rings: a lit day is an orange coin with a check, a frozen one ice blue, the rest an empty ring.
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(32.dp).graphicsLayer { scaleX = pop.value; scaleY = pop.value }
                    .background(if (lit) TaleOrange else if (frozen) Color(0xFFD6F4FB) else Color.Transparent, CircleShape)
                    .then(if (!lit && !frozen) Modifier.border(2.dp, TaleLine, CircleShape) else Modifier), contentAlignment = Alignment.Center) {
                    if (lit) ReferenceIcon("check", TaleOnOrange, Modifier.size(18.dp))
                    else if (frozen) Text("❄", fontSize = 16.sp, color = Color(0xFF1E8FA8))
                }
                Text(if (today) stringResource(R.string.weekly_today) else day.label, fontSize = 11.sp, maxLines = 1,
                    color = if (today) TaleBlue else TaleMuted, fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** The streak hero of the design: a solid orange flame with the day count inside it. */
@Composable
internal fun StreakFlameHero(days: Int, modifier: Modifier = Modifier) {
    val still = reduceMotion()
    val time = if (still) rememberUpdatedState(0f) else rememberInfiniteTransition(label = "flame")
        .animateFloat(0f, 1f, infiniteRepeatable(tween(2_400, easing = LinearEasing)), label = "flameTime")
    val flame = remember { Path() }
    Box(modifier.size(132.dp, 160.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            // Whole turns per loop, so the flame never jumps when the clock starts over.
            val turn = time.value * 2f * Math.PI.toFloat()
            val w = size.width; val h = size.height - 8.dp.toPx()
            val tip = w * (0.07f * kotlin.math.sin(turn * 2f) + 0.035f * kotlin.math.sin(turn * 5f + 1f))
            val lick = h * 0.035f * kotlin.math.sin(turn * 3f)
            // The base stays put and the tip sways the most, like a real flame.
            fun shape(dy: Float) = flame.apply {
                rewind()
                moveTo(w * 0.52f + tip, dy - lick)
                cubicTo(w * 0.62f + tip * 0.6f, h * 0.22f + dy, w, h * 0.38f + dy, w, h * 0.64f + dy)
                cubicTo(w, h * 0.86f + dy, w * 0.78f, h + dy, w * 0.5f, h + dy)
                cubicTo(w * 0.22f, h + dy, 0f, h * 0.86f + dy, 0f, h * 0.64f + dy)
                cubicTo(0f, h * 0.44f + dy, w * 0.18f, h * 0.34f + dy, w * 0.3f - tip * 0.5f, h * 0.2f + dy + lick)
                cubicTo(w * 0.32f, h * 0.34f + dy, w * 0.4f, h * 0.4f + dy, w * 0.46f, h * 0.38f + dy)
                cubicTo(w * 0.42f + tip * 0.4f, h * 0.24f + dy, w * 0.44f + tip * 0.8f, h * 0.1f + dy, w * 0.52f + tip, dy - lick)
                close()
            }
            drawPath(shape(8.dp.toPx()), chunkEdge(TaleOrange))
            drawPath(shape(0f), TaleOrange)
            // Embers drift up from the tip.
            if (!still) for (i in 0 until 5) {
                val rise = (time.value + i / 5f) % 1f
                drawCircle(if (i % 2 == 0) TaleYellow else TaleOrange, w * 0.035f * (1f - rise * 0.6f),
                    Offset(w * (0.2f + 0.15f * i) + w * 0.06f * kotlin.math.sin(rise * 9f + i), h * (0.3f - 0.5f * rise)), alpha = window(rise, 0f, 1f, 0.25f))
            }
        }
        Text("$days", Modifier.padding(top = 40.dp), fontFamily = TaleDisplay, fontSize = 52.sp, lineHeight = 54.sp, fontWeight = FontWeight.ExtraBold, color = Color.White)
    }
}
