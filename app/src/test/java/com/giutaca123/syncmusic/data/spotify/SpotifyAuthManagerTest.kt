package com.giutaca123.syncmusic.data.spotify

import com.giutaca123.syncmusic.data.session.InMemorySessionStore
import com.giutaca123.syncmusic.domain.model.SpotifyTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyAuthManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemorySessionStore
    private lateinit var manager: SpotifyAuthManager
    private var nowMs: Long = 1_000_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemorySessionStore()
        manager = SpotifyAuthManager(
            clientId = "test-client-id",
            redirectUri = "syncmusic://spotify-callback",
            sessionStore = store,
            httpClient = OkHttpClient(),
            authBaseUrl = server.url("/accounts").toString().trimEnd('/'),
            apiBaseUrl = server.url("/v1").toString().trimEnd('/'),
            clockEpochMs = { nowMs }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun `buildAuthorizationUrl includes PKCE and playlist modify public scope`() {
        val authUrl = manager.buildAuthorizationUrl()
        val query = URI.create(authUrl).rawQuery
        assertTrue(query.contains("code_challenge_method=S256"))
        assertTrue(query.contains("playlist-modify-public"))
        assertTrue(query.contains("playlist-modify-private"))
        assertTrue(query.contains("user-library-read"))
        assertTrue(query.contains("user-library-modify"))
    }

    @Test
    fun `handleRedirectUrl exchanges code fetches profile and saves tokens`() = runTest {
        val authUrl = manager.buildAuthorizationUrl()
        val state = URI.create(authUrl).rawQuery.split("&")
            .first { it.startsWith("state=") }
            .substringAfter("state=")

        server.enqueue(
            MockResponse().setBody(
                """{"access_token":"acc-1","refresh_token":"ref-1","expires_in":3600}"""
            )
        )
        server.enqueue(
            MockResponse().setBody(
                """{"id":"user123","display_name":"Carlos"}"""
            )
        )

        val result = manager.handleRedirectUrl("syncmusic://spotify-callback?code=auth-code-9&state=$state")
        assertTrue(result.isSuccess)
        val tokens = result.getOrThrow()
        assertEquals("acc-1", tokens.accessToken)
        assertEquals("ref-1", tokens.refreshToken)
        assertEquals("user123", tokens.userId)
        assertEquals("Carlos", tokens.displayName)
        assertEquals(tokens, store.getSpotifyTokens())
        assertNull(store.getPendingPkceAuth())

        val tokenReq = server.takeRequest()
        assertEquals("/accounts/api/token", tokenReq.path)
        val body = tokenReq.body.readUtf8()
        assertTrue(body.contains("grant_type=authorization_code"))
        assertTrue(body.contains("code=auth-code-9"))
        assertTrue(body.contains("code_verifier="))

        val profileReq = server.takeRequest()
        assertEquals("/v1/me", profileReq.path)
        assertEquals("Bearer acc-1", profileReq.getHeader("Authorization"))
    }

    @Test
    fun `handleRedirectUrl accepts a browser added root slash and exchanges the registered URI`() = runTest {
        manager.buildAuthorizationUrl()
        val pending = requireNotNull(store.getPendingPkceAuth())
        server.enqueue(MockResponse().setBody("""{"access_token":"acc-1","refresh_token":"ref-1"}"""))
        server.enqueue(MockResponse().setBody("""{"id":"user123"}"""))

        val result = manager.handleRedirectUrl(
            "syncmusic://spotify-callback/?code=example&state=${pending.state}"
        )

        assertEquals("user123", result.getOrThrow().userId)
        assertNull(store.getPendingPkceAuth())
        val form = server.takeRequest().body.readUtf8().split("&")
        assertTrue("redirect_uri=syncmusic%3A%2F%2Fspotify-callback" in form)
        assertTrue("code_verifier=${pending.codeVerifier}" in form)
    }

    @Test
    fun `handleRedirectUrl rejects different destinations and unexpected fragments before exchange`() = runTest {
        manager.buildAuthorizationUrl()
        val pending = requireNotNull(store.getPendingPkceAuth())
        val query = "?code=test-code&state=${pending.state}"
        val callback = "syncmusic://spotify-callback"
        server.enqueue(MockResponse().setResponseCode(400))
        listOf(
            "other://spotify-callback$query",
            "$callback.example$query",
            "$callback:8080$query",
            "$callback/other$query",
            "$callback//$query",
            "$callback/%2F$query",
            "$callback$query#access_token=unexpected",
            "$callback$query#other"
        ).forEach { url ->
            val failure = manager.handleRedirectUrl(url).exceptionOrNull()
            assertTrue(url, failure is IllegalArgumentException)
        }
        assertEquals(0, server.requestCount)
        assertEquals(pending, store.getPendingPkceAuth())
        assertNull(store.getSpotifyTokens())
    }

    @Test
    fun `OAuth profile 403 explains access requirements without disclosing the response or retaining the grant`() = runTest {
        val cases = listOf(
            """{"error":{"status":403,"message":"Premium required"}}""" to listOf("Premium"),
            "Check settings on https://developer.spotify.com/dashboard, the user may not be registered." to
                listOf("User Management"),
            "Forbidden" to listOf("Premium", "User Management")
        )
        for ((body, hints) in cases) {
            manager.buildAuthorizationUrl()
            val pending = requireNotNull(store.getPendingPkceAuth())
            server.enqueue(MockResponse().setBody("""{"access_token":"test-token","refresh_token":"test-refresh"}"""))
            server.enqueue(MockResponse().setResponseCode(403).setBody(body))

            val result = manager.handleRedirectUrl(
                "syncmusic://spotify-callback/?code=example&state=${pending.state}"
            )

            val failure = result.exceptionOrNull() as SpotifyProfileException
            assertEquals(403, failure.statusCode)
            val message = failure.message.orEmpty()
            assertTrue(message.contains("403"))
            hints.forEach { assertTrue(message, message.contains(it)) }
            assertTrue(!message.contains(body))
            assertNull(store.getPendingPkceAuth())
            assertNull(store.getSpotifyTokens())
        }
        assertEquals(2 * cases.size, server.requestCount)
    }

    @Test
    fun `handleRedirectUrl rejects mismatched state`() = runTest {
        manager.buildAuthorizationUrl()
        val result = manager.handleRedirectUrl("syncmusic://spotify-callback?code=abc&state=wrong-state")
        assertTrue(result.isFailure)
        assertNull(store.getSpotifyTokens())
        assertNull(store.getPendingPkceAuth())
    }

    @Test
    fun `getValidTokens refreshes expired token and keeps previous refresh token when omitted`() = runTest {
        store.saveSpotifyTokens(
            SpotifyTokens(
                accessToken = "old-access",
                refreshToken = "persisted-refresh",
                expiresAtEpochMs = nowMs + 10_000L,
                userId = "u1",
                displayName = "Ana"
            )
        )

        server.enqueue(
            MockResponse().setBody(
                """{"access_token":"new-access","expires_in":3600}"""
            )
        )

        val refreshed = manager.getValidTokens()
        assertEquals("new-access", refreshed.accessToken)
        assertEquals("persisted-refresh", refreshed.refreshToken)
        assertEquals(nowMs + 3_600_000L, refreshed.expiresAtEpochMs)
        assertEquals("new-access", store.getSpotifyTokens()?.accessToken)
    }

    @Test
    fun `handleRedirectUrl retries transient UnknownHostException during app foreground transition`() = runTest {
        var dnsAttempts = 0
        val recordedDelays = mutableListOf<Long>()
        val flakyDns = object : Dns {
            override fun lookup(hostname: String): List<InetAddress> {
                dnsAttempts++
                if (dnsAttempts <= 2) {
                    throw UnknownHostException("Unable to resolve host \"accounts.spotify.com\": No address associated with hostname")
                }
                return Dns.SYSTEM.lookup(hostname)
            }
        }
        val flakyManager = SpotifyAuthManager(
            clientId = "test-client-id",
            redirectUri = "syncmusic://spotify-callback",
            sessionStore = store,
            httpClient = OkHttpClient.Builder().dns(flakyDns).build(),
            authBaseUrl = server.url("/accounts").toString().trimEnd('/'),
            apiBaseUrl = server.url("/v1").toString().trimEnd('/'),
            clockEpochMs = { nowMs },
            delayMs = { recordedDelays += it }
        )

        val authUrl = flakyManager.buildAuthorizationUrl()
        val state = URI.create(authUrl).rawQuery.split("&")
            .first { it.startsWith("state=") }
            .substringAfter("state=")

        server.enqueue(
            MockResponse().setBody("""{"access_token":"acc-retry","refresh_token":"ref-retry","expires_in":3600}""")
        )
        server.enqueue(
            MockResponse().setBody("""{"id":"user-retry","display_name":"Retry User"}""")
        )

        val result = flakyManager.handleRedirectUrl("syncmusic://spotify-callback?code=code-retry&state=$state")
        assertTrue(result.isSuccess)
        assertEquals("acc-retry", store.getSpotifyTokens()?.accessToken)
        assertTrue(dnsAttempts >= 3)
        assertTrue(recordedDelays.size >= 2)
    }
}
