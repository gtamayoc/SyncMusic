package com.giutaca123.syncmusic.data.spotify

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.Closeable
import java.io.IOException
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URI
import java.util.concurrent.TimeUnit

/** One local OAuth response per sign-in. Only bind on the phone's IPv4 loopback interface. */
internal class SpotifyLoopbackReceiver private constructor(
    private val redirect: URI,
    private val state: String
) : Closeable {
    private val server = ServerSocket()
    val isListening: Boolean get() = server.isBound && !server.isClosed

    fun bind() {
        server.soTimeout = 500
        server.bind(InetSocketAddress("127.0.0.1", redirect.port), 4)
    }

    suspend fun awaitRedirect(): String {
        val started = System.nanoTime()
        while (System.nanoTime() - started < TimeUnit.MINUTES.toNanos(5)) {
            currentCoroutineContext().ensureActive()
            val client = try {
                server.accept()
            } catch (_: SocketTimeoutException) {
                continue
            }
            client.use {
                val callback = try {
                    readCallback(it)
                } catch (_: IOException) {
                    null
                }
                currentCoroutineContext().ensureActive()
                if (callback != null) close()
                // The browser only needs to bring SyncMusic back to the foreground.
                // Never forward OAuth parameters to a custom scheme or render them in HTML.
                val status = if (callback != null) {
                    "302 Found\r\nLocation: syncmusic://spotify-callback"
                } else {
                    "400 Bad Request"
                }
                val response = "HTTP/1.1 $status\r\nCache-Control: no-store\r\n" +
                    "Referrer-Policy: no-referrer\r\nConnection: close\r\nContent-Length: 0\r\n\r\n"
                try {
                    it.getOutputStream().write(response.toByteArray(Charsets.US_ASCII))
                } catch (_: IOException) {
                    // Closing the tab must not discard a response already received.
                }
                if (callback != null) return callback
            }
        }
        throw SocketTimeoutException("Se agotó el tiempo de autorización de Spotify.")
    }

    private fun readCallback(client: Socket): String? {
        client.soTimeout = 1500
        val input = client.getInputStream().buffered()
        val headers = StringBuilder()
        val started = System.nanoTime()
        while (!headers.endsWith("\r\n\r\n")) {
            if (headers.length >= 16384 || System.nanoTime() - started > TimeUnit.SECONDS.toNanos(2)) return null
            val next = input.read()
            if (next == -1) return null
            headers.append(next.toChar())
        }
        val lines = headers.toString().split("\r\n")
        val request = lines.first().split(' ')
        if (request.size != 3 || request[0] != "GET" || request[2] != "HTTP/1.1") return null
        val host = lines.singleOrNull { it.startsWith("Host:", ignoreCase = true) }
        if (host?.substringAfter(':')?.trim() != redirect.rawAuthority) return null
        val target = request[1]
        if (!target.startsWith("${redirect.rawPath}?") || '#' in target) return null
        val candidate = "$redirect?${target.substringAfter('?')}"
        val url = candidate.toHttpUrlOrNull() ?: return null
        if (url.queryParameterValues("state") != listOf(state)) return null
        val result = url.queryParameterValues("code") + url.queryParameterValues("error")
        if (result.singleOrNull().isNullOrBlank()) return null
        return candidate
    }

    override fun close() = server.close()

    companion object {
        fun fromAuthorizationUrl(authorizationUrl: String): SpotifyLoopbackReceiver? {
            val auth = authorizationUrl.toHttpUrl()
            val redirect = auth.queryParameter("redirect_uri")?.let(URI::create) ?: return null
            if (redirect.scheme != "http") return null
            require(
                redirect.rawAuthority == "127.0.0.1:${redirect.port}" && redirect.port in 1024..65535 &&
                    redirect.rawPath.startsWith('/') && redirect.rawQuery == null && redirect.rawFragment == null
            ) { "Dirección de retorno local de Spotify no válida." }
            val state = requireNotNull(auth.queryParameter("state")?.takeIf { it.isNotBlank() })
            return SpotifyLoopbackReceiver(redirect, state)
        }
    }
}
