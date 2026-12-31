package com.bellatrixos.linux

import android.content.Context
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import android.util.Log
import androidx.annotation.StringRes
import com.bellatrixos.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.xz.XZCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.DigestInputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.zip.GZIPInputStream
import kotlin.concurrent.thread

internal class NoRetry(message: String, cause: Throwable? = null) : IOException(message, cause)

internal fun Throwable.outOfSpace() =
    generateSequence(this) { it.cause }.any {
        (it is ErrnoException && it.errno == OsConstants.ENOSPC) || it.message?.contains("ENOSPC") == true
    }

internal fun gigabytes(bytes: Long) = "%.1f GB".format(bytes / 1e9)

internal class CountingInputStream(source: InputStream) : FilterInputStream(source) {
    var count = 0L
        private set

    override fun read(): Int = super.read().also { if (it >= 0) count++ }

    override fun read(
        b: ByteArray,
        off: Int,
        len: Int,
    ): Int = super.read(b, off, len).also { if (it > 0) count += it }
}

/** Idempotent step journal, replacing RunaForma's upgrade StepJournal. */
internal class StepJournal(private val file: File) {
    private val ids = HashSet<String>()

    @Volatile
    var setupComplete = false
        private set

    init {
        val lines = runCatching { file.readLines() }.getOrDefault(emptyList())
        setupComplete = lines.firstOrNull() == "setup"
        ids += lines.drop(1).filter { it.isNotEmpty() }
    }

    operator fun contains(id: String) = synchronized(this) { id in ids }

    @Synchronized
    fun mark(id: String) {
        ids += id
        save()
    }

    @Synchronized
    fun completeSetup() {
        setupComplete = true
        save()
    }

    @Synchronized
    fun reset() {
        ids.clear()
        setupComplete = false
        save()
    }

    private fun save() {
        file.parentFile?.mkdirs()
        writeAtomically(file, ((if (setupComplete) listOf("setup") else emptyList()) + ids.sorted()).joinToString("\n", postfix = "\n").toByteArray())
    }
}

/** The phases of a fresh install, in order. */
enum class Stage(
    @StringRes val label: Int,
) {
    Download(R.string.linux_stage_download),
    Extract(R.string.linux_stage_extract),
    Configure(R.string.linux_stage_configure),
    Packages(R.string.linux_stage_packages),
}

sealed interface LinuxState {
    data object Checking : LinuxState
    data object NotInstalled : LinuxState

    data class Installing(
        val stage: Stage,
        val step: String,
        val progress: Float?,
        val log: List<String>,
    ) : LinuxState

    data class Failed(
        val stage: Stage,
        val message: String,
        val log: List<String>,
    ) : LinuxState

    data object Installed : LinuxState
    data object Removing : LinuxState
}

internal class Step(
    val id: String,
    val stage: Stage,
    @StringRes val label: Int,
    val network: Boolean,
    val optional: Boolean = false,
    val isDone: (() -> Boolean)? = null,
    val run: suspend () -> Unit,
)

/** Reads a small config file, or null when it is missing. */
internal fun File.readTextOrNull(): String? = takeIf { it.isFile }?.readText()

