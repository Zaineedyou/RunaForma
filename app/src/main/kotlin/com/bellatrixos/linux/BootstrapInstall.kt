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

/** The rootfs download, unpack and guest configuration pipeline. */
internal fun Bootstrap.installCliamp() {
    val target = File(proot.rootfs, "usr/local/bin/cliamp")
    val tmp = File(target.parentFile, ".cliamp.download")
    val digest = MessageDigest.getInstance("SHA-256")
    val conn = openHttp(CLIAMP_URL, 10_000, 20_000)
    try {
        conn.useCaches = false
        if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $CLIAMP_URL")
        target.parentFile?.mkdirs()
        DigestInputStream(conn.inputStream, digest).use { input ->
            tmp.outputStream().use { out ->
                input.copyTo(out, 1 shl 16)
                out.fd.sync()
            }
        }
    } finally {
        conn.disconnect()
    }
    if (digest.digest().hex() != CLIAMP_SHA256) {
        tmp.delete()
        error(text(R.string.linux_error_cliamp_mismatch, CLIAMP_VERSION))
    }
    tmp.setExecutable(true, false)
    if (!tmp.renameTo(target)) {
        tmp.delete()
        error(text(R.string.linux_error_cant_replace, target))
    }
}

internal fun Bootstrap.compileKeymap() {
    guest(
        "xkbcli compile-keymap --layout us > /tmp/keymap.xkb || " +
            "/usr/lib/xkbcommon/xkbcli-compile-keymap --layout us > /tmp/keymap.xkb || " +
            "/usr/libexec/xkbcommon/xkbcli-compile-keymap --layout us > /tmp/keymap.xkb",
    )
    writeAtomically(proot.keymap, proot.hostFile("/tmp/keymap.xkb").readBytes() + 0)
}

/** Write FOOT_INI and create both files it includes; foot exits when an include is absent. */
internal fun Bootstrap.ensureFootIncludes() {
    File(proot.rootfs, "root/.config/foot/foot.ini").apply {
        parentFile?.mkdirs()
        writeText(Bootstrap.FOOT_INI)
    }
    val theme = File(proot.home, ".local/state/bellatrix/current/theme/foot.ini")
    val font = File(proot.home, TerminalFont.PATH.removePrefix("~/"))
    theme.parentFile?.mkdirs()
    if (!theme.isFile) theme.writeText("# RunaForma: no RunaForma theme is installed.\n")
    font.parentFile?.mkdirs()
    if (!font.isFile) font.writeText("[main]\nfont=JetBrains Mono:size=8.0\n")
}

internal fun Bootstrap.configure() {
    val root = proot.rootfs
    File(root, "etc/resolv.conf").apply {
        delete()
        writeText(LinuxDns.resolvConf(emptyList(), null))
    }
    File(root, "etc/hosts").writeText("127.0.0.1 localhost\n::1 localhost\n")
    File(root, "etc/locale.conf").writeText("LANG=C.UTF-8\n")
    // foot.ini: RunaForma's phone-sized defaults, with our font include.
    File(root, "root/.config/foot/foot.ini").apply {
        parentFile?.mkdirs()
        writeText(Bootstrap.FOOT_INI)
    }
    ensureFootIncludes()
}

private fun Bootstrap.skipEntry(name: String) =
    name == "boot" ||
        name.startsWith("boot/") ||
        name.startsWith("usr/lib/firmware/") ||
        name.startsWith("usr/lib/modules/") ||
        name.startsWith("dev/")

private fun Bootstrap.writeEntry(tar: TarArchiveInputStream, entry: org.apache.commons.compress.archivers.tar.TarArchiveEntry, root: File, file: File, name: String) {
    runCatching {
        file.parentFile?.mkdirs()
        when {
            entry.isDirectory -> file.mkdirs()
            entry.isSymbolicLink -> {
                file.delete()
                runCatching { Os.symlink(entry.linkName, file.path) }.onFailure {
                    log.add("$name: symlink skipped (${it.message ?: it.javaClass.simpleName})")
                }
            }
            entry.isLink -> {
                val target = File(root, entry.linkName.removePrefix("./"))
                if (target.exists()) target.copyTo(file, overwrite = true)
                else file.createNewFile()
            }
            entry.isFile -> file.outputStream().use { tar.copyTo(it) }
            else -> Unit
        }
        if (!entry.isSymbolicLink) runCatching { Os.chmod(file.path, entry.mode and 0x1ff or 0x180) }
    }.onFailure { e ->
        log.add("$name: ${e.message ?: e.javaClass.simpleName}")
    }
}

private fun Bootstrap.extract(
    tarball: File,
    xz: Boolean,
) {
    report(Stage.Extract, text(R.string.linux_step_extract_start), 0f)
    val root = proot.rootfs
    deleteTree(root)
    requireSpace(SYSTEM_SPACE)
    root.mkdirs()
    journal.reset()
    val total = tarball.length()
    val counter = CountingInputStream(tarball.inputStream())
    val raw = BufferedInputStream(counter, 1 shl 16)
    val decompressed =
        try {
            if (xz) XZCompressorInputStream(raw) else GZIPInputStream(raw, 1 shl 16)
        } catch (e: Throwable) {
            throw NoRetry("can't open the Linux archive (${e.message ?: e.javaClass.simpleName})", e)
        }
    TarArchiveInputStream(decompressed).use { tar ->
        var count = 0
        var lastReport = counter.count
        while (true) {
            checkCancelled()
            val entry = try {
                tar.nextEntry ?: break
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                throw NoRetry("tar archive error: ${e.message ?: e.javaClass.simpleName}", e)
            }
            val name = entry.name.removePrefix("./").trimEnd('/')
            if (name.isEmpty() || skipEntry(name)) continue
            val file = File(root, name)
            writeEntry(tar, entry, root, file, name)
            count++
            // Report by compressed bytes too: a single large file can take a long
            // time and must not look like the unpack froze at 0%.
            if (count % 100 == 0 || counter.count - lastReport >= (4L shl 20)) {
                lastReport = counter.count
                report(
                    Stage.Extract,
                    context.resources.getQuantityString(R.plurals.linux_step_extracted, count, count),
                    counter.count.toFloat() / total,
                )
            }
        }
    }
    report(Stage.Extract, text(R.string.linux_step_extract_start), 1f)
}

private fun Bootstrap.download(
    conn: HttpURLConnection,
    partial: File,
    validator: File,
) {
    val have = if (partial.exists() && validator.exists()) partial.length() else 0L
    if (have > 0) {
        conn.setRequestProperty("Range", "bytes=$have-")
        conn.setRequestProperty("If-Range", validator.readText())
    }
    val resumed = conn.responseCode == HttpURLConnection.HTTP_PARTIAL
    if (conn.responseCode !in 200..299) error(text(R.string.linux_error_http, conn.responseCode))
    val start = if (resumed) have else 0L
    val total = conn.contentLengthLong.let { if (it > 0) it + start else -1L }
    (conn.getHeaderField("ETag") ?: conn.getHeaderField("Last-Modified"))?.let(validator::writeText) ?: validator.delete()
    conn.inputStream.use { input ->
        FileOutputStream(partial, resumed).use { out ->
            val buf = ByteArray(1 shl 16)
            var done = start
            var lastReport = 0L
            while (true) {
                checkCancelled()
                val n = input.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)
                done += n
                if (done - lastReport > 4 shl 20) {
                    lastReport = done
                    report(
                        Stage.Download,
                        if (total > 0) text(R.string.linux_step_downloaded, done shr 20, total shr 20) else text(R.string.linux_step_downloaded_unknown, done shr 20),
                        if (total > 0) done.toFloat() / total else null,
                    )
                }
            }
        }
    }
    check(total <= 0 || partial.length() == total) { text(R.string.linux_error_cut_short) }
}

private fun Bootstrap.verify(
    file: File,
    expected: String,
) {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().use { input ->
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            digest.update(buf, 0, n)
        }
    }
    if (digest.digest().hex() != expected.lowercase()) {
        file.delete()
        error("the download doesn't match its checksum; retry")
    }
}

private fun Bootstrap.obtainTarball(source: RootfsSource): File {
    val external = context.getExternalFilesDir(null)?.let { File(it, source.file) }
    if (external != null && external.exists()) return external
    val target = File(context.cacheDir, source.file)
    if (target.exists()) return target
    val partial = File(context.cacheDir, "${source.file}.part")
    val validator = File(context.cacheDir, "${source.file}.version")
    requireSpace(TARBALL_SPACE - (if (partial.exists()) partial.length() else 0L) + SYSTEM_SPACE)
    report(Stage.Download, text(R.string.linux_step_download), 0f)
    val conn = openHttp(source.url)
    connection = conn
    try {
        checkCancelled()
        download(conn, partial, validator)
    } finally {
        connection = null
        conn.disconnect()
    }
    checkCancelled()
    check(partial.renameTo(target)) { text(R.string.linux_error_move_download) }
    validator.delete()
    source.sha256?.let { verify(target, it) }
    return target
}

private fun Bootstrap.openHttp(
    url: String,
    connectTimeout: Int = 15_000,
    readTimeout: Int = 30_000,
): HttpURLConnection {
    val conn = URL(url).openConnection() as HttpURLConnection
    conn.connectTimeout = connectTimeout
    conn.readTimeout = readTimeout
    conn.instanceFollowRedirects = true
    return conn
}

private fun Bootstrap.outOfSpace(e: Exception) = NoRetry(text(R.string.linux_error_out_of_space, gigabytes(TARBALL_SPACE + SYSTEM_SPACE)), e)

private fun Bootstrap.requireSpace(bytes: Long) {
    val free = proot.filesDir.usableSpace
    if (free < bytes) throw NoRetry(text(R.string.linux_error_no_space, gigabytes(bytes), gigabytes(free)))
}

internal fun Bootstrap.installRootfs() {
    check(!journal.setupComplete) { "refusing to replace a set-up system" }
    deleteTree(proot.rootfs)
    val source = distro.resolveRootfs()
    val tarball =
        try {
            obtainTarball(source)
        } catch (e: Exception) {
            throw if (e.outOfSpace()) outOfSpace(e) else e
        }
    try {
        extract(tarball, source.xz)
    } catch (e: Exception) {
        if (e is NoRetry || e is CancellationException || e.outOfSpace()) {
            runCatching { deleteTree(proot.rootfs) }
            throw if (e is NoRetry || e is CancellationException) e else outOfSpace(e)
        }
        if (tarball.parentFile == context.cacheDir) tarball.delete()
        throw e
    }
    tarball.delete()
}
