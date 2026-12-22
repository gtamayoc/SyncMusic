package com.syncmusic.data.spotify

import com.syncmusic.data.session.InMemorySessionStore
import com.syncmusic.domain.model.SpotifyTokens
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.net.URI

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
            partnerBaseUrl = server.url("/partner").toString().trimEnd('/'),
            clockEpochMs = { nowMs }
        )
    }

    @After
    fun tearDown() {
        server.shutdown()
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
                expiresAtEpochMs = nowMs + 10_000L, // within 60s buffer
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
    fun `web login honors Retry-After once when Spotify limits profile lookups`() = runTest {
        server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "5"))
        server.enqueue(MockResponse().setBody("""{"data":{"me":{"profile":{"username":"retry-user"}}}}"""))

        val result = manager.authenticateWithWebAccessToken("valid-web-token-1234567890")

        assertTrue(result.isSuccess)
        assertEquals(5_000L, testScheduler.currentTime)
        assertEquals(2, server.requestCount)
        assertEquals("retry-user", store.getSpotifyTokens()?.userId)
    }

    @Test
    fun `a second rate limit stops the retry and does not save credentials`() = runTest {
        repeat(2) { server.enqueue(MockResponse().setResponseCode(429).setHeader("Retry-After", "2")) }

        val result = manager.authenticateWithWebAccessToken("web-token-1234567890")

        assertEquals(429, (result.exceptionOrNull() as? SpotifyProfileException)?.statusCode)
        assertEquals(2_000L, testScheduler.currentTime)
        assertEquals(2, server.requestCount)
        assertNull(store.getSpotifyTokens())
    }

    @Test
    fun `web profile quota is never retried automatically`() = runTest {
        server.enqueue(
            MockResponse().setResponseCode(429).setHeader("Retry-After", "5")
                .setBody("""{"error":{"reason":"QUOTA_EXCEEDED"}}""")
        )
        val result = manager.authenticateWithWebAccessToken("web-token-1234567890")
        assertEquals(429, (result.exceptionOrNull() as? SpotifyProfileException)?.statusCode)
        assertEquals(1, server.requestCount)
        assertNull(store.getSpotifyTokens())
    }

    @Test
    fun `a forbidden profile is never retried or stored and its body is private`() = runTest {
        server.enqueue(MockResponse().setResponseCode(403).setBody("private-response"))

        val result = manager.authenticateWithWebAccessToken("anonymous-token-1234567890")

        assertEquals(403, (result.exceptionOrNull() as? SpotifyProfileException)?.statusCode)
        assertEquals(1, server.requestCount)
        assertTrue(result.exceptionOrNull()?.message?.contains("private-response") == false)
        assertNull(store.getSpotifyTokens())
    }

    @Test
    fun `web login does not grant an expired token another hour`() = runTest {
        server.enqueue(MockResponse().setBody("""{"data":{"me":{"profile":{"username":"expired"}}}}"""))

        val result = manager.authenticateWithWebAccessToken("expired-web-token-1234567890", nowMs - 1)

        assertTrue(result.isFailure)
        assertEquals(0, server.requestCount)
        assertNull(store.getSpotifyTokens())
    }

    @Test
    fun `authenticateWithWebAccessToken uses Pathfinder profileAttributes and rejects anonymous`() = runTest {
        server.enqueue(MockResponse().setResponseCode(401).setBody("""{"error":{"status":401}}"""))
        val anonResult = manager.authenticateWithWebAccessToken("anonymous-token-1234567890")
        assertTrue(anonResult.isFailure)
        assertNull(store.getSpotifyTokens())

        server.enqueue(
            MockResponse().setBody(
                """{"data":{"me":{"profile":{"username":"web-user-1","name":"María"}}}}"""
            )
        )
        val userResult = manager.authenticateWithWebAccessToken(
            accessToken = "valid-web-token-1234567890",
            expiresAtEpochMs = nowMs + 1_800_000L,
            clientToken = "client-token-123456"
        )
        assertTrue(userResult.isSuccess)
        val tokens = userResult.getOrThrow()
        assertEquals("web-user-1", tokens.userId)
        assertEquals("María", tokens.displayName)
        assertEquals("client-token-123456", tokens.clientToken)
        assertTrue(tokens.isWebSession)
        assertNull(tokens.refreshToken)
        assertEquals(nowMs + 1_800_000L, tokens.expiresAtEpochMs)
        assertEquals(tokens, store.getSpotifyTokens())
    }
}
