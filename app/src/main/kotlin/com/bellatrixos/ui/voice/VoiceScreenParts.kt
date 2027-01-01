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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.max as maxDp
import androidx.compose.ui.unit.min as minDp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.R
import com.bellatrixos.linux.Agent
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

@Composable
internal fun ImageViewer(
    path: String,
    onClose: () -> Unit,
) {
    val bitmap = rememberBitmap(path, 2000)
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.background)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClose)
            .pointerInput(Unit) {
                detectTransformGestures { _, move, zoom, _ ->
                    scale = (scale * zoom).coerceIn(1f, 6f)
                    pan = if (scale == 1f) Offset.Zero else pan + move
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        bitmap?.let {
            Image(it, null, Modifier.fillMaxSize().graphicsLayer { scaleX = scale; scaleY = scale; translationX = pan.x; translationY = pan.y }, contentScale = ContentScale.Fit)
        }
        BasicText(stringResource(R.string.voice_tap_close), Modifier.align(Alignment.BottomCenter).padding(16.dp), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small), )
    }
}

/** A picture file, decoded off the main thread at about [maxSide] pixels; from [cache] when it's there. */
@Composable
internal fun rememberBitmap(
    path: String,
    maxSide: Int,
    cache: MutableMap<String, ImageBitmap>? = null,
): ImageBitmap? {
    cache?.get(path)?.let { return it }
    // With the path it's for: a row given another picture doesn't show the one before while this one decodes.
    val decoded by produceState<Pair<String, ImageBitmap?>?>(null, path) {
        value = path to
            withContext(Dispatchers.IO) {
                runCatching {
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, bounds)
                    var sample = 1
                    while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxSide) sample *= 2
                    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
                }.getOrNull()
            }.also { if (it != null) cache?.put(path, it) }
    }
    return decoded?.takeIf { it.first == path }?.second
}

/** An icon in the top row that does something, [label] for screen readers. */
@Composable
internal fun TopIcon(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    onClick: () -> Unit,
) = Box(
    Modifier.size(44.dp).clip(LauncherStyle.shape(22.dp)).clickable(onClick = onClick),
    contentAlignment = Alignment.Center,
) { Image(icon, label, Modifier.size(24.dp), colorFilter = ColorFilter.tint(Palette.muted)) }

/** A small word in the top row that does something. */
@Composable
internal fun Chip(
    text: String,
    color: Color,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    onClick: () -> Unit,
) = BasicText(
    text,
    modifier.clip(LauncherStyle.shape(8.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 8.dp, vertical = 6.dp).graphicsLayer { alpha = if (enabled) 1f else 0.4f },
    style = Mono.copy(color = color, fontSize = TextSize.Small, textAlign = TextAlign.Center),
)

/** What Voice can't do without ([text]: no agent, no speech recognition), [action] to get it, and maybe [instead]. */
@Composable
internal fun Missing(
    modifier: Modifier,
    text: String,
    action: String,
    instead: Pair<String, () -> Unit>? = null,
    onAction: () -> Unit,
) = Column(modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
    Box(Modifier.size(56.dp), contentAlignment = Alignment.Center) { VoiceIcon(Palette.muted) }
    BasicText(
        text,
        Modifier.widthIn(max = 420.dp),
        style = Mono.copy(color = Palette.foreground, textAlign = TextAlign.Center),
    )
    Row {
        BracketAction(action, Palette.accent, onClick = onAction)
        instead?.let { (label, go) -> BracketAction(label, Palette.muted, onClick = go) }
    }
}

/** One line of the conversation. */
@Composable
internal fun Message(
    e: VoiceSession.Entry,
    bitmaps: MutableMap<String, ImageBitmap>,
    onImage: (String) -> Unit,
) {
    when (e.who) {
        "you" ->
            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.CenterEnd) {
                BasicText(
                    e.text,
                    Modifier.widthIn(max = 300.dp).clip(LauncherStyle.shape(14.dp)).background(Palette.surface).padding(horizontal = 12.dp, vertical = 8.dp),
                    style = Mono.copy(color = Palette.foreground),
                )
            }
        "note" -> BasicText("· " + e.text, Modifier.fillMaxWidth(), style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
        "image" -> {
            val file = e.text.substringBefore('|')
            val name = e.text.substringAfterLast('|').substringAfterLast('/')
            val bitmap = rememberBitmap(file, 600, bitmaps)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Box(Modifier.fillMaxWidth().heightIn(max = 260.dp).clip(LauncherStyle.shape(10.dp)).background(Palette.surface).clickable { onImage(file) }) {
                    bitmap?.let { Image(it, name, Modifier.fillMaxWidth().heightIn(max = 260.dp), contentScale = ContentScale.Fit) }
                        ?: Spacer(Modifier.height(120.dp))
                }
                BasicText(name, style = Mono.copy(color = Palette.muted, fontSize = TextSize.Small))
            }
        }
        else -> BasicText(e.text.ifBlank { "…" }, Modifier.fillMaxWidth(), style = Mono.copy(color = Palette.foreground, fontSize = TextSize.Item))
    }
}

/** The conversation, newest at the bottom beside the orb; [items] is read by the list alone. */
@Composable
internal fun VoiceTranscript(
    list: Dp,
    left: Dp,
    wide: Boolean,
    orb: Dp,
    unit: Dp,
    items: () -> List<VoiceSession.Entry>,
    bitmaps: MutableMap<String, ImageBitmap>,
    onView: (String) -> Unit,
) {
    Box(Modifier.fillMaxSize()) {
    LazyColumn(
        Modifier
            .fillMaxHeight()
            .padding(top = if (wide) 0.dp else unit)
            .then(if (wide) Modifier.offset(x = left + orb + 16.dp) else Modifier.align(Alignment.TopCenter))
            .width(list),
        reverseLayout = true,
        // At the bottom, by the controls, while it's short.
        verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.Bottom),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
    ) {
        val entries = items()
        items(entries.size) { i -> Message(entries[i], bitmaps, onView) }
    }
    }
}

/** Who Voice talks to; with more than one agent a tap opens the picker. [picking] lives here, only the picker reads it. */
@Composable
internal fun VoiceAgentPicker(
    session: VoiceSession,
    installing: Agent?,
    linux: LinuxState,
    speech: Speech,
    speaker: Speaker,
    runtime: Runtime,
) {
    var picking by remember { mutableStateOf(false) }
    // With Linux there, every agent Voice talks to: picking one that isn't installed installs it.
    val options = if (linux == LinuxState.Installed) session.linked else session.voiceAgents
    val installed = session.voiceAgents
    val many = options.size > 1
    val name = (installing ?: session.agent)?.name ?: stringResource(R.string.activity_voice)
    val pickable = many && !session.busy && !speech.listening
    BasicText(
        if (many) "$name ▾" else name,
        Modifier
            .clip(LauncherStyle.shape(8.dp))
            .clickable(enabled = pickable) { picking = true }
            .padding(horizontal = 8.dp, vertical = 6.dp)
            .graphicsLayer { alpha = if (pickable || !many) 1f else 0.5f },
        style = Mono.copy(color = Palette.accent, fontSize = TextSize.Title),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    if (picking) {
        val install = stringResource(R.string.agents_install)
        val installingNow = stringResource(R.string.linux_job_installing) + "…"
        ChoicePopup(
            options = options,
            selected = installing ?: session.agent,
            position = BelowAnchorStart,
            onDismiss = { picking = false },
            onPick = {
                speaker.stop()
                if (it in installed) {
                    session.switchTo(it)
                } else {
                    speech.cancel()
                    session.install(it)
                }
            },
            label = { it.name },
            minWidth = 160.dp,
            sublabel = { agent ->
                when {
                    agent in installed -> null
                    runtime.agents.states[agent.bin] is JobState.Working -> installingNow
                    else -> install
                }
            },
        )
    }
}
