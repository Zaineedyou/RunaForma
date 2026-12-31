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

private const val TAG = "bootstrap"
internal const val NETWORK_TRIES = 3
internal const val TARBALL_SPACE = 900_000_000L
internal const val SYSTEM_SPACE = 2_100_000_000L
internal const val CLIAMP_VERSION = "v2.3.0"
internal const val CLIAMP_URL = "https://github.com/bjarneo/cliamp/releases/download/$CLIAMP_VERSION/cliamp-linux-arm64"
internal const val CLIAMP_SHA256 = "827b4aa879feecab33ea621dc1460c60ffa765c210b5046d679ce5a4073d2b32"


/**
 * Sets up the Void Linux rootfs and keeps it current. Ported 1:1 from
 * RunaForma's Bootstrap for the parts a terminal needs; the coding-agent
 * steps are intentionally not part of this port.
 */
class Bootstrap(
    internal val context: Context,
    internal val proot: Proot,
    private val packages: Packages,
) {
    private val _state = MutableStateFlow<LinuxState>(LinuxState.Checking)
    val state = _state.asStateFlow()

    val isInstalled get() = _state.value == LinuxState.Installed

    /** An install was started (and may still need to finish), or one finished. */
    val wanted get() = journal.setupComplete || choiceFile.exists()

    private val _updates = MutableStateFlow<JobState>(JobState.Idle)
    val updates = _updates.asStateFlow()

    internal val log = OutputTail(200)
    val distro: Distro get() = Distro.active

    init {
        Distro.chosen = distro
    }

    internal val journal = StepJournal(File(proot.filesDir, distro.state("rootfs-steps.json")))

    private val choiceFile get() = File(proot.filesDir, distro.state("setup-agents"))

    /** Kept for parity: the file's existence marks a started install. */
    fun choose(picked: List<String> = emptyList()) {
        proot.filesDir.mkdirs()
        choiceFile.writeText(picked.joinToString("") { it + "\n" })
    }

    /** The coding agents picked for setup, in the order they were listed. */
    val chosenAgents: List<Agent>
        get() = runCatching { choiceFile.readLines() }.getOrDefault(emptyList()).mapNotNull { bin -> AGENTS.find { it.bin == bin } }

    private var stage = Stage.Download
    private var step = ""

    private val steps get() =
        listOf(
            Step("rootfs", Stage.Download, R.string.linux_step_download, network = true) { installRootfs() },
            Step("etc-2", Stage.Configure, R.string.linux_step_configure, network = false) { configure() },
            // foot aborts if either include is missing. RunaForma's theme isn't part of
            // this port, so seed both targets. The new id also migrates installs whose
            // foot.ini still points at the old state path.
            Step(
                "foot-includes-2",
                Stage.Configure,
                R.string.linux_step_foot,
                network = false,
                isDone = {
                    File(proot.rootfs, "root/.config/foot/foot.ini").readTextOrNull() == FOOT_INI &&
                        File(proot.home, ".local/state/bellatrix/current/theme/foot.ini").isFile &&
                        File(proot.home, TerminalFont.PATH.removePrefix("~/")).isFile
                },
            ) { ensureFootIncludes() },
            Step("forks-1", Stage.Configure, R.string.linux_step_forks, network = false, isDone = { journal.setupComplete }) { checkForks() },
            Step("packages-${distro.id}-1", Stage.Packages, R.string.linux_step_packages, network = true) { guest(distro.installScript()) },
            Step("keymap-1", Stage.Packages, R.string.linux_step_keymap, network = false, isDone = { proot.keymap.exists() }) { compileKeymap() },
            Step("fonts-1", Stage.Packages, R.string.linux_step_fonts, network = true, optional = true) {
                guest("timeout 400 sh -c ${shellQuote(distro.fontsScript())}")
            },
            Step(
                "cliamp-$CLIAMP_VERSION",
                Stage.Packages,
                R.string.linux_step_cliamp,
                network = true,
                optional = true,
                // A failed optional download isn't marked done, but a binary deleted later
                // must be fetched again as well: the drawer only lists Cliamp if it runs.
                isDone = { File(proot.rootfs, "usr/local/bin/cliamp").isFile },
            ) { installCliamp() },
            // Cliamp plays through ALSA; the guest only has PulseAudio, so without this it finds no
            // output device and quits, and its window goes with it.
            Step(
                "alsa-pulse-1",
                Stage.Packages,
                R.string.linux_step_alsa,
                network = true,
                optional = true,
                isDone = { hasAlsaPulsePlugin() && File(proot.rootfs, "etc/asound.conf").readTextOrNull() == ASOUND_CONF },
            ) { installAlsaPulse() },
            // The editor everywhere is nano (EDITOR, Explorer's Edit, the Editor entry). Installs made when micro
            // was the editor get it here; new ones have it in the package list already.
            Step(
                "nano-1",
                Stage.Packages,
                R.string.linux_step_nano,
                network = true,
                optional = true,
                isDone = { File(proot.rootfs, "usr/bin/nano").exists() },
            ) { guest("xbps-install -Sy nano") },
        )

    private fun Step.done() = isDone?.invoke() ?: (id in journal)

    private suspend fun Step.attempt() {
        repeat(if (network) NETWORK_TRIES - 1 else 0) { n ->
            try {
                return run()
            } catch (e: Exception) {
                if (e is NoRetry || e is CancellationException) throw e
                log.add(text(R.string.linux_log_retrying, "${e.message}", n + 2, NETWORK_TRIES))
                delay(5_000L * (n + 1))
            }
        }
        run()
    }

    suspend fun run() =
        withContext(Dispatchers.IO) {
            try {
                when {
                    journal.setupComplete -> update()
                    !choiceFile.exists() -> {
                        _state.value = LinuxState.NotInstalled
                        if (proot.rootfs.exists()) runCatching { deleteTree(proot.rootfs) }.onFailure { Log.e(TAG, "leftover rootfs", it) }
                        return@withContext
                    }
                    else -> setup()
                }
                _state.value = LinuxState.Installed
            } catch (e: Throwable) {
                if (cancelled) return@withContext
                Log.e(TAG, "setup failed", e)
                val message = e.message ?: e.toString()
                log.add(message)
                _state.value = LinuxState.Failed(stage, message, log.toList())
            }
        }

    @Volatile
    private var cancelled = false

    @Volatile
    internal var connection: HttpURLConnection? = null

    val cancellable get() = !journal.setupComplete && !cancelled

    fun cancel(): Boolean {
        if (!cancellable) return false
        cancelled = true
        connection?.disconnect()
        return true
    }

    internal fun checkCancelled() {
        if (cancelled) throw CancellationException("cancelled")
    }

    suspend fun install(picked: List<String> = emptyList()) {
        cancelled = false
        choose(picked)
        run()
    }

    /** Publishes a setup failure that happened outside [run], e.g. while preparing proot. */
    fun fail(e: Throwable) {
        if (cancelled) return
        Log.e(TAG, "setup failed before a step", e)
        val message = e.message ?: e.toString()
        log.add(message)
        _state.value = LinuxState.Failed(stage, message, log.toList())
    }

    suspend fun remove() =
        withContext(Dispatchers.IO) {
            _state.value = LinuxState.Removing
            backlog = emptyList()
            packages.lock.withLock {
                try {
                    deleteTree(proot.rootfs)
                } catch (e: Exception) {
                    Log.e(TAG, "rootfs not fully deleted", e)
                }
                journal.reset()
                choiceFile.delete()
                Distro.afterRemoval(proot.filesDir, distro)
                proot.keymap.delete()
                context.cacheDir.listFiles { f -> Distro.tarballPrefixes.any { f.name.startsWith(it) } }?.forEach { it.delete() }
                log.clear()
                cancelled = false
            }
            _state.value = LinuxState.NotInstalled
        }

    private suspend fun setup() {
        for (step in steps) {
            if (step.done()) continue
            checkCancelled()
            report(step.stage, text(step.label))
            try {
                step.attempt()
                journal.mark(step.id)
            } catch (e: Exception) {
                if (!step.optional || e is CancellationException) throw e
                log.add(text(R.string.linux_log_step_failed, text(step.label), "${e.message}"))
            }
        }
        checkCancelled()
        journal.completeSetup()
    }

    private suspend fun update() {
        val pending = steps.filterNot { it.done() }
        val blocking = pending.takeWhile { !it.network }
        for (step in blocking) {
            report(step.stage, text(step.label))
            step.run()
            journal.mark(step.id)
        }
        backlog = pending.drop(blocking.size)
    }

    private var backlog: List<Step> = emptyList()
    private val backlogRunning = AtomicBoolean(false)

    /**
     * Runs queued optional steps. A caller that taps Cliamp while the first install is
     * still running waits for it instead of briefly showing "not installed".
     */
    suspend fun runBacklog() {
        while (!backlogRunning.compareAndSet(false, true)) delay(100)
        try {
            runSteps()
        } finally {
            backlogRunning.set(false)
        }
    }

    private suspend fun runSteps() =
        withContext(Dispatchers.IO) {
            val todo = backlog.filterNot { it.done() }
            if (todo.isEmpty()) return@withContext
            for (step in todo) {
                _updates.value = JobState.Working(step.label, emptyList())
                try {
                    packages.lock.withLock { step.attempt() }
                    journal.mark(step.id)
                } catch (e: Throwable) {
                    Log.w(TAG, "update step ${step.id} failed", e)
                    _updates.value = JobState.Failed(log.toList().takeLast(12) + (e.message ?: e.toString()))
                    return@withContext
                }
            }
            _updates.value = JobState.Idle
        }

    internal fun report(
        stage: Stage,
        step: String,
        progress: Float? = null,
    ) {
        this.stage = stage
        this.step = step
        if (journal.setupComplete && _state.value == LinuxState.Installed) return
        // Keep a live, terminal-like history of every step so the process log
        // updates while download/unpack are running, not only on failure.
        if (log.lastOrNull() != step) log.add(step)
        _state.value = LinuxState.Installing(stage, step, progress, log.toList())
    }


    /** Whether ALSA's PulseAudio plugin is in the guest, wherever its libraries are. */
    internal fun text(
        @StringRes id: Int,
        vararg args: Any,
    ) = context.getString(id, *args)

    internal fun guest(script: String) {
        log.add("$ $script")
        val code = proot.run(script) { line -> if (log.add(line)) report(stage, step) }
        check(code == 0) { text(R.string.linux_error_command, script.take(60), code) }
    }

    companion object {
        /** ALSA's default device is PulseAudio, which is where the audio bridge listens. */
        val ASOUND_CONF =
            """
            # Written by RunaForma: ALSA apps (such as Cliamp) play through the PulseAudio that feeds the phone.
            pcm.!default {
                type pulse
                hint.description "Phone audio (PulseAudio)"
            }
            ctl.!default {
                type pulse
            }
            """.trimIndent() + "\n"

        val FOOT_INI =
            """
            [main]
            include=~/.local/state/bellatrix/current/theme/foot.ini
            term=xterm-256color
            include=${TerminalFont.PATH}
            pad=8x8
            workers=0
            selection-target=both

            [scrollback]
            lines=10000
            multiplier=7.0

            [cursor]
            style=block
            blink=no

            [key-bindings]
            clipboard-copy=Control+Insert Control+Shift+c XF86Copy
            primary-paste=none
            clipboard-paste=Shift+Insert Control+Shift+v XF86Paste
            """.trimIndent() + "\n"
    }
}
