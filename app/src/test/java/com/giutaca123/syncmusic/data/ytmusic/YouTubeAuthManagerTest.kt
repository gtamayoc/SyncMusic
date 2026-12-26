package com.giutaca123.syncmusic.data.ytmusic

import android.content.Intent
import com.giutaca123.syncmusic.data.session.InMemorySessionStore
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Status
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

class YouTubeAuthManagerTest {

    private lateinit var server: MockWebServer
    private lateinit var store: InMemorySessionStore
    private var nowMs: Long = 10_000L

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
        store = InMemorySessionStore()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    private fun managerWith(
        authorizeResult: () -> YouTubeAuthRequestResult
    ): GoogleYouTubeAuthManager {
        val gateway = object : YouTubeTokenGateway {
            override suspend fun authorize(): YouTubeAuthRequestResult = authorizeResult()
            override fun extractAccessTokenFromIntent(data: Intent?): String? = "intent-token"
        }
        return GoogleYouTubeAuthManager(
            tokenGateway = gateway,
            sessionStore = store,
            httpClient = OkHttpClient(),
            revokeUrl = server.url("/revoke").toString(),
            clockEpochMs = { nowMs }
        )
    }

    @Test
    fun `saveAuthorizedSession stores token and reuses until expiring soon`() = runTest {
        var authorizeCalls = 0
        val manager = managerWith {
            authorizeCalls++
            YouTubeAuthRequestResult.Authorized("refreshed-token")
        }

        val saved = manager.saveAuthorizedSession("initial-token", "Mi Canal", "UC99")
        assertEquals("initial-token", saved.accessToken)
        assertEquals("Mi Canal", saved.displayName)
        assertEquals("UC99", saved.channelId)
        assertEquals("initial-token", manager.getValidAccessToken())
        assertEquals(0, authorizeCalls)

        // Advance near expiration (within 60s buffer)
        nowMs += GoogleYouTubeAuthManager.DEFAULT_TOKEN_TTL_MS - 10_000L
        assertEquals("refreshed-token", manager.getValidAccessToken())
        assertEquals(1, authorizeCalls)
        assertEquals("refreshed-token", store.getYouTubeAuthSession()?.accessToken)
        assertEquals("Mi Canal", store.getYouTubeAuthSession()?.displayName)
    }

    @Test
    fun `getValidAccessToken clears session when silent refresh needs resolution`() = runTest {
        val manager = managerWith {
            throw IllegalStateException("La sesión de YouTube Music expiró. Vuelve a conectar YouTube Music.")
        }
        manager.saveAuthorizedSession("expired-token", "Mi Canal")
        nowMs += GoogleYouTubeAuthManager.DEFAULT_TOKEN_TTL_MS

        val err = runCatching { manager.getValidAccessToken() }.exceptionOrNull()
        assertTrue(err is IllegalStateException)
    }

    @Test
    fun `disconnect clears local session and attempts remote revoke`() = runTest {
        server.enqueue(MockResponse().setResponseCode(200))
        val manager = managerWith { YouTubeAuthRequestResult.Authorized("unused") }
        manager.saveAuthorizedSession("token-to-revoke", "Mi Canal")

        manager.disconnect()
        assertNull(store.getYouTubeAuthSession())
        val revokeReq = server.takeRequest()
        assertEquals("POST", revokeReq.method)
        assertEquals("/revoke", revokeReq.path)
        assertTrue(revokeReq.body.readUtf8().contains("token=token-to-revoke"))
    }

    @Test
    fun `describeAuthorizationFailure maps GMS ApiException status codes to clear Spanish messages`() {
        val canceled = GoogleYouTubeAuthManager.describeAuthorizationFailure(
            ApiException(Status(CommonStatusCodes.CANCELED))
        )
        assertEquals("Se canceló la autorización con Google.", canceled)

        val internal = GoogleYouTubeAuthManager.describeAuthorizationFailure(
            ApiException(Status(CommonStatusCodes.INTERNAL_ERROR))
        )
        assertTrue(internal.contains("8"))
        assertTrue(internal.contains("com.giutaca123.syncmusic"))
        assertTrue(internal.contains("SHA-1"))

        val devError = GoogleYouTubeAuthManager.describeAuthorizationFailure(
            ApiException(Status(CommonStatusCodes.DEVELOPER_ERROR))
        )
        assertTrue(devError.contains("10"))
        assertTrue(devError.contains("Google Cloud Console"))

        val network = GoogleYouTubeAuthManager.describeAuthorizationFailure(
            ApiException(Status(CommonStatusCodes.NETWORK_ERROR))
        )
        assertTrue(network.contains("red"))
        assertTrue(network.contains("7"))
    }
}
