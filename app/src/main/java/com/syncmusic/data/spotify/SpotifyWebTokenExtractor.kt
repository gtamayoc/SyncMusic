package com.syncmusic.data.spotify

import java.net.URI

object SpotifyWebTokenExtractor {
    const val DESKTOP_CHROME_USER_AGENT =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"

    private val BLOCKED_REDIRECT_HOSTS = setOf("spotify.link", "app.adjust.com")

    fun hasSpDcCookie(cookieHeader: String?): Boolean {
        if (cookieHeader.isNullOrBlank()) return false
        return cookieHeader.split(";").any { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@any false
            val name = part.substring(0, idx).trim()
            val value = part.substring(idx + 1).trim()
            name == "sp_dc" && value.removeSurrounding("\"").isNotBlank()
        }
    }

    fun isPlayerUrl(url: String?): Boolean = isHttpsOrigin(url, "open.spotify.com")

    fun isPlayerApiUrl(url: String?): Boolean = isHttpsOrigin(url, "api-partner.spotify.com")

    private fun isHttpsOrigin(url: String?, host: String): Boolean {
        val uri = url?.let { runCatching { URI.create(it) }.getOrNull() } ?: return false
        return uri.scheme.equals("https", ignoreCase = true) &&
            uri.host.equals(host, ignoreCase = true) &&
            uri.userInfo == null && (uri.port == -1 || uri.port == 443)
    }

    fun extractBearerToken(headers: Map<String, String>): String? {
        val authValue = headers.entries
            .firstOrNull { it.key.equals("Authorization", ignoreCase = true) }
            ?.value
            ?: return null
        return extractBearerTokenFromHeader(authValue)
    }

    fun extractClientToken(headers: Map<String, String>): String? {
        val value = headers.entries
            .firstOrNull { it.key.equals("client-token", ignoreCase = true) }
            ?.value
            ?.trim()
            ?: return null
        return value.takeIf { it.length >= 10 }
    }

    private fun extractBearerTokenFromHeader(headerValue: String?): String? {
        if (headerValue.isNullOrBlank()) return null
        val trimmed = headerValue.trim()
        if (!trimmed.regionMatches(0, "Bearer ", 0, 7, ignoreCase = true)) {
            return null
        }
        val token = trimmed.substring(7).trim()
        return token.takeIf { it.length >= 20 }
    }

    fun shouldBlockExternalNavigation(url: String?): Boolean {
        if (url.isNullOrBlank()) return false
        val uri = runCatching { URI.create(url) }.getOrNull() ?: return true
        val scheme = uri.scheme?.lowercase() ?: return true
        if (scheme != "http" && scheme != "https") return true
        val host = uri.host?.lowercase() ?: return false
        return host in BLOCKED_REDIRECT_HOSTS
    }
}
