package com.syncmusic.data.spotify

import com.syncmusic.data.session.SessionStore
import com.syncmusic.domain.model.PendingPkceAuth
import com.syncmusic.domain.model.SpotifyTokens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.IOException
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

internal class SpotifyProfileException(
    val statusCode: Int,
    val retryAfterSeconds: Long? = null,
    message: String = "Spotify no pudo verificar la cuenta ($statusCode)"
) : IOException(message)

interface SpotifyAuthProvider {
    val isClientConfigured: Boolean
    fun buildAuthorizationUrl(): String
    suspend fun handleRedirectUrl(redirectUrl: String): Result<SpotifyTokens>
    suspend fun authenticateWithWebAccessToken(
        accessToken: String,
        expiresAtEpochMs: Long? = null,
        clientToken: String? = null
    ): Result<SpotifyTokens>
    suspend fun getValidTokens(forceRefresh: Boolean = false): SpotifyTokens
    fun disconnect()
}

class SpotifyAuthManager(
    private val clientId: String,
    private val redirectUri: String,
    private val sessionStore: SessionStore,
    private val httpClient: OkHttpClient,
    private val authBaseUrl: String = "https://accounts.spotify.com",
    private val apiBaseUrl: String = "https://api.spotify.com/v1",
    private val partnerBaseUrl: String = "https://api-partner.spotify.com",
    private val clockEpochMs: () -> Long = { System.currentTimeMillis() },
    private val json: Json = Json { ignoreUnknownKeys = true }
) : SpotifyAuthProvider {

    override val isClientConfigured: Boolean
        get() = clientId.isNotBlank()

    override fun buildAuthorizationUrl(): String {
        require(clientId.isNotBlank()) {
            "Falta SPOTIFY_CLIENT_ID en local.properties"
        }
        val codeVerifier = PkceGenerator.generateCodeVerifier()
        val codeChallenge = PkceGenerator.generateCodeChallenge(codeVerifier)
        val state = PkceGenerator.generateState()
        sessionStore.savePendingPkceAuth(PendingPkceAuth(state = state, codeVerifier = codeVerifier))

        return "${authBaseUrl.trimEnd('/')}/authorize".toHttpUrl().newBuilder()
            .addQueryParameter("client_id", clientId)
            .addQueryParameter("response_type", "code")
            .addQueryParameter("redirect_uri", redirectUri)
            .addQueryParameter("code_challenge_method", "S256")
            .addQueryParameter("code_challenge", codeChallenge)
            .addQueryParameter("state", state)
            .addQueryParameter("scope", SCOPES)
            .build()
            .toString()
    }

    override suspend fun handleRedirectUrl(redirectUrl: String): Result<SpotifyTokens> = runCatching {
        val expectedUri = URI.create(redirectUri)
        val actualUri = URI.create(redirectUrl)
        // Some browsers add "/" to a host-only callback. Keep redirectUri exact for the token exchange.
        val pathMatches = actualUri.rawPath == expectedUri.rawPath ||
            (expectedUri.rawPath == "" && actualUri.rawPath == "/")
        if (!actualUri.scheme.equals(expectedUri.scheme, ignoreCase = true) ||
            !actualUri.rawAuthority.equals(expectedUri.rawAuthority, ignoreCase = true) ||
            !pathMatches || actualUri.rawFragment != null
        ) {
            throw IllegalArgumentException("Redirect URI no corresponde a Spotify")
        }

        val queryParams = parseQueryParameters(actualUri.rawQuery)
        val pending = sessionStore.getPendingPkceAuth()
            ?: throw IllegalStateException("No hay una solicitud de inicio de sesión pendiente")

        val state = queryParams["state"]
        if (state != pending.state) {
            sessionStore.clearPendingPkceAuth()
            throw SecurityException("El parámetro state de OAuth no coincide")
        }

        if (!queryParams["error"].isNullOrBlank()) {
            sessionStore.clearPendingPkceAuth()
            throw IllegalStateException("Se canceló o se rechazó la autorización de Spotify.")
        }

        val code = queryParams["code"]?.takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Spotify no devolvió código de autorización")

        val tokenResponse = exchangeAuthorizationCode(code = code, codeVerifier = pending.codeVerifier)
        sessionStore.clearPendingPkceAuth()
        val profile = fetchUserProfile(tokenResponse.accessToken)
        require(profile.id.isNotBlank()) { "Spotify no confirmó la cuenta." }
        val tokens = SpotifyTokens(
            accessToken = tokenResponse.accessToken,
            refreshToken = tokenResponse.refreshToken,
            expiresAtEpochMs = clockEpochMs() + tokenResponse.expiresIn * 1000L,
            userId = profile.id,
            displayName = profile.displayName?.takeIf { it.isNotBlank() } ?: profile.id
        )
        sessionStore.saveSpotifyTokens(tokens)
        tokens
    }

    override suspend fun authenticateWithWebAccessToken(
        accessToken: String,
        expiresAtEpochMs: Long?,
        clientToken: String?
    ): Result<SpotifyTokens> = runCatching {
        val cleanToken = accessToken.trim()
        require(cleanToken.isNotBlank()) { "Token vacío de Spotify" }
        val cleanClientToken = clientToken?.trim()?.takeIf { it.isNotBlank() }
        val now = clockEpochMs()
        val effectiveExpiry = expiresAtEpochMs ?: (now + DEFAULT_WEB_TOKEN_TTL_MS)
        require(effectiveExpiry > now + SpotifyTokens.EXPIRY_BUFFER_MS) { "La sesión de Spotify caducó" }
        val profile = try {
            fetchWebPlayerProfile(cleanToken, cleanClientToken)
        } catch (error: SpotifyProfileException) {
            val seconds = error.retryAfterSeconds
            if (error.statusCode != 429 || seconds == null || seconds !in 1L..10L) throw error
            delay(seconds * 1_000L)
            fetchWebPlayerProfile(cleanToken, cleanClientToken)
        }
        require(profile.id.isNotBlank()) { "Spotify no devolvió un perfil de usuario" }
        val tokens = SpotifyTokens(
            accessToken = cleanToken,
            refreshToken = null,
            expiresAtEpochMs = effectiveExpiry,
            userId = profile.id,
            displayName = profile.displayName?.takeIf { it.isNotBlank() } ?: profile.id,
            clientToken = cleanClientToken,
            isWebSession = true
        )
        currentCoroutineContext().ensureActive()
        sessionStore.saveSpotifyTokens(tokens)
        tokens
    }.onFailure {
        if (it is CancellationException) throw it
    }

    override suspend fun getValidTokens(forceRefresh: Boolean): SpotifyTokens {
        val current = sessionStore.getSpotifyTokens()
            ?: throw IllegalStateException("Spotify no está conectado")
        if (!forceRefresh && !current.isExpiringSoon(clockEpochMs())) {
            return current
        }

        val refreshToken = current.refreshToken
            ?: throw IllegalStateException("La sesión web de Spotify expiró; desconecta y vuelve a conectar Spotify")

        val refreshed = refreshAccessToken(refreshToken)
        val updated = current.copy(
            accessToken = refreshed.accessToken,
            refreshToken = refreshed.refreshToken?.takeIf { it.isNotBlank() } ?: current.refreshToken,
            expiresAtEpochMs = clockEpochMs() + refreshed.expiresIn * 1000L
        )
        sessionStore.saveSpotifyTokens(updated)
        return updated
    }

    override fun disconnect() {
        sessionStore.clearSpotifyTokens()
        sessionStore.clearPendingPkceAuth()
    }

    private suspend fun exchangeAuthorizationCode(
        code: String,
        codeVerifier: String
    ): SpotifyTokenResponse = withContext(Dispatchers.IO) {
        val formBody = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "authorization_code")
            .add("code", code)
            .add("redirect_uri", redirectUri)
            .add("code_verifier", codeVerifier)
            .build()

        val request = Request.Builder()
            .url("${authBaseUrl.trimEnd('/')}/api/token")
            .post(formBody)
            .build()

        httpClient.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                throw IOException("Spotify no pudo completar la autorización (${response.code}). Vuelve a intentarlo.")
            }
            json.decodeFromString<SpotifyTokenResponse>(body)
        }
    }

    private suspend fun refreshAccessToken(refreshToken: String): SpotifyTokenResponse =
        withContext(Dispatchers.IO) {
            val formBody = FormBody.Builder()
                .add("client_id", clientId)
                .add("grant_type", "refresh_token")
                .add("refresh_token", refreshToken)
                .build()

            val request = Request.Builder()
                .url("${authBaseUrl.trimEnd('/')}/api/token")
                .post(formBody)
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    throw IOException("Spotify no pudo renovar la sesión (${response.code}). Vuelve a iniciar sesión.")
                }
                json.decodeFromString<SpotifyTokenResponse>(body)
            }
        }

    private suspend fun fetchWebPlayerProfile(
        accessToken: String,
        clientToken: String?
    ): SpotifyUserProfile = withContext(Dispatchers.IO) {
        val payload = buildJsonObject {
            put("variables", buildJsonObject {})
            put("operationName", "profileAttributes")
            put(
                "extensions",
                buildJsonObject {
                    put(
                        "persistedQuery",
                        buildJsonObject {
                            put("version", 1)
                            put("sha256Hash", HASH_PROFILE_ATTRIBUTES)
                        }
                    )
                }
            )
        }

        val reqBuilder = Request.Builder()
            .url("${partnerBaseUrl.trimEnd('/')}/pathfinder/v2/query")
            .header("Authorization", "Bearer $accessToken")
            .header("Origin", "https://open.spotify.com")
            .header("Referer", "https://open.spotify.com/")
            .header("app-platform", "WebPlayer")
            .header("Accept", "application/json")
            .post(payload.toString().toRequestBody(JSON_MEDIA_TYPE))

        if (!clientToken.isNullOrBlank()) {
            reqBuilder.header("client-token", clientToken)
        }

        httpClient.newCall(reqBuilder.build()).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                val retry = response.header("Retry-After")?.toLongOrNull()
                    ?.takeUnless { body.contains("QUOTA_EXCEEDED") }
                throw SpotifyProfileException(response.code, retry)
            }
            val root = json.parseToJsonElement(body).jsonObject
            val profileObj = (root["data"] as? JsonObject)
                ?.get("me")?.let { it as? JsonObject }
                ?.get("profile")?.let { it as? JsonObject }
                ?: throw SpotifyProfileException(401)

            val username = (profileObj["username"] as? JsonPrimitive)?.contentOrNull?.trim()
                ?.takeIf { it.isNotBlank() }
                ?: throw SpotifyProfileException(401)
            val name = (profileObj["name"] as? JsonPrimitive)?.contentOrNull?.trim()
            SpotifyUserProfile(id = username, displayName = name ?: username)
        }
    }

    private suspend fun fetchUserProfile(accessToken: String): SpotifyUserProfile =
        withContext(Dispatchers.IO) {
            val request = Request.Builder()
                .url("${apiBaseUrl.trimEnd('/')}/me")
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.code == 403) {
                    val hint = when {
                        body.contains("premium", ignoreCase = true) ->
                            "En el nivel Personal, la cuenta que creó la app necesita Spotify Premium."
                        body.contains("user may not be registered", ignoreCase = true) ->
                            "Usa la cuenta que creó la app o pide que añadan la tuya en User Management."
                        else ->
                            "En el nivel Personal, el titular necesita Premium. Si usas otra cuenta, revisa User Management."
                    }
                    throw SpotifyProfileException(403, message = "Spotify denegó el acceso al perfil (403). $hint")
                }
                if (!response.isSuccessful) {
                    throw SpotifyProfileException(response.code)
                }
                json.decodeFromString<SpotifyUserProfile>(body)
            }
        }

    private fun parseQueryParameters(rawQuery: String?): Map<String, String> {
        if (rawQuery.isNullOrBlank()) return emptyMap()
        return rawQuery.split("&")
            .mapNotNull { pair ->
                if (pair.isBlank()) return@mapNotNull null
                val idx = pair.indexOf('=')
                if (idx < 0) {
                    URLDecoder.decode(pair, StandardCharsets.UTF_8.name()) to ""
                } else {
                    val key = URLDecoder.decode(pair.substring(0, idx), StandardCharsets.UTF_8.name())
                    val value = URLDecoder.decode(pair.substring(idx + 1), StandardCharsets.UTF_8.name())
                    key to value
                }
            }
            .toMap()
    }

    @Serializable
    private data class SpotifyTokenResponse(
        @SerialName("access_token") val accessToken: String,
        @SerialName("expires_in") val expiresIn: Long = 3600L,
        @SerialName("refresh_token") val refreshToken: String? = null
    )

    @Serializable
    private data class SpotifyUserProfile(
        val id: String,
        @SerialName("display_name") val displayName: String? = null
    )

    companion object {
        const val SCOPES =
            "playlist-read-private playlist-read-collaborative playlist-modify-private user-library-read"
        private const val DEFAULT_WEB_TOKEN_TTL_MS = 3_600_000L
        private const val HASH_PROFILE_ATTRIBUTES =
            "08ffb4730af3746e04a8301396f20875dbbce10c75243803091a9274eacc8ac0"
        private val JSON_MEDIA_TYPE = "application/json; charset=utf-8".toMediaType()
    }
}
