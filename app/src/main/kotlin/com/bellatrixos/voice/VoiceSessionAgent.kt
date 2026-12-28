package com.bellatrixos.voice

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.bellatrixos.R
import com.bellatrixos.linux.AGENTS
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.AgentStore
import com.bellatrixos.linux.JobState
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.killTree
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.ui.voice.Speaker
import com.bellatrixos.ui.voice.Speech
import com.bellatrixos.voice.VoiceSession.Approval
import com.bellatrixos.voice.VoiceSession.Companion.IDLE_STOP_MS
import com.bellatrixos.voice.VoiceSession.Companion.PROGRESS_MS
import com.bellatrixos.voice.VoiceSession.Companion.TAG
import com.bellatrixos.voice.VoiceSession.Companion.failure
import com.bellatrixos.voice.VoiceSession.Entry
import com.bellatrixos.voice.VoiceSession.Phase
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

internal fun VoiceSession.start() {
    val a = agent ?: return
    // Lines go to the process this link started, never to one started after it (a switch, a restart).
    var to: Process? = null
    val l = VOICE_LINKS.getValue(a.bin).invoke { line -> to?.let { p -> writer.execute { write(p, line) } } }
    link = l
    toldTyping = false
    sent = 0
    complaints.clear()
    phase = Phase.Starting
    val p =
        runCatching { proot.process(a.prepared(l.command(session))).redirectErrorStream(false).start() }.getOrElse {
            phase = Phase.Off
            notice = str(R.string.voice_cant_start, a.name, it.message.orEmpty())
            return
        }
    process = p
    to = p
    val opening = l.open(session)
    trace('$', "start ${a.bin}" + (session?.let { " resuming $it" } ?: ""))
    // Stopping the agent closes its pipes under these readers: that ends them, it isn't an error.
    Thread({
        runCatching {
            p.inputStream.bufferedReader().forEachLine { line ->
                trace('<', line)
                main.post {
                    if (process === p) {
                        // A bug in what an event does is logged; it never takes the launcher down.
                        runCatching { events(read(l, line)) }.onFailure { Log.w(TAG, "couldn't handle the agent's line", it) }
                    }
                }
            }
        }
        runCatching { p.waitFor() }
        main.post { exited(p) }
    }, "voice-read").apply { isDaemon = true }.start()
    Thread({
        runCatching {
            p.errorStream.bufferedReader().forEachLine { line ->
                trace('!', line)
                main.post { if (process === p) complain(line) }
            }
        }
    }, "voice-err").apply { isDaemon = true }.start()
    events(opening)
    startWatch()
}

/** What [line] means; a line it can't make sense of is logged and skipped, it never takes the launcher down. */
internal fun VoiceSession.read(
    l: AgentLink,
    line: String,
): List<LinkEvent> =
    runCatching { l.read(line) }.getOrElse {
        Log.w(TAG, "couldn't read the agent's line", it)
        emptyList()
    }

internal fun VoiceSession.write(
    p: Process,
    line: String,
) {
    trace('>', line)
    runCatching {
        p.outputStream.write((line + "\n").toByteArray())
        p.outputStream.flush()
    }.onFailure { Log.w(TAG, "couldn't write to the agent", it) }
}

internal fun VoiceSession.stopAgent() {
    val p = process ?: return
    process = null
    if (turns > 0) saveSession(busy = true)
    speaker.stop()
    approvals.clear()
    turns = 0
    endReply()
    phase = Phase.Off
    files.execute { killTree(p) }
}

internal fun VoiceSession.scheduleIdleStop() {
    main.removeCallbacks(idleStop)
    if (screens == 0) main.postDelayed(idleStop, IDLE_STOP_MS)
}

internal fun VoiceSession.exited(p: Process) {
    if (process !== p) return
    process = null
    val code = runCatching { p.exitValue() }.getOrDefault(-1)
    val said = complaints.joinToString(" ").lowercase()
    Log.i(TAG, "${agent?.bin} exited $code: ${said.takeLast(300)}")
    val wasBusy = busy
    turns = 0
    approvals.clear()
    endReply()
    if (session != null && Regex("no conversation|not found|invalid session").containsMatchIn(said)) {
        agent?.let { sessionFile(it.bin).delete() }
        session = null
        transcript += Entry("note", str(R.string.voice_note_cant_continue))
        saveTranscript()
        return start()
    }
    if (restarts < 3 && screens > 0) {
        restarts++
        start()
        if (wasBusy) notice = str(R.string.voice_restarted, name)
    } else {
        phase = Phase.Off
        if (wasBusy || screens > 0) notice = str(R.string.voice_stopped, name, complaints.lastOrNull().orEmpty().take(200))
    }
}

internal fun VoiceSession.complain(line: String) {
    complaints.addLast(line)
    while (complaints.size > 20) complaints.removeFirst()
}

internal fun VoiceSession.events(list: List<LinkEvent>) {
    if (list.isEmpty()) return
    lastEvent = System.currentTimeMillis()
    for (e in list) {
        when (e) {
            is LinkEvent.Session -> {
                session = e.id
                saveSession()
            }
            LinkEvent.Ready -> if (phase == Phase.Starting) phase = Phase.Idle
            LinkEvent.ResumeFailed -> {
                transcript += Entry("note", str(R.string.voice_note_cant_continue))
                saveTranscript()
            }
            is LinkEvent.Text -> {
                heardBack = true
                var d = e.text
                if (afterTool && reply.isNotEmpty() && !reply.last().isWhitespace()) d = " " + d.trimStart()
                afterTool = false
                buffer += d
                reply += d
                handOver(final = false)
                if (phase != Phase.Approval) phase = Phase.Working
            }
            LinkEvent.Working -> {
                heardBack = true
                handOver(final = true)
                afterTool = true
                if (System.currentTimeMillis() - lastSaid > PROGRESS_MS) say(spoken(R.string.voice_say_moment))
                if (phase != Phase.Approval) phase = Phase.Working
            }
            is LinkEvent.Step -> {
                steps += (if (e.sub) "  " else "") + shown(e.act)
                while (steps.size > 50) steps.removeAt(0)
                for (path in e.images) keepImage(path)
            }
            is LinkEvent.Ask -> {
                heardBack = true
                val a = Approval(e.id, e.act, shown(e.act), said(e.act), e.detail.take(400), e.key)
                if (approveAll || Steps.covered(e.key, always)) {
                    link?.answer(e.id, true, false, null)
                } else {
                    approvals += a
                    if (approvals.size == 1) {
                        phase = Phase.Approval
                        announce(a)
                    }
                }
            }
            is LinkEvent.Done -> {
                // Not an answer to a prompt (Claude ends a failed --resume with an error result): nothing to say.
                val prompted = turns > 0
                turns = (turns - 1).coerceAtLeast(0)
                doneAt = System.currentTimeMillis()
                restarts = 0
                val had = reply.isNotBlank() || keptEarly || transcript.lastOrNull()?.who == "image"
                val said = reply
                keptEarly = false
                endReply()
                saveSession()
                if (prompted && e.error != null) {
                    say(spoken(R.string.voice_say_failed))
                    notice = failure(e.error, said).take(200).ifEmpty { str(R.string.voice_failed) }
                } else if (prompted && !had && !e.cancelled) {
                    notice = str(R.string.voice_nothing_to_say, name)
                }
                if (turns == 0) {
                    settle()
                    scheduleIdleStop()
                }
            }
            is LinkEvent.Retrying -> notice = str(R.string.voice_retrying, e.error)
            // It can't take prompts (not signed in): stopped, so the next one starts it again rather than waiting forever.
            is LinkEvent.Failed -> {
                stopAgent()
                notice = "$name: " + e.message.ifEmpty { str(R.string.voice_failed) }
                return
            }
        }
    }
}

/** The phase once something's done: a question waiting, the task going on, or nothing. */
internal fun VoiceSession.settle() {
    phase = if (approvals.isNotEmpty()) Phase.Approval else if (busy) Phase.Working else Phase.Idle
}

internal fun VoiceSession.announce(a: Approval) = say(spoken(R.string.voice_say_wants, name, said(a.act, aloud = true)))

/** Text in the launcher's language: the application's resources follow the language picked in the launcher. */
internal fun VoiceSession.str(
    id: Int,
    vararg args: Any,
) = context.getString(id, *args)
