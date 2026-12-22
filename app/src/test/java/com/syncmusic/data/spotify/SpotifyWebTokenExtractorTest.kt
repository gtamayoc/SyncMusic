package com.syncmusic.data.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyWebTokenExtractorTest {

    @Test
    fun `hasSpDcCookie detects non-empty sp_dc cookie`() {
        assertTrue(SpotifyWebTokenExtractor.hasSpDcCookie("sp_t=abc; sp_dc=AQC123456; sp_key=xyz"))
        assertFalse(SpotifyWebTokenExtractor.hasSpDcCookie("sp_t=abc; sp_dc=; sp_key=xyz"))
        assertFalse(SpotifyWebTokenExtractor.hasSpDcCookie("sp_t=abc"))
        assertFalse(SpotifyWebTokenExtractor.hasSpDcCookie("not_sp_dc=ABC; sp_dc=  ; sp_t=abc"))
        assertFalse(SpotifyWebTokenExtractor.hasSpDcCookie("sp_dc=\"\"; sp_t=abc"))
        assertTrue(SpotifyWebTokenExtractor.hasSpDcCookie("sp_t=abc; sp_dc=AB==; sp_key=xyz"))
        assertFalse(SpotifyWebTokenExtractor.hasSpDcCookie(null))
    }

    @Test
    fun `only the real https player can confirm web login`() {
        assertTrue(SpotifyWebTokenExtractor.isPlayerUrl("https://open.spotify.com/collection/tracks"))
        assertTrue(SpotifyWebTokenExtractor.isPlayerUrl("https://OPEN.SPOTIFY.COM:443/"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerUrl("https://accounts.spotify.com/login"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerUrl("https://open.spotify.com.example.org/"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerUrl("https://open.spotify.com@other.example/"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerUrl("http://open.spotify.com/"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerUrl("https://open.spotify.com:8000/"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerUrl(null))
    }

    @Test
    fun `extractBearerToken matches Authorization header case-insensitively`() {
        val token = "BQD1234567890abcdefghij1234567890"
        assertEquals(
            token,
            SpotifyWebTokenExtractor.extractBearerToken(mapOf("authorization" to "Bearer $token"))
        )
        assertNull(SpotifyWebTokenExtractor.extractBearerToken(mapOf("Authorization" to "Basic abc12345678901234567890")))
        assertNull(SpotifyWebTokenExtractor.extractBearerToken(mapOf("Authorization" to "Bearer short")))
    }

    @Test
    fun `shouldBlockExternalNavigation blocks spotify schemes and app redirectors`() {
        assertTrue(SpotifyWebTokenExtractor.shouldBlockExternalNavigation("spotify://playlist/123"))
        assertTrue(SpotifyWebTokenExtractor.shouldBlockExternalNavigation("intent://open.spotify.com/#Intent;end"))
        assertTrue(SpotifyWebTokenExtractor.shouldBlockExternalNavigation("https://spotify.link/abc"))
        assertTrue(SpotifyWebTokenExtractor.shouldBlockExternalNavigation("https://app.adjust.com/xyz"))
        assertFalse(SpotifyWebTokenExtractor.shouldBlockExternalNavigation("https://accounts.spotify.com/login"))
        assertFalse(SpotifyWebTokenExtractor.shouldBlockExternalNavigation("https://open.spotify.com/"))
    }

    @Test
    fun `player requests must come from the exact Spotify player API origin`() {
        assertTrue(SpotifyWebTokenExtractor.isPlayerApiUrl("https://api-partner.spotify.com/pathfinder/v2/query"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl("http://api-partner.spotify.com/"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl("https://api-partner.spotify.com:1234"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl("https://api-partner.spotify.com.example.org"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl("https://accounts.spotify.com"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl("https://accounts.google.com"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl("https://evil-spotify.com"))
        assertFalse(SpotifyWebTokenExtractor.isPlayerApiUrl(null))
    }

    @Test
    fun `extractClientToken matches client-token case-insensitively`() {
        assertEquals(
            "ct_token_1234567890",
            SpotifyWebTokenExtractor.extractClientToken(mapOf("Client-Token" to "ct_token_1234567890"))
        )
        assertNull(SpotifyWebTokenExtractor.extractClientToken(mapOf("client-token" to "short")))
    }
}
