package com.bellatrixos.voice

import com.bellatrixos.linux.shellQuote
import com.bellatrixos.widgets.WidgetEngine
import org.json.JSONArray
import org.json.JSONObject

/**
 * An agent spoken to in JSON-RPC on stdio, a request's answer coming to the callback that sent it, and its prompts
 * one at a time: a later one waits for the one in flight, and none goes before it's ready. [jsonrpc] is whether
 * messages carry the "jsonrpc" field (Codex leaves it out).
 */
abstract class RpcLink(
    write: (String) -> Unit,
    private val jsonrpc: Boolean,
) : AgentLink(write) {
    private var nextId = 0
    private val calls = HashMap<Int, (JSONObject?, JSONObject?) -> List<LinkEvent>>()
    private var ready = false
    private var inFlight = false
    private val queue = ArrayDeque<String>()

    /** Starts a turn with [text]; it's in flight until [finished]. */
    protected abstract fun startTurn(text: String)

    /** What a request or notification of its own means; null for one it doesn't know, refused when it's a request. */
    protected abstract fun handle(
        method: String,
        id: Any?,
        params: JSONObject,
    ): List<LinkEvent>?

    final override fun prompt(text: String) {
        queue.addLast(text)
        next()
    }

    /** Takes prompts from now on, the first waiting one now. */
    protected fun becomeReady(): List<LinkEvent> {
        ready = true
        next()
        return listOf(LinkEvent.Ready)
    }

    /** The turn in flight ended with [done]; the next waiting prompt goes. */
    protected fun finished(done: LinkEvent.Done): List<LinkEvent> {
        inFlight = false
        next()
        return listOf(done)
    }

    /** Drops the prompts waiting, as for a stop. */
    protected fun dropQueued() = queue.clear()

    private fun next() {
        if (!ready || inFlight || queue.isEmpty()) return
        inFlight = true
        startTurn(queue.removeFirst())
    }

    final override fun read(line: String): List<LinkEvent> {
        val ev = runCatching { JSONObject(line) }.getOrNull() ?: return emptyList()
        val method = ev.optString("method")
        // An answer to one of ours.
        if (method.isEmpty() && ev.has("id")) {
            val then = calls.remove(ev.optInt("id")) ?: return emptyList()
            return then(ev.optJSONObject("result"), ev.optJSONObject("error"))
        }
        val id = ev.opt("id")
        handle(method, id, ev.optJSONObject("params") ?: JSONObject())?.let { return it }
        if (id != null) send(json("id" to id, "error" to json("code" to -32601, "message" to "$method isn't supported")))
        return emptyList()
    }

    protected fun call(
        method: String,
        params: JSONObject,
        then: (JSONObject?, JSONObject?) -> List<LinkEvent>,
    ) {
        val id = ++nextId
        calls[id] = then
        send(json("id" to id, "method" to method, "params" to params))
    }

    protected fun notify(
        method: String,
        params: JSONObject? = null,
    ) = send(json("method" to method, "params" to params))

    protected fun reply(
        id: Any,
        result: JSONObject,
    ) = send(json("id" to id, "result" to result))

    private fun send(message: JSONObject) = write((if (jsonrpc) message.put("jsonrpc", "2.0") else message).toString())
}
