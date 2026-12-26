package com.giutaca123.syncmusic.data.ytmusic

import android.content.Context
import android.content.Intent
import android.content.IntentSender
import com.giutaca123.syncmusic.data.session.SessionStore
import com.giutaca123.syncmusic.domain.model.YouTubeAuthSession
import com.google.android.gms.auth.api.identity.AuthorizationClient
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

sealed class YouTubeAuthRequestResult {
    data class Authorized(val accessToken: String) : YouTubeAuthRequestResult()
    data class NeedsResolution(val intentSender: IntentSender) : YouTubeAuthRequestResult()
}

interface YouTubeTokenGateway {
    suspend fun authorize(): YouTubeAuthRequestResult
    fun extractAccessTokenFromIntent(data: Intent?): String?
}

interface YouTubeAuthProvider {
    suspend fun requestAuthorization(): YouTubeAuthRequestResult
    fun extractAccessTokenFromIntent(data: Intent?): String?
    suspend fun saveAuthorizedSession(
        accessToken: String,
        displayName: String,
        channelId: String? = null
    ): YouTubeAuthSession
    suspend fun getValidAccessToken(forceRefresh: Boolean = false): String
    suspend fun disconnect()
}

class PlayServicesYouTubeTokenGateway(
    private val authorizationClient: AuthorizationClient
) : YouTubeTokenGateway {

    override suspend fun authorize(): YouTubeAuthRequestResult = suspendCancellableCoroutine { cont ->
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(GoogleYouTubeAuthManager.YOUTUBE_SCOPE)))
            .build()

        authorizationClient.authorize(request)
            .addOnSuccessListener { result ->
                if (!cont.isActive) return@addOnSuccessListener
                val pendingIntent = result.pendingIntent
                val token = result.accessToken
                when {
                    result.hasResolution() && pendingIntent != null -> {
                        cont.resume(YouTubeAuthRequestResult.NeedsResolution(pendingIntent.intentSender))
                    }
                    !token.isNullOrBlank() -> {
                        cont.resume(YouTubeAuthRequestResult.Authorized(token))
                    }
                    else -> {
                        cont.resumeWithException(
                            IllegalStateException("Google no devolvió un token de acceso para YouTube.")
                        )
                    }
                }
            }
            .addOnFailureListener { error ->
                if (!cont.isActive) return@addOnFailureListener
                cont.resumeWithException(error)
            }
    }

    override fun extractAccessTokenFromIntent(data: Intent?): String? {
        if (data == null) return null
        val result = authorizationClient.getAuthorizationResultFromIntent(data)
        return result.accessToken?.takeIf { it.isNotBlank() }
    }
}

class GoogleYouTubeAuthManager(
    private val tokenGateway: YouTubeTokenGateway,
    private val sessionStore: SessionStore,
    private val httpClient: OkHttpClient,
    private val revokeUrl: String = "https://oauth2.googleapis.com/revoke",
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() }
) : YouTubeAuthProvider {

    constructor(
        context: Context,
        sessionStore: SessionStore,
        httpClient: OkHttpClient,
        clockEpochMs: () -> Long = { System.currentTimeMillis() }
    ) : this(
        tokenGateway = PlayServicesYouTubeTokenGateway(Identity.getAuthorizationClient(context)),
        sessionStore = sessionStore,
        httpClient = httpClient,
        clockEpochMs = clockEpochMs
    )

    override suspend fun requestAuthorization(): YouTubeAuthRequestResult = tokenGateway.authorize()

    override fun extractAccessTokenFromIntent(data: Intent?): String? =
        tokenGateway.extractAccessTokenFromIntent(data)

    override suspend fun saveAuthorizedSession(
        accessToken: String,
        displayName: String,
        channelId: String?
    ): YouTubeAuthSession {
        val cleanToken = accessToken.trim()
        require(cleanToken.isNotBlank()) { "El token de acceso de YouTube está vacío." }
        val session = YouTubeAuthSession(
            accessToken = cleanToken,
            expiresAtEpochMs = clockEpochMs() + DEFAULT_TOKEN_TTL_MS,
            displayName = displayName.ifBlank { "YouTube Music" },
            channelId = channelId
        )
        sessionStore.saveYouTubeAuthSession(session)
        return session
    }

    override suspend fun getValidAccessToken(forceRefresh: Boolean): String {
        val current = sessionStore.getYouTubeAuthSession()
            ?: throw IllegalStateException("YouTube Music no está conectado")
        if (!forceRefresh && !current.isExpiringSoon(clockEpochMs())) {
            return current.accessToken
        }

        return when (val result = tokenGateway.authorize()) {
            is YouTubeAuthRequestResult.Authorized -> {
                val updated = current.copy(
                    accessToken = result.accessToken,
                    expiresAtEpochMs = clockEpochMs() + DEFAULT_TOKEN_TTL_MS
                )
                sessionStore.saveYouTubeAuthSession(updated)
                updated.accessToken
            }
            is YouTubeAuthRequestResult.NeedsResolution -> {
                sessionStore.clearYouTubeAuthSession()
                throw IllegalStateException("La sesión de YouTube Music expiró. Vuelve a conectar YouTube Music.")
            }
        }
    }

    override suspend fun disconnect() {
        val existingToken = sessionStore.getYouTubeAuthSession()?.accessToken
        sessionStore.clearYouTubeAuthSession()
        if (!existingToken.isNullOrBlank()) {
            withContext(Dispatchers.IO) {
                runCatching {
                    val body = FormBody.Builder()
                        .add("token", existingToken)
                        .build()
                    val request = Request.Builder()
                        .url(revokeUrl)
                        .post(body)
                        .build()
                    httpClient.newCall(request).execute().close()
                }
            }
        }
    }

    companion object {
        const val YOUTUBE_SCOPE = "https://www.googleapis.com/auth/youtube"
        // Refresh proactively after 50 minutes (Google access tokens usually last ~60 minutes).
        const val DEFAULT_TOKEN_TTL_MS = 50 * 60_000L

        fun describeAuthorizationFailure(throwable: Throwable): String {
            if (throwable is ApiException) {
                return when (throwable.statusCode) {
                    CommonStatusCodes.CANCELED ->
                        "Se canceló la autorización con Google."
                    CommonStatusCodes.INTERNAL_ERROR,
                    CommonStatusCodes.DEVELOPER_ERROR ->
                        "Google rechazó la app (código ${throwable.statusCode}). Verifica en Google Cloud Console el OAuth Client ID Android para com.giutaca123.syncmusic, la huella SHA-1 de esta build y que YouTube Data API v3 esté habilitada."
                    CommonStatusCodes.NETWORK_ERROR ->
                        "Error de red al conectar con Google (código 7). Verifica tu conexión e inténtalo de nuevo."
                    else ->
                        "Error de autorización con Google (código ${throwable.statusCode})."
                }
            }
            return throwable.message?.takeIf { it.isNotBlank() }
                ?: "No se pudo completar la autorización con Google."
        }
    }
}
