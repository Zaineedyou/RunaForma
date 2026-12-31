package com.bellatrixos.ui.voice

import android.Manifest
import android.content.Intent
import android.graphics.BitmapFactory
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.max as maxDp
import androidx.compose.ui.unit.min as minDp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.R
import com.bellatrixos.linux.LinuxState
import com.bellatrixos.linux.JobState
import com.bellatrixos.Runtime
import com.bellatrixos.voice.VoiceSession
import com.bellatrixos.voice.VoiceSession.Phase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin
import kotlin.math.min
import com.bellatrixos.system.hasPermission
import com.bellatrixos.ui.BelowAnchorStart
import com.bellatrixos.ui.BracketAction
import com.bellatrixos.ui.ChoicePopup
import com.bellatrixos.ui.CodeBlock
import com.bellatrixos.ui.DialogFrame
import com.bellatrixos.ui.Icons
import com.bellatrixos.ui.JobLog
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.TextSize
import com.bellatrixos.ui.card
import com.bellatrixos.ui.home.MicIcon
import com.bellatrixos.ui.home.VoiceIcon

/** The talking orb: blob outline, glow and hue-shifted layers. */
private class OrbLoops(
    val turn: State<Float>,
    val breath: State<Float>,
    val ripple: State<Float>,
    val drift: State<Float>,
)

@Composable
private fun orbLoops(): OrbLoops {
    val loop = rememberInfiniteTransition(label = "orb")
    return OrbLoops(
        loop.animateFloat(0f, 360f, infiniteRepeatable(tween(1400, easing = LinearEasing)), label = "turn"),
        loop.animateFloat(0f, 1f, infiniteRepeatable(tween(1600, easing = FastOutSlowInEasing), RepeatMode.Reverse), label = "breath"),
        loop.animateFloat(0f, 1f, infiniteRepeatable(tween(2400, easing = LinearEasing)), label = "ripple"),
        // One full turn in radians: the blobs' waves move at whole multiples of it, so the loop has no seam.
        loop.animateFloat(0f, 2f * PI.toFloat(), infiniteRepeatable(tween(7000, easing = LinearEasing)), label = "drift"),
    )
}

/** [c] turned round the colour wheel by [degrees]; a grey stays grey. */
private fun hue(c: Color, degrees: Float): Color {
    val hsv = FloatArray(3)
    android.graphics.Color.colorToHSV(c.toArgb(), hsv)
    hsv[0] = (hsv[0] + degrees + 360f) % 360f
    return Color(android.graphics.Color.HSVToColor(hsv)).copy(alpha = c.alpha)
}

/** The points round a blob's edge, and their angles' cosines and sines: the same each frame, so worked out once. */
private const val BLOB_POINTS = 96
private val blobAngle = FloatArray(BLOB_POINTS) { it * 2f * PI.toFloat() / BLOB_POINTS }
private val blobCos = FloatArray(BLOB_POINTS) { cos(blobAngle[it]) }
private val blobSin = FloatArray(BLOB_POINTS) { sin(blobAngle[it]) }

/** A circle of radius [r] round [c] whose edge rolls in two waves of [a] (a share of r), [k1] and [k2] crests round it. */
private fun Path.blob(c: Offset, r: Float, a: Float, k1: Int, p1: Float, k2: Int, p2: Float) {
    reset()
    for (i in 0 until BLOB_POINTS) {
        val t = blobAngle[i]
        val d = r * (1f + a * (0.6f * sin(k1 * t + p1) + 0.4f * sin(k2 * t - p2)))
        val x = c.x + d * blobCos[i]
        val y = c.y + d * blobSin[i]
        if (i == 0) moveTo(x, y) else lineTo(x, y)
    }
    close()
}

/** What's happening, as a shape: it follows your voice while listening, breathes while speaking, and is ringed while working. */
@Composable
internal fun Orb(
    session: VoiceSession,
    speech: Speech,
    speaking: Boolean,
    pressed: Boolean,
    modifier: Modifier,
) {
    val yellow = Palette.named("yellow") ?: Palette.accent
    val waiting = session.approvals.isNotEmpty()
    val color by animateColorAsState(
        when {
            speech.listening -> Palette.green
            waiting -> Palette.red
            // The theme's accent, unless it's the red of waiting for an OK or the green of listening.
            speaking -> Palette.accent.takeIf { it != Palette.red && it != Palette.green } ?: Palette.named("blue") ?: Palette.accent
            session.busy -> yellow
            else -> Palette.muted
        },
        tween(300),
        label = "color",
    )
    // The mic's level changes many times a second: it's followed here and read only as the orb is drawn,
    // so listening doesn't compose the orb again for each one.
    val speakingNow by rememberUpdatedState(speaking)
    val sizeNow = {
        when {
            speech.listening -> 0.84f + 0.16f * speech.level
            speakingNow -> 0.86f
            session.approvals.isNotEmpty() -> 0.8f
            session.busy -> 0.74f
            else -> 0.7f
        }
    }
    val size = remember { Animatable(sizeNow()) }
    val level = remember { Animatable(0f) }
    LaunchedEffect(session, speech) {
        launch { snapshotFlow(sizeNow).collect { launch { size.animateTo(it, spring(dampingRatio = 0.6f, stiffness = Spring.StiffnessMediumLow)) } } }
        snapshotFlow { if (speech.listening) speech.level else 0f }
            .collect { launch { level.animateTo(it, spring(stiffness = Spring.StiffnessMediumLow)) } }
    }
    val working = session.busy && !waiting
    val active = speech.listening || speaking || session.busy || waiting
    // Idle it's a hollow ring; anything going on fills it.
    val fill by animateFloatAsState(if (active) 1f else 0f, tween(450), label = "fill")
    // How much its edge moves: livelier listening and speaking, calm while it works or waits, still when idle.
    val wobble by animateFloatAsState(
        when {
            speech.listening -> 0.03f
            speaking -> 0.035f
            waiting || session.busy -> 0.02f
            else -> 0f
        },
        tween(600),
        label = "wobble",
    )
    // A finger on it: it gives a little and lights up at once, before the tap does anything.
    val press by animateFloatAsState(if (pressed) 1f else 0f, spring(dampingRatio = 0.55f, stiffness = Spring.StiffnessMedium), label = "press")
    // Only while one is drawn: idle, they'd wake the screen every frame for nothing.
    val loops = if (working || speaking || waiting || speech.listening) orbLoops() else null
    val shape = remember { Path() }
    Canvas(modifier.graphicsLayer { scaleX = size.value * (1f - 0.07f * press); scaleY = size.value * (1f - 0.07f * press) }) {
        val loud = level.value
        val turn = loops?.turn?.value ?: 0f
        val breath = loops?.breath?.value ?: 0f
        val ripple = loops?.ripple?.value ?: 0f
        val drift = loops?.drift?.value ?: 0f
        val fill = max(fill, 0.45f * press)
        val c = Offset(this.size.width / 2, this.size.height / 2)
        val r = min(this.size.width, this.size.height) / 2 - 10.dp.toPx()
        // Squeezed smaller than its margin (a short window, the keyboard up) there's nothing to draw, and a radial gradient of radius ≤ 0 throws.
        if (r <= 0f) return@Canvas
        val swell = if (speaking || waiting) breath else 0f
        val core = r * 0.72f * (1f + 0.035f * swell)
        val warm = hue(color, -32f)
        val cool = hue(color, 32f)
        // A soft light around it in its colours, brighter as it speaks or listens louder.
        val glow = 0.06f + fill * (0.14f + 0.10f * swell + 0.16f * loud) + 0.10f * press
        drawCircle(
            Brush.radialGradient(0f to color.copy(alpha = glow), 0.5f to lerp(color, cool, 0.5f).copy(alpha = glow), 1f to Color.Transparent, center = c, radius = r),
            r, c,
        )
        // Listening: rings leave the core and fade, stronger the louder you are.
        if (speech.listening) {
            for (k in 0..1) {
                val p = (ripple + k * 0.5f) % 1f
                val a = (1f - p) * (1f - p) * (0.25f + 0.55f * loud)
                drawCircle(color.copy(alpha = a), core + (r - core) * p, c, style = Stroke(1.5.dp.toPx()))
            }
        }
        if (fill > 0f) {
            // Behind the core, two softer blobs a little round the colour wheel either way, rolling against each
            // other and out past its edge: the core never quite sits still in its own light.
            val a = wobble + 0.04f * loud
            shape.blob(c, core * (1f + 0.6f * a), a * 1.4f, 2, drift * 2f, 3, drift)
            drawPath(shape, Brush.radialGradient(listOf(warm, warm.copy(alpha = 0f)), c, core * 1.15f), alpha = 0.55f * fill)
            shape.blob(c, core * (1f + 0.4f * a), a * 1.4f, 3, -drift, 2, drift * 3f)
            drawPath(shape, Brush.radialGradient(listOf(cool, cool.copy(alpha = 0f)), c, core * 1.15f), alpha = 0.55f * fill)
            // The core itself: lit from the top left, deeper towards the bottom right, its edge rolling gently.
            shape.blob(c, core, a, 3, drift * 2f, 5, drift)
            drawPath(
                shape,
                Brush.linearGradient(
                    listOf(lerp(warm, Color.White, 0.3f), color, lerp(cool, Color.Black, 0.25f)),
                    Offset(c.x - core * 0.7f, c.y - core), Offset(c.x + core * 0.7f, c.y + core),
                ),
                alpha = fill,
            )
            // A sheen near the top, like light on glass, and a fine bright rim.
            // The blob filled with the sheen, not a clip to it: a clip to a path isn't anti-aliased on every GPU.
            val spot = Offset(c.x - core * 0.3f, c.y - core * 0.45f)
            drawPath(shape, Brush.radialGradient(listOf(Color.White.copy(alpha = 0.24f), Color.White.copy(alpha = 0f)), spot, core * 0.9f), alpha = fill)
            drawPath(shape, Color.White.copy(alpha = 0.14f), alpha = fill, style = Stroke(1.dp.toPx()))
        }
        // Idle: a hollow ring, lit from the top like the core.
        if (fill < 1f) {
            drawCircle(color.copy(alpha = 0.05f * (1f - fill)), core, c)
            drawCircle(
                Brush.linearGradient(listOf(lerp(color, Color.White, 0.25f), color.copy(alpha = 0.45f)), Offset(c.x, c.y - core), Offset(c.x, c.y + core)),
                core, c, alpha = 1f - fill, style = Stroke(1.5.dp.toPx()),
            )
        }
        // Working: one comet circling just outside, its tail fading away.
        if (working) {
            val ring = r * 0.9f
            rotate(turn, c) {
                drawArc(
                    // Starts past 0°, so the tail's round cap sits in the clear part, not where the sweep wraps to yellow.
                    Brush.sweepGradient(0f to yellow.copy(alpha = 0f), 0.04f to yellow.copy(alpha = 0f), 0.72f to yellow, 0.75f to yellow, center = c),
                    15f, 255f, false, Offset(c.x - ring, c.y - ring), Size(ring * 2, ring * 2),
                    style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round),
                )
            }
        }
    }
}
