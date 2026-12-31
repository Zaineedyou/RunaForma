package com.bellatrixos.widgets.lang

import java.util.Base64
import kotlin.reflect.KMutableProperty0

/**
 * Checks a parsed widget and compiles it: names resolve to slots, expressions
 * become closures with constants folded, and every node and property is
 * validated here so the renderer never sees a malformed tree.
 */
class Compiler private constructor(
    internal val ast: WidgetAst,
    /** The file, to quote a value in a warning. */
    internal val src: String,
    /** The language `strings` and `lang()` give, like en or id: the phone's, unless a check asks for another. */
    internal val language: String,
) {
    companion object {
        const val MAX_NODES = 500

        /** A screen has more room than a tile, so it gets its own, larger limit. */
        const val MAX_SCREEN_NODES = 1000

        /**
         * The language version this compiler implements. Widgets that need a
         * newer one declare it, `meta { owl: 2 }`, and older launchers say so
         * instead of failing on what they don't know. Bump it with every
         * addition a widget could depend on: nodes, properties, builtins.
         */
        const val LEVEL = 25
        internal const val MAX_ASSET_BYTES = 2 shl 20

        /** Pages as far out as a file can ask for; past Int's range, the pages either side of them would wrap. */
        internal const val MAX_PAGE = 1000

        /** An app icon is a shape or two drawn in SVG, not a picture. */
        internal const val MAX_ICON_CHARS = 16 * 1024

        fun compile(
            src: String,
            language: String = phoneLanguage(),
        ): Program =
            try {
                Compiler(Parser.parse(src), src, language).program()
            } catch (e: StackOverflowError) {
                // `((((...` or `1+1+1+...` thousands deep: parsing and compiling recurse per level.
                throw CompileError("too deeply nested", 0)
            }

        /** Whether Linux is installed and running, for widgets with `optional` sources. Shadowable like [TILE]. */
        const val LINUX = "linux"

        /** Prefixes an `optional` source's command in [Program.commands], so a reviewer (and the store) can tell. */
        const val IF_LINUX = "if Linux is installed: "

        /** Where a command has an sh(...) value, as [Program.commands] lists it. */
        const val VALUE = "‹value›"

        /** Where a command has a number, which can't be anything but digits, a dot and a sign. */
        const val NUMBER = "‹number›"

        internal const val MAX_SHAPES = 8

        /** Each Browser is a web view of its own: a tile has room for two. */
        internal const val MAX_BROWSERS = 2

        /** Texts [shaderTexts] gives at most for one Shader: a few picked between, not every combination of many. */
        internal const val MAX_SHADER_TEXTS = 64

        /** `time` as a free name; a field like `p.time` isn't the uniform the launcher declares. */
        internal val TIME_WORD = Regex("""(?<!\.)\btime\b""")

        /** SkSL strings and comments may spell `time` without reading the uniform. */
        internal val SHADER_STRINGS = Regex("""("(?:\\.|[^"\\])*"|'(?:\\.|[^'\\])*')""")
        internal val SHADER_COMMENTS = Regex("""//[^\n]*|/\*[\s\S]*?\*/""")

        /** A local variable or parameter named `time` (after a SkSL type) hides the injected uniform. */
        internal val SHADER_TIME_DECL = Regex("""\b(?:(?:uniform|const|in|out|inout)\s+)*(?:float|half|int|uint|bool)[234]?\s+time\b""")

        /** Whether a Shader's code reads its `time` uniform: only then does it need a frame clock. */
        fun shaderReadsTime(code: String): Boolean {
            val bare = SHADER_COMMENTS.replace(SHADER_STRINGS.replace(code, ""), "")
            // A declared `time` is a local, not the uniform the launcher injects; don't tick a clock for it.
            if (SHADER_TIME_DECL.containsMatchIn(bare)) return false
            return TIME_WORD.containsMatchIn(bare)
        }

        /** The names of a Shader's `uniform shader name;` lines, the images it samples (owl 22). */
        fun shaderImages(code: String): Set<String> = SHADER_IMAGE_RE.findAll(code).map { it.groupValues[1] }.toSet()

        /**
         * A URL's scheme, host and port, written out so no value can send it elsewhere: what a secret is bound to. No
         * `user@` before the host to hide where it goes, and the host ends where the text does or at a `/`, `?` or `#`.
         */
        internal val FIXED_HOST = Regex("""^(https?|wss?)://[A-Za-z0-9.-]+(:[0-9]+)?(?=[/?#]|$)""")
    }

    /** Compile-time mirror of an [Env] frame. Only the first [visible] names resolve (lets see earlier lets only). */
    internal class Scope(
        val parent: Scope?,
        val names: List<String>,
        var visible: Int = names.size,
    )

    internal class Component(
        val params: List<String>,
        val defaults: List<Ev?>,
        val body: List<WNode>,
    )

    internal val root = Scope(null, emptyList())

    /** Per compile: its budget is never reset, and compiles run on several threads. */
    internal val constHost = ConstHost()
    internal val globals = ArrayList<Global?>()
    internal val slots = HashMap<String, Int>()
    internal val states = HashSet<String>()

    /** States declared `secret`: read only where [secretOk] says. */
    internal val secrets = HashSet<String>()

    /** True while compiling what a secret may go into: a request's headers and body, or a check that it's set. */
    internal var secretOk = false

    /** While compiling a request's URL, where a secret goes only as `enc(token)`. */
    internal var inUrl = false

    /** The secrets a request being compiled sends, see [request]. */
    internal var sent: HashSet<String>? = null

    /** Each secret's servers, as `https://host:port`: it's kept only while the file sends it to these. */
    internal val secretHosts = HashMap<String, MutableSet<String>>()

    internal fun <T> withSecrets(f: () -> T): T = setting(::secretOk, f)

    /** Compiles [f], part of a request's URL, where a secret may go as `enc(token)`. */
    internal fun <T> inRequestUrl(f: () -> T): T = setting(::inUrl, f)

    /**
     * Whether text put together now waits for each value in it: a URL, a command or an image's src with a value still
     * loading is null, and waits, rather than asked for with "…" in it (`?days=${int(days)}` sent `days=…`).
     */
    internal var wholeOnly = false

    /** Compiles [f], what a request asks for, with [wholeOnly] set. */
    internal fun <T> whole(f: () -> T): T = setting(::wholeOnly, f)

    internal val sources = HashSet<String>()
    internal val components = HashMap<String, Component>()
    internal val commands = LinkedHashSet<String>()
    internal val warnings = LinkedHashSet<String>()

    /** What `str.x` names, from [Decl.Strings]: the phone's language's, or en's where it has none; null without strings. */
    internal var texts: Map<String, Expr>? = null

    /** The commands that are fixed text, so their programs can be read off them. */
    internal val scripts = LinkedHashSet<String>()

    /** Runs anything in the guest: a cmd or stream source, a Terminal, or a run, terminal or app action. */
    internal var guest = false
    internal var animated = false
    internal var terminal = false
    internal var browser = false
    /** Each text a Shader's code can be, null for one worked out while the widget runs. */
    internal val shaders = ArrayList<String?>()

    /** Browsers so far, against [MAX_BROWSERS]. */
    internal var browsers = 0

    /** Where the first web(...) is, checked against [browser] once every node is compiled. */
    internal var webAt: Int? = null

    /**
     * Inside a `for` or a component's body: what's written there once is drawn as many times as it's used, every copy
     * the same node. A Browser can't go there: its page belongs to the node, so the copies would close each other's.
     */
    internal var repeated = 0
    internal var nodes = 0
    internal var maxNodes = MAX_NODES

    /** Whether nodes being compiled are the screen's (true) or the tile's (false); null in components, which can go in either. */
    internal var inScreen: Boolean? = null

    /** A face: it runs under the navigation bar, so its nodes may read `screenInset`. Known from the file's first word, so its lets and components see it too. */
    internal val isFace = ast.kind == OwlKind.Face

    /** A face with `edge: true`, which runs under the status bar and a cutout and may read how much they cover. Known up front, like [isFace]. */
    internal val edgeFace = isFace && ast.body.props.any { p -> p.name == "edge" && ((p.value as? Expr.Lit)?.value as? Bool)?.v == true }

    /** Where a handler calls screen() or close(), which need a screen { } block. */
    internal var screenAction: Int? = null

    /**
     * Compiling a handler or a state's first value, which run once when they run: the only places a
     * value may come out different each time, as random() does. A let or a property re-reads its
     * value whenever what it reads changes, and would jump.
     */
    internal var chance = false

    /** Where a handler calls screen(), which an app has no use for. */
    internal var openScreen: Int? = null

    /** While a scene's body is compiled: it holds model(...) calls, and only it does. */
    internal var inScene = false

    /** While [reviewed] works out a command or URL: lets read as values again, not as what they folded to. */
    internal var reviewing = false

    /** The newest feature used, from [SINCE], and where: the widget must declare at least its version. */
    internal var needs: Triple<Int, String, Int>? = null

    internal fun <T> chancy(f: () -> T): T = setting(::chance, f)

    internal fun program(): Program {
        val body = ast.body
        // Checked first: a newer widget likely uses nodes this launcher doesn't know, and would fail confusingly below.
        val levelField = body.decls.filterIsInstance<Decl.Meta>().flatMap { it.fields }.firstOrNull { it.name == "owl" }
        val level = levelField?.let { constant(it.value, "meta values").num()?.toInt() ?: fail("owl: takes a number, like owl: 1", it.pos) } ?: 1
        if (level > LEVEL) fail("this widget needs owl $level; the launcher supports up to $LEVEL, so update the launcher", levelField!!.pos)
        if (body.animations.isNotEmpty()) fail("animate belongs inside a node", body.animations[0].pos)
        // An app, a panel and keys check their own (onBack, onSubmit).
        if (ast.kind != OwlKind.App && ast.kind != OwlKind.Panel && ast.kind != OwlKind.Keybar) {
            for (h in body.handlers) if (h.name != "onTap") fail("a ${ast.kind.word} only takes onTap at the top level", h.pos)
        }

        // Sources, state and assets first: lets and components may use any of them.
        for (d in body.decls) {
            if (d !is Decl.Meta && d !is Decl.Trigger && d.name in slots) fail("'${d.name}' is already declared", d.pos)
            when (d) {
                is Decl.Source -> reserve(d.name, d.pos).also { sources += d.name }
                is Decl.State ->
                    reserve(d.name, d.pos).also {
                        states += d.name
                        if (d.secret) {
                            since(SECRET, d.pos)
                            secrets += d.name
                        }
                    }
                is Decl.Asset -> reserve(d.name, d.pos)
                else -> {}
            }
        }
        for (d in body.decls) {
            when (d) {
                is Decl.Source -> globals[slots[d.name]!!] = source(d)
                is Decl.State -> globals[slots[d.name]!!] = Global.State(d.name, chancy { ex(d.init, root) }, d.persist, d.secret)
                is Decl.Asset -> globals[slots[d.name]!!] = asset(d)
                is Decl.Let -> {
                    val g = let(d)
                    reserve(d.name, d.pos)
                    globals[slots[d.name]!!] = g
                }
                is Decl.Component -> {
                    if (d.name in components || d.name in KINDS) fail("'${d.name}' is already a node", d.pos)
                    components[d.name] = component(d)
                }
                is Decl.Strings -> {
                    val g = strings(d)
                    reserve(d.name, d.pos)
                    globals[slots[d.name]!!] = g
                }
                is Decl.Meta, is Decl.Requires, is Decl.Trigger -> {}
            }
        }
        // After every declaration, so a trigger can read lets declared below it.
        val triggers = body.decls.filterIsInstance<Decl.Trigger>().map(::trigger)

        val props = body.props.associateBy { it.name }
        val meta = body.decls.filterIsInstance<Decl.Meta>().flatMap { it.fields }.associate { it.name to constant(it.value, "meta values") }
        val requires = requires(body.decls.filterIsInstance<Decl.Requires>().flatMap { it.fields })
        if (ast.kind == OwlKind.App) return app(body, meta, level, requires, globals.map { it!! }, triggers)
        if (ast.kind == OwlKind.Panel) return panel(body, meta, level, requires, globals.map { it!! }, triggers)
        if (ast.kind == OwlKind.Keybar) return keybar(body, meta, level, requires, globals.map { it!! }, triggers)
        // A face is a widget that fills a home page of its own, the whole screen: it gets a screen's room, and
        // has no tile's size.
        val allowed = if (isFace) FACE_PROPS else WIDGET_PROPS
        for (p in body.props) {
            if (p.name !in allowed) fail("unknown ${ast.kind.word} property '${p.name}' (${allowed.joinToString()})", p.pos)
        }
        if (isFace) {
            since(FACE_FILE, 0)
            maxNodes = MAX_SCREEN_NODES
        }
        val screens = body.items.filter { it is Item.Node && it.type == "screen" }.map { it as Item.Node }
        if (screens.size > 1) fail("a ${ast.kind.word} has one screen { }", screens[1].pos)
        inScreen = false
        val rootNodes = items(body.items - screens.toSet(), root, Children.UI)
        if (rootNodes.isEmpty()) fail("a widget needs at least one node, like Text { text: \"hi\" }", 0)
        val tileNodes = nodes
        val screen = screens.firstOrNull()?.let { screen(it) }
        val onTap = body.handlers.firstOrNull()?.let { handler(it, root) }
        if (screen == null) screenAction?.let { fail("screen() and close() need a screen { } block in the widget", it) }
        val background = props["background"]?.let { if (gradient(it.value)) since(GRADIENT_BACKGROUND, it.pos); ex(it.value, root) }
        // Whether the status bar stays over a face, read as it changes: a face can hide it for a game and bring it back.
        val statusBar = props["statusBar"]?.let { ex(it.value, root) }
        // Whether the home screen holds still around the tile, read as it changes: a game holds it while it's played. A
        // constant would hold it whenever the page shows, so it has to be something that changes, like a state.
        val lock =
            props["lock"]?.let { p ->
                since(HOME_LOCK, p.pos)
                ex(p.value, root).also { if (it.const != null) fail("lock holds the home screen still while what it says is true, so it's something that changes, like lock: playing, not a fixed value", p.pos) }
            }
        val fps = props["fps"]?.let(::frameRate)
        // Drawn under the status bar and a camera cutout: fixed in the file, since the whole face moves when it changes.
        val edge =
            props["edge"]?.let { p ->
                since(FACE_EDGE, p.pos)
                ((p.value as? Expr.Lit)?.value as? Bool)?.v ?: fail("edge is true or false, not an expression", p.pos)
            } ?: false
        finish(level)

        return Program(
            name = ast.name ?: "widget",
            meta = meta,
            level = level,
            size = props["size"]?.let { cells(it) },
            statusBar = statusBar,
            lock = lock,
            fps = fps,
            edge = edge,
            kind = ast.kind,
            minSize = props["minSize"]?.let { cells(it) } ?: (1 to 1),
            // A face goes left of page 1 by default: 0, and -1, -2, ... further left. A tile never does.
            page = props["page"]?.let { constInt(it) }?.let { if (isFace) it.coerceIn(-MAX_PAGE, MAX_PAGE) else it.coerceIn(1, MAX_PAGE) } ?: if (isFace) 0 else 1,
            order = props["order"]?.let { constInt(it) } ?: 0,
            padding = props["padding"]?.let { constant(it.value, "padding").num() } ?: 12.0,
            background = background,
            globals = globals.map { it!! },
            root = rootNodes,
            screen = screen?.first,
            screenTitle = screen?.second,
            onTap = onTap,
            triggers = triggers,
            commands = commands.toList(),
            secretHosts = secretHosts.mapValues { it.value.sorted() },
            warnings = warnings.toList(),
            requires = requires,
            needsLinux = guest || requires.isNotEmpty(),
            programs = scripts.flatMap(ShellWords::programs).toSortedSet(),
            animated = animated,
            terminal = terminal,
            browser = browser,
            shaders = shaders,
            nodeCount = tileNodes,
        )
    }

    /**
     * `fps:`, how many frames a second the file's `time` animation needs, read as it changes: a pet that only
     * blinks and breathes needs a few, and its hop after a tap more. A fixed number is checked here; one worked out
     * as it runs is kept from 1 to [MAX_FPS] (see Program.fps).
     */
    internal fun frameRate(p: Prop): Ev {
        since(FRAME_RATE, p.pos)
        val e = ex(p.value, root)
        val c = e.const
        if (c != null && (c !is Num || c.v < 1 || c.v > MAX_FPS)) fail("fps is a number of frames a second, from 1 to $MAX_FPS, like fps: 10 or fps: playing ? 30 : 10", p.pos)
        return e
    }










    /** The names of the sources that read android.speech: speech(...) needs one, and `on said.final` may type. */
    internal val speechSources by lazy { androidSources("speech") }

    // Items

    /** The handler whose statements are compiling, like onTap; null outside one, as in a trigger. */
    internal var handlerName: String? = null

    // Expressions

    internal sealed interface Ref {
        class Local(
            val depth: Int,
            val index: Int,
        ) : Ref

        class Slot(
            val index: Int,
        ) : Ref
    }

    /** Every let written inside a node, anywhere in the file, for [letHint]. */
    internal val nodeLets: Set<String> by lazy {
        val names = HashSet<String>()

        fun walk(b: Body?) {
            if (b == null) return
            for (i in b.items) {
                when (i) {
                    is Item.Let -> names += i.name
                    is Item.Node -> walk(i.body)
                    is Item.If -> walk(i.then).also { walk(i.orElse) }
                    is Item.For -> walk(i.body)
                    is Item.Call -> walk(i.body)
                }
            }
            for (d in b.decls) if (d is Decl.Component) walk(d.body)
        }
        walk(ast.body)
        names
    }

    /** Host for folding constants: no slots, no theme, no clock. */
    internal class ConstHost : Host {
        override fun read(slot: Int) = throw IllegalStateException()

        override fun write(
            slot: Int,
            value: Value,
        ) = throw IllegalStateException()

        override fun theme(name: String): Int? = null

        override fun time() = 0.0

        override fun act(
            name: String,
            args: List<Value>,
        ) = throw IllegalStateException()

        override val budget = Budget()
    }
}
