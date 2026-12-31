package com.bellatrixos.widgets.runtime

import android.graphics.Bitmap
import android.util.Log
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.lang.MAX_FPS
import com.bellatrixos.widgets.lang.PersistedValues
import com.bellatrixos.widgets.lang.TriggerKind
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.MutableStateFlow
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.linux.ShellResult
import com.bellatrixos.theme.Setting
import com.bellatrixos.theme.Style
import com.bellatrixos.ui.home.EmbeddedTerminal
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.widgets.HTTP_TOO_BIG
import com.bellatrixos.widgets.lang.Budget
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Ev
import com.bellatrixos.widgets.lang.Global
import com.bellatrixos.widgets.lang.Host
import com.bellatrixos.widgets.lang.KeyNames
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.MAX_TEXT
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.TRUE
import com.bellatrixos.widgets.lang.FALSE
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.ASKS
import com.bellatrixos.widgets.lang.SPEECH_ANYWHERE
import com.bellatrixos.widgets.lang.Sprite
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.lang.urlEncode
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.Trigger
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.bool
import com.bellatrixos.widgets.lang.num
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.isActive
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import java.io.File
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.lang.textFields

/** What widgets need from the launcher: guest commands, Android data and actions. */
interface Services {
    suspend fun cmd(
        command: String,
        timeoutSeconds: Int,
    ): ShellResult

    /**
     * An HTTP request from Android, not the guest: a GET, or a POST (or [method]) of [body] for `post(...)`;
     * with a [pin], to an HTTPS server with that certificate only. [ShellResult.code] is the HTTP status,
     * or -1 if the request failed.
     */
    suspend fun http(
        url: String,
        headers: Map<String, String>,
        timeoutSeconds: Int,
        body: ByteArray? = null,
        method: String = "POST",
        pin: String? = null,
    ): ShellResult

    /**
     * `ws(...)`: connects to a WebSocket server and hands [opened] a way to send text, then each text message
     * to [onText] and each binary one to [onBinary], on the connection's own thread, until the connection
     * ends (returning) or breaks (an IOException); cancelling closes it. With a [pin], to a wss:// server
     * with that certificate only.
     */
    suspend fun webSocket(
        url: String,
        headers: Map<String, String>,
        pin: String?,
        opened: ((String) -> Boolean) -> Unit,
        onText: (String) -> Unit,
        onBinary: () -> Unit,
    ): Unit = throw java.io.IOException("WebSockets aren't available here")

    /**
     * A file from the web, for `Image { src: "https://..." }` and `sound("https://...")`: kept on disk,
     * so it works offline after the first time; null if it can't be downloaded and was never kept.
     */
    suspend fun remoteFile(url: String): File? = null

    /** `secret` states, encrypted with a key only this app can use; null without one, and they aren't kept. */
    fun seal(plain: ByteArray): ByteArray? = null

    /** What [seal] encrypted; null if it can't be read (another install's key, or damaged). */
    fun unseal(sealed: ByteArray): ByteArray? = null

    /**
     * `sound(...)`: plays [file] or [bytes] for [owner], in place of what it was playing; both null
     * stops it. [failed] hears why one couldn't play.
     */
    fun sound(
        owner: Any,
        file: File?,
        bytes: ByteArray?,
        failed: (String) -> Unit = {},
    ) {}

    /** Runs [command] for `x = run(...)`; [done] gets the result, or null if the command couldn't run. */
    fun run(
        command: String,
        done: (ShellResult?) -> Unit,
    )

    /** Lines printed by a long-running guest command; shared between widgets running the same one. */
    suspend fun stream(
        command: String,
        onLine: (String) -> Unit,
    )

    fun android(name: String): Value

    /** Updates for Android data that changes on its own (battery, media); null means poll [android]. */
    fun androidUpdates(name: String): Flow<Value>? = null

    /** android.speech for [owner], a widget: its own dictation, which stops as it stops collecting. See [Dictation]. */
    fun speechUpdates(owner: Any): Flow<Value>? = null

    /** speech("start"), "stop", "toggle" or "cancel" from [owner]. */
    fun speech(
        owner: Any,
        word: String,
    ) {}

    /** The whole text of [owner]'s dictation that just ended, or null: what its `on said.final` may type. */
    fun heard(owner: Any): String? = null

    /** An image Android holds, like album art: `Image { src: m.art }`. */
    fun androidImage(src: String): Bitmap? = null

    /** An Android app's icon, `Image { src: "app:org.pkg" }`; null until the launcher has loaded it, or if there's no such app. */
    fun appIcon(pkg: String): ImageBitmap? = null

    /** A launcher app's icon by its `android.recent` key, `Image { src: "icon:l:foot" }`: Linux, Android, owl apps and shortcuts alike. */
    fun launcherIcon(key: String): ImageBitmap? = null

    /** The shortcuts the app [key] offers in its long-press menu, each `{key, name, icon}`, given to [done] on the main thread. */
    fun shortcuts(
        key: String,
        done: (Value) -> Unit,
    ) = done(Lst(emptyList()))

    /** Runs an action; [done] is called once its effects should be visible, to refresh the widget that ran it. */
    fun act(
        name: String,
        args: List<Value>,
        done: () -> Unit,
    )

    /** A file inside the guest, for Image { src: "~/pics/x.png" }; null for one out of it. */
    fun guestFile(path: String): java.io.File?

    /** A guest file's text now and after every change, for `file(...)`; a missing file reads as "". */
    fun fileUpdates(path: String): Flow<String>

    /** A terminal for a `Terminal` node, not started yet; [command] null means the login shell. */
    fun terminal(
        command: String?,
        fontSize: Double?,
    ): EmbeddedTerminal

    /** A page for a `Browser` node, not shown yet; [url] null shows nothing. */
    fun browser(
        url: String?,
        js: Boolean,
        zoom: Double,
    ): EmbeddedBrowser
}

/**
 * One running widget. Every global is a snapshot state: sources and state are
 * mutable, lets are derived, so a binding only invalidates what reads it, and
 * a value that comes back unchanged invalidates nothing.
 */
class WidgetInstance(
    val program: Program,
    internal val services: Services,
    /** Reports runtime errors once per distinct message. */
    internal val onError: (String) -> Unit,
    /** Where `persist` state and histories are kept between runs. */
    internal val savedFile: File? = null,
    /** Where `secret` state is kept between runs, sealed by [Services.seal]. */
    internal val secretFile: File? = null,
    /** screen() and close(): opens or closes the widget's screen { }. */
    internal val onScreen: (Boolean) -> Unit = {},
    /** Linux is installed and running; `optional` sources wait for it. Snapshot state. */
    internal val linux: () -> Boolean = { true },
    /** An app's window or the widget's screen is showing. Snapshot state. */
    internal val foreground: () -> Boolean = { false },
) : Host {
    override val budget = Budget()
    val root = Env.root(this)
    internal val frameTime = mutableDoubleStateOf(0.0)
    /** Whether anything read `time` since the frame clock last set it; see [awaitTimeRead]. */
    @Volatile var timeRead = true
    internal val timeWake = Channel<Unit>(Channel.CONFLATED)
    /** The parked frame clock's start, or [RUNNING]; see [awaitTimeRead]. */
    @Volatile internal var parkedStart = RUNNING
    /** The latest time a read got while the clock was parked. */
    @Volatile internal var parkedTime = 0.0
    internal val cells = arrayOfNulls<State<Value>>(program.globals.size)
    internal val images = WidgetImages(program, services, ::report)
    internal val fonts = WidgetFonts(program, services, ::report)

    /** Where the sources run; set by [start]. */
    internal var scope: CoroutineScope? = null

    /** Parsed `sprite` art by its rows value; a let or a literal keeps the same value from frame to frame. */
    internal val sprites = java.util.IdentityHashMap<Value, Sprite>()

    /** The runs of [rows], parsed once; called while drawing, on the main thread. */

    /** Bumped whenever a source updates; album art follows it. */
    val updates = mutableIntStateOf(0)

    /** Bumped on every global write, so a native surface can restyle itself from state and sources that changed. */
    val revision = mutableIntStateOf(0)
    internal val jobs = ArrayList<Job>()
    internal val reported = HashSet<String>()

    /** The tile's grid cells and size in dp, set by the home screen as it lays the tile out or it's resized. */
    internal val tileSize = mutableStateOf(listOf<Double?>(null, null, null, null), structuralEqualityPolicy())

    /** Slots of `state ... persist` and `history(...) persist`. */
    internal val persisted = PersistedValues.slots(program)

    internal var lastSaved: List<Value>? = null

    /** Slots of `state ... secret`, kept in [secretFile]. */
    internal val secrets = program.globals.indices.filter { (program.globals[it] as? Global.State)?.secret == true }

    internal var lastSealed: List<Value>? = null

    init {
        program.globals.forEachIndexed { i, g ->
            cells[i] =
                when (g) {
                    is Global.Let -> derivedStateOf(structuralEqualityPolicy()) { eval(g.value, root, g.name) }
                    is Global.Sampled -> mutableStateOf(if (g.prev) Null else Lst(emptyList()), structuralEqualityPolicy())
                    is Global.Asset -> mutableStateOf(g.value)
                    else -> mutableStateOf(Null, structuralEqualityPolicy())
                }
        }
        // State starts from its initial value; it may read sources, which are still null here.
        program.globals.forEachIndexed { i, g -> if (g is Global.State) write(i, eval(g.init, root, g.name)) }
        restore()
        unseal()
    }

    override fun read(slot: Int): Value = cells[slot]!!.value

    override fun write(
        slot: Int,
        value: Value,
    ) {
        @Suppress("UNCHECKED_CAST")
        (cells[slot] as MutableState<Value>).value = value
        revision.intValue++
    }

    override fun theme(name: String): Int? =
        when (name) {
            "accent" -> Palette.accent
            "foreground" -> Palette.foreground
            "background" -> Palette.background
            "muted" -> Palette.muted
            // Glass, like every surface in the launcher: it follows glass.opacity, so what a widget fills with it shows the wallpaper.
            "surface" -> Palette.control
            "border" -> Palette.border
            "white" -> androidx.compose.ui.graphics.Color.White
            "black" -> androidx.compose.ui.graphics.Color.Black
            else -> Palette.named(name)
        }?.toArgb()

    /** How many times drawing code has read `time`, so a Canvas can tell which of its ops did. */
    var timeReads = 0L

    override fun time(): Double {
        timeReads++
        if (!timeRead) {
            timeRead = true
            timeWake.trySend(Unit)
        }
        val t = frameTime.doubleValue
        val start = parkedStart
        if (start == RUNNING) return t
        // The last frame's time is old by now: a tap that keeps `time`, like `rollAt = time`
        // under a `since = time - rollAt` drawn only while it rolls, needs the real one.
        parkedTime = maxOf(parkedTime, (System.nanoTime() - start) / 1e9)
        return maxOf(t, parkedTime)
    }

    /**
     * Suspends until something reads `time`: a `time` under an `if` that's false needs no frames.
     * [start] is the frame clock's start, in [System.nanoTime], so reads meanwhile get the real time.
     */
    suspend fun awaitTimeRead(start: Long) {
        while (timeWake.tryReceive().isSuccess) Unit
        if (timeRead) return
        parkedTime = 0.0
        parkedStart = start
        try {
            timeWake.receive()
        } catch (e: kotlinx.coroutines.CancellationException) {
            parkedStart = RUNNING
            throw e
        }
    }


    /** The screen's size in dp, while it's open. */
    internal val screenSize = mutableStateOf(listOf<Double?>(null, null), structuralEqualityPolicy())


    /** How much of the screen's bottom the navigation bar covers, in dp: only an app with `edge` draws there. */
    internal val screenInset = mutableDoubleStateOf(0.0)


    /** How much of the screen's top a camera cutout covers, in dp: only an app with `statusBar: false` draws there. */
    internal val screenTop = mutableDoubleStateOf(0.0)


    /** How much of an edge face's left and right a camera cutout covers, in dp, in landscape. */
    internal val screenLeft = mutableDoubleStateOf(0.0)
    internal val screenRight = mutableDoubleStateOf(0.0)


    /**
     * A panel's `query`: reads the prompt bar's text, set by home while the panel shows. A reader, not a copy, so what
     * reads `query` sees each keystroke in the frame it's typed, not one frame on.
     */
    var query by mutableStateOf<() -> String>({ "" })

    override fun tile(name: String): Value {
        if (name == "query") return Str(query())
        val v =
            when (name) {
                "linux" -> return bool(linux())
                "corners" -> return Num(LauncherStyle.cornerScale.toDouble())
                "gapsIn", "gapsOut", "borderWidth" -> return Num(LauncherStyle.style[frameSetting(name)])
                "tileOpacity" -> return Num(LauncherStyle.style[Style.TILE_OPACITY])
                "tileFrost" -> return Num(if (LauncherStyle.style[Style.TILE_FROST]) Style.TILE_FROST_DP else 0.0)
                "screenWidth" -> screenSize.value[0]
                "screenHeight" -> screenSize.value[1]
                "screenInset" -> screenInset.doubleValue
                "screenTop" -> screenTop.doubleValue
                "screenLeft" -> screenLeft.doubleValue
                "screenRight" -> screenRight.doubleValue
                "cols" -> tileSize.value[0]
                "rows" -> tileSize.value[1]
                "tileWidth" -> tileSize.value[2]
                "tileHeight" -> tileSize.value[3]
                else -> null
            }
        return v?.let { Num(Math.round(it).toDouble()) } ?: Null
    }

    var time: Double
        get() = frameTime.doubleValue
        set(v) {
            // The first frame after parking doesn't go back before a time a read already got.
            frameTime.doubleValue = if (parkedStart == RUNNING) v else maxOf(v, parkedTime)
            parkedStart = RUNNING
            ticked = true
            tickNanos = 0
        }

    override fun runInto(
        command: String,
        slot: Int,
    ) {
        services.run(command) { r ->
            if (r == null) return@run report("run: the command couldn't start")
            if (r.code != 0 && r.err.isNotBlank()) report("run: ${commandFailure(r)}")
            write(slot, Str(r.out))
            refresh()
        }
    }

    override fun shortcutsInto(
        key: String,
        slot: Int,
    ) = services.shortcuts(key) { list -> write(slot, list) }

    override fun post(
        url: String,
        body: Value,
        headers: Map<String, String>,
        slot: Int?,
        method: String,
        pin: String?,
    ) {
        // A map or list goes as JSON, anything else as its text.
        val json = if (body is Obj || body is Lst) Json.write(body, MAX_TEXT) else null
        val bytes = (json ?: if (body == Null) "" else body.toString()).toByteArray()
        val sent = if (json != null && headers.keys.none { it.equals("Content-Type", true) }) headers + ("Content-Type" to "application/json") else headers
        val scope = scope ?: return
        scope.launch {
            val r = services.http(url, sent, POST_TIMEOUT_S, bytes, method, pin)
            val ok = r.code in 200..299
            // `x = post(...)` gets the answer and handles it (a sign-in polled while pending is a 400 each time).
            if (!ok && slot == null) report("post: ${httpFailure(r)}")
            if (slot != null) {
                // err says why it failed, as a source's status does: offline, refused, a redirect not followed.
                write(slot, Obj(mapOf("code" to Num(r.code.toDouble()), "ok" to if (ok) TRUE else FALSE, "out" to if (r.out.isEmpty()) Null else Json.parseOrText(r.out), "err" to Str(r.err))))
            }
            // What it changed shows in this widget's sources. A refusal changed nothing: a sign-in polled
            // until it's approved mustn't fetch everything again each time.
            if (ok) refresh()
        }
    }

    override fun act(
        name: String,
        args: List<Value>,
    ) {
        if (name == "refresh") {
            refresh()
            return
        }
        if (name == "screen" || name == "close") {
            onScreen(name == "screen")
            return
        }
        if (name == "sound") {
            args.firstOrNull().textOrNull()?.let { sound(it) }
            return
        }
        if (name == "web") {
            // Every Browser tile the widget has: the word comes from a tap or a trigger, which names no node.
            if (browsers.isEmpty()) return report("web(...) needs a Browser tile in this widget")
            when (args.firstOrNull()?.toString()) {
                "back" -> browsers.values.forEach { it.back() }
                "forward" -> browsers.values.forEach { it.forward() }
                "reload" -> browsers.values.forEach { it.reload() }
                "stop" -> browsers.values.forEach { it.stop() }
            }
            return
        }
        // An agent or an app opening on its own, from a timer or a fetched value, over whatever the user is doing: like
        // sound(...), a trigger does it only while the app or screen is open.
        val key = args.firstOrNull().textOrNull()
        if ((name == "ask" || name == "open" || (name == "calendar" && key == "open")) && inTrigger && !foreground()) return report("$name(...) in a trigger works only while the app or screen is open")
        // Keys go to whatever window has the keyboard: only from a touch, never on a timer or a fetched value. Or from
        // what the user just said, to this widget's dictation a tap started: on said.final { typeText(value) }.
        if ((name == "pressKey" || name == "typeText" || name == "latch") && inTrigger && !byDictation) {
            return report("$name(...) works in handlers like onPress, or in on said.final for what android.speech heard, not in another trigger")
        }
        if (name == "pickImages" && inTrigger) return report("pickImages() works in onTap, not in a trigger")
        // A permission dialog, like the microphone's, only for a touch.
        if (name in ASKS && key == "request" && inTrigger) return report("$name(\"request\") works in onTap, not in a trigger")
        // The microphone, like the keys, only from a touch; stopping it from anywhere.
        if (name == "speech" && inTrigger && key !in SPEECH_ANYWHERE) return report("speech(\"$key\") works in onTap, not in a trigger")
        if (name == "speech") return key?.let { services.speech(this, it) } ?: Unit
        // Names built from values, which the compiler couldn't check: say so rather than press nothing.
        if (name == "pressKey" && key != null && KeyNames.combo(key) == null) return report("pressKey(\"$key\") names no key; ${KeyNames.help}")
        if (name == "latch" && key != null && key !in KeyNames.latches) return report("latch(\"$key\"): latch takes ${KeyNames.latches.joinToString()}")
        val how = args.getOrNull(1).textOrNull()
        if (name == "latch" && how != null && how !in KeyNames.hows) return report("latch's second value is ${KeyNames.hows.joinToString()}, not \"$how\"")
        // Only this widget refreshes afterwards; the others keep their own intervals.
        services.act(name, args) { refresh() }
    }

    /**
     * Rolling average of Canvas/Shader draw time, with what the frame's tick set off before it. Over budget halves the
     * widget's animation frame rate; well under it again, full rate comes back.
     */
    internal var drawAverage = 0.0

    /** Draws recorded so far; the first ones run before the JIT has compiled the drawing code, and don't count. */
    internal var draws = 0

    var slow = false

    internal var reportedSlow = false

    /**
     * What a frame-clock tick sets off before the drawing: lets and conditions reading `time` are worked out in
     * composition, and cost a frame as much as drawing can (the koi pond's bodies: as long again as its Canvas on a
     * Galaxy Tab A8, which left it a hair under budget, animating at full rate or half by chance). Counted from a tick
     * to the next draw, so a widget that isn't animating never adds any.
     */
    internal var tickNanos = 0L
    internal var ticked = false
    internal var timedEvals = 0

    @PublishedApi
    internal var inDraw = false

    /** Runs [f] as drawing: what it evaluates is in the draw's own time already. */
    inline fun <T> drawing(f: () -> T): T {
        inDraw = true
        try {
            return f()
        } finally {
            inDraw = false
        }
    }


    /** Evaluates [ev], turning errors into null plus a report; a broken binding never takes the launcher down. */
    fun eval(
        ev: Ev,
        env: Env,
        where: String,
    ): Value {
        ev.const?.let { return it }
        if (!ticked || inDraw || timedEvals > 0) return guarded(where) { budget.eval(ev, env) } ?: Null
        val started = System.nanoTime()
        timedEvals++
        try {
            return guarded(where) { budget.eval(ev, env) } ?: Null
        } finally {
            timedEvals--
            tickNanos += System.nanoTime() - started
        }
    }

    /** Runs [f], turning errors into null plus a report starting with [where]. */
    inline fun <T> guarded(
        where: String,
        f: () -> T,
    ): T? =
        try {
            f()
        } catch (e: WidgetError) {
            report("$where: ${e.message}")
            null
        } catch (e: RuntimeException) {
            report("$where: $e")
            null
        } catch (e: StackOverflowError) {
            report("$where: too deeply nested")
            null
        } catch (e: OutOfMemoryError) {
            // What failed is the widget's one huge value, gone again once this unwinds.
            report("$where: out of memory")
            null
        }

    override fun report(message: String) {
        // An error about a request could quote a secret, as it is or as enc(...) put it in the URL; this goes to logcat and to Linux.
        val message =
            secrets.fold(message) { m, i ->
                val v = read(i).textOrNull().orEmpty()
                if (v.isEmpty()) m else m.replace(v, "•••").replace(urlEncode(v), "•••")
            }
        if (reported.add(message) && reported.size < 50) {
            Log.w("widgets", "${program.name}: $message")
            onError(message)
        }
    }




    /** Sources whose command or URL is null: they wait without a value, and count as loaded. */
    internal val paused = mutableStateMapOf<Int, Boolean>()

    /** Bumped by refresh(); each source loop wakes early when it changes. */
    internal val refreshes = MutableStateFlow(0)

    /** Sources running their command or fetch right now; what a pulled list's spinner waits for. */
    internal var fetches by mutableIntStateOf(0)



    /** Per trigger, what it last saw: the time an `at` ran for, whether a `when` held, the value an `on` had. */
    internal val seen = arrayOfNulls<Value>(program.triggers.size)

    internal val triggerRuns = RunLimit(program.triggers.size, MAX_TRIGGER_RUNS)

    /** `on … each` runs once a message, so it may run more often than other triggers. */
    internal val eachRuns = RunLimit(program.triggers.size, MAX_EACH_RUNS)

    /** How to send on each ws(...) source's connection while it's open, by slot. */
    internal val senders = java.util.concurrent.ConcurrentHashMap<Int, (String) -> Boolean>()

    override fun send(
        slot: Int,
        message: Value,
    ) {
        val text = if (message is Obj || message is Lst) Json.write(message, MAX_TEXT) ?: return report("send: a message with colors or functions in it isn't JSON") else message.toString()
        val send = senders[slot] ?: return report("send: ${program.globals[slot].name} isn't connected")
        if (!send(text)) report("send: ${program.globals[slot].name}'s connection is closing")
    }

    /** Whether an `every frame` trigger needs the frame clock to keep ticking, whatever reads `time`. */
    val runsEachFrame = program.triggers.any { it.kind == TriggerKind.FRAME }


    /** A trigger's statements are running, not a tap's; see [sound]. */
    internal var inTrigger = false

    /** An `on said.final` trigger ([Trigger.dictation]) is running for the text this widget's dictation just heard, which it may type. */
    internal var byDictation = false

    /** sound(...)s asked for so far: a clip still downloading doesn't play over a later one. */
    internal var sounds = 0



    /**
     * Terminal nodes' sessions, by node. They keep running while the tile is
     * off screen, and end with the widget or when their command changes.
     */
    internal val terminals = HashMap<Any, EmbeddedTerminal>()

    /**
     * Browser nodes' pages, by node. They keep their page while the tile is off screen, and end with the widget or when
     * their url, script or zoom changes. Two at most: the compiler allows two Browsers in a file, never in a `for` or a
     * component, so each node has one page.
     */
    internal val browsers = HashMap<Any, EmbeddedBrowser>()



    internal val lastSample = HashMap<Int, Value>()

    companion object {
        internal const val SLOW_DRAW_NANOS = 4_000_000.0

        /** [parkedStart] while the frame clock runs. */
        internal const val RUNNING = Long.MIN_VALUE

        /** Draws at the start that aren't timed: about two seconds at full rate. */
        internal const val WARMUP_DRAWS = 120

        /** The least time between two runs of a source whose command or URL is built from state. */
        internal const val MIN_RERUN_MS = 1_000L

        /** The longest step `every frame` gets, in seconds: a frame late by more is a pause, not motion. */
        internal const val MAX_FRAME_DT = 0.1

        /** Runs per trigger per second before it's held back. */
        internal const val MAX_TRIGGER_RUNS = 10

        /** How often an `on … each` may run in a second; the messages past that update the source alone. */
        internal const val MAX_EACH_RUNS = 100

        /** Messages a ws(...) source holds while the main thread is busy, before it drops the oldest. */
        internal const val MAX_WS_QUEUE = 256

        /** And characters of them in all: parsed, a few 1 MB messages take far more memory than their text. */
        internal const val MAX_WS_QUEUE_TEXT = 2L shl 20

        /** How long a ws(...) source waits before connecting again, at first and at most. */
        internal const val WS_RETRY_MS = 1_000L
        internal const val WS_MAX_RETRY_MS = 60_000L

        /** A connection that lasted this long was working, and the next one waits [WS_RETRY_MS] again. */
        internal const val WS_STEADY_MS = 30_000L

        /** Distinct sprites kept per widget. */
        internal const val MAX_SPRITES = 64

        /** How soon a failed http fetch is tried again, if its interval is longer. */
        internal const val RETRY_MS = 30_000L

        /** How soon a pushed Android source is subscribed to again after it failed or closed. */
        internal const val PUSHED_RETRY_MS = 1_000L

        /** How long a post(...) may take: a sign-in or a change, sent once and never retried. */
        internal const val POST_TIMEOUT_S = 30
    }
}

/** A request that failed, for a report: its status, or that it never got one. */
internal fun httpFailure(r: ShellResult) = "${if (r.code > 0) "HTTP ${r.code}" else "request failed"}: ${r.err}"

/** A command that failed, for a report: its exit code and the first lines it printed to stderr. */
internal fun commandFailure(r: ShellResult) = "exit ${r.code}: ${r.err.lines().take(3).joinToString(" / ")}"
