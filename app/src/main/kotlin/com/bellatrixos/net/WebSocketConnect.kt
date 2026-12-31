package com.bellatrixos.net

import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.net.ssl.HostnameVerifier
import javax.net.ssl.HttpsURLConnection
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLPeerUnverifiedException
import javax.net.ssl.SSLSocket
import javax.net.ssl.SSLSocketFactory
import kotlin.concurrent.thread

/** How long one address gets before the next one is tried alongside it (RFC 8305 suggests 250 ms). */
private const val STAGGER_MS = 250L

/** Addresses of a host tried at most. */
private const val MAX_ADDRESSES = 6

private const val ACCEPT_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"

/**
 * Connects to a ws:// or wss:// [url] and does the handshake, sending [headers] with it. With [pin],
 * wss trusts only the certificate with that SHA-256 (normalized, see [pinnedSocketFactory]), whatever
 * host it names; without it the system's CAs and [hostnameVerifier] decide. Anything but a 101 that
 * accepts our key is an [IOException], so redirects aren't followed. Blocking.
 */
internal fun connectWebSocket(
    url: String,
    headers: Map<String, String>,
    pin: String?,
    connectTimeout: Int,
    maxMessage: Int,
    pingEvery: Int,
    hostnameVerifier: HostnameVerifier,
): WebSocket {
    val uri =
        try {
            URI(url)
        } catch (e: Exception) {
            throw IOException("not a URL: $url", e)
        }
    val secure =
        when (uri.scheme?.lowercase()) {
            "ws" -> false
            "wss" -> true
            else -> throw IOException("not a ws:// or wss:// URL: $url")
        }
    if (pin != null && !secure) throw IOException("pin: needs a wss:// URL: $url")
    val host = uri.host?.removeSurrounding("[", "]") ?: throw IOException("no host in $url")
    val port = if (uri.port != -1) uri.port else if (secure) 443 else 80
    if (port !in 1..65535) throw IOException("no port $port in $url")
    for ((k, v) in headers) {
        if (k.isEmpty() || k.any { it <= ' ' || it == ':' || it.code > 126 } || v.any { it == '\r' || it == '\n' }) {
            throw IOException("not an HTTP header: $k")
        }
    }

    val tcp = connectTcp(InetAddress.getAllByName(host).toList(), port, connectTimeout)
    try {
        tcp.soTimeout = connectTimeout
        tcp.tcpNoDelay = true
        val socket =
            if (!secure) {
                tcp
            } else {
                val factory = if (pin != null) pinnedSocketFactory(pin) else SSLSocketFactory.getDefault() as SSLSocketFactory
                (factory.createSocket(tcp, host, port, true) as SSLSocket).apply {
                    if (!host.isIpLiteral()) sslParameters = sslParameters.apply { serverNames = listOf(SNIHostName(host)) }
                    startHandshake()
                    // A pin trusts its certificate at any address; otherwise it must name the host.
                    if (pin == null && !hostnameVerifier.verify(host, session)) {
                        throw SSLPeerUnverifiedException("the server's certificate isn't for $host")
                    }
                }
            }
        val input = BufferedInputStream(socket.inputStream, 16 * 1024)
        val output = socket.outputStream
        val key = Base64.getEncoder().encodeToString(ByteArray(16).also(SecureRandom()::nextBytes))
        val path = (uri.rawPath?.ifEmpty { null } ?: "/") + (uri.rawQuery?.let { "?$it" } ?: "")
        val hostHeader = (if (':' in host) "[$host]" else host) + (if (uri.port != -1) ":$port" else "")
        val request =
            buildString {
                append("GET $path HTTP/1.1\r\n")
                append("Host: $hostHeader\r\n")
                append("Upgrade: websocket\r\n")
                append("Connection: Upgrade\r\n")
                append("Sec-WebSocket-Key: $key\r\n")
                append("Sec-WebSocket-Version: 13\r\n")
                if (headers.keys.none { it.equals("User-Agent", ignoreCase = true) }) append("User-Agent: omarchy-widgets\r\n")
                for ((k, v) in headers) append("$k: $v\r\n")
                append("\r\n")
            }
        output.write(request.toByteArray(Charsets.UTF_8))
        output.flush()

        // The whole answer, not each read: a server dripping it a byte at a time would keep soTimeout from firing.
        val deadline = System.nanoTime() + connectTimeout * 1_000_000L
        val status = readLine(input, deadline)
        val code = status.split(' ').getOrNull(1)?.toIntOrNull()
        if (!status.startsWith("HTTP/1.1 ") || code == null) throw IOException("not an HTTP answer: $status")
        val answer = mutableMapOf<String, String>()
        while (true) {
            val line = readLine(input, deadline)
            if (line.isEmpty()) break
            if (answer.size > 100) throw IOException("too many headers in the answer")
            val colon = line.indexOf(':')
            if (colon > 0) {
                val name = line.substring(0, colon).trim().lowercase()
                val value = line.substring(colon + 1).trim()
                answer[name] = answer[name]?.let { "$it, $value" } ?: value
            }
        }
        if (code != 101) throw IOException("HTTP $code for $url: ${status.substringAfter(" $code").trim()}")
        val expected =
            Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-1").digest((key + ACCEPT_GUID).toByteArray(Charsets.US_ASCII)))
        // Subprotocols offered in [headers], like graphql-ws's; the server may pick one of them.
        val offered =
            headers.filterKeys { it.equals("Sec-WebSocket-Protocol", ignoreCase = true) }.values
                .flatMap { it.split(',') }.map { it.trim() }
        val chosen = answer["sec-websocket-protocol"]?.trim().orEmpty()
        when {
            !answer["upgrade"].equals("websocket", ignoreCase = true) -> throw IOException("the server didn't upgrade to a WebSocket")
            answer["connection"]?.split(',')?.none { it.trim().equals("upgrade", ignoreCase = true) } != false ->
                throw IOException("the server didn't upgrade the connection")
            answer["sec-websocket-accept"] != expected -> throw IOException("the server didn't accept our key")
            !answer["sec-websocket-extensions"].isNullOrBlank() -> throw IOException("the server chose extensions we didn't offer")
            chosen.isNotEmpty() && chosen !in offered -> throw IOException("the server chose the subprotocol $chosen, which we didn't offer")
        }
        socket.soTimeout = pingEvery
        return WebSocket(socket, input, output, maxMessage)
    } catch (e: IOException) {
        tcp.close()
        throw e
    }
}

/**
 * Connects to whichever of a host's [addresses] answers first (RFC 8305's Happy Eyeballs, simply): they
 * take turns between IPv6 and IPv4, and each next one starts [STAGGER_MS] after the one before, so a
 * network with broken IPv6 falls back to IPv4 at once instead of waiting out [timeout]. The others are
 * closed. Fails with the first address's error when none connects.
 */
internal fun connectTcp(
    addresses: List<InetAddress>,
    port: Int,
    timeout: Int,
): Socket {
    val (first, other) = addresses.partition { it.javaClass == addresses[0].javaClass }
    val order = (0 until maxOf(first.size, other.size)).flatMap { listOfNotNull(first.getOrNull(it), other.getOrNull(it)) }.take(MAX_ADDRESSES)
    val sockets = order.map { Socket() }
    // Each attempt's socket, or its IOException, by index.
    val results = LinkedBlockingQueue<Pair<Int, Any>>()
    val done = AtomicBoolean()
    order.forEachIndexed { i, address ->
        thread(name = "websocket-connect", isDaemon = true) {
            if (i > 0) Thread.sleep(i * STAGGER_MS)
            if (done.get()) return@thread
            results.put(
                i to
                    try {
                        sockets[i].connect(InetSocketAddress(address, port), timeout)
                        sockets[i]
                    } catch (e: IOException) {
                        e
                    },
            )
        }
    }
    val errors = arrayOfNulls<IOException>(order.size)
    val deadline = System.nanoTime() + timeout * 1_000_000L
    try {
        repeat(order.size) {
            val (i, r) =
                results.poll(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)
                    ?: throw SocketTimeoutException("no answer from ${order.first().hostAddress} in $timeout ms")
            if (r is Socket) {
                done.set(true)
                sockets.forEachIndexed { j, s -> if (j != i) s.close() }
                return r
            }
            errors[i] = r as IOException
        }
        throw errors.filterNotNull().let { e -> e.first().apply { e.drop(1).forEach(::addSuppressed) } }
    } catch (e: IOException) {
        done.set(true)
        sockets.forEach { it.close() }
        throw e
    }
}

/** An HTTP header line without its CRLF; the handshake times out at [deadline] ([System.nanoTime]). */
private fun readLine(
    input: InputStream,
    deadline: Long,
): String {
    val line = ByteArrayOutputStream()
    while (true) {
        val b = input.read()
        if (b < 0) throw EOFException("the server ended the connection during the handshake")
        if (System.nanoTime() > deadline) throw SocketTimeoutException("the server took too long to answer the handshake")
        if (b == '\n'.code) break
        if (line.size() > 8 * 1024) throw IOException("a header line over 8 KB in the answer")
        line.write(b)
    }
    return line.toString(Charsets.ISO_8859_1.name()).removeSuffix("\r")
}

private fun String.isIpLiteral() = ':' in this || all { it.isDigit() || it == '.' }
