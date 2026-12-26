package com.giutaca123.syncmusic.data.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket

class SpotifyLoopbackReceiverTest {
    private val loopback = InetAddress.getByName("127.0.0.1")

    private fun receiver(redirect: String) = SpotifyLoopbackReceiver.fromAuthorizationUrl(
        "https://accounts.spotify.com/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("redirect_uri", redirect)
            .addQueryParameter("state", "expected-state")
            .build().toString()
    )

    private fun request(port: Int, target: String, host: String = "127.0.0.1:$port"): String =
        Socket(loopback, port).use { client ->
            client.soTimeout = 3000
            client.getOutputStream().write(
                "GET $target HTTP/1.1\r\nHost: $host\r\n\r\n".toByteArray()
            )
            client.getInputStream().bufferedReader().readText()
        }

    @Test
    fun `only the explicit IPv4 loopback opens a listener and custom scheme still works`() {
        assertNull(receiver("syncmusic://spotify-callback"))
        for (redirect in listOf(
            "http://0.0.0.0:43219/callback",
            "http://localhost:43219/callback",
            "http://127.0.0.1.example:43219/callback",
            "http://127.0.0.1/callback",
            "http://127.0.0.1:43219/callback?unexpected=value",
            "http://127.0.0.1:43219/callback#fragment"
        )) {
            assertTrue(redirect, runCatching { receiver(redirect)?.close() }.isFailure)
        }
    }

    @Test
    fun `listener accepts only one matching callback and never forwards the code to Android`() = runBlocking {
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val redirect = "http://127.0.0.1:$port/callback"
        val target = "/callback?code=private-code&state=expected-state"
        requireNotNull(receiver(redirect)).use { listener ->
            listener.bind()
            val callback = async(Dispatchers.IO) { listener.awaitRedirect() }
            try {
                assertTrue(request(port, "/favicon.ico").startsWith("HTTP/1.1 400"))
                assertTrue(request(port, target, "unrelated.example").startsWith("HTTP/1.1 400"))
                assertTrue(request(port, target.replace("expected-state", "wrong")).startsWith("HTTP/1.1 400"))
                assertTrue(request(port, "$target&state=duplicate").startsWith("HTTP/1.1 400"))
                assertTrue(request(port, "$target&code=duplicate").startsWith("HTTP/1.1 400"))
                assertTrue(request(port, "/callback?state=expected-state").startsWith("HTTP/1.1 400"))
                val response = request(port, target)
                assertTrue(response.contains("Location: syncmusic://spotify-callback"))
                assertTrue(response.contains("Cache-Control: no-store"))
                assertFalse(response.contains("private-code"))
                assertFalse(response.contains("expected-state"))
                assertEquals("$redirect?code=private-code&state=expected-state", callback.await())
                assertFalse(listener.isListening)
            } finally {
                callback.cancel()
            }
        }
    }

    @Test
    fun `a denial with valid state returns to the app and closes the port`() = runBlocking {
        val port = ServerSocket(0, 1, loopback).use { it.localPort }
        val redirect = "http://127.0.0.1:$port/callback"
        val query = "?error=access_denied&state=expected-state"
        requireNotNull(receiver(redirect)).use { listener ->
            listener.bind()
            val callback = async(Dispatchers.IO) { listener.awaitRedirect() }
            try {
                request(port, "/callback$query")
                assertEquals(redirect + query, callback.await())
                assertFalse(listener.isListening)
            } finally {
                callback.cancel()
            }
        }
    }
}
