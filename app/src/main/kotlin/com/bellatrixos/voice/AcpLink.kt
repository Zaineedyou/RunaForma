package com.bellatrixos.voice

import com.bellatrixos.linux.shellQuote
import com.bellatrixos.widgets.WidgetEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * An agent over ACP, the Agent Client Protocol: JSON-RPC on stdio. One session; prompts go one at a time, a
 * later one waiting for the one in flight. session/update notifications carry the reply and tool calls,
 * session/request_permission asks before a tool, session/load continues a conversation (its replay of the old
 * one isn't shown). ACP has no system prompt, so the first prompt of a conversation says how to talk.
 */
class AcpLink(
    write: (String) -> Unit,
    /** The guest command that serves ACP on stdio, such as `grok agent stdio` or `kimi acp`. */
    private val serve: String,
    /** Where its sessions work. */
    private val cwd: String = GUEST_HOME,
) : RpcLink(write, jsonrpc = true) {
    private var session: String? = null
    private var loading = false
    private var primed = false
    private val asked = HashMap<String, Pair<Any, JSONArray>>()

    override fun command(resume: String?) = "exec $serve"

    override fun open(resume: String?): List<LinkEvent> {
        session = resume
        primed = resume != null
        val fs = json("readTextFile" to false, "writeTextFile" to false)
        call("initialize", json("protocolVersion" to 1, "clientCapabilities" to json("fs" to fs, "terminal" to false))) { _, error ->
            if (error != null) return@call listOf(LinkEvent.Failed(reason(error)))
            val id = session
            if (id != null) {
                loading = true
                call("session/load", json("sessionId" to id, "cwd" to cwd, "mcpServers" to JSONArray())) { _, e -> loaded(e) }
            } else {
                newSession()
            }
            emptyList()
        }
        return emptyList()
    }

    private fun newSession() {
        call("session/new", json("cwd" to cwd, "mcpServers" to JSONArray())) { result, error ->
            val id = result?.optString("sessionId")?.takeIf { it.isNotEmpty() }
            if (id == null) return@call listOf(LinkEvent.Failed(error?.let(::reason).orEmpty()))
            session = id
            listOf(LinkEvent.Session(id)) + becomeReady()
        }
    }

    private fun loaded(error: JSONObject?): List<LinkEvent> {
        loading = false
        if (error == null) return becomeReady()
        session = null
        primed = false
        newSession()
        return listOf(LinkEvent.ResumeFailed)
    }

    override fun startTurn(text: String) {
        val said = if (primed) text else "($VOICE_PROMPT)\n\n$text"
        primed = true
        call("session/prompt", json("sessionId" to session, "prompt" to JSONArray().put(json("type" to "text", "text" to said)))) { result, error ->
            finished(LinkEvent.Done(error = error?.let(::reason), cancelled = result?.optString("stopReason") == "cancelled"))
        }
    }

    override fun cancel() {
        dropQueued()
        session?.let { notify("session/cancel", json("sessionId" to it)) }
    }

    override fun answer(
        id: String,
        allow: Boolean,
        always: Boolean,
        instead: String?,
    ): Boolean {
        val (rpcId, options) = asked.remove(id) ?: return false
        val want = if (allow) (if (always) listOf("allow_always", "allow_once") else listOf("allow_once", "allow_always")) else listOf("reject_once", "reject_always")
        val pick = want.firstNotNullOfOrNull { k -> options.objects().firstOrNull { it.optString("kind") == k } }
        val outcome = if (pick != null) json("outcome" to "selected", "optionId" to pick.optString("optionId")) else json("outcome" to "cancelled")
        reply(rpcId, json("outcome" to outcome))
        return false
    }

    override fun handle(
        method: String,
        id: Any?,
        params: JSONObject,
    ): List<LinkEvent>? =
        when (method) {
            "session/update" -> if (loading) emptyList() else update(params.optJSONObject("update") ?: JSONObject())
            "session/request_permission" -> if (id == null) emptyList() else listOf(permission(id, params))
            // fs/… or terminal/…, which we said we don't offer; notifications (_x.ai/…) need nothing.
            else -> null
        }

    private fun update(u: JSONObject): List<LinkEvent> =
        when (u.optString("sessionUpdate")) {
            "agent_message_chunk" ->
                u.optJSONObject("content")?.takeIf { it.optString("type") == "text" }?.optString("text")
                    // Copilot's note of the file a change it was allowed touched, sent as reply text: not to be read out.
                    ?.takeUnless { NOTICE.matches(it) }
                    ?.let { listOf(LinkEvent.Text(it)) } ?: emptyList()
            "tool_call" -> listOf(LinkEvent.Working, LinkEvent.Step(Steps.acpLabel(u), Steps.acpPaths(u).filter(::isImage)))
            else -> emptyList()
        }

    private fun permission(
        rpcId: Any,
        params: JSONObject,
    ): LinkEvent {
        val call = params.optJSONObject("toolCall") ?: JSONObject()
        val id = "p$rpcId"
        asked[id] = rpcId to (params.optJSONArray("options") ?: JSONArray())
        val raw = call.optJSONObject("rawInput") ?: JSONObject()
        val key = if (call.optString("kind") == "execute" && raw.has("command")) Steps.commandKey(raw.optString("command")) else "acp:" + call.optString("kind")
        return LinkEvent.Ask(id, Steps.acpLabel(call), raw.firstString("command", "path", "file_path", "url").ifEmpty { Steps.acpPaths(call).firstOrNull().orEmpty() }, key)
    }

    companion object {
        /** A chunk that's a whole "Info: /path" line, Copilot's after an approved file change. */
        private val NOTICE = Regex("Info: /\\S+\\s*")

        /**
         * What an error says went wrong: its data's details when it has them, as omp's "Internal error" does
         * ("No model selected.\n\nUse /login, …"), on one line.
         */
        fun reason(error: JSONObject) =
            error.optJSONObject("data")?.optString("details")?.trim()?.takeIf { it.isNotEmpty() }?.replace(Regex("\\s*\\n\\s*"), " ")
                ?: error.optString("message")
    }
}
