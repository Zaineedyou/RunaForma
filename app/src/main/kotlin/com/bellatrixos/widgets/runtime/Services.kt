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
