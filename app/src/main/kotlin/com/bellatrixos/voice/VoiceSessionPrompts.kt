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
import com.bellatrixos.voice.VoiceSession.Companion.REMIND_EVERY
import com.bellatrixos.voice.VoiceSession.Companion.TALKING_NOTE
import com.bellatrixos.voice.VoiceSession.Companion.TYPING_NOTE
import com.bellatrixos.voice.VoiceSession.Companion.VOICE_REMINDER
import com.bellatrixos.voice.VoiceSession.Entry
import com.bellatrixos.voice.VoiceSession.Phase
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * What went to and came from the agent, for finding out why it misbehaves: ~/.cache/bellatrix/voice-agent.log in
 * Linux, readable from a terminal, cut in half when it passes 1 MB. Not in /tmp, which is emptied as the launcher
 * starts: an update or Android ending the process took the log of what went wrong with it.
 */
internal fun VoiceSession.trace(
    way: Char,
    line: String,
) = files.execute {
    runCatching {
        val log = File(proot.home, ".cache/bellatrix/voice-agent.log").apply { parentFile?.mkdirs() }
        if (log.length() > 1_000_000) log.writeText(log.readText().takeLast(500_000))
        log.appendText("${System.currentTimeMillis() % 100_000_000} $way ${line.take(4000)}\n")
    }
}

internal fun VoiceSession.transcriptFile(bin: String) = File(dir, "transcript-$bin.json")

internal fun VoiceSession.sessionFile(bin: String) = File(dir, "session-$bin.json")

internal fun VoiceSession.previousTranscriptFile(bin: String) = File(dir, "previous-transcript-$bin.json")

internal fun VoiceSession.previousSessionFile(bin: String) = File(dir, "previous-session-$bin.json")

/**
 * The one path that sends a prompt. Everything that adds a turn goes through here, including a spoken
 * alternative to a refused approval, so busy/watchdog/idle accounting can't be skipped.
 */
internal fun VoiceSession.sendPrompt(
    said: String,
    fresh: Boolean,
    record: Boolean = true,
) {
    if (said.isEmpty() || agent == null) return
    if (fresh) {
        steps.clear()
        since = System.currentTimeMillis()
    }
    turns++
    if (record) {
        transcript += Entry("you", said)
        saveTranscript()
    }
    saveSession()
    phase = Phase.Thinking
    lastEvent = System.currentTimeMillis()
    if (fresh) {
        asked = lastEvent
        heardBack = false
    }
    link?.prompt(withNote(said))
}

/**
 * [said] with what the agent should know first: that the user switched between typing and talking, and, for
 * an agent that got [VOICE_PROMPT] only with its first prompt (ACP), a reminder to keep it short now and then.
 */
internal fun VoiceSession.withNote(said: String): String {
    sent++
    val note =
        when {
            typing != toldTyping -> if (typing) TYPING_NOTE else TALKING_NOTE
            !typing && link?.instructed == false && sent % REMIND_EVERY == 0 -> VOICE_REMINDER
            else -> null
        }
    toldTyping = typing
    return if (note == null) said else "($note)\n\n$said"
}

/** Whether the user said anything in this conversation: one with only notes isn't worth keeping. */
internal fun VoiceSession.said() = transcript.any { it.who == "you" }
