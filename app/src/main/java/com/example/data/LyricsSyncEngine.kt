package com.example.data

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Adaptive vocal-tempo synchronization engine engineered so lyrics stay tightly locked
 * across ALL song speeds — from ultra-slow ballads/acoustic tracks to rapid-fire rap/EDM.
 */
object LyricsSyncEngine {

    private val latinVowelClusterRegex = Regex("""[aeiouyàáâãäåèéêëìíîïòóôõöùúûü]+""", RegexOption.IGNORE_CASE)
    private val pausePunctuationRegex = Regex("""[,;:.!?…—–]""")
    private val endPausePunctuationRegex = Regex("""[.!?…]+$""")
    private val midPausePunctuationRegex = Regex("""[,;:—–]+$""")

    data class SongTempoProfile(
        val medianMsPerSyllable: Float,
        val isSlowSong: Boolean,
        val isFastSong: Boolean,
    )

    data class LineTimingProfile(
        val activeDurationMs: Long,
        val msPerWord: Float,
        val lineLeadMs: Long,
        val wordLookaheadMs: Long,
        val wordEnterMs: Long,
        val wordExitMs: Long,
        val lineEnterMs: Long,
        val isSlowLine: Boolean,
        val isFastLine: Boolean,
    )

    /**
     * Estimates syllable/beat weight for a word across Latin (ID/EN/EU), CJK, Hangul, Kana, and Thai.
     */
    fun estimateWordSyllables(word: String): Float {
        val clean = word.trim()
        if (clean.isEmpty()) return 0.5f

        var cjkOrKana = 0
        var thaiOrDeva = 0
        for (ch in clean) {
            val code = ch.code
            if (code in 0x3040..0x30FF || code in 0x3400..0x9FFF || code in 0xAC00..0xD7AF) {
                cjkOrKana++
            } else if (code in 0x0900..0x0D7F || code in 0x0E00..0x0E7F) {
                thaiOrDeva++
            }
        }
        if (cjkOrKana > 0) {
            return cjkOrKana.toFloat().coerceAtLeast(1f)
        }
        if (thaiOrDeva > 0) {
            return (thaiOrDeva * 0.48f).coerceAtLeast(1f)
        }

        val clusters = latinVowelClusterRegex.findAll(clean).count()
        val base = when {
            clusters > 0 -> clusters.toFloat()
            clean.length >= 4 -> 1.2f
            else -> 0.85f
        }
        // Slight weight adjustment for consonant density so words like "strength" or "bernyanyi" breathe right
        val lengthBonus = ((clean.length - 4).coerceAtLeast(0) * 0.08f).coerceAtMost(0.65f)
        return (base + lengthBonus).coerceAtLeast(0.7f)
    }

    /**
     * Estimates total sung duration weight for a line including natural punctuation pauses.
     */
    fun estimateLineSyllables(text: String): Float {
        val tokens = text.trim().split(Regex("\\s+")).filter { it.isNotBlank() }
        if (tokens.isEmpty()) return 1f
        var sum = 0f
        for (tok in tokens) {
            sum += estimateWordSyllables(tok)
            if (pausePunctuationRegex.containsMatchIn(tok)) {
                sum += 0.35f
            }
        }
        return sum.coerceAtLeast(1f)
    }

    /**
     * Computes a robust median ms-per-syllable tempo profile for the entire song.
     * Using the median automatically ignores intro/outro gaps, solos, and tiny ad-libs.
     */
    fun computeSongTempo(lines: List<LyricLine>): SongTempoProfile {
        if (lines.size < 2) {
            return SongTempoProfile(medianMsPerSyllable = 260f, isSlowSong = false, isFastSong = false)
        }
        val samples = ArrayList<Float>(lines.size)
        for (i in 0 until lines.lastIndex) {
            val gap = lines[i + 1].startMs - lines[i].startMs
            if (gap !in 420L..12_000L) continue
            val syllables = estimateLineSyllables(lines[i].text)
            if (syllables < 2f) continue
            val rate = (gap.toFloat() * 0.90f) / syllables
            if (rate in 65f..1_050f) {
                samples.add(rate)
            }
        }
        if (samples.isEmpty()) {
            return SongTempoProfile(medianMsPerSyllable = 260f, isSlowSong = false, isFastSong = false)
        }
        samples.sort()
        val median = samples[samples.size / 2].coerceIn(85f, 820f)
        return SongTempoProfile(
            medianMsPerSyllable = median,
            isSlowSong = median >= 380f,
            isFastSong = median <= 185f,
        )
    }

    /**
     * Computes the actual sung duration for a line so:
     * - Slow ballads with long post-line instrumental gaps don't drag words out late.
     * - Fast rap/EDM lines never get inflated by an arbitrary minimum floor.
     */
    fun estimateLineActiveDurationMs(
        text: String,
        startMs: Long,
        nextStartMs: Long?,
        songTempo: SongTempoProfile,
    ): Long {
        val syllables = estimateLineSyllables(text)
        val naturalMs = (syllables * songTempo.medianMsPerSyllable).toLong().coerceIn(320L, 12_500L)
        if (nextStartMs == null) {
            return naturalMs.coerceIn(500L, 9_500L)
        }
        val gap = (nextStartMs - startMs).coerceAtLeast(240L)
        // If there is a long instrumental break after a slow line, cap singing span tightly
        // so words finish right when the vocal actually ends.
        val instrumentalCapMs = (naturalMs * 1.48f + 650f).toLong()
        return min(
            (gap * 0.93f).toLong().coerceAtLeast(240L),
            max(naturalMs.coerceAtMost(gap), instrumentalCapMs),
        ).coerceIn(240L, 13_500L)
    }

    /**
     * Builds syllable- & punctuation-weighted word timestamps for a line without enhanced LRC word tags.
     */
    fun buildWeightedWords(
        tokens: List<String>,
        startMs: Long,
        lineActiveDurationMs: Long,
    ): List<LyricWord> {
        if (tokens.isEmpty()) return emptyList()
        if (tokens.size == 1) {
            return listOf(LyricWord(tokens[0], startMs, startMs + lineActiveDurationMs.coerceAtLeast(180L)))
        }
        val weights = FloatArray(tokens.size)
        val pauses = FloatArray(tokens.size)
        var totalWeight = 0f
        for (i in tokens.indices) {
            val tok = tokens[i]
            val w = estimateWordSyllables(tok)
            val pauseAfter = when {
                i == tokens.lastIndex -> 0f
                endPausePunctuationRegex.containsMatchIn(tok) -> 0.55f
                midPausePunctuationRegex.containsMatchIn(tok) -> 0.30f
                else -> 0f
            }
            weights[i] = w
            pauses[i] = pauseAfter
            totalWeight += w + pauseAfter
        }
        val safeTotal = totalWeight.coerceAtLeast(1f)
        val span = lineActiveDurationMs.coerceAtLeast(tokens.size * 70L).toFloat()
        val out = ArrayList<LyricWord>(tokens.size)
        var cursor = startMs.toFloat()
        for (i in tokens.indices) {
            val wStart = cursor.toLong()
            val vocalShare = (weights[i] / safeTotal) * span
            val pauseShare = (pauses[i] / safeTotal) * span
            val minWordMs = min(140f, span / tokens.size.toFloat() * 0.65f)
            val wEnd = max(wStart + minWordMs.toLong(), (cursor + vocalShare).toLong())
            out.add(LyricWord(tokens[i], wStart, wEnd))
            cursor += vocalShare + pauseShare
        }
        return out
    }

    /**
     * Computes real-time adaptive lead, lookahead, and animation durations for the currently playing line,
     * scaled by both the song's tempo and the MediaSession playback speed (normal / slowed / sped up).
     */
    fun computeLineTimingProfile(
        line: LyricLine,
        nextLineStartMs: Long?,
        words: List<LyricWord>,
        songTempo: SongTempoProfile,
        playbackSpeed: Float,
    ): LineTimingProfile {
        val safeSpeed = playbackSpeed.takeIf { it in 0.25f..4f } ?: 1f
        val lineEndFromWords = words.lastOrNull()?.endMs
        val rawGap = nextLineStartMs?.let { (it - line.startMs).coerceAtLeast(240L) }
        val activeDur = when {
            lineEndFromWords != null && lineEndFromWords > line.startMs + 200L -> {
                val wordSpan = lineEndFromWords - line.startMs
                if (rawGap != null) min(wordSpan, rawGap) else wordSpan
            }
            else -> estimateLineActiveDurationMs(line.text, line.startMs, nextLineStartMs, songTempo)
        }.coerceIn(240L, 14_000L)

        val wordCount = words.size.coerceAtLeast(1)
        val msPerWord = activeDur.toFloat() / wordCount.toFloat()
        val isFast = msPerWord < 225f || songTempo.isFastSong
        val isSlow = !isFast && (msPerWord > 470f || songTempo.isSlowSong)

        val baseLineLead: Float
        val baseWordLookahead: Float
        val baseWordEnter: Float
        val baseWordExit: Float
        val baseLineEnter: Float

        when {
            isFast -> {
                baseLineLead = 96f
                baseWordLookahead = (msPerWord * 0.28f).coerceIn(38f, 74f)
                baseWordEnter = (msPerWord * 0.30f).coerceIn(32f, 76f)
                baseWordExit = (msPerWord * 0.26f).coerceIn(28f, 64f)
                baseLineEnter = 60f
            }
            isSlow -> {
                baseLineLead = 112f
                baseWordLookahead = (msPerWord * 0.14f).coerceIn(58f, 118f)
                baseWordEnter = 105f
                baseWordExit = 95f
                baseLineEnter = 120f
            }
            else -> {
                baseLineLead = 118f
                baseWordLookahead = (msPerWord * 0.22f).coerceIn(60f, 118f)
                baseWordEnter = (msPerWord * 0.28f).coerceIn(48f, 88f)
                baseWordExit = (msPerWord * 0.24f).coerceIn(42f, 82f)
                baseLineEnter = 82f
            }
        }

        // Convert timing feel to wall-clock milliseconds relative to playback speed
        val invSpeed = (1f / safeSpeed).coerceIn(0.45f, 2.2f)
        return LineTimingProfile(
            activeDurationMs = activeDur,
            msPerWord = msPerWord,
            lineLeadMs = (baseLineLead * safeSpeed).toLong().coerceIn(50L, 190L),
            wordLookaheadMs = (baseWordLookahead * safeSpeed).toLong().coerceIn(30L, 150L),
            wordEnterMs = (baseWordEnter * invSpeed).toLong().coerceIn(26L, 160L),
            wordExitMs = (baseWordExit * invSpeed).toLong().coerceIn(24L, 145L),
            lineEnterMs = (baseLineEnter * invSpeed).toLong().coerceIn(45L, 180L),
            isSlowLine = isSlow,
            isFastLine = isFast,
        )
    }

    /**
     * Initial line-probe lead used before refining per-line timing.
     * Guaranteed to be >= every tempo's [LineTimingProfile.lineLeadMs] so a line
     * never misses its transition by one tick on medium/slow tempo switches.
     */
    fun computeBaseProbeLeadMs(songTempo: SongTempoProfile, playbackSpeed: Float): Long {
        val safeSpeed = playbackSpeed.takeIf { it in 0.25f..4f } ?: 1f
        val maxLineLead = when {
            songTempo.isFastSong -> 108f
            songTempo.isSlowSong -> 122f
            else -> 126f
        }
        return (maxLineLead * safeSpeed).toLong().coerceIn(60L, 200L)
    }

    /**
     * Determines whether a new online MediaSession snapshot meaningfully corrects the active clock.
     * Compares incoming position against the *interpolated* live position (not the old anchor)
     * with a tight 35ms tolerance so Spotify / YouTube Music delays never accumulate.
     */
    fun shouldAcceptOnlineClockUpdate(
        sameSong: Boolean,
        prevIsPlaying: Boolean,
        prevSpeed: Float,
        prevDurationMs: Long,
        prevHasArt: Boolean,
        prevInterpolatedPosMs: Long,
        nextIsPlaying: Boolean,
        nextSpeed: Float,
        nextDurationMs: Long,
        nextHasArt: Boolean,
        nextPosMs: Long,
        driftThresholdMs: Long = 35L,
    ): Boolean {
        if (!sameSong) return true
        if (prevIsPlaying != nextIsPlaying) return true
        if (abs(prevSpeed - nextSpeed) > 0.01f) return true
        if (prevDurationMs != nextDurationMs) return true
        if (prevHasArt != nextHasArt) return true
        return abs(nextPosMs - prevInterpolatedPosMs) >= driftThresholdMs
    }

    /** Rounds and clamps the global lyrics offset in seconds to clean 0.05s increments within [-5s, +5s]. */
    fun roundOffsetSec(offsetSec: Float): Float {
        val clamped = offsetSec.coerceIn(-5f, 5f)
        return kotlin.math.round(clamped * 20f) / 20f
    }

    /**
     * Computes the global offset (in seconds) needed so [targetLineStartMs] appears
     * right when the user tapped at [rawAudioPosMs] (positive = show lyrics earlier).
     */
    fun computeTapOffsetSec(targetLineStartMs: Long, rawAudioPosMs: Long): Float {
        val deltaSec = (targetLineStartMs - rawAudioPosMs).toFloat() / 1000f
        return roundOffsetSec(deltaSec)
    }

    /**
     * Averages up to the latest Tap Sync samples, rejecting obvious accidental outliers
     * (> 0.9s from median when 3 samples exist) so calibration stays rock-solid.
     */
    fun computeAverageTapOffsetSec(samplesSec: List<Float>): Float {
        if (samplesSec.isEmpty()) return 0f
        val recent = samplesSec.takeLast(3)
        if (recent.size == 1) return roundOffsetSec(recent[0])
        if (recent.size == 2) return roundOffsetSec((recent[0] + recent[1]) / 2f)
        val sorted = recent.sorted()
        val median = sorted[1]
        val filtered = sorted.filter { abs(it - median) <= 0.90f }.ifEmpty { listOf(median) }
        return roundOffsetSec(filtered.average().toFloat())
    }

    /**
     * Computes exact typewriter character count locked to the vocal progress of either the
     * full line or the current single word, finishing cleanly at 90% of the singing window
     * so users never feel the text is lagging behind fast or slow vocals.
     */
    fun computeTypewriterText(
        fullText: String,
        effectivePosMs: Long,
        spanStartMs: Long,
        spanDurationMs: Long,
    ): String {
        if (fullText.isEmpty()) return ""
        val safeDur = spanDurationMs.coerceAtLeast(120L).toFloat()
        val rawProgress = ((effectivePosMs - spanStartMs).toFloat() / (safeDur * 0.90f)).coerceIn(0f, 1f)
        // Start slightly briskly on very fast words so the user immediately sees meaningful characters
        val eased = if (safeDur < 360f) {
            max(rawProgress, 0.38f)
        } else {
            val clamped = abs(rawProgress)
            if (clamped < 0.08f) clamped * 1.6f else clamped
        }.coerceIn(0f, 1f)
        val charCount = (fullText.length * eased).toInt().coerceIn(1, fullText.length)
        return fullText.substring(0, charCount)
    }
}
