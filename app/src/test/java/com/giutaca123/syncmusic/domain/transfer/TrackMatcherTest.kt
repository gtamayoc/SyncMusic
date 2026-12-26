package com.giutaca123.syncmusic.domain.transfer

import com.giutaca123.syncmusic.domain.model.TrackInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TrackMatcherTest {

    @Test
    fun `matches tracks ignoring accents and official video noise`() {
        val source = TrackInfo(
            id = "s1",
            title = "Música Ligera",
            artists = listOf("Soda Stereo"),
            durationMs = 212_000L
        )
        val candidates = listOf(
            TrackInfo(
                id = "yt1",
                title = "Musica Ligera (Official Video) [Remastered 2007]",
                artists = listOf("Soda Stereo - Topic"),
                durationMs = 214_000L
            )
        )

        val match = TrackMatcher.findBestMatch(source, candidates)
        assertEquals("yt1", match?.id)
    }

    @Test
    fun `prefers exact ISRC match immediately`() {
        val source = TrackInfo(
            id = "s1",
            title = "Different Title Version",
            artists = listOf("Artist A"),
            isrc = "GBAYE0601498"
        )
        val candidates = listOf(
            TrackInfo(id = "c1", title = "Different Title Version", artists = listOf("Artist A"), isrc = "OTHER"),
            TrackInfo(id = "c2", title = "Original Single", artists = listOf("Artist A"), isrc = "gbaye0601498")
        )

        val match = TrackMatcher.findBestMatch(source, candidates)
        assertEquals("c2", match?.id)
    }

    @Test
    fun `rejects candidate with completely different artist and distant duration`() {
        val source = TrackInfo(
            id = "s1",
            title = "Dreams",
            artists = listOf("Fleetwood Mac"),
            durationMs = 257_000L
        )
        val candidates = listOf(
            TrackInfo(
                id = "bad1",
                title = "Dreams (Lo-fi Study Beat)",
                artists = listOf("Random Producer"),
                durationMs = 600_000L
            )
        )

        assertNull(TrackMatcher.findBestMatch(source, candidates))
    }

    @Test
    fun `prefers closer duration when two candidates share title and artist`() {
        val source = TrackInfo(
            id = "s1",
            title = "Blinding Lights",
            artists = listOf("The Weeknd"),
            durationMs = 200_000L
        )
        val candidates = listOf(
            TrackInfo(id = "long", title = "Blinding Lights", artists = listOf("The Weeknd"), durationMs = 310_000L),
            TrackInfo(id = "exact", title = "Blinding Lights", artists = listOf("The Weeknd"), durationMs = 201_000L)
        )

        assertEquals("exact", TrackMatcher.findBestMatch(source, candidates)?.id)
    }
}
