package com.giutaca123.syncmusic.data.ytmusic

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
        val parsed = parseCookieMap(cookieHeader)
        for (name in names) {
            val found = parsed[name]
            if (!found.isNullOrBlank()) return found
        }
        return null
    }

    fun mergeCookieHeaders(vararg headers: String?): String {
        val merged = linkedMapOf<String, String>()
        headers.forEach { header ->
            if (header.isNullOrBlank()) return@forEach
            parseCookieMap(header).forEach { (key, value) ->
                merged.putIfAbsent(key, value)
            }
        }
        return merged.entries.joinToString("; ") { (key, value) -> "$key=$value" }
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

    private fun parseCookieMap(cookieHeader: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        cookieHeader.split(";").forEach { part ->
            val idx = part.indexOf('=')
            if (idx <= 0) return@forEach
            val key = part.substring(0, idx).trim()
            val value = part.substring(idx + 1).trim()
            if (key.isNotEmpty() && value.isNotEmpty()) {
                result[key] = value
            }
        }
        return result
    }

    private fun sha1Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-1")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { byte -> "%02x".format(byte) }
    }
}
