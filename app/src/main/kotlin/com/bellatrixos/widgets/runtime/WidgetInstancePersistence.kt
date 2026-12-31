package com.bellatrixos.widgets.runtime

import android.graphics.Bitmap
import android.util.Log
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toArgb
import com.bellatrixos.linux.ShellResult
import com.bellatrixos.theme.Setting
import com.bellatrixos.theme.Style
import com.bellatrixos.ui.EmbeddedBrowser
import com.bellatrixos.ui.LauncherStyle
import com.bellatrixos.ui.Palette
import com.bellatrixos.ui.home.EmbeddedTerminal
import com.bellatrixos.upgrade.writeAtomically
import com.bellatrixos.widgets.HTTP_TOO_BIG
import com.bellatrixos.widgets.lang.ASKS
import com.bellatrixos.widgets.lang.Budget
import com.bellatrixos.widgets.lang.Env
import com.bellatrixos.widgets.lang.Ev
import com.bellatrixos.widgets.lang.FALSE
import com.bellatrixos.widgets.lang.Global
import com.bellatrixos.widgets.lang.Host
import com.bellatrixos.widgets.lang.Json
import com.bellatrixos.widgets.lang.KeyNames
import com.bellatrixos.widgets.lang.Lst
import com.bellatrixos.widgets.lang.MAX_FPS
import com.bellatrixos.widgets.lang.MAX_TEXT
import com.bellatrixos.widgets.lang.Null
import com.bellatrixos.widgets.lang.Num
import com.bellatrixos.widgets.lang.Obj
import com.bellatrixos.widgets.lang.OwlKind
import com.bellatrixos.widgets.lang.PersistedValues
import com.bellatrixos.widgets.lang.Program
import com.bellatrixos.widgets.lang.SPEECH_ANYWHERE
import com.bellatrixos.widgets.lang.Sprite
import com.bellatrixos.widgets.lang.Str
import com.bellatrixos.widgets.lang.TRUE
import com.bellatrixos.widgets.lang.Trigger
import com.bellatrixos.widgets.lang.TriggerKind
import com.bellatrixos.widgets.lang.Value
import com.bellatrixos.widgets.lang.WidgetError
import com.bellatrixos.widgets.lang.bool
import com.bellatrixos.widgets.lang.num
import com.bellatrixos.widgets.lang.text
import com.bellatrixos.widgets.lang.textFields
import com.bellatrixos.widgets.lang.textOrNull
import com.bellatrixos.widgets.lang.urlEncode
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.flow.filter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.selects.select
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** The servers [name] is sent to, as kept with it. */
internal fun WidgetInstance.hosts(name: String): Value = Lst(program.secretHosts[name].orEmpty().map { Str(it) })

/** Writes the secrets, sealed, if they changed; all unset deletes the file. From the writer and from [stop], so one at a time. */
@Synchronized
internal fun WidgetInstance.seal(values: List<Value>) {
    val file = secretFile ?: return
    if (values == lastSealed) return
    runCatching {
        if (values.all { it == Null || it == Str("") }) {
            file.delete()
        } else {
            val json =
                Json.write(
                    Obj(
                        secrets.indices.associate {
                            val name = program.globals[secrets[it]].name
                            name to Obj(mapOf("value" to values[it], "hosts" to hosts(name)))
                        },
                    ),
                ) ?: return
            writeAtomically(file, services.seal(json.toByteArray()) ?: error("no key to encrypt them with"))
        }
        lastSealed = values
    }.onFailure { report("couldn't keep the secrets: ${it.message}") }
}

internal fun WidgetInstance.restore() {
    val file = savedFile?.takeIf { persisted.isNotEmpty() && it.exists() } ?: return
    val text = runCatching { file.readText() }.getOrNull() ?: return
    for ((i, v) in PersistedValues.decode(program, text, System.currentTimeMillis() / 1000.0)) write(i, v)
    lastSaved = persisted.map { read(it) }
}

/** Writes the persisted values if they changed since the last write. From the writer and from [stop], so one at a time. */
@Synchronized
internal fun WidgetInstance.save(values: List<Value>) {
    val file = savedFile ?: return
    if (values == lastSaved) return
    val text = PersistedValues.encode(program, values, System.currentTimeMillis() / 1000)
    runCatching {
        writeAtomically(file, text.toByteArray())
        lastSaved = values
    }.onFailure { report("couldn't save persisted values: ${it.message}") }
}

internal fun WidgetInstance.unseal() {
    val file = secretFile?.takeIf { secrets.isNotEmpty() && it.exists() } ?: return
    // As if just written: one that can't be read (another install's key, or a keystore not ready yet) stays for the
    // next start, rather than being deleted as all unset, until a secret is set again.
    lastSealed = secrets.map { read(it) }
    val unreadable = "couldn't read the secrets it kept, so it asks for them again"
    val text = runCatching { file.readBytes() }.getOrNull()?.let(services::unseal)?.toString(Charsets.UTF_8) ?: return report(unreadable)
    val saved = (runCatching { Json.parse(text) }.getOrNull() as? Obj)?.fields ?: return report(unreadable)
    for (i in secrets) {
        val name = program.globals[i].name
        // Sealed for other servers: the file was changed to send it elsewhere, so it's asked for again.
        if ((saved[name] as? Obj)?.fields?.get("hosts") == hosts(name)) (saved[name] as Obj).fields["value"]?.let { write(i, it) }
    }
    lastSealed = secrets.map { read(it) }
}
