package com.bellatrixos.voice

import com.bellatrixos.linux.shellQuote
import com.bellatrixos.widgets.WidgetEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * Claude Code over stream-json both ways: `claude -p --input-format stream-json`, one user message per prompt,
 * its partial messages as the reply streams, and approvals through `--permission-prompt-tool stdio`.
 */
class ClaudeLink(
    write: (String) -> Unit,
) : AgentLink(write) {
    override val foldsPrompts = true
    override val instructed = true

    private var session: String? = null
    private val asked = HashMap<String, JSONObject>()

    override fun command(resume: String?) =
        "exec claude -p --input-format stream-json --output-format stream-json --verbose --include-partial-messages " +
            "--append-system-prompt ${shellQuote(VOICE_PROMPT)} --allowedTools Read,Glob,Grep,WebSearch,WebFetch " +
            "--permission-prompt-tool stdio" + (resume?.let { " --resume ${shellQuote(it)}" } ?: "")

    override fun open(resume: String?): List<LinkEvent> {
        session = resume
        // As the Agent SDK opens a session.
        send(json("type" to "control_request", "request_id" to "init", "request" to json("subtype" to "initialize")))
        // It says nothing until the first prompt; it's ready once it runs.
        return listOf(LinkEvent.Ready)
    }

    override fun prompt(text: String) = send(json("type" to "user", "message" to json("role" to "user", "content" to text)))

    override fun cancel() = send(json("type" to "control_request", "request_id" to "stop${System.nanoTime()}", "request" to json("subtype" to "interrupt")))

    override fun answer(
        id: String,
        allow: Boolean,
        always: Boolean,
        instead: String?,
    ): Boolean {
        val input = asked.remove(id) ?: JSONObject()
        val response =
            if (allow) {
                json("behavior" to "allow", "updatedInput" to input)
            } else {
                json("behavior" to "deny", "message" to (instead?.let { "The user said no, and said: $it" } ?: "The user said no to this."))
            }
        respond(json("subtype" to "success", "request_id" to id, "response" to response))
        return true
    }

    private fun send(message: JSONObject) = write(message.toString())

    private fun respond(response: JSONObject) = send(json("type" to "control_response", "response" to response))

    override fun read(line: String): List<LinkEvent> {
        val ev = runCatching { JSONObject(line) }.getOrNull() ?: return emptyList()
        val out = ArrayList<LinkEvent>()
        ev.optString("session_id").takeIf { it.isNotEmpty() && it != session }?.let {
            session = it
            out += LinkEvent.Session(it)
        }
        when (ev.optString("type")) {
            "system" ->
                when (ev.optString("subtype")) {
                    "init" -> out += LinkEvent.Ready
                    "api_retry" -> out += LinkEvent.Retrying(ev.optString("error", "network"))
                }
            "stream_event" -> {
                if (!ev.isNull("parent_tool_use_id")) return out
                val e = ev.optJSONObject("event") ?: return out
                when (e.optString("type")) {
                    "content_block_delta" ->
                        e.optJSONObject("delta")?.takeIf { it.optString("type") == "text_delta" }?.let { out += LinkEvent.Text(it.optString("text")) }
                    "content_block_start" ->
                        if (e.optJSONObject("content_block")?.optString("type") == "tool_use") out += LinkEvent.Working
                }
            }
            // The whole message, tool inputs included: each tool call is a step.
            "assistant" ->
                ev.optJSONObject("message")?.optJSONArray("content")?.objects()?.filter { it.optString("type") == "tool_use" }?.forEach {
                    val name = it.optString("name")
                    val input = it.optJSONObject("input") ?: JSONObject()
                    val sub = !ev.isNull("parent_tool_use_id")
                    val images = if (name == "Read") listOfNotNull(input.optString("file_path").takeIf(::isImage)) else emptyList()
                    out += LinkEvent.Step(Steps.label(name, input), images, sub)
                }
            "result" ->
                out +=
                    if (ev.optBoolean("is_error")) {
                        LinkEvent.Done(error = ev.optString("result").ifEmpty { ev.optString("subtype") })
                    } else {
                        LinkEvent.Done()
                    }
            "control_request" -> {
                val id = ev.optString("request_id")
                val req = ev.optJSONObject("request") ?: JSONObject()
                if (req.optString("subtype") != "can_use_tool") {
                    respond(json("subtype" to "error", "request_id" to id, "error" to "not supported"))
                } else {
                    val name = req.optString("tool_name")
                    val input = req.optJSONObject("input") ?: JSONObject()
                    asked[id] = input
                    val detail = input.firstString("command", "file_path", "url", "pattern")
                    out += LinkEvent.Ask(id, Steps.label(name, input), detail, Steps.alwaysKey(name, input.optString("command")))
                }
            }
        }
        return out
    }
}
