package com.giutaca123.syncmusic.domain.transfer

import com.giutaca123.syncmusic.domain.model.TrackInfo
import java.text.Normalizer
import kotlin.math.abs

object TrackMatcher {
    private val DIACRITICS_REGEX = Regex("\\p{InCombiningDiacriticalMarks}+")
    private val PAREN_NOISE_REGEX = Regex(
        "[(\\[]\\s*[^)\\]]*\\b(official\\s*(?:music\\s*)?video|official\\s*audio|official\\s*lyric\\s*video|official\\s*visualizer|video\\s*musical\\s*oficial|video\\s*oficial|audio\\s*oficial|lyric\\s*video|video\\s*letra|letras?|lyrics?|visualizer|sin\\s*censura|explicit[oa]?|radio\\s*edit|sub\\s*espanol|espanol|traducida|remaster(?:ed)?(?:\\s*\\d{4})?|hd|hq|4k|audio)\\b[^)\\]]*\\s*[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val TRAILING_NOISE_REGEX = Regex(
        "(?:\\s*[-–|]+\\s*(?:remaster(?:ed)?(?:\\s*\\d{4})?|official\\s*(?:music\\s*)?video|official\\s*audio|official\\s*visualizer|video\\s*oficial|audio\\s*oficial|lyric\\s*video|video\\s*letra|lyrics?|letras?|sin\\s*censura|audio)|\\s*#(?:letra|lyrics))\\s*$",
        RegexOption.IGNORE_CASE
    )
    private val PAREN_FEAT_REGEX = Regex(
        "[(\\[]\\s*(?:feat\\.?|ft\\.?|featuring)\\b[^)\\]]*[)\\]]",
        RegexOption.IGNORE_CASE
    )
    private val INLINE_FEAT_REGEX = Regex(
        "\\b(?:feat\\.?|ft\\.?|featuring)\\b[^-–|(\\[]*",
        RegexOption.IGNORE_CASE
    )
    private val ARTIST_SUFFIX_TOPIC_REGEX = Regex("\\s*-\\s*topic\\s*$", RegexOption.IGNORE_CASE)
    private val ARTIST_TRAILING_TAG_REGEX = Regex("\\s+\\b(topic|official|oficial)\\b\\s*$", RegexOption.IGNORE_CASE)
    private val ARTIST_VEVO_REGEX = Regex("vevo\\b", RegexOption.IGNORE_CASE)
    private val NON_ALNUM_REGEX = Regex("[^a-z0-9\\s]")
    private val MULTISPACE_REGEX = Regex("\\s+")
    private val ORPHAN_JOINER_REGEX = Regex("^(?:(?:x|y|ft|feat|and)\\s+)+|(?:\\s+(?:x|y|ft|feat|and))+$")

    private val VARIANT_TOKENS = listOf(
        "remix",
        "8d",
        "slowed",
        "sped up",
        "nightcore",
        "live",
        "en vivo",
        "acoustic",
        "acustico",
        "instrumental",
        "karaoke",
        "cover",
        "mashup",
        "bass boosted",
        "lo fi",
        "lofi"
    )

    private const val MIN_TOTAL_SCORE = 0.62
    private const val MIN_TITLE_SCORE = 0.45
    private const val MIN_ARTIST_SCORE = 0.35
    private const val TITLE_ARTIST_MATCH_SCORE = 0.90
    private const val VARIANT_MISMATCH_PENALTY = 0.18

    fun normalizeText(raw: String): String {
        val withoutNoise = raw
            .replace(PAREN_NOISE_REGEX, " ")
            .replace(TRAILING_NOISE_REGEX, " ")
            .replace(PAREN_FEAT_REGEX, " ")
            .replace(INLINE_FEAT_REGEX, " ")
        return basicNormalize(withoutNoise)
    }

    fun normalizeArtist(raw: String): String {
        val cleaned = raw
            .replace(ARTIST_SUFFIX_TOPIC_REGEX, " ")
            .replace(ARTIST_VEVO_REGEX, "")
            .replace(ARTIST_TRAILING_TAG_REGEX, " ")
        val normalized = basicNormalize(cleaned)
        return normalized.ifBlank { basicNormalize(raw) }
    }

    fun findBestMatch(source: TrackInfo, candidates: List<TrackInfo>): TrackInfo? {
        if (candidates.isEmpty()) return null

        val sourceIsrc = source.isrc?.trim()
        if (!sourceIsrc.isNullOrBlank()) {
            candidates.firstOrNull { candidate ->
                candidate.isrc != null && candidate.isrc.trim().equals(sourceIsrc, ignoreCase = true)
            }?.let { return it }
        }

        val normSourceTitle = normalizeText(source.title)
        val rawSourceTitle = basicNormalize(source.title)
        val normSourceArtists = source.artists.map(::normalizeArtist).filter { it.isNotBlank() }

        var bestCandidate: TrackInfo? = null
        var bestRankScore = Double.NEGATIVE_INFINITY

        for (candidate in candidates) {
            val normCandTitle = normalizeText(candidate.title)
            val normCandArtists = candidate.artists.map(::normalizeArtist).filter { it.isNotBlank() }

            val strippedCandTitle = stripArtistsFromTitle(normCandTitle, normSourceArtists + normCandArtists)
            val strippedSrcTitle = stripArtistsFromTitle(normSourceTitle, normCandArtists + normSourceArtists)

            var titleScore = textSimilarity(normSourceTitle, normCandTitle)
            if (strippedCandTitle.isNotBlank()) {
                titleScore = maxOf(titleScore, textSimilarity(normSourceTitle, strippedCandTitle))
            }
            if (strippedSrcTitle.isNotBlank()) {
                titleScore = maxOf(titleScore, textSimilarity(strippedSrcTitle, normCandTitle))
            }
            if (strippedSrcTitle.isNotBlank() && strippedCandTitle.isNotBlank()) {
                titleScore = maxOf(titleScore, textSimilarity(strippedSrcTitle, strippedCandTitle))
            }
            if (titleScore < MIN_TITLE_SCORE) continue

            val artistScore = computeArtistScore(
                normSourceArtists = normSourceArtists,
                normCandArtists = normCandArtists,
                normSourceTitle = rawSourceTitle,
                normCandTitle = basicNormalize(candidate.title)
            )
            if (normSourceArtists.isNotEmpty() && normCandArtists.isNotEmpty() && artistScore < MIN_ARTIST_SCORE) {
                continue
            }

            val durationScore = durationSimilarity(source.durationMs, candidate.durationMs)
            val rawCandTitle = basicNormalize(candidate.title)
            val variantPenalty = if (hasUnrequestedVariant(rawSourceTitle, rawCandTitle)) {
                VARIANT_MISMATCH_PENALTY
            } else {
                0.0
            }
            val baseScore = (titleScore * 0.55) + (artistScore * 0.35) + (durationScore * 0.10) - variantPenalty
            if (baseScore < MIN_TOTAL_SCORE) continue

            val rankScore = baseScore + preferenceBonus(candidate)
            if (rankScore > bestRankScore) {
                bestRankScore = rankScore
                bestCandidate = candidate
            }
        }

        return bestCandidate
    }

    private fun basicNormalize(raw: String): String {
        val decomposed = Normalizer.normalize(raw, Normalizer.Form.NFD)
        return DIACRITICS_REGEX.replace(decomposed, "")
            .lowercase()
            .replace(NON_ALNUM_REGEX, " ")
            .replace(MULTISPACE_REGEX, " ")
            .trim()
    }

    private fun compact(normalized: String): String = normalized.replace(" ", "")

    private fun computeArtistScore(
        normSourceArtists: List<String>,
        normCandArtists: List<String>,
        normSourceTitle: String,
        normCandTitle: String
    ): Double {
        if (normSourceArtists.isEmpty() || normCandArtists.isEmpty()) return 0.5

        var maxScore = 0.0
        for (s in normSourceArtists) {
            for (c in normCandArtists) {
                val sim = artistPairSimilarity(s, c)
                if (sim > maxScore) maxScore = sim
            }
        }

        if (maxScore < TITLE_ARTIST_MATCH_SCORE) {
            val sourceInCandTitle = normSourceArtists.any { artistMatchesInTitle(it, normCandTitle) }
            val candInSourceTitle = normCandArtists.any { artistMatchesInTitle(it, normSourceTitle) }
            if (sourceInCandTitle || candInSourceTitle) {
                maxScore = maxOf(maxScore, TITLE_ARTIST_MATCH_SCORE)
            }
        }

        return maxScore
    }

    private fun artistMatchesInTitle(normalizedArtist: String, normalizedTitle: String): Boolean {
        if (normalizedArtist.isBlank() || normalizedTitle.isBlank()) return false
        if (" $normalizedTitle ".contains(" $normalizedArtist ")) return true
        val compactArtist = compact(normalizedArtist)
        return compactArtist.length >= 5 && compact(normalizedTitle).contains(compactArtist)
    }

    private fun stripArtistsFromTitle(normalizedTitle: String, artists: List<String>): String {
        if (normalizedTitle.isBlank() || artists.isEmpty()) return normalizedTitle
        val artistTokens = artists
            .distinct()
            .sortedByDescending { it.length }
        var tokens = normalizedTitle.split(" ").filter { it.isNotBlank() }

        for (artist in artistTokens) {
            val targetCompact = compact(artist)
            if (targetCompact.isBlank()) continue
            val next = mutableListOf<String>()
            var i = 0
            while (i < tokens.size) {
                var matchedEnd = -1
                val sb = StringBuilder()
                for (j in i until tokens.size) {
                    sb.append(tokens[j])
                    if (sb.length == targetCompact.length && sb.toString() == targetCompact) {
                        matchedEnd = j
                        break
                    }
                    if (sb.length >= targetCompact.length) break
                }
                if (matchedEnd >= 0) {
                    i = matchedEnd + 1
                } else {
                    next += tokens[i]
                    i++
                }
            }
            tokens = next
        }

        val result = tokens.joinToString(" ").trim()
        return ORPHAN_JOINER_REGEX.replace(result, "").replace(MULTISPACE_REGEX, " ").trim()
    }

    private fun hasUnrequestedVariant(rawSourceTitle: String, rawCandidateTitle: String): Boolean {
        val paddedSource = " $rawSourceTitle "
        val paddedCandidate = " $rawCandidateTitle "
        return VARIANT_TOKENS.any { token ->
            val needle = " $token "
            paddedCandidate.contains(needle) && !paddedSource.contains(needle)
        }
    }

    private fun preferenceBonus(candidate: TrackInfo): Double {
        val rawTitle = basicNormalize(candidate.title)
        val rawChannel = candidate.artists.firstOrNull().orEmpty()
        return when {
            rawChannel.contains("- topic", ignoreCase = true) -> 0.03
            rawTitle.contains("official audio") || rawTitle.contains("audio oficial") -> 0.03
            rawTitle.contains("official video") ||
                rawTitle.contains("official music video") ||
                rawTitle.contains("video oficial") ||
                rawTitle.contains("official visualizer") -> 0.02
            else -> 0.0
        }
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

    private fun artistPairSimilarity(a: String, b: String): Double {
        var sim = textSimilarity(a, b)
        val compactA = compact(a)
        val compactB = compact(b)
        if (compactA.isNotBlank() && compactB.isNotBlank()) {
            if (compactA == compactB) return 1.0
            val minLen = minOf(compactA.length, compactB.length)
            val maxLen = maxOf(compactA.length, compactB.length)
            if (minLen >= 5 && (compactA.contains(compactB) || compactB.contains(compactA))) {
                sim = maxOf(sim, 0.8 + (0.2 * minLen.toDouble() / maxLen.toDouble()))
            }
        }
        return sim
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
