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
import com.bellatrixos.system.AppLanguage
import com.bellatrixos.R
import com.bellatrixos.linux.AGENTS
import com.bellatrixos.linux.Agent
import com.bellatrixos.linux.AgentStore
import com.bellatrixos.linux.JobState
import com.bellatrixos.linux.Proot
import com.bellatrixos.linux.killTree
import com.bellatrixos.ui.voice.Speaker
import com.bellatrixos.ui.voice.Speech
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.Executors

/**
 * A spoken conversation with a coding agent in Linux: one agent CLI kept running through an [AgentLink], its reply
 * said sentence by sentence by [Speaker] as it streams in, its tool calls shown as steps, its questions as
 * approvals, the conversation kept per agent and continued when it's opened again. It belongs to the launcher, not
 * to a screen: leaving the voice screen doesn't stop a task. The agent is stopped when the screen has been closed
 * and nothing's happening for [IDLE_STOP_MS]. Main thread.
 */
class VoiceSession(
    internal val context: Context,
    internal val proot: Proot,
    internal val agents: AgentStore,
    internal val speaker: Speaker,
) {
    enum class Phase { Off, Starting, Idle, Thinking, Working, Approval }

    /** A line of the conversation: [who] is "you", "agent", "note" or "image" ([text] then a file in [dir]). */
    data class Entry(
        val who: String,
        val text: String,
    )

    /** A question: [label] as a step is shown, [said] as what it wants to do ("read x.png"), [detail] whole. */
    data class Approval(
        val id: String,
        val act: Act,
        val label: String,
        val said: String,
        val detail: String,
        val key: String,
    )

    /** The agents that can talk: installed, and with a link. */
    val voiceAgents: List<Agent> get() = agents.installed.filter { it.bin in VOICE_LINKS }

    /** Every agent with a link, installed or not, in RunaForma's order: the ones to pick from, installed when picked. */
    val linked: List<Agent> get() = AGENTS.filter { it.bin in VOICE_LINKS }

    /** Whether [agent] can talk here: one with a link. */
    fun talksTo(agent: Agent?) = agent != null && agent.bin in VOICE_LINKS

    /** An agent picked that wasn't installed: installing, or failed to (its log in [installState]); null otherwise. */
    var installing by mutableStateOf<Agent?>(null)

    val installState: JobState get() = installing?.let { agents.states[it.bin] } ?: JobState.Idle

    internal val scope = MainScope()

    /** Installs [to], picked though it isn't there, and talks to it once it is (not while a task runs). */
    fun install(to: Agent) {
        installing = to
        if (agents.states[to.bin] is JobState.Working) return
        scope.launch {
            if (!agents.install(to) || installing != to) return@launch
            installing = null
            if (agent == null) {
                wanted = to
                if (screens > 0) wake()
            } else if (screens > 0) {
                switchTo(to)
            } else {
                prefer(to)
            }
        }
    }

    /**
     * Whether the AI bar's mic opens the voice screen for [agent]: it talks here, and the phone can hear the user.
     * Without a speech recognizer there'd be no way to say anything, and the mic stays the microphone.
     */
    fun opensFor(agent: Agent?) = talksTo(agent) && Speech.available(context)

    /** The agent the screen opens with next, from the AI bar; null for the last one used. */
    internal var wanted: Agent? = null

    /** Talks to [to] when the screen opens, as the AI bar asks: now, or as it starts. Not while a task runs. */
    fun prefer(to: Agent) {
        if (!talksTo(to) || busy) return
        if (agent == null) {
            wanted = to
        } else if (to.bin != agent?.bin) {
            // Started as the screen opens ([wake]), after [openedAnew] has had its say: not twice.
            stopAgent()
            load(to)
            saveSettings()
            if (screens > 0) start()
        }
    }

    var agent by mutableStateOf<Agent?>(null)
    var phase by mutableStateOf(Phase.Off)
    val transcript = mutableStateListOf<Entry>()

    /** The reply being written now, before it joins [transcript]. */
    var reply by mutableStateOf("")

    /** This task's tool calls, the latest last. */
    val steps = mutableStateListOf<String>()

    /** The agent's questions waiting for an answer; the first is shown. */
    val approvals = mutableStateListOf<Approval>()

    /** Something to tell the user, like an error; null when there's nothing. */
    var notice by mutableStateOf<String?>(null)

    /** Whether [notice] says the agent isn't signed in ("Not logged in · Please run /login"), for a way to. */
    val needsLogin get() = notice?.let(::needsLogin) == true

    /** Signing in, in the agent's own terminal: this one stops, so the next prompt starts it signed in. */
    fun loggingIn() {
        stopAgent()
        notice = null
    }

    /** When the task in progress started (ms), for the time shown. */
    var since by mutableLongStateOf(0L)

    /** Prompts sent and not answered yet. */
    var turns by mutableIntStateOf(0)
    val busy get() = turns > 0

    /** Every question answered yes without asking. */
    var approveAll by mutableStateOf(false)

    /** The user types and reads instead of talking: nothing is said aloud. */
    var typing by mutableStateOf(false)

    /** Whether the agent was last told the user types: it starts out knowing it's a voice conversation. */
    internal var toldTyping = false

    /** A conversation put aside by a new one, which [resume] brings back. */
    var canResume by mutableStateOf(false)

    /** Opened anew: the next [wake] puts the conversation aside and starts a new one. */
    internal var anew = false

    /** Prompts sent since the agent started, for [VOICE_REMINDER]. */
    internal var sent = 0

    internal var link: AgentLink? = null
    internal var process: Process? = null

    internal var session: String? = null
    internal val always = HashSet<String>()
    internal var buffer = ""
    internal var afterTool = false

    /** The turn in progress has its reply so far in the transcript already ([ask]), so it did say something. */
    internal var keptEarly = false
    internal var lastSaid = 0L
    internal var lastEvent = 0L
    internal var doneAt = 0L

    /** When the turn in progress was asked, and whether anything came back since. */
    internal var asked = 0L
    internal var heardBack = false
    internal var restarts = 0
    internal var screens = 0
    internal val complaints = ArrayDeque<String>()
    internal val main = Handler(Looper.getMainLooper())

    /** Writes to the agent off the main thread, in order: a full pipe mustn't freeze the screen. */
    internal val writer = Executors.newSingleThreadExecutor { Thread(it, "voice-write").apply { isDaemon = true } }

    /**
     * Files, the trace and stopping the agent, in order, apart from [writer]: an agent that stopped reading blocks
     * its writes, and that mustn't hold up saving the conversation, [resume]'s wait for it, or the kill that ends it.
     */
    internal val files = Executors.newSingleThreadExecutor { Thread(it, "voice-files").apply { isDaemon = true } }

    val dir get() = File(context.filesDir, "voice")

    internal val settingsFile get() = File(dir, "settings.json")

    /** The language it listens and reads aloud in, a tag ("de"); null for the launcher's. */
    var language by mutableStateOf<String?>(null)

    /** The voice replies are read in, by name; null for the engine's choice for [language]. */
    var voice by mutableStateOf<String?>(null)

    /** How fast replies are read: 1 is the engine's normal speed; a little faster by default, as replies can be long. */
    var rate by mutableFloatStateOf(DEFAULT_RATE)

    init {
        readJson(settingsFile)?.let { s ->
            // Saved in three letters ("deu") before Speaker named the engine's languages in two.
            language = s.optString("language").ifEmpty { null }?.let(AppLanguage::short)
            voice = s.optString("voice").ifEmpty { null }
            rate = s.optDouble("rate", DEFAULT_RATE.toDouble()).toFloat().takeIf { it in 0.5f..2f } ?: DEFAULT_RATE
        }
        speaker.use(language, voice, rate)
    }

    /** Listens and reads aloud in [language] (null for the launcher's), with [voice], at [rate]. */
    fun useVoice(
        language: String?,
        voice: String?,
        rate: Float,
    ) {
        this.language = language
        this.voice = voice
        this.rate = rate
        speaker.use(language, voice, rate)
        saveSettings()
    }

    // ---------- the screen

    /** The voice screen is in sight: the agent starts (or keeps running). */
    fun opened() {
        screens++
        main.removeCallbacks(idleStop)
        wake()
    }

    /** Talks to an agent that's there: the one it had, or one installed since; nothing when there's none. */
    fun wake() {
        // Removed since it last talked: put it aside, and pick from the ones there are now.
        agent?.let { a ->
            if (voiceAgents.none { it.bin == a.bin }) {
                stopAgent()
                agent = null
                transcript.clear()
                notice = null
            }
        }
        if (agent == null) {
            val settings = readJson(settingsFile)
            approveAll = settings?.optBoolean("approveAll") == true
            typing = settings?.optBoolean("typing") == true
            val pick = wanted?.takeIf { it in voiceAgents } ?: voiceAgents.firstOrNull { it.bin == settings?.optString("agent") } ?: voiceAgents.firstOrNull { it.bin == agents.default?.bin } ?: voiceAgents.firstOrNull()
            wanted = null
            pick?.let { load(it, anyAge = anew) }
        }
        // Kept until there's an agent: in a fresh process the installed agents may not be known yet, and the
        // conversation would come back with the next wake.
        if (anew && agent != null) {
            anew = false
            if (!busy && approvals.isEmpty()) putAside()
        }
        // No agent that talks: the screen says which to install, and nothing starts.
        if (agent != null && process?.isAlive != true) start()
    }

    /** The voice screen went out of sight: the agent stops after [IDLE_STOP_MS] with nothing going on. */
    fun closed() {
        screens = (screens - 1).coerceAtLeast(0)
        scheduleIdleStop()
    }

    // ---------- what the user does

    fun ask(text: String) {
        val said = text.trim()
        if (said.isEmpty()) return
        if (agent == null) return
        notice = null
        // What it said so far comes first: the reply in progress is shown last, and would end up below this.
        val kept = reply.isNotBlank()
        keepReply()
        // An answer to the question on screen: yes, no, or what to do instead.
        approvals.firstOrNull()?.let { a ->
            if (kept) keptEarly = true
            transcript += Entry("you", said)
            saveTranscript()
            when {
                YES.containsMatchIn(said) -> answer(a.id, true)
                NO.matches(said) -> answer(a.id, false)
                else -> answer(a.id, false, instead = said)
            }
            return
        }
        if (process?.isAlive != true) start()
        // It didn't start: start() said why, and there's no one to wait for.
        if (process == null) return
        val fresh = turns == 0
        // A turn that ended without its answer (stopped, the agent gone) leaves nothing for the next one.
        keptEarly = !fresh && (keptEarly || kept)
        sendPrompt(said, fresh)
    }

    /** Types and reads instead of talking, or talks again; the agent hears of it with the next prompt. */
    fun type(on: Boolean) {
        if (on == typing) return
        typing = on
        if (on) speaker.stop()
        saveSettings()
    }

    /** Stops the task: the voice, the turn and anything waiting. */
    fun stop() {
        speaker.stop()
        for (a in approvals.toList()) answer(a.id, false)
        if (turns > 0) link?.cancel()
        turns = 0
        endReply()
        phase = if (process?.isAlive == true) Phase.Idle else Phase.Off
        scheduleIdleStop()
    }

    fun answer(
        id: String,
        allow: Boolean,
        always: Boolean = false,
        instead: String? = null,
    ) {
        val a = approvals.firstOrNull { it.id == id } ?: return
        approvals.remove(a)
        if (always) this.always += a.key
        val what = if (a.act.verb == Act.Verb.Run) a.act.what else a.label
        transcript += Entry("note", (if (allow) "✓ " else "✗ ") + what + if (always) " · " + str(R.string.voice_always) else "")
        saveTranscript()
        val took = link?.answer(id, allow, always, instead) ?: true
        if (!took && instead != null) {
            // The words were already added to the transcript by ask(); only the turn was never counted.
            keptEarly = true
            sendPrompt(instead, fresh = turns == 0, record = false)
        }
        // Questions that came while this one was up and that "always" now covers.
        for (other in approvals.toList()) if (approveAll || Steps.covered(other.key, this.always)) answer(other.id, true)
        settle()
        approvals.firstOrNull()?.let(this@VoiceSession::announce)
    }

    fun approveEverything(on: Boolean) {
        approveAll = on
        saveSettings()
        transcript += Entry("note", if (on) str(R.string.voice_note_allow_all, name) else str(R.string.voice_note_ask_again))
        saveTranscript()
        if (on) for (a in approvals.toList()) answer(a.id, true)
    }

    /** [bin] is being removed: its process stops if it's the agent here, as mise won't delete a running one. */
    fun release(bin: String): Boolean {
        if (agent?.bin != bin || process == null) return false
        stopAgent()
        return true
    }

    /** Talks to [to] instead: the conversation so far is put aside and [to]'s comes back. */
    fun switchTo(to: Agent) {
        installing = null
        if (to.bin == agent?.bin || busy) return
        stopAgent()
        load(to)
        saveSettings()
        start()
    }

    /**
     * Opened from the drawer, the AI bar or a terminal, not back from Recents: a new conversation, the last one put
     * aside for [resume]. Not while a task runs, nor when nothing has been said yet (the agent keeps running then).
     * Called before the screen's [opened], so the agent doesn't start with the old conversation first.
     */
    fun openedAnew() {
        anew = true
        if (screens > 0) wake()
    }

    /** A new conversation with the same agent; the last one can be resumed. */
    fun startOver() {
        if (agent == null || busy) return
        putAside()
        if (process?.isAlive != true) start()
    }

    /**
     * Back to the conversation put aside. The one it replaces is put aside in turn when anything was said in it, so
     * it can be gone back to.
     */
    fun resume() {
        val a = agent ?: return
        if (busy || !canResume) return
        // Its files are written in order on [writer]: wait for any still on their way.
        runCatching { files.submit {}.get() }
        val last = readJson(previousSessionFile(a.bin))?.optString("id")?.ifEmpty { null }
        val lines = readLines(previousTranscriptFile(a.bin))
        if (last == null) {
            canResume = false
            return
        }
        val keep = session?.takeIf { said() }
        stopAgent()
        if (keep != null) {
            keepPrevious(a, keep, transcript.toList())
        } else {
            files.execute {
                previousSessionFile(a.bin).delete()
                previousTranscriptFile(a.bin).delete()
            }
            canResume = false
        }
        transcript.clear()
        transcript += lines
        session = last
        notice = null
        saveTranscript()
        saveSession()
        start()
    }

    // ---------- the agent

    internal val idleStop = Runnable { if (screens == 0 && !busy && approvals.isEmpty()) stopAgent() }

    // ---------- what it says

    /** The agent's name, for what's shown and said. */
    internal val name get() = agent?.name ?: str(R.string.voice_the_agent)

    /** A step as it's shown: "reading x.png". */
    fun shown(act: Act): String = if (act.verb == Act.Verb.Tool) act.what.ifEmpty { str(R.string.voice_step_tool) } else str(STEP.getValue(act.verb), act.what)

    // ---------- a watch for stuck turns and folded prompts

    internal val watch =
        object : Runnable {
            override fun run() {
                val now = System.currentTimeMillis()
                // Claude can fold a prompt sent mid-task into that task, with no answer of its own.
                if (link?.foldsPrompts == true && turns > 0 && doneAt > 0 && lastEvent <= doneAt && now - doneAt > 4000) {
                    turns = 0
                    doneAt = 0
                    settle()
                }
                // Nothing at all since the prompt: OpenCode out of its free quota leaves a prompt hanging without a word.
                if (turns > 0 && !heardBack && now - asked > SILENT_MS && notice == null) notice = str(R.string.voice_no_answer, name)
                if (turns > 0 && now - lastEvent > QUIET_MS && notice == null) notice = str(R.string.voice_quiet, name)
                if (process != null) main.postDelayed(this, 1000)
            }
        }

    // ---------- files

    companion object {
        internal const val TAG = "voice"

        /**
         * An agent's error that it isn't signed in: Claude's "Not logged in", Grok's "Authentication required", Hermes's
         * "not connected to any AI provider yet".
         */
        internal val LOGIN = Regex("log ?in|sign ?in|authenticat|api key|credential|not connected to any (ai )?provider", RegexOption.IGNORE_CASE)

        /**
         * What a failed prompt's notice says: its [error], or, when only the reply it [said] tells it isn't signed in, that
         * reply's first sentence (the reply above it has the rest). Hermes answers "⚠️ Hermes is not connected to any AI
         * provider yet. Run `hermes model`…" and then fails with just "admitted_turn_failed".
         */
        internal fun failure(
            error: String,
            said: String,
        ): String {
            if (LOGIN.containsMatchIn(error)) return error
            val line = said.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: return error
            val sentence = line.split(SENTENCE_END, limit = 2).first()
            return if (LOGIN.containsMatchIn(sentence)) sentence else error
        }

        internal val SENTENCE_END = Regex("(?<=[.!?])\\s+")

        internal fun needsLogin(notice: String) = LOGIN.containsMatchIn(notice)

        /** How a step is shown ([shown]) and how what it wants to do is said ([said]), by verb; each takes [Act.what]. */
        internal val STEP =
            mapOf(
                Act.Verb.Run to R.string.voice_step_run,
                Act.Verb.Read to R.string.voice_step_read,
                Act.Verb.Write to R.string.voice_step_write,
                Act.Verb.Edit to R.string.voice_step_edit,
                Act.Verb.Delete to R.string.voice_step_delete,
                Act.Verb.Search to R.string.voice_step_search,
                Act.Verb.SearchWeb to R.string.voice_step_web,
                Act.Verb.Subtask to R.string.voice_step_subtask,
                Act.Verb.Plan to R.string.voice_step_plan,
            )
        internal val DOES =
            mapOf(
                Act.Verb.Run to R.string.voice_do_run,
                Act.Verb.Read to R.string.voice_do_read,
                Act.Verb.Write to R.string.voice_do_write,
                Act.Verb.Edit to R.string.voice_do_edit,
                Act.Verb.Delete to R.string.voice_do_delete,
                Act.Verb.Search to R.string.voice_do_search,
                Act.Verb.SearchWeb to R.string.voice_do_web,
                Act.Verb.Subtask to R.string.voice_do_subtask,
                Act.Verb.Plan to R.string.voice_do_plan,
                Act.Verb.Tool to R.string.voice_do_tool,
            )

        const val DEFAULT_RATE = 1.25f
        const val IDLE_STOP_MS = 10 * 60_000L
        const val RESUME_MS = 12 * 3_600_000L
        const val QUIET_MS = 120_000L
        const val SILENT_MS = 45_000L
        const val PROGRESS_MS = 12_000L
        internal const val REMIND_EVERY = 5
        internal const val VOICE_REMINDER = "Still a voice conversation: keep it short."
        internal const val TYPING_NOTE =
            "The user switched to typing: they type their messages and read your replies on screen, nothing is read " +
                "aloud now. You may say a little more, but keep it plain text without markdown."
        internal const val TALKING_NOTE = "The user is talking again: your replies are read aloud. Keep them short and spoken, as before."
        internal val SENTENCE = Regex("[.!?:;](\\s|$)|\\n")
        /*
         * Yes and no to a question, in the screen's languages, as speech-to-text writes them. Not \W or \b: Android's
         * ICU counts CJK as word characters and the JVM doesn't, and Chinese has no word breaks to find anyway.
         */
        internal const val EDGE = "[\\s\\p{P}]*"
        internal val YES =
            Regex(
                "^$EDGE(?:(?:yes|yeah|yep|sure|ok|okay|allow|allowed|approve|go ahead|do it|go|fine|alright|please do|" +
                    "ja|klar|si|sí|vale|claro|oui|sim|pode|ya|iya|boleh|oke)(?![\\p{L}\\p{N}])|是|好|可以|行|对|嗯)",
                RegexOption.IGNORE_CASE,
            )
        internal val NO =
            Regex(
                "^$EDGE(?:no|nope|deny|don't|do not|stop|cancel|never mind|nevermind|nein|non|não|nao|tidak|jangan|" +
                    "nggak|gak|enggak|不要|不用|不行|不|别|算了)$EDGE$",
                RegexOption.IGNORE_CASE,
            )

        /** Text as it's read aloud: no code, links or markdown marks. */
        fun spokenText(s: String): String =
            s
                .replace(Regex("```.*?```", RegexOption.DOT_MATCHES_ALL), " ")
                .replace(Regex("\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
                .replace(Regex("https?://\\S+"), "a link")
                .replace(Regex("[*_#`>|~]"), "")
                .split(Regex("\\s+"))
                .filter { it.isNotEmpty() }
                .joinToString(" ")
    }
}
