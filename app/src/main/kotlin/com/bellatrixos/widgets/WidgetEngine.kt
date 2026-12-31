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


    /** Settings' "update all" for widgets and apps is running. */
    var updating by mutableStateOf(false)

    /** Why the last "update all" stopped short, or null. */
    var updateError by mutableStateOf<String?>(null)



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



    /**
     * Linux is installed and running. Without it, widgets that need it
     * ([Program.needsLinux]) don't run and show as placeholders in their cells.
     */
    var linux by mutableStateOf(false)



    /** File name of the widget whose screen { } is open, full screen over home; see [screenInstance]. */
    var openScreen by mutableStateOf<String?>(null)



    /** Apps whose activity is started, by file name: a count, like [started]. They stay live while the home screen isn't showing. */
    internal val shownApps = mutableStateMapOf<String, Int>()



    /** Apps that ran close(): their activity closes. */
    val appCloses = MutableSharedFlow<String>(extraBufferCapacity = 4)






    /** Panels on screen, by file name; set by home as they slide in and out. */
    var shownPanels by mutableStateOf(emptySet<String>())

    /** Panels that ran close(): home slides them away. */
    val panelCloses = MutableSharedFlow<String>(extraBufferCapacity = 4)



    /** How many places show the extra keys now (home, a Linux window); they're live only then. */
    internal var keybarShown by mutableIntStateOf(0)




    /** The page on screen; widgets on it and its neighbours stay live, the rest pause. */
    var activePage by mutableIntStateOf(1)








        val target = page.coerceAtLeast(1)
        when (item) {
            is WidgetItem -> if (screen == layout.screen) placeOnPage(item.key, target) else layout.setPage(item.key, target, screen)
            is Shortcut, is Folder -> shortcuts.move(item.key, target, screen)
        }
    }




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
