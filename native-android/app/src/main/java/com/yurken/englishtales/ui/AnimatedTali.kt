package com.yurken.englishtales.ui

import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.paint
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Matrix
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Tali drawn from vector parts and moved by [TaliRig]. Only the draw phase reads the clock, so nothing recomposes
 * while Tali moves. It fills the same square as the mascot pictures; jumps and confetti may reach past the edges.
 * A new [cue] plays the mood from its start again.
 */
@Composable
internal fun AnimatedTali(mood: MascotMood, modifier: Modifier = Modifier, description: String? = null, lively: Boolean = true, cue: Int = 0) {
    val rig = remember { TaliRig(mood, lively) }
    val night = LocalTaleColors.current.dark
    val festive = LocalFestiveSeason.current.on
    val painter = remember { TaliPainter(rig).also { it.night = night; it.hat = festive } }
    SideEffect { painter.night = night; painter.hat = festive }
    var lastCue by remember { mutableIntStateOf(cue) }
    LaunchedEffect(mood, cue) {
        rig.change(mood, again = cue != lastCue)
        lastCue = cue
        var last = 0L
        while (true) withInfiniteAnimationFrameNanos { now ->
            if (last == 0L) last = now
            // 60 pictures a second are plenty on a 120 Hz screen, and half of that once Tali has settled down.
            if (now - last >= if (rig.moodTime > 30f) 30_000_000L else 15_000_000L) {
                rig.step((now - last) / 1_000_000_000f)
                last = now
                painter.frame++
            }
        }
    }
    val spoken = if (description == null) modifier else modifier.semantics { contentDescription = description; role = Role.Image }
    // As a painter Tali takes up exactly the room the still picture would. Image would also cut off the jumps and confetti.
    Box(spoken.paint(painter, contentScale = ContentScale.Fit))
}

private class TaliPainter(private val rig: TaliRig) : Painter() {
    private val brush = TaliBrush()
    var night by mutableStateOf(false)
    /** The winter hat Tali wears in the holidays, see [FestiveSeason]. */
    var hat by mutableStateOf(false)
    var frame by mutableIntStateOf(0)
    override val intrinsicSize = Size(512f, 512f)
    override fun DrawScope.onDraw() {
        frame
        brush.skin = if (night) NightSkin else Navy
        brush.skinLight = if (night) NightShine else Shine
        brush.hat = hat
        val unit = size.minDimension / 512f
        withTransform({ scale(unit, unit, Offset.Zero) }) { with(brush) { tali(rig) } }
    }
}

private val Navy = Color(0xFF172244)
private val Ink = Color(0xFF171D3D)
private val Sky = Color(0xFF3EB0FA)
private val Cover = Color(0xFF027BD2)
private val Paper = Color(0xFFFFF6E2)
private val PaperLine = Color(0xFFFDDDB0)
private val BookLine = Color(0xFFF0DDB8)
private val Ribbon = Color(0xFF7D4BCA)
private val RibbonDark = Color(0xFF5A2A9C)
private val Blush = Color(0xFF4EA6FA)
private val Shine = Color(0xFF3D4265)
// Arms and legs on a dark page, where navy would vanish.
private val NightSkin = Color(0xFF6C83C4)
private val NightShine = Color(0xFF9DB0E4)
private val Gold = Color(0xFFFFCB2E)
private val HatRed = Color(0xFFE5383B)
private val HatShade = Color(0xFFB81F2C)
private val HatFur = Color(0xFFFFFFFF)
private val HatFurShade = Color(0xFFDCE8F5)
private val Droplet = Color(0xFF8ECBFF)
private val SparkleGold = Color(0xFFFFE27A)
private val ConfettiColors = arrayOf(Gold, Sky, Color(0xFF8B5BDB), Color(0xFF2BB673), Color(0xFFFF8A3D), Color(0xFFFA6E7B))
private val SparkleColors = arrayOf(Gold, Gold, Droplet, Color(0xFFC9A6FF))
private val DotColors = arrayOf(Droplet, Color(0xFF6BB8FF), Color(0xFF4DB0FB))
private val SparkleX = floatArrayOf(40f, 470f, 96f, 424f)
private val SparkleY = floatArrayOf(120f, 96f, 48f, 52f)
private val TrophySparkX = floatArrayOf(-58f, 56f, 20f)
private val TrophySparkY = floatArrayOf(-74f, -84f, -98f)
private val DotX = floatArrayOf(112f, 84f, 48f)
private val DotY = floatArrayOf(92f, 62f, 28f)
private val DotSize = floatArrayOf(8f, 12f, 17f)

private fun line(width: Float) = Stroke(width, cap = StrokeCap.Round, join = StrokeJoin.Round)
private val Line3 = line(3f)
private val Line4 = line(4f)
private val Line5 = line(5f)
private val Line6 = line(6f)
private val Line8 = line(8f)
private val Line9 = line(9f)
private val Line10 = line(10f)
private val Line13 = line(13f)
private val Line24 = line(24f)
private val Line27 = line(27f)

/** The parts that never change shape, in the 512-unit space of the mascot pictures. */
private object TaliParts {
    private fun path(data: String) = PathParser().parsePathString(data).toPath()
    val backRim = path("M120,112 C130,92 160,86 195,87 C215,88 235,92 250,95 L400,126 C450,138 476,160 474,192 L440,410 C434,440 420,452 396,455 L300,400 L140,140 L120,112 Z")
    val backInner = path("M133,107 C145,96 170,92 200,95 L235,99 L400,134 C450,146 469,165 467,192 L432,415 C426,440 415,450 396,456 L300,400 L145,135 L133,107 Z")
    val pages = path("M141,118 C152,107 175,103 197,104 C210,105 225,108 236,110 L395,143 C440,153 458,170 457,195 L424,420 C419,443 405,455 378,461 L300,400 L150,128 L141,118 Z")
    val pagesSide = path("M410,214 C428,208 444,194 457,183 L457,195 L424,420 C419,443 405,455 378,461 L370,440 L410,214 Z")
    val pagesEnd = path("M141,118 C152,107 175,103 207,106 L172,120 L160,130 L141,118 Z")
    val pageLines = path("M182,113 L395,163 C432,172 446,182 443,200 L406,442 M162,124 L390,177 C424,186 433,198 430,214 L394,448")
    val spine = path("M120,112 C124,122 138,130 160,134 L120,427 C95,420 78,408 79,385 C79,370 82,350 85,325 C95,260 105,180 116,125 L120,112 Z")
    val spineLip = path("M122,111 C128,122 140,128 150,131")
    val bands = path("M114,161 C120,168 129,173 142,176 M112,175 C118,182 127,186 140,189 M87,345 C94,354 104,361 117,365 M85,358 C92,367 102,374 115,378")
    val edge = path("M120,110 C126,118 142,128 160,125 L385,184 C410,191 419,203 417,220 L384,440 C381,458 372,466 355,464 L220,449 C190,444 150,436 116,427 L157,134 C142,130 124,124 120,110 Z")
    val face = path("M156,134 L380,195 C403,201 411,210 409,224 L384,440 C381,458 372,466 355,464 L220,449 C190,444 150,436 113,426 L156,134 Z")
    val hinge = path("M148,131 L157,134 L117,427 L107,424 L148,131 Z")
    val browLeft = path("M-19,6 C-10,-5 5,-9 20,-4")
    val browRight = path("M-14,-13 C1,-13 11,-2 15,13")
    val happyEye = path("M-30,7 C-24,-33 18,-34 31,16")
    val eye = Path().apply { addOval(Rect(-28f, -40f, 34f, 36f)); transform(Matrix().apply { rotateZ(15f) }) }
    val star = path("M0,-15 L4.6,-5 L15,-4 L7,3.4 L9.3,14 L0,8.4 L-9.3,14 L-7,3.4 L-15,-4 L-4.6,-5 Z")
    val sparkle = path("M0,-14 C1.6,-4 4,-1.6 14,0 C4,1.6 1.6,4 0,14 C-1.6,4 -4,1.6 -14,0 C-4,-1.6 -1.6,-4 0,-14 Z")
    val zed = path("M-9,-9 L9,-9 L-9,9 L9,9")
    val moon = path("M8,-24 C-12,-22 -24,-6 -19,11 C-14,28 8,33 22,18 C4,20 -8,0 8,-24 Z")
    val drop = path("M0,-13 C5,-5 9,0 9,5 C9,11 5,14 0,14 C-5,14 -9,11 -9,5 C-9,0 -5,-5 0,-13 Z")
    val hatCone = path("M-72,-6 C-66,-66 -24,-116 44,-118 C82,-118 110,-100 118,-70 C96,-84 82,-80 76,-56 C72,-36 72,-20 72,-6 Z")
    val hatShade = path("M30,-6 C40,-40 52,-70 76,-88 C92,-90 106,-84 118,-70 C96,-84 82,-80 76,-56 C72,-36 72,-20 72,-6 Z")
    val bookLeft = path("M118,326 L222,368 L222,446 L132,412 Z")
    val bookRight = path("M222,368 L346,352 L338,436 L222,446 Z")
    val pageLeft = path("M123,322 C150,304 204,328 222,366 L222,436 C200,408 160,396 135,400 Z")
    val pageRight = path("M222,366 C242,334 300,318 341,346 L334,424 C300,410 250,412 222,436 Z")
    val bookText = path("M146,338 Q178,338 204,362 M146,356 Q178,356 204,380 M146,374 Q178,374 204,398 M242,360 Q278,338 322,350 M242,378 Q278,356 322,368 M242,396 Q278,374 322,386")
    val handles = path("M-36,-54 C-66,-58 -64,-18 -28,-16 M36,-54 C66,-58 64,-18 28,-16")
    val stem = path("M-7,0 L7,0 L10,26 L-10,26 Z")
    val cup = path("M-38,-62 L38,-62 C38,-18 22,4 0,4 C-22,4 -38,-18 -38,-62 Z")
    val cupLight = path("M-38,-62 L-16,-62 C-18,-30 -14,-8 -8,3 C-26,0 -38,-20 -38,-62 Z")
    val cupRim = path("M-43,-68 L43,-68 L43,-58 L-43,-58 Z")
    val base = path("M-28,26 L28,26 L32,46 L-32,46 Z")
    val plate = path("M-18,31 L18,31 L19,40 L-19,40 Z")
    val shadow = Brush.radialGradient(0f to Color(0x570F193C), 0.6f to Color(0x380F193C), 1f to Color(0x000F193C), center = Offset.Zero, radius = 165f)
    /** Start point, then cubic curves; bent as a whole by [TaliBrush.bent]. */
    val ribbon = floatArrayOf(234f, 123f, 243f, 75f, 280f, 31f, 340f, 31f, 352f, 31f, 365f, 34f, 374f, 38f, 340f, 45f, 320f, 60f, 308f, 84f, 300f, 98f, 293f, 115f, 288f, 133f)
    val fold = floatArrayOf(311f, 80f, 319f, 72f, 335f, 73f, 343f, 78f, 342f, 60f, 355f, 46f, 374f, 38f, 347f, 40f, 321f, 58f, 311f, 80f)
}

/** Draws one [TaliRig] pose. Holds the few paths that change shape, so a frame reuses them instead of making new ones. */
private class TaliBrush {
    var hat = false
    var skin = Navy
    var skinLight = Shine
    private val limb = Path()
    private val lips = Path()
    private val lid = Path()
    private val lash = Path()
    private val bookmark = Path()
    private val page = Path()
    private val bent = FloatArray(26)

    fun DrawScope.tali(rig: TaliRig) {
        val p = rig.pose
        withTransform({ scale(p[Tali.Zoom], p[Tali.Zoom], Offset(330f, 496f)) }) {
            shadow(p)
            if (rig.mood == MascotMood.Celebrate) confetti(rig)
            val sitting = p[Tali.Sit] >= 0.5f
            if (!sitting) {
                leg(p, 201f, 432f, 200f + p[Tali.FootLeftX], 468f + p[Tali.FootLeftY], left = true)
                leg(p, 314f, 446f, 316f + p[Tali.FootRightX], 474f + p[Tali.FootRightY], left = false)
            }
            withTransform({
                translate(p[Tali.BodyX], p[Tali.BodyY])
                rotate(p[Tali.Tilt], Offset(258f, 452f))
                scale(p[Tali.ScaleX], p[Tali.ScaleY], Offset(258f, 452f))
            }) {
                book(rig)
                // An arm reaching across the cover is in front of it; otherwise it comes out from behind.
                val across = p[Tali.HandLeftX] > 104f
                if (!across) leftArm(rig)
                drawPath(TaliParts.edge, Color(0xFF0A88E8))
                drawPath(TaliParts.face, Cover)
                drawPath(TaliParts.hinge, Sky)
                face(p)
                if (hat) winterHat(rig)
                if (rig.mood == MascotMood.Reading) story(rig)
                if (across) leftArm(rig)
                arm(438f, 352f, p[Tali.HandRightX], p[Tali.HandRightY], p[Tali.BendRight], p[Tali.WristRight])
                if (sitting) {
                    val grow = 0.5f + 0.5f * p[Tali.Sit]
                    val rock = 2f * sin(rig.time * 2.1f)
                    sole(156f, 452f, -14f + rock, grow)
                    sole(286f, 464f, 12f - rock, grow)
                }
            }
            extras(rig)
        }
    }

    private fun DrawScope.blob(x: Float, y: Float, width: Float, height: Float, turn: Float, color: Color) {
        withTransform({ translate(x, y); if (turn != 0f) rotate(turn, Offset.Zero) }) {
            drawOval(color, Offset(-width / 2f, -height / 2f), Size(width, height))
        }
    }

    private fun DrawScope.shadow(p: FloatArray) {
        val lift = (-min(0f, (p[Tali.FootLeftY] + p[Tali.FootRightY]) / 2f) / 100f).coerceIn(0f, 1f)
        val wide = 1f - 0.4f * lift
        withTransform({ translate(262f + p[Tali.BodyX], 490f); scale(wide, wide * 0.1f, Offset.Zero) }) {
            drawCircle(TaliParts.shadow, 165f, Offset.Zero, alpha = 1f - 0.55f * lift)
        }
    }

    /** The hip rides on the body while the foot stays on the ground, so the leg gives as Tali squashes. */
    private fun DrawScope.leg(p: FloatArray, hipX: Float, hipY: Float, footX: Float, footY: Float, left: Boolean) {
        val turn = radians(p[Tali.Tilt])
        val x = (hipX - 258f) * p[Tali.ScaleX]
        val y = (hipY - 452f) * p[Tali.ScaleY]
        drawLine(skin, Offset(258f + p[Tali.BodyX] + x * cos(turn) - y * sin(turn), 452f + p[Tali.BodyY] + x * sin(turn) + y * cos(turn)),
            Offset(footX, footY), Line27.width, StrokeCap.Round)
        val out = if (left) -1f else 1f
        withTransform({ translate(footX, footY); rotate(out * max(0f, 468f - footY) * 0.12f, Offset.Zero) }) {
            blob(out * 9.5f, 8f, 56f, 30f, 0f, skin)
            blob(out * 13f, 2f, 18f, 7f, 0f, skinLight)
        }
    }

    private fun DrawScope.sole(x: Float, y: Float, turn: Float, grow: Float) {
        withTransform({ translate(x, y); rotate(turn, Offset.Zero); scale(grow, grow, Offset.Zero) }) {
            blob(0f, 0f, 62f, 74f, 0f, skin)
            blob(-6f, -22f, 22f, 11f, -12f, skinLight)
        }
    }

    private fun DrawScope.arm(fromX: Float, fromY: Float, handX: Float, handY: Float, bend: Float, wrist: Float) {
        val dx = handX - fromX
        val dy = handY - fromY
        val length = max(1f, hypot(dx, dy))
        val elbowX = (fromX + handX) / 2f - dy / length * bend
        val elbowY = (fromY + handY) / 2f + dx / length * bend
        limb.rewind()
        limb.moveTo(fromX, fromY)
        limb.quadraticTo(elbowX, elbowY, handX, handY)
        drawPath(limb, skin, style = Line24)
        withTransform({ translate(handX, handY); rotate(atan2(handY - elbowY, handX - elbowX) * 180f / PI.toFloat() + wrist, Offset.Zero) }) {
            blob(3f, 0f, 32f, 30f, 0f, skin)
            blob(17f, -10f, 32f, 26f, -28f, skin)
            blob(13f, 13f, 28f, 23f, 40f, skin)
        }
    }

    private fun DrawScope.leftArm(rig: TaliRig) {
        val p = rig.pose
        if (rig.mood == MascotMood.Proud) trophy(rig, p[Tali.HandLeftX], p[Tali.HandLeftY])
        arm(106f, 350f, p[Tali.HandLeftX], p[Tali.HandLeftY], p[Tali.BendLeft], p[Tali.WristLeft])
    }

    /** A red winter hat on the top corner of the cover, its tip and pompom swinging a little as Tali moves. */
    private fun DrawScope.winterHat(rig: TaliRig) {
        val swing = 5f * sin(rig.time * 1.6f) + rig.pose[Tali.Tilt] * 0.6f
        withTransform({ translate(214f, 100f); rotate(11f, Offset.Zero) }) {
            withTransform({ rotate(swing, Offset(0f, -10f)) }) {
                drawPath(TaliParts.hatCone, HatRed)
                drawPath(TaliParts.hatShade, HatShade)
                drawCircle(HatFur, 21f, Offset(118f, -66f))
                drawCircle(HatFurShade, 9f, Offset(124f, -60f))
            }
            drawRoundRect(HatFur, Offset(-84f, -18f), Size(168f, 34f), CornerRadius(17f, 17f))
            drawRoundRect(HatFurShade, Offset(-78f, 4f), Size(156f, 8f), CornerRadius(4f, 4f))
        }
    }

    private fun DrawScope.book(rig: TaliRig) {
        drawPath(TaliParts.backRim, Color(0xFF0580DA))
        drawPath(TaliParts.backInner, Color(0xFF045898))
        drawPath(TaliParts.pages, Paper)
        drawPath(TaliParts.pagesSide, Color(0xFFFEEACA))
        drawPath(TaliParts.pagesEnd, Color(0xFFFFE2B4))
        drawPath(TaliParts.pageLines, PaperLine, style = Line4)
        drawPath(bent(TaliParts.fold, rig.ribbon), RibbonDark)
        drawPath(bent(TaliParts.ribbon, rig.ribbon), Ribbon)
        drawPath(TaliParts.spine, Color(0xFF0272C2))
        drawPath(TaliParts.spineLip, Sky, style = Line4)
        drawPath(TaliParts.bands, Sky, style = Line5)
    }

    /** Bends the bookmark more the further a point is from where it leaves the pages. */
    private fun bent(points: FloatArray, degrees: Float): Path {
        for (i in points.indices step 2) {
            val x = points[i] - 261f
            val y = points[i + 1] - 128f
            val turn = radians(degrees * (hypot(x, y) / 150f).coerceAtMost(1f))
            bent[i] = 261f + x * cos(turn) - y * sin(turn)
            bent[i + 1] = 128f + x * sin(turn) + y * cos(turn)
        }
        bookmark.rewind()
        bookmark.moveTo(bent[0], bent[1])
        var i = 2
        while (i + 5 < points.size) {
            bookmark.cubicTo(bent[i], bent[i + 1], bent[i + 2], bent[i + 3], bent[i + 4], bent[i + 5])
            i += 6
        }
        bookmark.close()
        return bookmark
    }

    private fun DrawScope.face(p: FloatArray) {
        withTransform({ translate(p[Tali.FaceX], p[Tali.FaceY]) }) {
            val glow = p[Tali.Cheek]
            blob(158f, 320f, 36f * glow, 26f * glow, 8f, Blush)
            blob(335f, 366f, 40f * glow, 26f * glow, 8f, Blush)
            eye(p, 193f, 279f)
            eye(p, 320f, 312f)
            withTransform({ translate(208f, 212f + p[Tali.BrowLeftY]); rotate(p[Tali.BrowLeftTurn], Offset.Zero) }) { drawPath(TaliParts.browLeft, Ink, style = Line10) }
            withTransform({ translate(345f, 250f + p[Tali.BrowRightY]); rotate(p[Tali.BrowRightTurn], Offset.Zero) }) { drawPath(TaliParts.browRight, Ink, style = Line10) }
            mouth(p)
        }
    }

    private fun DrawScope.eye(p: FloatArray, x: Float, y: Float) {
        val happy = p[Tali.HappyEyes].coerceIn(0f, 1f)
        if (happy >= 0.55f) {
            val grow = 0.8f + 0.2f * (happy - 0.55f) / 0.45f
            withTransform({ translate(x, y); scale(grow, grow, Offset.Zero) }) { drawPath(TaliParts.happyEye, Ink, style = Line13) }
            return
        }
        withTransform({ translate(x, y); scale(1f + happy * 0.2f, 1f - happy * 1.5f, Offset.Zero) }) {
            drawPath(TaliParts.eye, Ink)
            clipPath(TaliParts.eye) {
                val lookX = p[Tali.PupilX]
                val lookY = p[Tali.PupilY]
                blob(-lookX * 0.2f, 1.5f - lookY * 0.16f, 60f, 72f, 15f, Color(0xFFFEFBEF))
                blob(lookX, lookY, 40f, 52f, 8f, Ink)
                blob(lookX + 6f, lookY - 9f, 13f, 16f, 8f, Color.White)
                blob(lookX - 7f, lookY + 12f, 6f, 7f, 0f, Color(0x8CFFFFFF))
                val shut = p[Tali.Lid].coerceIn(0f, 1f)
                if (shut > 0.02f) {
                    val edge = mix(-44f, 20f, shut)
                    val sag = mix(-8f, 30f, shut)
                    lid.rewind()
                    lid.moveTo(-48f, -60f); lid.lineTo(48f, -60f); lid.lineTo(48f, edge)
                    lid.quadraticTo(3f, edge + sag, -44f, edge); lid.close()
                    lash.rewind()
                    lash.moveTo(-44f, edge); lash.quadraticTo(3f, edge + sag, 48f, edge)
                    withTransform({ rotate(13f, Offset.Zero) }) {
                        drawPath(lid, Color(0xFF2C90F0))
                        drawPath(lash, Ink, style = Line9)
                    }
                }
            }
        }
    }

    /** Two lips between two corners: the same shape smiles, frowns, laughs and yawns. */
    private fun DrawScope.mouth(p: FloatArray) {
        val w = p[Tali.MouthWidth]
        val top = p[Tali.LipTop]
        val bottom = max(p[Tali.LipBottom], top + 1.5f)
        lips.rewind()
        lips.moveTo(-w, 0f)
        lips.cubicTo(-w * 0.62f, top, w * 0.62f, top, w, 0f)
        lips.cubicTo(w * 0.75f, bottom, -w * 0.75f, bottom, -w, 0f)
        lips.close()
        withTransform({ translate(246f, 324f); rotate(11f, Offset.Zero) }) {
            drawPath(lips, Ink)
            val open = bottom - top
            if (open > 14f) clipPath(lips) { blob(0f, top * 0.25f + bottom * 0.75f - open * 0.06f, w * 1.3f, open * 0.62f, 0f, Color(0xFFFA6E7B)) }
            drawPath(lips, Ink, style = Line8)
        }
    }

    /** The little book Tali reads, with a page turning every few seconds. */
    private fun DrawScope.story(rig: TaliRig) {
        val grow = rig.pose[Tali.Prop].coerceIn(0f, 1.2f)
        withTransform({ translate(0f, 14f); scale(grow * 0.95f, grow * 0.9f, Offset(228f, 432f)) }) {
            drawPath(TaliParts.bookLeft, Color(0xFF6A35B8)); drawPath(TaliParts.bookLeft, Color(0xFF6A35B8), style = Line8)
            drawPath(TaliParts.bookRight, Ribbon); drawPath(TaliParts.bookRight, Ribbon, style = Line8)
            drawPath(TaliParts.pageLeft, Paper)
            drawPath(TaliParts.pageRight, Color(0xFFFFFBF0))
            drawPath(TaliParts.bookText, BookLine, style = Line4)
            val turned = (rig.moodTime % TaliRig.PageSeconds) / 0.7f
            if (turned < 1f && rig.moodTime > 1f) {
                val angle = ease(0f, 1f, turned) * PI.toFloat()
                val x = cos(angle) * 116f
                val lift = sin(angle) * 62f
                page.rewind()
                page.moveTo(222f, 366f)
                page.quadraticTo(222f + x * 0.5f, 348f - lift * 0.9f, 222f + x, 344f - lift)
                page.lineTo(222f + x, 420f - lift)
                page.quadraticTo(222f + x * 0.5f, 418f - lift * 0.9f, 222f, 436f)
                page.close()
                drawPath(page, Color(0xFFFFEFCF))
                drawPath(page, BookLine, style = Line3)
            }
        }
    }

    private fun DrawScope.trophy(rig: TaliRig, x: Float, y: Float) {
        val grow = rig.pose[Tali.Prop].coerceAtLeast(0f) * 1.45f
        withTransform({ translate(x - 10f, y - 40f); rotate(-8f + 4f * sin(rig.time * 2f), Offset.Zero); scale(grow, grow, Offset.Zero) }) {
            drawPath(TaliParts.handles, Color(0xFFF5B014), style = Line9)
            drawPath(TaliParts.stem, Color(0xFFE59A0C))
            drawPath(TaliParts.cup, Gold)
            drawPath(TaliParts.cupLight, Color(0xFFFFE073))
            drawPath(TaliParts.cupRim, Color(0xFFFFD94F))
            drawPath(TaliParts.base, Color(0xFFA85F22))
            drawPath(TaliParts.plate, Gold)
            withTransform({ translate(1f, -32f) }) { drawPath(TaliParts.star, Color(0xFFFFF6D8)) }
            for (i in 0 until 3) twinkle(TrophySparkX[i], TrophySparkY[i], (rig.time * 0.7f + i / 3f) % 1f, 1f, SparkleGold)
        }
    }

    private fun DrawScope.twinkle(x: Float, y: Float, phase: Float, large: Float, color: Color) {
        val grow = sin(phase * PI.toFloat()) * large
        withTransform({ translate(x, y); scale(grow, grow, Offset.Zero) }) { drawPath(TaliParts.sparkle, color) }
    }

    /** A burst from behind the book at the top of each big jump. */
    private fun DrawScope.confetti(rig: TaliRig) {
        val t = rig.beat(TaliRig.CelebrateSeconds) - 0.25f
        if (t < 0f || t > 2f) return
        val burst = (rig.moodTime / TaliRig.CelebrateSeconds).toInt()
        val alpha = 1f - ease(1.2f, 2f, t)
        for (i in 0 until 26) {
            val seed = burst * 26 + i
            val angle = -PI.toFloat() * (0.08f + 0.84f * taliHash(seed))
            val distance = (300f + 300f * taliHash(seed + 500)) * (1f - exp(-2.6f * t)) / 2f
            val color = ConfettiColors[i % ConfettiColors.size]
            withTransform({
                translate(262f + cos(angle) * distance * 1.15f, 250f + sin(angle) * distance * 1.1f + 170f * t * t)
                rotate((taliHash(seed + 9) * 6f + t * 7f * (taliHash(seed + 3) - 0.5f)) * 57.3f, Offset.Zero)
            }) {
                when (i % 4) {
                    0 -> drawPath(TaliParts.star, color, alpha)
                    1 -> drawCircle(color, 7f, Offset.Zero, alpha)
                    else -> { // Paper flutters: it thins as it turns edge-on.
                        val thin = 12f * max(0.15f, abs(cos(t * 9f + i)))
                        drawRect(color, Offset(-10f, -thin / 2f), Size(20f, thin), alpha)
                    }
                }
            }
        }
    }

    /** What floats around Tali: motion lines, thought dots, a moon with z's, a drop of sweat, sparkles. */
    private fun DrawScope.extras(rig: TaliRig) {
        val p = rig.pose
        val show = p[Tali.Prop].coerceIn(0f, 1.3f)
        if (show < 0.02f) return
        val now = rig.time
        val t = rig.moodTime
        when (rig.mood) {
            MascotMood.Welcome -> for (i in 0 until 3) {
                val angle = radians(-150f + i * 38f)
                val near = 44f + 5f * sin(now * 13f + i)
                val far = near + 17f * show
                val x = p[Tali.HandLeftX] + p[Tali.BodyX]
                val y = p[Tali.HandLeftY] - 8f
                drawLine(Color(0xFF4DB0FB), Offset(x + cos(angle) * near, y + sin(angle) * near), Offset(x + cos(angle) * far, y + sin(angle) * far),
                    8f, StrokeCap.Round, alpha = show.coerceAtMost(1f))
            }
            MascotMood.Thinking -> {
                val c = t % 3.6f
                for (i in 0 until 3) {
                    val grow = ((c - 0.25f - i * 0.3f) / 0.22f).coerceIn(0f, 1f) * (1f - ease(3.1f, 3.4f, c))
                    if (grow > 0f) drawCircle(DotColors[i], DotSize[i] * grow * (1f + 0.35f * sin(grow * PI.toFloat())), Offset(DotX[i], DotY[i] + if (i == 2) 3f * sin(now * 2f) else 0f))
                }
            }
            MascotMood.Sleepy -> {
                for (i in 0 until 3) {
                    val a = (now * 0.32f + i / 3f) % 1f
                    val grow = 0.55f + 0.95f * a
                    withTransform({
                        translate(150f - 30f * a + 14f * sin(a * 7f + i), 96f - 110f * a)
                        rotate(-14f + 10f * sin(a * 6f), Offset.Zero); scale(grow, grow, Offset.Zero)
                    }) { drawPath(TaliParts.zed, Color(0xFF1E9BF5), window(a, 0f, 1f, 0.18f) * show.coerceAtMost(1f), Line6) }
                }
                withTransform({ translate(62f, 62f); rotate(6f * sin(now * 0.9f), Offset.Zero); scale(1.1f * show, 1.1f * show, Offset.Zero) }) { drawPath(TaliParts.moon, Color(0xFFFFD35C)) }
            }
            MascotMood.Sad -> if (t > 0.35f && t < 1.75f) {
                val q = (t - 0.35f) / 1.4f
                val grow = ease(0f, 0.2f, q) * 1.15f
                withTransform({ translate(398f + p[Tali.BodyX], 178f + 70f * q * q); scale(grow, grow, Offset.Zero) }) { drawPath(TaliParts.drop, Droplet, 1f - ease(0.75f, 1f, q)) }
            }
            MascotMood.Celebrate -> for (i in 0 until 4) twinkle(SparkleX[i], SparkleY[i], (now * 0.9f + i / 4f) % 1f, 1.3f, SparkleColors[i])
            else -> Unit
        }
    }
}
