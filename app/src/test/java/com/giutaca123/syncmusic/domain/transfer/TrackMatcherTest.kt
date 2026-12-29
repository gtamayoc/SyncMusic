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

    @Test
    fun `matches Brillan by Hades66 ignoring spacing and rejecting 8D or other song`() {
        val source = TrackInfo(
            id = "sp-brillan",
            title = "Brillan",
            artists = listOf("Hades66")
        )
        val candidates = listOf(
            TrackInfo(id = "hdpP_cEts5c", title = "LNMLDM - Hades66 (Official Video)", artists = listOf("Hades 66")),
            TrackInfo(id = "nLeAdY5sqyw", title = "HADES 66  BRILLAN 8d", artists = listOf("L3tra 8d")),
            TrackInfo(id = "CIUagoO0ErA", title = "HADES 66 - BRILLAN ( OFFICIAL VIDEO )", artists = listOf("Hades 66")),
            TrackInfo(id = "vExINwIu42A", title = "Hades66 Brillan (Letra/lyrics)", artists = listOf("Trapletter"))
        )

        assertEquals("CIUagoO0ErA", TrackMatcher.findBestMatch(source, candidates)?.id)
    }

    @Test
    fun `matches Dancin Krono Remix preferring official VEVO channel over lyric upload`() {
        val source = TrackInfo(
            id = "sp-dancin",
            title = "Dancin (feat. Luvli) - Krono Remix",
            artists = listOf("Aaron Smith", "Krono", "Luvli")
        )
        val candidates = listOf(
            TrackInfo(id = "Cjp6RVrOOW0", title = "Aaron Smith - Dancin (KRONO Remix) - Lyrics", artists = listOf("7clouds")),
            TrackInfo(id = "6Nb-prB-4P0", title = "Aaron Smith - Dancin - Krono Remix (Official Video) ft. Luvli", artists = listOf("AaronSmithVEVO")),
            TrackInfo(id = "ieb2UT5xUlU", title = "Dancin' (Krono Remix) -  Aaron Smith (Feat. Luvli) Radio Edit", artists = listOf("Lyrics Editor"))
        )

        assertEquals("6Nb-prB-4P0", TrackMatcher.findBestMatch(source, candidates)?.id)
    }

    @Test
    fun `matches Blinding Lights on TheWeekndVEVO preferring official audio over video live or lyrics`() {
        val source = TrackInfo(
            id = "sp-blinding",
            title = "Blinding Lights",
            artists = listOf("The Weeknd")
        )
        val candidates = listOf(
            TrackInfo(id = "XwxLwG2_Sxk", title = "The Weeknd - Blinding Lights (Lyrics)", artists = listOf("7clouds")),
            TrackInfo(id = "ewfdRy5jfF8", title = "The Weeknd - Blinding Lights (Live On The 2020 MTV VMAs)", artists = listOf("The Weeknd")),
            TrackInfo(id = "4NRXx6U8ABQ", title = "The Weeknd - Blinding Lights (Official Video)", artists = listOf("TheWeekndVEVO")),
            TrackInfo(id = "fHI8X4OXluQ", title = "The Weeknd - Blinding Lights (Official Audio)", artists = listOf("TheWeekndVEVO"))
        )

        assertEquals("fHI8X4OXluQ", TrackMatcher.findBestMatch(source, candidates)?.id)
    }

    @Test
    fun `matches Que Onda on label channel using artists in title`() {
        val source = TrackInfo(
            id = "sp-que-onda",
            title = "Que Onda",
            artists = listOf("Calle 24", "Chino Pacas", "Fuerza Regida")
        )
        val candidates = listOf(
            TrackInfo(
                id = "KQMp0JYwTrw",
                title = "Calle 24 x Chino Pacas x Fuerza Regida - Que Onda [Official Video]",
                artists = listOf("STREET MOB")
            )
        )

        assertEquals("KQMp0JYwTrw", TrackMatcher.findBestMatch(source, candidates)?.id)
    }

    @Test
    fun `matches El Azul via artists in title and rejects unrelated uploader`() {
        val source = TrackInfo(
            id = "sp-el-azul",
            title = "El Azul",
            artists = listOf("Junior H", "Peso Pluma")
        )
        val candidates = listOf(
            TrackInfo(id = "IxSuqBOmwuw", title = "El Azul (Sin Censura)", artists = listOf("Alex")),
            TrackInfo(id = "abG78S3HRyM", title = "Junior H, Peso Pluma  - El Azul (Lyric Video) | CantoYo", artists = listOf("CantoYo Video Lyrics"))
        )

        assertEquals("abG78S3HRyM", TrackMatcher.findBestMatch(source, candidates)?.id)
    }

    @Test
    fun `matches Por Las Noches original video and avoids remix`() {
        val source = TrackInfo(
            id = "sp-por-las-noches",
            title = "Por Las Noches",
            artists = listOf("Peso Pluma")
        )
        val candidates = listOf(
            TrackInfo(id = "Empeegqed38", title = "Peso Pluma, Nicki Nicole - Por Las Noches Remix || LETRA", artists = listOf("LowDrow")),
            TrackInfo(id = "fKp6AZxp9Bg", title = "Peso Pluma - Por Las Noches (Video Oficial)", artists = listOf("El CARTEL DE LOS ANGELES"))
        )

        assertEquals("fKp6AZxp9Bg", TrackMatcher.findBestMatch(source, candidates)?.id)
    }

    @Test
    fun `matches ROCKSTAR on label or curator channel`() {
        val source = TrackInfo(
            id = "sp-rockstar",
            title = "ROCKSTAR",
            artists = listOf("Junior H")
        )
        val labelCandidates = listOf(
            TrackInfo(id = "rh", title = "Junior H - ROCKSTAR [Official Video]", artists = listOf("Rancho Humilde")),
            TrackInfo(id = "lh", title = "Junior H - ROCKSTAR", artists = listOf("LatinHype"))
        )

        assertEquals("rh", TrackMatcher.findBestMatch(source, labelCandidates)?.id)
        assertEquals(
            "lh",
            TrackMatcher.findBestMatch(
                source,
                listOf(TrackInfo(id = "lh", title = "Junior H - ROCKSTAR", artists = listOf("LatinHype")))
            )?.id
        )
    }

    @Test
    fun `rejects same title from random artist even when candidate duration is null`() {
        val source = TrackInfo(
            id = "sp-dreams",
            title = "Dreams",
            artists = listOf("Fleetwood Mac"),
            durationMs = 257_000L
        )
        val candidates = listOf(
            TrackInfo(
                id = "yt-random",
                title = "Dreams",
                artists = listOf("Random Artist"),
                durationMs = null
            )
        )

        assertNull(TrackMatcher.findBestMatch(source, candidates))
    }

    @Test
    fun `matches YouTube composite title and VEVO channel to Spotify track in reverse direction`() {
        val source = TrackInfo(
            id = "yt-blinding",
            title = "The Weeknd - Blinding Lights (Official Video)",
            artists = listOf("TheWeekndVEVO")
        )
        val candidates = listOf(
            TrackInfo(
                id = "0VjIjW4GlUZAMYd2vXMi3b",
                title = "Blinding Lights",
                artists = listOf("The Weeknd"),
                durationMs = 200_040L
            )
        )

        assertEquals("0VjIjW4GlUZAMYd2vXMi3b", TrackMatcher.findBestMatch(source, candidates)?.id)
    }
}
