package com.bellatrixos.voice

import com.bellatrixos.R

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

internal const val DEFAULT_RATE = 1.25f
internal const val IDLE_STOP_MS = 10 * 60_000L
internal const val RESUME_MS = 12 * 3_600_000L
internal const val QUIET_MS = 120_000L
internal const val SILENT_MS = 45_000L
internal const val PROGRESS_MS = 12_000L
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
internal fun spokenText(s: String): String =
    s
        .replace(Regex("```.*?```", RegexOption.DOT_MATCHES_ALL), " ")
        .replace(Regex("\\[([^\\]]*)\\]\\([^)]*\\)"), "$1")
        .replace(Regex("https?://\\S+"), "a link")
        .replace(Regex("[*_#`>|~]"), "")
        .split(Regex("\\s+"))
        .filter { it.isNotEmpty() }
        .joinToString(" ")
