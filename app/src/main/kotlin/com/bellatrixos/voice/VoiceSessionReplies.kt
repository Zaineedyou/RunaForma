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
import com.bellatrixos.voice.VoiceSession.Companion.DOES
import com.bellatrixos.voice.VoiceSession.Companion.SENTENCE
import com.bellatrixos.voice.VoiceSession.Companion.spokenText
import com.bellatrixos.voice.VoiceSession.Entry
import java.io.File
import java.util.concurrent.Executors
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

/**
 * Text said aloud: in the language replies are read in, when the launcher has its text in it, so a German voice
 * doesn't read the launcher's English; else the launcher's.
 */
internal fun VoiceSession.spoken(
    id: Int,
    vararg args: Any,
) = AppLanguage.stringIn(context, speaker.locale, id, *args) ?: str(id, *args)

/** What it wants to do, after "Claude Code wants to": "read x.png"; [aloud], in the language it's said in. */
internal fun VoiceSession.said(
    act: Act,
    aloud: Boolean = false,
): String {
    val id = if (act.verb == Act.Verb.Tool && act.what.isEmpty()) R.string.voice_do_tool_unknown else DOES.getValue(act.verb)
    return if (aloud) spoken(id, act.what) else str(id, act.what)
}

/** Finished sentences to the voice as soon as they're complete; the rest when the reply ends. */
internal fun VoiceSession.handOver(final: Boolean) {
    while (true) {
        val m = SENTENCE.find(buffer) ?: break
        if (m.range.last + 1 == buffer.length && !final && !buffer.endsWith("\n")) break
        say(buffer.substring(0, m.range.last + 1))
        buffer = buffer.substring(m.range.last + 1)
    }
    if (final && buffer.isNotBlank()) say(buffer)
    if (final) buffer = ""
}

internal fun VoiceSession.say(text: String) {
    if (typing) return
    val clean = spokenText(text)
    if (clean.isEmpty()) return
    lastSaid = System.currentTimeMillis()
    speaker.speak(clean)
}

/** The reply so far into the transcript, as its own paragraph. */
internal fun VoiceSession.endReply() {
    handOver(final = true)
    keepReply()
    afterTool = false
}

/** What's written of the reply into the transcript, while the voice goes on with it: what follows is a new paragraph. */
internal fun VoiceSession.keepReply() {
    if (reply.isNotBlank()) {
        transcript += Entry("agent", reply.trim())
        saveTranscript()
    }
    reply = ""
}

/** A picture it read, like a widget's preview: copied now, as the next owl-check overwrites it, after what it said so far. */
internal fun VoiceSession.keepImage(guestPath: String) {
    val source = proot.guestFile(guestPath)?.takeIf { it.isFile } ?: return
    endReply()
    val images = File(dir, "images").apply { mkdirs() }
    images.listFiles()?.sortedBy { it.name }?.dropLast(29)?.forEach { it.delete() }
    val copy = File(images, "${System.nanoTime()}.${source.extension.lowercase()}")
    runCatching { source.copyTo(copy) }.onFailure { return }
    // The same picture again with nothing in between: just the newer one.
    transcript.lastOrNull()?.takeIf { it.who == "image" && it.text.substringAfterLast('|') == guestPath }?.let {
        File(it.text.substringBefore('|')).delete()
        transcript.removeAt(transcript.lastIndex)
    }
    transcript += Entry("image", copy.path + "|" + guestPath)
    saveTranscript()
}

internal fun VoiceSession.startWatch() {
    main.removeCallbacks(watch)
    main.postDelayed(watch, 1000)
}

internal fun VoiceSession.saveTranscript() {
    val a = agent ?: return
    writeLines(transcriptFile(a.bin), transcript)
}

internal fun VoiceSession.saveSession(busy: Boolean = this.busy) {
    val a = agent ?: return
    val id = session ?: return
    writeFile(sessionFile(a.bin), json("id" to id, "at" to System.currentTimeMillis(), "busy" to busy).toString())
}

internal fun VoiceSession.saveSettings() =
    writeFile(
        settingsFile,
        json("agent" to agent?.bin, "approveAll" to approveAll, "typing" to typing, "language" to language, "voice" to voice, "rate" to rate.toDouble()).toString(),
    )

internal fun VoiceSession.writeFile(
    file: File,
    text: String,
) = files.execute {
    runCatching {
        file.parentFile?.mkdirs()
        val tmp = File(file.path + ".tmp")
        tmp.writeText(text)
        tmp.renameTo(file)
    }
}

internal fun VoiceSession.readJson(file: File) = runCatching { JSONObject(file.readText()) }.getOrNull()

/** A conversation's lines, its last 200. */
internal fun VoiceSession.writeLines(
    file: File,
    lines: List<Entry>,
) = writeFile(file, JSONArray(lines.takeLast(200).map { json("who" to it.who, "text" to it.text) }).toString())

internal fun VoiceSession.readLines(file: File) =
    runCatching { JSONArray(file.readText()).objects().map { Entry(it.optString("who"), it.optString("text")) } }.getOrNull().orEmpty()
