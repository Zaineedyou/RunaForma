package com.bellatrixos.ui.home
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableIntStateOf
import android.app.WallpaperManager
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withTimeoutOrNull
import com.bellatrixos.widgets.OwlBars
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.Folder
import com.bellatrixos.widgets.HomeItem
import com.bellatrixos.widgets.Screen
import com.bellatrixos.widgets.Shortcut
import com.bellatrixos.widgets.WidgetItem
import com.bellatrixos.widgets.WidgetSpec
import com.bellatrixos.widgets.app
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imeAnimationTarget
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.foundation.layout.systemBarsIgnoringVisibility
import androidx.compose.foundation.layout.systemBars
import com.bellatrixos.theme.Style
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.res.stringResource
import com.bellatrixos.R
import com.bellatrixos.Runtime
import com.bellatrixos.linux.LinuxState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.offset
import com.bellatrixos.widgets.render.LocalHomeTiles
import com.bellatrixos.widgets.editWidgetCommand
import com.bellatrixos.widgets.fixDependenciesCommand
import com.bellatrixos.widgets.newOwlCommand
import com.bellatrixos.ui.BracketAction
import com.bellatrixos.ui.EdgeGap
import com.bellatrixos.ui.ExtraKeys
import com.bellatrixos.ui.ExtraKeysHeight
import com.bellatrixos.ui.HomeGap
import com.bellatrixos.ui.KeyboardSink
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.MenuItems
import com.bellatrixos.ui.Mono
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.TextSize
import com.bellatrixos.ui.extraKeysWanted
import com.bellatrixos.ui.frame
import com.bellatrixos.ui.passesKeys
import com.bellatrixos.ui.keyActivated
import com.bellatrixos.widgets.installDependencies
import com.bellatrixos.widgets.itemsOn
import com.bellatrixos.widgets.moveToFreePage
import com.bellatrixos.widgets.moveToPage
import com.bellatrixos.widgets.placedOnPhone
import com.bellatrixos.widgets.removeWidget
import com.bellatrixos.widgets.show
import com.bellatrixos.widgets.waitsForLinux
import com.bellatrixos.widgets.runtime.loaded
import com.bellatrixos.widgets.runtime.holdsHome
import com.bellatrixos.edit
import com.bellatrixos.openInWindow
import com.bellatrixos.showCodingAgents
import com.bellatrixos.showLinuxSettings
import com.bellatrixos.showNativeSettings
import com.bellatrixos.open
import com.bellatrixos.shortcutIcon
import com.bellatrixos.shortcutLabel
import com.bellatrixos.hasDot

/**
 * An invitation on RunaForma's one empty home page to have [agent] build a widget, or to take one from the store.
 */
@Composable
internal fun PageInvite(
    title: String,
    text: String,
    agent: String?,
    onBrowse: () -> Unit,
    onCreate: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 360.dp)
                .frame(1.dp, Palette.border, Palette.card)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BasicText(title, style = Mono.copy(color = Palette.accent))
            // The theme's own text color: muted is too faint on some themes' card.
            BasicText(text, style = Mono)
            // Pulled left by the buttons' own padding, so the first bracket lines up with the text.
            Column(Modifier.offset(x = (-8).dp)) {
                BracketAction(createWithLabel(agent), Palette.accent, onClick = onCreate)
                BracketAction(stringResource(R.string.home_browse_store), Palette.accent, onClick = onBrowse)
            }
        }
    }
}

/** "create with claude code", or with an agent while none is the default. */
@Composable
internal fun createWithLabel(agent: String?): String =
    agent?.let { stringResource(R.string.home_create_with, it.lowercase()) } ?: stringResource(R.string.home_create_with_an_agent)

/** RunaForma home is hard-coded to one page: no empty feed page, no second tile page, no face page. */
@Suppress("UNUSED_PARAMETER")
internal fun pagerPages(
    pages: List<Int>,
    lastEmpty: Boolean,
    emptyPageLeft: Boolean,
    emptyPageRight: Boolean,
): List<Int> = listOf(1)

/** Home always opens on its one page, whatever an old style or layout says. */
@Suppress("UNUSED_PARAMETER")
internal fun homePageIn(
    pages: List<Int>,
    wanted: Int,
): Int = 1

/**
 * The pager's slots. RunaForma always passes one page and [per] 1, so this is the one home page; the old paired and
 * full-page branches stay only for callers from before the single hard-coded page.
 */
internal fun slotsOf(
    pages: List<Int>,
    per: Int,
    full: (Int) -> Boolean,
): List<List<Int>> {
    if (per == 1) return pages.map { listOf(it) }
    val slots = ArrayList<List<Int>>()
    var i = 0
    while (i < pages.size) {
        val page = pages[i]
        val next = pages.getOrNull(i + 1)
        slots +=
            when {
                full(page) -> listOf(page)
                next == null -> listOf(page, page + 1)
                full(next) -> listOf(page)
                else -> listOf(page, next).also { i++ }
            }
        i++
    }
    return slots
}

/**
 * Where the strip and the bar stand across at pager [position], in screen widths. With one home page [full] is all
 * false and this stays 0, so the native strip and bar never slide away; the old face-page branches remain for old callers.
 */
internal fun barShift(
    full: List<Boolean>,
    position: Float,
): Float {
    val left = kotlin.math.floor(position).toInt()
    val f = position - left
    val leftFull = full.getOrElse(left) { false }
    val rightFull = full.getOrElse(left + 1) { leftFull }
    return when {
        !leftFull && !rightFull -> 0f
        // Going right from a tile page: the bar leaves to the left with it.
        !leftFull -> -f
        // Coming from a face on the left: the bar comes in from the right with the tile page.
        !rightFull -> 1f - f
        else -> 1f
    }
}

/** A tile on home: a widget, a pinned app or a folder, [selected] for editing, at [placed]. */
@Composable
internal fun HomeTile(
    item: HomeItem,
    placed: Modifier,
    selected: Boolean,
    runtime: Runtime,
    state: LauncherState,
    arrange: Arrange,
    /** As homeTurned(): cells are shown on their side. */
    turned: Boolean,
    linuxState: LinuxPhase,
) {
    val engine = runtime.widgets
    val terminals = runtime.terminals
    val density = LocalDensity.current
    val open: () -> Unit =
        when (item) {
            is WidgetItem -> { -> engine.tap(item.spec) }
            // Opening an app from a folder closes the folder, like Android.
            is Shortcut -> { ->
                arrange.folder = null
                runtime.open(item)
            }
            is Folder -> { -> arrange.folder = item.key }
        }
    // Keys reach a tile as a finger does: Enter opens it, and Menu or holding Enter selects it, as a long press.
    // What takes taps in a widget is inside it, Right away; Enter goes there too on one with no tap of its own.
    // It shows as the tile's own focus.
    var keyed by remember(item.key) { mutableStateOf(false) }
    val inside = remember(item.key) { FocusRequester() }
    val keyOpen: () -> Unit = if (item is WidgetItem && item.spec.program?.onTap == null) { { inside.requestFocus() } } else open
    // Keys on a tile as it's removed, or as its page goes, go to the first tile of the page that shows.
    val tile = placed.passesKeys(state.homeEntry).keyActivated(keyOpen, { state.editing = item.key }, inside) { keyed = it.hasFocus }
    val highlighted = selected || keyed
    when (item) {
        is WidgetItem -> {
            // Whose terminal has the keyboard: the tile gives up what the keyboard covers once the lift is spent.
            val instance = engine.instance(item.spec)
            val typing = instance != null && terminals.typingIn(instance)
            WidgetTile(
                spec = item.spec,
                instance = engine.instance(item.spec),
                // Faces are ordinary tiles on the one page, so they use their own cell like any widget.
                cells = engine.layout.cell(item.key)?.let { it.w to it.h }?.let { (w, h) -> if (turned) h to w else w to h },
                // Accent like Hyprland's active border: only while one of its terminals has the keyboard.
                focused = highlighted || typing,
                keyboard = 0f,
                modifier =
                    if (typing) {
                        tile
                            .onGloballyPositioned { terminals.tile = it.boundsInWindow().translate(0f, terminals.lift) }
                            .padding(bottom = with(density) { terminals.cut.toDp() })
                    } else {
                        tile
                    },
                onTap = open,
                needs = engine.missing[item.spec.file.name].orEmpty(),
                install = engine.installs[item.spec.file.name],
                onInstall = { engine.installDependencies(item.spec) },
                waitsForLinux = if (engine.waitsForLinux(item.spec)) linuxState else null,
                onInstallLinux = { runtime.showLinuxSettings() },
                onFix = { log -> state.withAgent(runtime, "Fix ${item.spec.name}") { fixDependenciesCommand(it, item.spec, log) } },
            )
        }
        is Shortcut ->
            ShortcutTile(
                shortcut = item,
                label = runtime.shortcutLabel(item),
                icon = runtime.shortcutIcon(item, LauncherStyle.monochromeIcons),
                focused = highlighted,
                modifier = tile,
                onTap = open,
                paused = runtime.androidApps.paused(item.profile),
                clone = runtime.androidApps.cloned(item.profile),
                dot = runtime.hasDot(item),
            )
        is Folder ->
            FolderTile(
                folder = item,
                icons = item.apps.take(4).map { runtime.shortcutIcon(it, LauncherStyle.monochromeIcons) },
                labels = item.apps.take(4).map { runtime.shortcutLabel(it) },
                focused = highlighted,
                modifier = tile,
                onTap = open,
                dot = item.apps.any(runtime::hasDot),
            )
    }
}

/** What home and its bar show of Linux: [LinuxState] without an install's progress and log, which change with every line it logs. */
enum class LinuxPhase {
    Checking,
    Installing,
    Installed,

    /** Not installed, failed or being removed. */
    Absent,
}

/** Linux's [LinuxPhase], recomposing the caller only when that changes. */
@Composable
fun linuxPhase(runtime: Runtime): LinuxPhase {
    val bootstrap = runtime.bootstrap
    val phases = remember(bootstrap) { bootstrap.state.phases() }
    val initial = remember(bootstrap) { linuxPhase(bootstrap.state.value) }
    return phases.collectAsState(initial).value
}

/** These states' phases, each once until it changes. */
internal fun Flow<LinuxState>.phases(): Flow<LinuxPhase> = map(::linuxPhase).distinctUntilChanged()

private fun linuxPhase(state: LinuxState) =
    when (state) {
        LinuxState.Checking -> LinuxPhase.Checking
        is LinuxState.Installing -> LinuxPhase.Installing
        LinuxState.Installed -> LinuxPhase.Installed
        LinuxState.NotInstalled, is LinuxState.Failed, LinuxState.Removing -> LinuxPhase.Absent
    }
