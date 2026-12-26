package com.giutaca123.syncmusic.data.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PkceGeneratorTest {

    @Test
    fun `generateCodeChallenge matches RFC 7636 appendix B test vector`() {
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val expectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"
        assertEquals(expectedChallenge, PkceGenerator.generateCodeChallenge(verifier))
    }

    @Test
    fun `generateCodeVerifier produces URL-safe string with valid length`() {
        val v1 = PkceGenerator.generateCodeVerifier()
        val v2 = PkceGenerator.generateCodeVerifier()
        assertTrue(v1.length in 43..128)
        assertTrue(v1.matches(Regex("^[A-Za-z0-9\\-_]+$")))
        assertNotEquals(v1, v2)
    }
}
