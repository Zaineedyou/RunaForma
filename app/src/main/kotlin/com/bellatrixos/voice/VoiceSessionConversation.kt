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
import com.bellatrixos.voice.VoiceSession.Companion.RESUME_MS
import com.bellatrixos.voice.VoiceSession.Entry
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/** The conversation aside for [resume] and a new one begun; the agent is stopped when it was in the old one. */
internal fun VoiceSession.putAside() {
    val a = agent ?: return
    if (!said()) return
    val id = session
    stopAgent()
    if (id != null) keepPrevious(a, id, transcript.toList())
    transcript.clear()
    saveTranscript()
    files.execute { sessionFile(a.bin).delete() }
    session = null
    notice = null
}

internal fun VoiceSession.keepPrevious(
    a: Agent,
    id: String,
    lines: List<Entry>,
) {
    writeLines(previousTranscriptFile(a.bin), lines)
    writeFile(previousSessionFile(a.bin), json("id" to id, "at" to System.currentTimeMillis()).toString())
    canResume = true
}

/** [to]'s conversation: the last one when it's recent, or, with [anyAge] (to be put aside), whatever its age. */
internal fun VoiceSession.load(
    to: Agent,
    anyAge: Boolean = false,
) {
    agent = to
    always.clear()
    // The last agent's trouble isn't this one's.
    notice = null
    transcript.clear()
    canResume = previousSessionFile(to.bin).isFile
    val last = readJson(sessionFile(to.bin))
    val fresh = last != null && (anyAge || System.currentTimeMillis() - last.optLong("at") < RESUME_MS)
    session = if (fresh) last!!.optString("id").ifEmpty { null } else null
    if (fresh) {
        transcript += readLines(transcriptFile(to.bin))
        if (last!!.optBoolean("busy")) transcript += Entry("note", str(R.string.voice_note_task_stopped))
    }
}
