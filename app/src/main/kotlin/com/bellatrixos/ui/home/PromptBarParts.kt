package com.bellatrixos.ui.home
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onInterceptKeyBeforeSoftKeyboard
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.layout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.window.PopupPositionProvider
import com.bellatrixos.R
import com.bellatrixos.Runtime
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.agentInvocation
import kotlinx.coroutines.flow.collectLatest
import androidx.compose.foundation.gestures.detectTapGestures
import com.bellatrixos.system.hasPermission
import com.bellatrixos.ui.ChoicePopup
import com.bellatrixos.ui.EdgeGap
import com.bellatrixos.ui.Glyph
import com.bellatrixos.ui.HomeGap
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.glassBackground
import com.bellatrixos.ui.Symbol
import com.bellatrixos.ui.TextSize
import com.bellatrixos.ui.keyActivated
import com.bellatrixos.ui.tile
import com.bellatrixos.ui.voice.Speech
import com.bellatrixos.widgets.WidgetEngine
import com.bellatrixos.widgets.drawerPanel
import com.bellatrixos.widgets.panelInstance
import com.bellatrixos.widgets.WidgetEngine.Companion.TASKBAR_BAR
import com.bellatrixos.widgets.runtime.enterHint
import com.bellatrixos.widgets.runtime.submit
import com.bellatrixos.widgets.runtime.onKey
import com.bellatrixos.openVoice
import com.bellatrixos.showCodingAgents
import com.bellatrixos.showLinuxSettings
import com.bellatrixos.terminal

/**
 * Tap to dictate, or hold to talk and release to send. Nothing starts until the press
 * is clearly one or the other: a swipe that only passes over the button (Back from
 * the screen edge, a page swipe) moves away first and is left alone.
 * Sliding well off the button while holding cancels, like voice messages in chat apps.
 * Keys tap it, ringed while they're on it.
 */
@Composable
internal fun MicButton(
    listening: Boolean,
    /** A tap opens the voice screen: the sound bars rather than the microphone. */
    voice: Boolean,
    onTap: () -> Unit,
    onHold: () -> Unit,
    onRelease: () -> Unit,
    onCancel: () -> Unit,
) {
    val tap by rememberUpdatedState(onTap)
    val hold by rememberUpdatedState(onHold)
    val release by rememberUpdatedState(onRelease)
    val cancel by rememberUpdatedState(onCancel)
    Box(
        Modifier
            .size(PromptBarHeight)
            .background(if (listening) Palette.red else Color.Transparent)
            .keyActivated({ tap() }, null, ring = true)
            .pointerInput(Unit) {
                val slop = 64.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    // true: released in time (a tap). false: moved, or taken by another gesture. null: still held.
                    val early =
                        withTimeoutOrNull<Boolean>(HOLD_MILLIS) {
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: return@withTimeoutOrNull false
                                if (change.isConsumed) return@withTimeoutOrNull false
                                if (!change.pressed) return@withTimeoutOrNull true
                                if ((change.position - down.position).getDistance() > viewConfiguration.touchSlop) return@withTimeoutOrNull false
                            }
                            @Suppress("UNREACHABLE_CODE")
                            false
                        }
                    when (early) {
                        true -> tap()
                        false -> return@awaitEachGesture
                        null -> {
                            hold()
                            var cancelled = false
                            while (true) {
                                val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                                change.consume()
                                if (!change.pressed) {
                                    if (!cancelled) release()
                                    break
                                }
                                val p = change.position
                                val outside = p.x < -slop || p.y < -slop || p.x > size.width + slop || p.y > size.height + slop
                                if (outside && !cancelled) {
                                    cancelled = true
                                    cancel()
                                }
                            }
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) { if (voice && !listening) VoiceIcon(Palette.foreground) else MicIcon(if (listening) Palette.background else Palette.foreground) }
}

/** Sound bars, the voice screen's icon, on the same grid as [MicIcon]: what the mic shows when a tap talks to an agent. */
@Composable
internal fun VoiceIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        // x and half-height of each bar, as in art/icons/voice.svg.
        for ((x, h) in listOf(4.5f to 2f, 8.25f to 5f, 12f to 8.5f, 15.75f to 5f, 19.5f to 2f)) {
            drawLine(color, androidx.compose.ui.geometry.Offset(x * u, (12f - h) * u), androidx.compose.ui.geometry.Offset(x * u, (12f + h) * u), 2.4f * u, StrokeCap.Round)
        }
    }
}

/** A microphone drawn on a 24-unit grid, like the home screen's other icons. */
@Composable
internal fun MicIcon(color: Color) {
    Canvas(Modifier.size(22.dp)) {
        val u = size.width / 24f
        val stroke = Stroke(2 * u, cap = StrokeCap.Round)
        drawRoundRect(
            color,
            topLeft = androidx.compose.ui.geometry.Offset(9f * u, 2f * u),
            size = androidx.compose.ui.geometry.Size(6f * u, 12f * u),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(3f * u),
            style = stroke,
        )
        drawArc(
            color,
            startAngle = 0f,
            sweepAngle = 180f,
            useCenter = false,
            topLeft = androidx.compose.ui.geometry.Offset(5f * u, 7f * u),
            size = androidx.compose.ui.geometry.Size(14f * u, 11f * u),
            style = stroke,
        )
        drawPath(
            Path().apply {
                moveTo(12f * u, 18f * u)
                lineTo(12f * u, 22f * u)
                moveTo(8f * u, 22f * u)
                lineTo(16f * u, 22f * u)
            },
            color,
            style = stroke,
        )
    }
}

/** The agent's name at the start of the bar; tapping it lists the installed agents to send prompts to ([AgentsMenu]). */
@Composable
internal fun AgentName(
    runtime: Runtime,
    open: Boolean,
    onToggle: () -> Unit,
    onManage: () -> Unit,
) {
    val agent = runtime.agents.default
    Row(
        Modifier
            .clickable { if (agent == null) onManage() else onToggle() }
            .padding(start = 10.dp, end = 8.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BasicText(agent?.bin ?: stringResource(R.string.prompt_agent), style = Mono.copy(color = if (agent == null) Palette.muted else Palette.accent))
        Symbol(if (open) Glyph.ChevronUp else Glyph.ChevronDown, Palette.muted, Modifier.padding(start = 4.dp))
    }
}

/** The installed agents, to pick the one prompts go to, above the bar it's held next to and lined up with its start. */
@Composable
internal fun AgentsMenu(
    runtime: Runtime,
    onDismiss: () -> Unit,
    onManage: () -> Unit,
) {
    val store = runtime.agents
    // As far above the bar as the drawer's menus are above an app.
    val gap = with(LocalDensity.current) { 8.dp.roundToPx() }
    ChoicePopup(
        store.installed,
        store.installed.firstOrNull { it.bin == store.default?.bin },
        remember(gap) { AboveAnchor(gap) },
        onDismiss = onDismiss,
        onPick = store::choose,
        label = { it.name },
        minWidth = 200.dp,
        sublabel = { it.bin },
    ) {
        Box(Modifier.fillMaxWidth().padding(vertical = 4.dp).height(1.dp).background(Palette.border))
        Box(
            Modifier
                .fillMaxWidth()
                .clickable {
                    onDismiss()
                    onManage()
                }.padding(horizontal = 10.dp, vertical = 10.dp),
        ) { BasicText(stringResource(R.string.prompt_manage_agents), style = Mono.copy(color = Palette.muted)) }
    }
}

/** Opens a popup [gap] pixels above its anchor, lined up with its start and kept on screen: the bar sits at the bottom. */
internal class AboveAnchor(
    private val gap: Int,
) : PopupPositionProvider {
    override fun calculatePosition(
        anchorBounds: IntRect,
        windowSize: IntSize,
        layoutDirection: LayoutDirection,
        popupContentSize: IntSize,
    ) = IntOffset(
        anchorBounds.left.coerceAtMost(windowSize.width - popupContentSize.width).coerceAtLeast(0),
        (anchorBounds.top - popupContentSize.height - gap).coerceAtLeast(0),
    )
}

/**
 * Whether the mic opens the voice screen for [agent]. Asking means package manager calls, so it's kept between
 * keystrokes, and asked again on each return: a recognizer may have been installed or picked meanwhile.
 */
@Composable
internal fun rememberOpensVoice(
    runtime: Runtime,
    agent: Agent?,
    linux: Boolean,
): Boolean {
    var resumes by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) {
        resumes++
        onPauseOrDispose {}
    }
    return remember(agent, linux, resumes) { linux && runtime.voice.opensFor(agent) }
}
