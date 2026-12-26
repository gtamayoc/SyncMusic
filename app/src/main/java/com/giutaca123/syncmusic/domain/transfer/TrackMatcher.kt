package com.giutaca123.syncmusic.domain.transfer

import com.giutaca123.syncmusic.domain.model.TrackInfo
import java.text.Normalizer
import kotlin.math.abs

object TrackMatcher {
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val PAREN_NOISE_REGEX = Regex(
        "[(\\[][^)\\]]*\\b(official\\s*(music\\s*)?video|official\\s*audio|official\\s*lyric\\s*video|lyric\\s*video|lyrics|visualizer|remaster(?:ed)?(?:\\s*\\d{4})?|hd|hq|4k|audio)\\b[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_NOISE_REGEX = Regex(
        "\\s*[-–|]\\s*(remaster(?:ed)?(?:\\s*\\d{4})?|official\\s*(music\\s*)?video|official\\s*audio|audio|lyrics).*$",
        RegexOption.IGNORE_CASE
    )
    private val FEAT_REGEX = Regex(
        "[(\\[]?\\b(?:feat\\.?|ft\\.?|featuring)\\b[^)\\]]*[)\\]]?",
        RegexOption.IGNORE_CASE
    )
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")
    private val MULTISPACE_REGEX = Regex("\\s+")

    private const val MIN_TOTAL_SCORE = 0.62
    private const val MIN_TITLE_SCORE = 0.45

    fun normalizeText(raw: String): String {
        val withoutNoise = raw
            .replace(PAREN_NOISE_REGEX, " ")
            .replace(TRAILING_NOISE_REGEX, " ")
            .replace(FEAT_REGEX, " ")
        val decomposed = Normalizer.normalize(withoutNoise, Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase()
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTISPACE_REGEX, " ")
            .trim()
    }

    fun normalizeArtist(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase()
            .replace(" - topic", "")
            .replace("vevo", "")
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTISPACE_REGEX, " ")
            .trim()
    }

    fun findBestMatch(source: TrackInfo, candidates: List<TrackInfo>): TrackInfo? {
        if (candidates.isEmpty()) return null

        val sourceIsrc = source.isrc?.trim()
        if (!sourceIsrc.isNullOrBlank()) {
            candidates.firstOrNull { candidate ->
                candidate.isrc != null && candidate.isrc.trim().equals(sourceIsrc, ignoreCase = true)
            }?.let { return it }
        }

        var bestCandidate: TrackInfo? = null
        var bestScore = 0.0

        for (candidate in candidates) {
            val titleScore = textSimilarity(
                normalizeText(source.title),
                normalizeText(candidate.title)
            )
            if (titleScore < MIN_TITLE_SCORE) continue

            val artistScore = artistSimilarity(source.artists, candidate.artists)
            val durationScore = durationSimilarity(source.durationMs, candidate.durationMs)
            val totalScore = (titleScore * 0.55) + (artistScore * 0.35) + (durationScore * 0.10)

            if (totalScore >= MIN_TOTAL_SCORE && totalScore > bestScore) {
                bestScore = totalScore
                bestCandidate = candidate
            }
        }

        return bestCandidate
    }

    private fun textSimilarity(a: String, b: String): Double {
        if (a.isBlank() || b.isBlank()) return 0.0
        if (a == b) return 1.0
        if (a.contains(b) || b.contains(a)) {
            val ratio = minOf(a.length, b.length).toDouble() / maxOf(a.length, b.length).toDouble()
            return 0.8 + (0.2 * ratio)
        }
        val tokensA = a.split(" ").filter { it.isNotBlank() }.toSet()
        val tokensB = b.split(" ").filter { it.isNotBlank() }.toSet()
        if (tokensA.isEmpty() || tokensB.isEmpty()) return 0.0
        val intersection = tokensA.intersect(tokensB).size.toDouble()
        val union = tokensA.union(tokensB).size.toDouble()
        return intersection / union
    }

    private fun artistSimilarity(sourceArtists: List<String>, candidateArtists: List<String>): Double {
        val normSource = sourceArtists.map(::normalizeArtist).filter { it.isNotBlank() }
        val normCand = candidateArtists.map(::normalizeArtist).filter { it.isNotBlank() }
        if (normSource.isEmpty() || normCand.isEmpty()) return 0.5

        var maxPairScore = 0.0
        for (s in normSource) {
            for (c in normCand) {
                val sim = textSimilarity(s, c)
                if (sim > maxPairScore) maxPairScore = sim
            }
        }
        return maxPairScore
    }

    private fun durationSimilarity(sourceMs: Long?, candidateMs: Long?): Double {
        if (sourceMs == null || candidateMs == null || sourceMs <= 0L || candidateMs <= 0L) {
            return 0.7
        }
        val diffMs = abs(sourceMs - candidateMs)
        return when {
            diffMs <= 5_000L -> 1.0
            diffMs <= 15_000L -> 0.6
            diffMs <= 30_000L -> 0.3
            else -> 0.0
        }
    }
}
