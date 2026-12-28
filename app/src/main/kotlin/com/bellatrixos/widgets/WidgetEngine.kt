package com.bellatrixos.widgets

import com.bellatrixos.widgets.lang.sha256Hex
import android.content.ComponentCallbacks
import android.content.Context
import android.content.res.Configuration
import android.os.FileObserver
import android.util.Log
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.BuildConfig
import com.bellatrixos.R
import com.bellatrixos.storage.LauncherData
import com.bellatrixos.Runtime
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.Distro
import com.bellatrixos.linux.runJob
import com.bellatrixos.ui.Palette
import com.bellatrixos.theme.Style
import com.bellatrixos.theme.StyleStore
import com.bellatrixos.ui.nativeui.NativeScript
import com.bellatrixos.ui.nativeui.NativeUiSpec
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.upgrade.Managed
import com.bellatrixos.upgrade.Policy
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.CompileError
import com.bellatrixos.widgets.lang.Compiler
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.Source
import com.bellatrixos.widgets.lang.phoneLanguage
import com.bellatrixos.widgets.runtime.WidgetInstance
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File

/** A widget file, compiled. [program] is null when it doesn't compile; [error] says why. */
class WidgetSpec(
    val file: File,
    val name: String,
    val page: Int,
    val order: Int,
    val program: Program?,
    val error: String? = null,
    /** Preferred size in grid cells; used when the widget is first placed. */
    val size: Pair<Int, Int>? = null,
    /** Resizing stops here. */
    val minSize: Pair<Int, Int> = 1 to 1,
    /** The file's modification time when it was compiled; unchanged files aren't recompiled. */
    val stamp: Long = 0,
    /** A home tile or an app in the drawer; known from the first word even when it doesn't compile. */
    val kind: OwlKind = OwlKind.Widget,
) {
    /** A face file: it is its home page; see [WidgetLayout.owner]. Known from the first word, so also while it doesn't compile. */
    val isFace get() = kind == OwlKind.Face

    fun onPage(page: Int) = WidgetSpec(file, name, page, order, program, error, size, minSize, stamp, kind)
}

/** The owl app in file [file], as a pinned shortcut names it; null once it's gone or no longer an app. */
fun List<WidgetSpec>.app(file: String) = firstOrNull { it.file.name == file && it.kind == OwlKind.App }

/**
 * Loads widgets (`*.owl`) from [dir], ~/.config/bellatrix/widgets in the guest,
 * reloads files as they change, and runs each widget's sources while its
 * page is on screen. Commands run inside the guest, never with Android
 * permissions.
 */
class WidgetEngine(
    internal val context: Context,
    internal val proot: Proot,
    internal val runtime: Runtime,
) {
    /** Outside the rootfs, so widgets work without Linux; the guest sees it at ~/[GUEST_DIR]. */
    val dir = LauncherData.widgetsDir(context)
    internal val errorDir get() = File(dir, ".errors")

    /** What `owl-check` reads: per file, the SHA-256 the launcher last compiled, the result and the preview. */
    internal val checkDir get() = File(dir, ".check")

    /** Where `owl-send` drops requests (<id>.req) and reads the answers (<id>.done); see [receive]. */
    internal val inboxDir get() = File(dir, ".inbox")

    /** Tiles rendered off screen for agents, who can't see the phone; see [Previews]. */
    internal val previewDir get() = File(dir, ".preview")

    /** SHA-256 of each widget file as last compiled. */
    internal val hashes = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** `persist` values, launcher-side like the grid layout, so widget files stay the agent's. */
    internal val stateDir = File(context.filesDir, "widget-state")
    val specs = mutableStateListOf<WidgetSpec>()
    /**
     * Observed: Linux coming up after the first load recomposes a tile that needs it before the reload starts its
     * instance, and when that reload changes no spec nothing else would draw the tile again.
     */
    internal val instances = mutableStateMapOf<String, WidgetInstance>()
    val layout = WidgetLayout(context)
    val shortcuts = Shortcuts(context, layout)

    /** layout.toml, which [layout] and [shortcuts] write to and an agent's edits come in through. */
    val home =
        HomeStore(context, this, runtime).also { home ->
            layout.onSave = home::changed
            shortcuts.onSave = home::changed
        }
    internal val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    internal val services = WidgetServices(context, proot, runtime, scope)

    /** Opens launcher screens ("style" or "themes", "agents", "drawer"); set by the UI. */
    var launcherAction by services::launcherAction

    /** What the drawer's long-press menu does, for appAction(...); set by the UI. */
    internal var appHandlers by services::appHandlers

    /** The home screen's view, for haptic(); set by the UI. */
    var view by services::view

    /** android.airpods and airpods(...), which ask the activity in front for Bluetooth. */
    val airpods get() = services.airpods

    /** android.media, and android.modes' Do Not Disturb switch: both need notification access. */
    val media get() = services.media

    /** The store's widgets, and its apps. */
    val market = Market(this, OwlKind.Widget)
    val faceMarket = Market(this, OwlKind.Face)
    val appMarket = Market(this, OwlKind.App)

    /** All three, in the store's order. */
    val markets get() = listOf(market, faceMarket, appMarket)

    /** The store for [kind]; panels have none, so they get the widgets'. */
    fun market(kind: OwlKind) = markets.firstOrNull { it.kind == kind } ?: market

    /** Settings' "update all" for widgets and apps is running. */
    var updating by mutableStateOf(false)

    /** Why the last "update all" stopped short, or null. */
    var updateError by mutableStateOf<String?>(null)

    /** Reloads every catalog now, on the engine's scope: leaving settings doesn't cancel it. */
    fun checkUpdates() {
        scope.launch { for (m in markets) m.refresh() }
    }

    /** Installs every store update but edited ones, which only the store replaces, on the engine's scope: leaving settings doesn't stop it. */
    fun updateAll() {
        if (updating) return
        updating = true
        updateError = null
        scope.launch {
            try {
                for (m in markets) {
                    for (e in m.updates.filterNot(m::edited)) {
                        m.install(e, page = 0)?.let { updateError = "${e.name}: $it" }
                    }
                }
            } finally {
                updating = false
            }
        }
    }

    /** Widgets whose packages the user already agreed to (store installs): install them without asking again. */
    internal val autoInstall = HashSet<String>()

    /** Declared packages that aren't installed, per widget file. Such widgets wait instead of running. */
    val missing = mutableStateMapOf<String, List<String>>()

    /** Package installs in progress or failed, per widget file. */
    val installs = mutableStateMapOf<String, Install>()

    sealed interface Install {
        data object Running : Install

        data class Failed(
            val log: String,
        ) : Install
    }

    /**
     * Home screens currently started. A count, not a flag: when Android replaces
     * the home activity, the old one's onStop can arrive after the new one's
     * onStart, and a flag would then switch widgets off while they're on screen.
     */
    internal var started by mutableIntStateOf(0)

    /** Sources pause while no home screen is showing. */
    val visible get() = started > 0

    fun homeStarted() {
        started++
    }

    fun homeStopped() {
        started = (started - 1).coerceAtLeast(0)
    }

    /**
     * Linux is installed and running. Without it, widgets that need it
     * ([Program.needsLinux]) don't run and show as placeholders in their cells.
     */
    var linux by mutableStateOf(false)

    /** Linux was installed or removed: starts or stops the widgets that need it; their cells stay theirs either way. */
    fun linuxChanged(on: Boolean) {
        if (linux == on) return
        linux = on
        if (!on) {
            missing.clear()
            installs.clear()
        }
        // Through the reload loop, so it never runs alongside a reload for a file change.
        changes.trySend(false)
    }

    /** [spec] needs Linux, which isn't installed: it shows as a placeholder. */
    fun waitsForLinux(spec: WidgetSpec) = !linux && spec.program?.needsLinux == true

    /** File name of the widget whose screen { } is open, full screen over home; see [screenInstance]. */
    var openScreen by mutableStateOf<String?>(null)

    /** [name] is a running app, which opens in its own task (OwlAppActivity). */
    fun isApp(name: String) = instances[name]?.program?.kind == OwlKind.App

    /** A running app with its spec, for its activity; null once it's removed or stops compiling. */
    fun appInstance(name: String): Pair<WidgetSpec, WidgetInstance>? {
        val spec = specs.app(name) ?: return null
        return instances[name]?.takeIf { it.program.kind == OwlKind.App }?.let { spec to it }
    }

    /** Apps whose activity is started, by file name: a count, like [started]. They stay live while the home screen isn't showing. */
    internal val shownApps = mutableStateMapOf<String, Int>()

    fun appStarted(name: String) {
        shownApps[name] = (shownApps[name] ?: 0) + 1
    }

    fun appStopped(name: String) {
        val n = (shownApps[name] ?: 0) - 1
        if (n > 0) shownApps[name] = n else shownApps.remove(name)
    }

    /** Apps that ran close(): their activity closes. */
    val appCloses = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** App files that compile and can run here, for the app drawer. */
    fun apps(): List<WidgetSpec> = specs.filter { it.kind == OwlKind.App && it.program != null && !waitsForLinux(it) }

    /**
     * Panel files, which gesture settings offer for swiping up and down; ones that don't compile too, to say so.
     * The stock drawer and the two declarative surface files aren't swipe panels: [HOME_BAR] and [TASKBAR_BAR]
     * draw over RunaForma's own home and taskbar, so offering them as a gesture target would open them as a
     * separate full screen.
     */
    fun panels(): List<WidgetSpec> = specs.filter { spec ->
        spec.kind == OwlKind.Panel && spec.file.name !in setOf(STOCK_DRAWER, HOME_BAR, TASKBAR_BAR)
    }

    /**
     * A declarative surface file: a panel-kind OWL file drawn over a native RunaForma view rather than swiped open.
     * [HOME_BAR] fills the home area above the taskbar; [TASKBAR_BAR] fills the taskbar itself. Both use
     * Flex/Box/Anchor layout (owl 24), so they can tint or cover the native look without a second launcher screen
     * or a second engine.
     */
    fun barInstance(name: String): WidgetInstance? {
        val spec = specs.firstOrNull { it.file.name == name && it.kind == OwlKind.Panel } ?: return null
        if (waitsForLinux(spec)) return null
        return instances[name]?.takeIf { it.program.kind == OwlKind.Panel }
    }

    /**
     * The panel the drawer shows above the prompt bar: the one picked for swiping up, else drawer.owl, else the stock
     * drawer, so a drawer that's gone or broken never leaves the apps out of reach. Null until one runs.
     */
    fun drawerPanel(): String? = listOf(LauncherStyle.style[Style.SWIPE_UP], DRAWER, STOCK_DRAWER).firstOrNull { panelInstance(it) != null }

    /** The running panel [name] with its spec, for home to show; null if it's gone, doesn't compile or can't run here. */
    fun panelInstance(name: String): Pair<WidgetSpec, WidgetInstance>? {
        // Surfaces belong over the native home/taskbar views, never in a swipe panel, even if style.toml names one by hand.
        if (name in BAR_FILES) return null
        val spec = specs.firstOrNull { it.file.name == name && it.kind == OwlKind.Panel } ?: return null
        if (waitsForLinux(spec)) return null
        return instances[name]?.takeIf { it.program.kind == OwlKind.Panel }?.let { spec to it }
    }

    /** Panels on screen, by file name; set by home as they slide in and out. */
    var shownPanels by mutableStateOf(emptySet<String>())

    /** Panels that ran close(): home slides them away. */
    val panelCloses = MutableSharedFlow<String>(extraBufferCapacity = 4)

    /** The panels gestures open: kept live while home shows, so one is ready the moment a swipe starts. */
    internal fun gesturePanels() = setOfNotNull(drawerPanel(), LauncherStyle.style[Style.SWIPE_DOWN])

    /**
     * The extra keys over the soft keyboard: keybar.owl, else the stock ones, so keys that are gone or broken never leave a
     * terminal without esc or the arrows. Null until one runs.
     */
    fun keybarInstance(): WidgetInstance? =
        // Through specs, which are snapshot state, so the keys on screen follow a reload.
        listOf(KEYBAR, STOCK_KEYBAR).firstNotNullOfOrNull { name -> specs.firstOrNull { it.file.name == name && it.kind == OwlKind.Keybar }?.let(::instance) }

    /** How many places show the extra keys now (home, a Linux window); they're live only then. */
    internal var keybarShown by mutableIntStateOf(0)

    fun keybarShown(shown: Boolean) {
        keybarShown += if (shown) 1 else -1
    }

    /** On a home page: a widget's tile, or a face; not an app, a panel or the extra keys. */
    fun onHome(spec: WidgetSpec) = spec.kind == OwlKind.Widget || spec.kind == OwlKind.Face

    /** The running widget whose screen is open, with its spec (for the title fallback). */
    fun screenInstance(): Pair<WidgetSpec, WidgetInstance>? {
        val name = openScreen ?: return null
        val spec = specs.firstOrNull { it.file.name == name } ?: return null
        return instance(spec)?.takeIf { it.program.screen != null }?.let { spec to it }
    }

    /** The page on screen; widgets on it and its neighbours stay live, the rest pause. */
    var activePage by mutableIntStateOf(1)

    /** Saves the page a file or a drag chose for [fileName]. */
    fun setPage(
        fileName: String,
        page: Int,
    ) = layout.setPage(fileName, page)

    /**
     * Home moves to [screen] (a foldable's cover screen or unfolded inner screen, or back): the layout's cells are that
     * screen's from here on, and every widget stays on RunaForma's one page. No file is compiled again. The unfolded
     * screen, the first time it shows once the widgets have loaded, rescales the main page's cells onto its wider grid
     * (see [seedUnfolded]).
     */
    fun show(screen: Screen) {
        val seeding = screen == Screen.UNFOLDED && loaded && !layout.has(screen)
        if (seeding) seedUnfoldedScreen()
        if (layout.screen == screen) {
            if (seeding) repage()
            return
        }
        layout.show(screen)
        repage()
    }

    /**
     * The user put [item] on home: an app they pinned, or a widget given a cell on the phone (a store add, a share, a
     * drag). Its page is saved when it differs from the one its file asks for.
     */
    fun placedOnPhone(item: HomeItem) = item !is WidgetItem || layout.chosenPage(item.key) != null

    /** Keeps [item] on its page, placing it at the least crowded spot there when the page is full. */
    fun moveToFreePage(item: HomeItem): Int {
        val page = item.page.coerceAtLeast(1)
        moveToPage(item, page)
        return page
    }

    /** A new face starts on the page after the last one in use. */
    fun newFacePage() = (pages.maxOrNull() ?: 0) + 1

    /** Pages stay in numeric order; the file's `[[page]]` order is what lays them out. */
    fun arrangePages(order: List<Int>) = Unit

    /** Removing a page moves its items to the one before it, if any. */
    fun removePage(page: Int) {
        if (pages.size <= 1 || page !in pages) return
        val target = pages.filter { it < page }.maxOrNull() ?: pages.first { it != page }
        for (item in itemsOn(page)) moveToPage(item, target)
        if (activePage == page) activePage = target
    }

    /** Puts [item] on [page] of [screen] (the one shown unless said). */
    fun moveToPage(
        item: HomeItem,
        page: Int,
        screen: Screen = layout.screen,
    ) {
        val target = page.coerceAtLeast(1)
        when (item) {
            is WidgetItem -> if (screen == layout.screen) placeOnPage(item.key, target) else layout.setPage(item.key, target, screen)
            is Shortcut, is Folder -> shortcuts.move(item.key, target, screen)
        }
    }

    /** Puts the widget or face in [fileName] on [page], loaded already or not. */
    fun placeOnPage(
        fileName: String,
        page: Int,
    ) {
        val target = page.coerceAtLeast(1)
        setPage(fileName, target)
        val i = specs.indexOfFirst { it.file.name == fileName }
        if (i >= 0 && specs[i].page != target) specs[i] = specs[i].onPage(target)
    }

    /** An agent's terminal tile, which [addAgentWidget] made. */
    fun isAgentWidget(spec: WidgetSpec) = spec.file.name.startsWith(AGENT_PREFIX)

    /** [agent]'s terminal tile is on the home screen. */
    fun hasAgentWidget(agent: Agent) = specs.any { it.file.name == agentWidgetFile(agent) }

    /** Adds an agent's terminal tile to [page]. */
    suspend fun addAgentWidget(
        agent: Agent,
        page: Int,
    ) = withContext(Dispatchers.IO) {
        val name = agentWidgetFile(agent)
        setPage(name, page)
        File(dir, name).writeText(agentWidget(agent))
    }

    /**
     * Adds another plain terminal tile to [page], a copy of the default one. Each is a file of its own, so there can
     * be any number, and one removed (the default included) is always a tap away in the store.
     */
    suspend fun addTerminalWidget(page: Int) =
        withContext(Dispatchers.IO) {
            val name = TERMINAL_PREFIX + System.currentTimeMillis().toString(36) + ".owl"
            setPage(name, page)
            File(dir, name).writeBytes(context.assets.open("widgets/$TERMINAL_ASSET").use { it.readBytes() })
        }

    fun installDependenciesWhenLoaded(fileName: String) {
        autoInstall += fileName
    }

    /**
     * Takes a widget off the home screen, or an app out of the drawer (and its icon off home). Its file moves to
     * .removed/ rather than being deleted: it may be an agent's work, and this is easy to undo by hand.
     */
    fun removeWidget(spec: WidgetSpec) {
        val trash = File(dir, ".removed").apply { mkdirs() }
        spec.file.renameTo(File(trash, spec.file.name))
        instances.remove(spec.file.name)?.stop()
        if (openScreen == spec.file.name) openScreen = null
        shortcuts.removeOwl(spec)
        specs.remove(spec)
        forget(spec.file.name)
    }

    /** Widgets, pinned apps and folders on [page]. Wrappers compare by spec, so unchanged pages skip recomposition. */
    fun itemsOn(page: Int): List<HomeItem> = itemsByPage[page].orEmpty()

    /**
     * Home's items by page as [screen] has them, shown or not. For layout.toml, which holds every screen; home
     * draws from [itemsOn]. Widgets keep the spec object they were built with, so removal and recomposition
     * still compare by identity.
     */
    fun itemsByPageOn(screen: Screen): Map<Int, List<HomeItem>> {
        if (screen == layout.screen) return itemsByPage
        val widgets = specs.filter(::onHome).map(::WidgetItem)
        return (widgets + shortcuts.onGrid(screen)).groupBy { it.page }
    }

    /** Built once per change rather than per call: home asks for every page on each recomposition, and drags ask often. */
    internal val itemsByPage by derivedStateOf {
        (specs.filter(::onHome).map(::WidgetItem) + shortcuts.onGrid()).groupBy { it.page }
    }

    val pages: List<Int> get() = itemsByPage.keys.sorted()

    fun instance(spec: WidgetSpec): WidgetInstance? = instances[spec.file.name]?.takeIf { it.program === spec.program }

    /** A tap on the tile itself, rather than on a node with its own onTap. */
    fun tap(spec: WidgetSpec) {
        val inst = instance(spec) ?: return
        spec.program?.onTap?.run(inst.root, emptyList())
    }

    /** Signals a change in [dir], true for a file written there; conflated, so a burst of writes reloads once. */
    internal val changes = Channel<Boolean>(Channel.CONFLATED)

    /** The language the widgets were compiled for, which strings { } picks: the phone's at the last reload. */
    internal var language = phoneLanguage()

    @Suppress("unused") // Held so it isn't collected, which would stop the events.
    internal var observer: FileObserver? = null

    @Suppress("unused") // The same, for preview requests.
    internal var checkObserver: FileObserver? = null

    @Suppress("unused") // The same, for owl-send.
    internal var inboxObserver: FileObserver? = null

    fun start() {
        scope.launch {
            withContext(Dispatchers.IO) {
                dir.mkdirs()
                checkDir.mkdirs()
                // Requests from before this start have been given up on: owl-send waits a few seconds at most.
                // The guest can write here: a link in the inbox's place must not take what it points to with it.
                runCatching { LauncherData.deleteTree(inboxDir) }
                inboxDir.mkdirs()
                markets.forEach { it.load() }
            }
            // owl-check asks for a preview the launcher hasn't made yet by writing the file's hash to <file>.want.
            checkObserver =
                object : FileObserver(checkDir, CLOSE_WRITE or MOVED_TO) {
                    override fun onEvent(
                        event: Int,
                        path: String?,
                    ) {
                        if (path != null && path.endsWith(".themes") && BuildConfig.DEBUG) {
                            val file = File(checkDir, path)
                            val screens = runCatching { file.readLines() }.getOrDefault(emptyList()).map { it.substringBefore('#').trim() }.filter { it.isNotEmpty() }
                            file.delete()
                            scope.launch { previewThemes(path.removeSuffix(".themes"), screens) }
                            return
                        }
                        if (path == null || !path.endsWith(".want")) return
                        val want = File(checkDir, path)
                        val hash = runCatching { want.readText().trim() }.getOrNull()
                        want.delete()
                        val name = path.removeSuffix(".want")
                        scope.launch { if (hash != null && hashes[name] == hash) requestPreview(name) }
                    }
                }.also { it.startWatching() }
            launch { for (name in previewQueue) preview(name) }
            inboxObserver =
                object : FileObserver(inboxDir, CLOSE_WRITE or MOVED_TO) {
                    override fun onEvent(
                        event: Int,
                        path: String?,
                    ) {
                        if (path != null && path.endsWith(".req")) scope.launch { receive(path.removeSuffix(".req")) }
                    }
                }.also { it.startWatching() }
            observer =
                object : FileObserver(dir, CLOSE_WRITE or MOVED_TO or MOVED_FROM or DELETE or CREATE) {
                    override fun onEvent(
                        event: Int,
                        path: String?,
                    ) {
                        if (path != null && path.endsWith(".owl")) changes.trySend(true)
                    }
                }.also { it.startWatching() }
            launch {
                snapshotFlow { loaded }.first { it }
                snapshotFlow { runtime.style.style[Style.COLUMNS] }.collect { layout.regrid(it, itemsByPageOn(Screen.MAIN).values.toList()) }
            }
            launch {
                snapshotFlow { loaded }.first { it }
                snapshotFlow { runtime.style.style[Style.UNFOLDED_COLUMNS] }.collect { layout.regrid(it, itemsByPageOn(Screen.UNFOLDED).values.toList(), Screen.UNFOLDED) }
            }
            // A new phone language, or one picked in settings: files with strings { } or lang() compile anew for it.
            launch { AppLanguage.language.drop(1).collect { changes.trySend(false) } }
            context.registerComponentCallbacks(
                object : ComponentCallbacks {
                    override fun onConfigurationChanged(newConfig: Configuration) {
                        if (phoneLanguage() != language) changes.trySend(false)
                    }

                    @Deprecated("Deprecated in Java")
                    override fun onLowMemory() = Unit
                },
            )
            changes.trySend(false)
            for (written in changes) {
                // Editors write in several steps (truncate, write, rename); let them finish. Only then: home waits on the
                // first load, and on the one that starts the widgets that need Linux.
                if (written) delay(200)
                changes.tryReceive()
                reload(withContext(Dispatchers.IO) { widgetFiles() })
            }
        }
    }

    /** New files that haven't compiled yet: home placed them at the default size. Main thread. */
    internal val unsized = HashSet<String>()

    /** The first load is done; see [reload]. Until then home's pages are still filling in. */
    var loaded by mutableStateOf(false)

    internal val previews = Previews(context)
    internal val previewQueue = Channel<String>(Channel.UNLIMITED)
    internal val queued = HashSet<String>()

    /** Widgets being previewed; their sources run while the home screen is hidden. */
    internal val previewing = mutableStateListOf<String>()

    /** Error files are written in order: a clear must never land after the error that follows it. */
    internal val errorWriter = Dispatchers.IO.limitedParallelism(1)

    /** Warnings already written, per file version, so reloads don't repeat them. */
    internal val warned = HashSet<String>()

    /** Installs a widget's missing packages the way the bootstrap does: a full sync, so no partial upgrades. */
    fun installDependencies(spec: WidgetSpec) {
        val name = spec.file.name
        val packages = missing[name].orEmpty()
        if (packages.isEmpty() || installs[name] == Install.Running) return
        installs[name] = Install.Running
        scope.launch {
            val (ok, tail) = runtime.packages.lock.withLock { withContext(Dispatchers.IO) { proot.runJob(Distro.active.installCommand(packages)) } }
            if (ok) installs.remove(name) else installs[name] = Install.Failed(tail.toString())
            // Other widgets may have been waiting on the same packages.
            checkDependencies(specs.toList())
        }
    }

    /**
     * The widget docs, examples and default widgets. Defaults are the user's
     * once edited or removed; the docs always match this app's language, as
     * reference for agents. Examples aren't loaded until moved up into [dir].
     */
    fun managed(): List<Managed> {
        fun asset(
            path: String,
            target: File,
            policy: Policy,
        ) = Managed.asset(context, path, target, policy)

        val assets = context.assets
        return buildList {
            add(asset("widgets/README.md", File(dir, "README.md"), Policy.Owned))
            for (name in assets.list("widgets/docs").orEmpty()) add(asset("widgets/docs/$name", File(dir, "docs/$name"), Policy.Owned))
            for (name in assets.list("widgets/examples").orEmpty()) add(asset("widgets/examples/$name", File(dir, "examples/$name"), Policy.Seeded))
            for (name in assets.list("widgets").orEmpty().filter { it.endsWith(".owl") }) add(asset("widgets/$name", File(dir, name), Policy.Seeded))
            // The Flex/Box/Anchor examples on RunaForma's native bar, there from the first install so they can be tested.
            add(Managed.text(File(dir, HOME_BAR), Policy.Seeded) { OwlBars.homeTemplate })
            add(Managed.text(File(dir, TASKBAR_BAR), Policy.Seeded) { OwlBars.taskbarTemplate })
            // Always as this launcher ships them, whatever became of drawer.owl and keybar.owl.
            add(asset("widgets/$DRAWER", File(dir, STOCK_DRAWER), Policy.Owned))
            add(asset("widgets/$KEYBAR", File(dir, STOCK_KEYBAR), Policy.Owned))
        }
    }

    /** Agents look for AGENTS.md / CLAUDE.md in the guest home; these point them at the widget docs. */
    fun guestManaged(): List<Managed> = guestManaged(context, proot)

    companion object {
        /**
         * The guest files the launcher seeds without waiting for the widget engine (used by the
         * startup hook in [com.bellatrixos.BellatrixApplication]). Same files, same policies as
         * [WidgetEngine.guestManaged].
         */
        fun guestManaged(
            context: Context,
            proot: Proot,
        ): List<Managed> =
            listOf("AGENTS.md", "CLAUDE.md").map { Managed.text(File(proot.home, it), Policy.Seeded) { AGENT_POINTER } } +
                // The map of every editable file and how not to break one; updated while the user hasn't changed it.
                Managed.asset(context, "ricing.md", File(proot.home, "RICING.md"), Policy.Seeded) +
                listOf("owl-check", "owl-send").map { bin ->
                    Managed.asset(context, "$bin.sh", File(proot.rootfs, "usr/local/bin/$bin"), Policy.Owned, executable = true)
                }

        /** A store preview screen's `name = value`, up to the next `;` outside quotes. */
        internal val SCREEN_STATE = Regex("""(\w+)\s*=\s*("(?:[^"\\]|\\.)*"|[^;]+)""")

        /** How long a store preview screen gets to fetch what it shows before its sources count as loaded. */
        internal const val SCREEN_SETTLE_MS = 3_000L

        /** The default terminal tile, which [addTerminalWidget] copies. */
        internal const val TERMINAL_ASSET = "45-terminal.owl"

        /** The app drawer, a panel: the user's to change, from the stock one the launcher ships. */
        const val DRAWER = "drawer.owl"

        /**
         * The drawer as this launcher ships it, kept that way: what the drawer shows while drawer.owl is gone or broken,
         * and what an agent can compare an edited drawer.owl with. Hidden, so it isn't offered as a panel of its own.
         */
        const val STOCK_DRAWER = ".stock-drawer.owl"

        /** The extra keys over the soft keyboard while typing in a terminal: the user's to change, like the drawer. */
        const val KEYBAR = "keybar.owl"

        /** The extra keys as this launcher ships them, kept that way: the fallback, and what an edited keybar.owl compares with. */
        const val STOCK_KEYBAR = ".stock-keybar.owl"

        /**
         * Declarative surface files: panel-kind OWL files drawn over RunaForma's own home and taskbar views
         * (not swiped open). Edit these to skin the native surfaces with Flex/Box/Anchor. Both are user files,
         * created on first edit from the templates in [OwlBars], and watched by the same file observer as every .owl.
         */
        const val HOME_BAR = "home.owl"
        const val TASKBAR_BAR = "taskbar.owl"
        val BAR_FILES = setOf(HOME_BAR, TASKBAR_BAR)

        internal const val TERMINAL_PREFIX = "terminal-"
        internal const val AGENT_PREFIX = "agent-"

        /** The widgets dir, relative to the guest home. */
        const val GUEST_DIR = ".config/runaforma/widgets"

        internal const val AGENT_POINTER =
            "# runaforma\n\nThis Void Linux system runs inside an Android launcher, RunaForma; its source is at " +
                "https://github.com/Zaineedyou/RunaForma, should you need to understand how the launcher works. RICING.md next to this file " +
                "maps every file you can edit to change the launcher's look and what keeps an edit from breaking it: read it first.\n\n" +
                "It's Void Linux (glibc, aarch64) under proot, not a booted system: you are root already (no sudo needed), and there is " +
                "no systemd (systemctl, services and timers don't work), no cron, no Docker and no kernel modules. Install " +
                "packages with xbps (xbps-install -S <name>, xbps-query -Rs <word> to search), command-line tools with mise. /sdcard is the phone's own storage, but it shows only " +
                "the files Linux put there itself: save files for the user's other apps in /sdcard/Download or /sdcard/Documents " +
                "(pictures in /sdcard/Pictures). The user's other files are in the phone folders they let Linux reach, which have " +
                "no path: `bellatrix folders` lists them, `bellatrix ls`, `get` and `put` list and copy files in and out, and " +
                "`bellatrix pick` lets the user choose any file on the phone. xdg-open opens http(s) links in Android's browser; the editor is nano (`\$EDITOR`) and " +
                "`bellatrix-files [folder]` opens the launcher's file manager; GUI apps (Wayland) open as windows on the launcher.\n\n" +
                "Home-screen widgets are `.owl` files in " +
                "~/$GUEST_DIR, written in a small declarative language documented in README.md there (and docs/ next to it); so are apps for the " +
                "app drawer (`app \"name\" { }`) and panels that swiping up or down on home opens (`panel \"name\" { }`, picked with " +
                "gestures.swipe-up and gestures.swipe-down in ~/${StyleStore.GUEST_DIR}/style.toml). The app drawer is the panel " +
                "drawer.owl there: to change the drawer, edit it; .stock-drawer.owl is the drawer as this launcher ships it. " +
                "Likewise keybar.owl (`keybar \"name\" { }`) is the terminal key bar over the soft keyboard while typing in a terminal, " +
                "and .stock-keybar.owl the bar as shipped. " +
                "The home and taskbar are skinned with two more declarative files here: home.owl and taskbar.owl, both `panel \"name\" { }` files. " +
                "They draw over RunaForma's real home and taskbar views rather than swiping open: they start transparent, so the native look stays, " +
                "and an opaque background or anchored nodes change those surfaces. Lay modules out with Flex, Box and Anchor and the `anchor` property " +
                "(owl 24) like a Waybar. Saved files show up on the phone within seconds. After saving, run `owl-check <file>`: it prints the errors " +
                "and the path of a PNG of the tile or view, drawn with live data; look at it to check the layout. " +
                "examples/ holds more widgets to learn from or move up to use. Scripts and hooks can set a running " +
                "widget's state or refresh it with `owl-send <file> set <state> <value>` and `owl-send <file> refresh`.\n\n" +
                "The launcher's look (theme, background, tile spacing and borders, corners, the system bars' colors, the " +
                "terminals' font) is ~/${StyleStore.GUEST_DIR}/${StyleStore.FILE}; ${StyleStore.DEFAULTS} next to it lists every " +
                "setting with its default and range. Changes show within a second; ${StyleStore.ERRORS} there says what was ignored and why.\n\n" +
                "To change the native RunaForma views themselves — taskbar, start menu, action center, Settings cards, " +
                "window toolbars and home tiles — edit ~/${NativeUiSpec.GUEST_DIR}/${NativeUiSpec.FILE} for declarative style and " +
                "~/${NativeUiSpec.GUEST_DIR}/${NativeScript.FILE} for behaviour. look.toml contains `[[rule]]` blocks that find real " +
                "native views by resource id or class and change their size, padding, background, border, text and icons in place. " +
                "ui.lua runs inside the one App.runtime and exposes `nativeui` to hook clicks, long-presses and gestures, edit " +
                "adapter data, pin taskbar apps, open the existing Settings page and change window decorations. There is no second " +
                "launcher or replacement screen: the views you change are the ones already on screen. " +
                "${NativeUiSpec.README} next to them lists every surface, selector, property and API call; examples/ has active " +
                "taskbar and Settings scripts. Both files are watched: a save reaches the open views within a second, and " +
                "errors.txt there names anything ignored. Do not add a theme picker or a parallel UI to do this.\n\n" +
                "Everything on RunaForma's one hard-coded home page (faces as tiles, widgets, pinned apps and folders, each tile's cell) is " +
                "~/${HomeStore.GUEST_DIR}/${HomeStore.FILE}; edit it to move, resize or pin things. There are no extra pages to reorder; " +
                "a `page:` in an owl file is ignored and the tile lands on that one page. docs/home.md in the widgets folder explains it.\n\n" +
                "The phone's approximate location, its calendar, the AirPods connected to it and its battery are `bellatrix location`, " +
                "`bellatrix calendar [days]`, `bellatrix airpods` and `bellatrix battery` (JSON; `bellatrix --help` says more), where the " +
                "launcher was allowed them. `bellatrix apps` lists what is on home: the icons on the desktop and the apps pinned to the taskbar, with their " +
                "names and packages, and the file of home's tiles and widgets (JSON). `bellatrix notify <title> [text]` puts a notification on the phone, to tell the user something " +
                "they should know while away, such as a long task being done; `bellatrix notify --reply <title> [text]` adds a Reply button and waits up to 110 seconds for " +
                "what the user types, which it prints as JSON ({\"reply\": \"...\"}), so you can ask a question and read the answer (it exits 1 when it is dismissed or not answered); `bellatrix share <file>...` opens Android's share sheet for " +
                "files, to send them on with an app the user picks.\n"
    }
}
