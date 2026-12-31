package com.bellatrixos.voice

import com.bellatrixos.linux.shellQuote
import com.bellatrixos.widgets.WidgetEngine
import org.json.JSONArray
import org.json.JSONObject

/** What an agent did, read from its output by an [AgentLink]. */
sealed interface LinkEvent {
    /** Its session, to continue the conversation later. */
    data class Session(
        val id: String,
    ) : LinkEvent

    /** Ready for prompts. */
    data object Ready : LinkEvent

    /** The session asked to continue is gone; a new one was started instead. */
    data object ResumeFailed : LinkEvent

    /** More of its reply, as it's written. */
    data class Text(
        val text: String,
    ) : LinkEvent

    /** It started using a tool; what for comes with the [Step]. */
    data object Working : LinkEvent

    /** A tool call ([sub] when a subtask made it), with the pictures it reads. */
    data class Step(
        val act: Act,
        val images: List<String> = emptyList(),
        val sub: Boolean = false,
    ) : LinkEvent

    /** It asks before using a tool: [id] goes back in [AgentLink.answer]. [key] is what "always" allows. */
    data class Ask(
        val id: String,
        val act: Act,
        val detail: String,
        val key: String,
    ) : LinkEvent

    /** A prompt is answered: [error] when it failed (empty when it didn't say why), [cancelled] when it was stopped. */
    data class Done(
        val error: String? = null,
        val cancelled: Boolean = false,
    ) : LinkEvent

    /** It retries after [error], like a network error. */
    data class Retrying(
        val error: String,
    ) : LinkEvent

    /** It can't go on: not signed in, no session; [message] is its own, empty when it gave none. */
    data class Failed(
        val message: String,
    ) : LinkEvent
}

/**
 * One agent CLI kept running for a spoken conversation: the command that starts it, what to write for a prompt,
 * a stop or an answer, and the [LinkEvent]s its output means. No process or threads here: lines come in
 * through [read] and replies go out through [write], so a link is tested with recorded output.
 */
abstract class AgentLink(
    protected val write: (String) -> Unit,
) {
    /** The guest shell command that starts it, continuing [resume] when it's given. */
    abstract fun command(resume: String?): String

    /** Writes what it needs before the first prompt; what that means already, like being ready. */
    open fun open(resume: String?): List<LinkEvent> = emptyList()

    abstract fun prompt(text: String)

    /** Stops the turn in progress, and any prompts waiting behind it. */
    abstract fun cancel()

    /**
     * Answers [LinkEvent.Ask] [id]. [instead] is what the user said to do instead of a refused tool; true when
     * the agent got it with the refusal, false when it has to be sent as the next prompt.
     */
    abstract fun answer(
        id: String,
        allow: Boolean,
        always: Boolean,
        instead: String?,
    ): Boolean

    abstract fun read(line: String): List<LinkEvent>

    /** A prompt sent mid-turn may be folded into the turn, with no [LinkEvent.Done] of its own. */
    open val foldsPrompts = false

    /** Whether [VOICE_PROMPT] stays with the agent as its instructions, rather than coming once with the first prompt. */
    open val instructed = false
}

/** How the agent is told it's in a spoken conversation. */
const val VOICE_PROMPT =
    "You are talking with the user through a voice interface on their phone: what they say reaches you as " +
        "speech-to-text, which can mishear words, and your replies are read aloud by text-to-speech, so every word " +
        "takes their time. Talk like a person in a conversation: one to three short sentences, longer only when " +
        "asked; they'll ask if they want more. Answer, then stop: no preamble, no repeating their question, no " +
        "offers of further help. Answer in the language the user speaks. Never use markdown, lists, headings, code " +
        "blocks, tables, emoji or URLs; say numbers, paths and symbols the way you'd say them out loud. For a task " +
        "with tools, say once in a few words what you're going to do, then work without talking about each step, " +
        "and at the end say the outcome in a sentence or two, not everything you did. Names are what speech-to-text " +
        "gets wrong most: the launcher you run in, and its command `bellatrix` (`bellatrix --help`), often come " +
        "as \"all my launcher\", \"home alarm show\" or the like. Take what they most likely meant and go ahead; ask " +
        "only when it could be quite different things, rather than searching for words that were misheard. When " +
        "the user turns down something you asked to do, don't do it another way: say what you'd do instead or ask."

/** Where agents work in Linux, unless one needs a folder of its own. */
const val GUEST_HOME = "/root"

/** The agents that can talk, by bin, with the link that talks to each. */
val VOICE_LINKS: Map<String, (write: (String) -> Unit) -> AgentLink> =
    mapOf(
        "claude" to ::ClaudeLink,
        "codex" to { w -> CodexLink(w) },
        "grok" to { w -> AcpLink(w, "grok agent stdio") },
        // OpenCode snapshots its folder with git before every turn, and all of home took minutes before its first
        // word; the widgets are what voice is mostly for.
        "opencode" to { w -> AcpLink(w, "opencode acp", "$GUEST_HOME/${WidgetEngine.GUEST_DIR}") },
        "copilot" to { w -> AcpLink(w, "copilot --acp") },
        "kimi" to { w -> AcpLink(w, "kimi acp") },
        "cursor-agent" to { w -> AcpLink(w, "cursor-agent acp") },
        "omp" to { w -> AcpLink(w, "omp acp") },
        "qwen" to { w -> AcpLink(w, "qwen --acp") },
        "mcode" to { w -> AcpLink(w, "mcode acp") },
        // Kiro can't load a session, so a conversation picked up later starts a new one.
        "kiro-cli" to { w -> AcpLink(w, "kiro-cli acp") },
        // Kilo is OpenCode underneath, with its snapshots: the widgets, as for OpenCode.
        "kilo" to { w -> AcpLink(w, "kilo acp", "$GUEST_HOME/${WidgetEngine.GUEST_DIR}") },
        "devin" to { w -> AcpLink(w, "devin acp") },
        "commandcode" to { w -> AcpLink(w, "commandcode acp") },
        "agy" to { w -> AcpLink(w, "agy acp") },
        "hermes" to { w -> AcpLink(w, "hermes-acp") },
        "pi" to ::PiLink,
    )
