package com.bellatrixos.linux

private const val FORK_CHECK_SECONDS = 30L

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

/** Guest sound and fork checks for [Bootstrap]. */
internal fun Bootstrap.hasAlsaPulsePlugin() =
    File(proot.rootfs, "usr/lib").walkTopDown().maxDepth(2).any { it.name == "libasound_module_pcm_pulse.so" }

/** ALSA apps (Cliamp) play through PulseAudio, so through the bridge to the phone. */
internal fun Bootstrap.installAlsaPulse() {
    if (!hasAlsaPulsePlugin()) {
        guest("xbps-install -Sy alsa-lib && { xbps-install -y alsa-plugins-pulseaudio || xbps-install -y alsa-plugins-pulse; }")
        check(hasAlsaPulsePlugin()) { "ALSA's PulseAudio plugin isn't in the guest after installing it" }
    }
    writeAtomically(File(proot.rootfs, "etc/asound.conf"), Bootstrap.ASOUND_CONF.toByteArray())
}

internal fun Bootstrap.checkForks() {
    val process = proot.process("echo forks | cat").start()
    val output = StringBuffer()
    val reader = thread(isDaemon = true) { runCatching { process.inputStream.bufferedReader().forEachLine { output.appendLine(it) } } }
    if (process.waitFor(FORK_CHECK_SECONDS, TimeUnit.SECONDS)) {
        reader.join(1_000)
        output.lines().forEach(log::add)
        check(process.exitValue() == 0 && "forks" in output) { text(R.string.linux_error_cant_run, process.exitValue()) }
        return
    }
    process.destroyForcibly()
    proot.killAll()
    log.add("a guest command that starts another one didn't finish in $FORK_CHECK_SECONDS s (kernel ${System.getProperty("os.version")})")
    error(text(R.string.linux_error_kernel))
}

