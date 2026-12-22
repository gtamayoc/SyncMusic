package com.syncmusic.data.ytmusic

import java.nio.charset.StandardCharsets
import java.security.MessageDigest

object SapisidHashGenerator {
    const val DEFAULT_ORIGIN = "https://music.youtube.com"
    private val SAPISID_COOKIE_NAMES = listOf("SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID")
    private val SESSION_COOKIE_NAMES = listOf("SID", "__Secure-3PSID", "__Secure-1PSID")
    private val WEBVIEW_VERSION_REGEX = Regex("Version/\\d+\\.\\d+\\s*")

    fun extractCookieValue(
        cookieHeader: String?,
        names: List<String> = SAPISID_COOKIE_NAMES
    ): String? {
        if (cookieHeader.isNullOrBlank()) return null
        val parsed = cookieHeader.split(";")
            .mapNotNull { part ->
                val idx = part.indexOf('=')
                if (idx <= 0) return@mapNotNull null
                val key = part.substring(0, idx).trim()
                val value = part.substring(idx + 1).trim()
                if (key.isEmpty() || value.isEmpty()) null else key to value
            }
            .toMap()

        for (name in names) {
            val found = parsed[name]
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    fun hasAuthCookies(cookieHeader: String?): Boolean {
        val sapisid = extractCookieValue(cookieHeader, SAPISID_COOKIE_NAMES) ?: return false
        if (sapisid.isBlank()) return false
        val sid = extractCookieValue(cookieHeader, SESSION_COOKIE_NAMES)
        return !sid.isNullOrBlank() || sapisid.isNotBlank()
    }

    fun buildAuthorizationHeader(
        cookieHeader: String,
        origin: String = DEFAULT_ORIGIN,
        epochSeconds: Long = System.currentTimeMillis() / 1000L
    ): String {
        val sapisid = extractCookieValue(cookieHeader, SAPISID_COOKIE_NAMES)
            ?: throw IllegalStateException("Las cookies de YouTube Music no contienen SAPISID")
        val digestInput = "$epochSeconds $sapisid $origin"
        val hash = sha1Hex(digestInput)
        val token = "${epochSeconds}_$hash"
        return "SAPISIDHASH $token SAPISID1PHASH $token SAPISID3PHASH $token"
    }

    fun sanitizeWebViewUserAgent(rawUserAgent: String): String {
        return rawUserAgent
            .replace("; wv", "")
            .replace(WEBVIEW_VERSION_REGEX, "")
            .replace(Regex("\\s{2,}"), " ")
            .trim()
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}
