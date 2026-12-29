package com.giutaca123.syncmusic.data.ytmusic

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SapisidHashGeneratorTest {

    @Test
    fun `buildAuthorizationHeader computes expected SAPISIDHASH`() {
        val cookie = "SID=abc; SAPISID=my_sapisid_value; HSID=xyz"
        val header = SapisidHashGenerator.buildAuthorizationHeader(
            cookieHeader = cookie,
            origin = "https://music.youtube.com",
            epochSeconds = 1_700_000_000L
        )

        // SHA-1("1700000000 my_sapisid_value https://music.youtube.com")
        val expectedToken = "1700000000_c5cf77dd56de28072112291f0b5d76e3c2c7e8f0"
        assertEquals(
            "SAPISIDHASH $expectedToken SAPISID1PHASH $expectedToken SAPISID3PHASH $expectedToken",
            header
        )
    }

    @Test
    fun `extractCookieValue falls back to __Secure-3PAPISID`() {
        val cookie = "PREF=1; __Secure-3PAPISID=secure3p_val; __Secure-3PSID=sid3p"
        assertEquals("secure3p_val", SapisidHashGenerator.extractCookieValue(cookie))
        assertTrue(SapisidHashGenerator.hasAuthCookies(cookie))
        assertFalse(SapisidHashGenerator.hasAuthCookies("PREF=1; VISITOR_INFO1_LIVE=xyz"))
    }

    @Test
    fun `mergeCookieHeaders combines cookies preserving first header precedence`() {
        val merged = SapisidHashGenerator.mergeCookieHeaders(
            "SID=music_sid; PREF=1",
            "SID=youtube_sid; SAPISID=yt_sapisid; __Secure-3PAPISID=yt_3p",
            null
        )
        assertEquals("music_sid", SapisidHashGenerator.extractCookieValue(merged, listOf("SID")))
        assertEquals("yt_sapisid", SapisidHashGenerator.extractCookieValue(merged, listOf("SAPISID")))
        assertEquals("1", SapisidHashGenerator.extractCookieValue(merged, listOf("PREF")))
        assertTrue(SapisidHashGenerator.hasAuthCookies(merged))
    }

    @Test
    fun `sanitizeWebViewUserAgent removes wv token and Version prefix`() {
        val raw =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8 Build/AP1A; wv) AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36"
        val sanitized = SapisidHashGenerator.sanitizeWebViewUserAgent(raw)
        assertFalse(sanitized.contains("; wv"))
        assertFalse(sanitized.contains("Version/4.0"))
        assertTrue(sanitized.contains("Chrome/126.0.0.0"))
    }
}
