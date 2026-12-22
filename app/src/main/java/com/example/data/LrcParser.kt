package com.example.data

import kotlin.math.max

object LrcParser {
    private val multiStampPrefixRegex = Regex("""^((?:\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?])+)(.*)$""")
    private val singleStampRegex = Regex("""\[(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?]""")
    private val offsetHeaderRegex = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val metaTagRegex = Regex("""^\[[a-zA-Z]{2,8}:.*]$""")
    private val wordRegex = Regex("""<(\d{1,2}):(\d{2})(?:[.:](\d{1,3}))?>([^<]+)""")
    private val spaceRegex = Regex("""\s+""")

    fun parse(rawLrc: String, fallbackDurationMs: Long = 240_000L): List<LyricLine> {
        if (rawLrc.isBlank()) return emptyList()

        val rawLines = rawLrc.lines()
        val parsed = mutableListOf<Pair<Long, String>>()
        var hasAnyTimestamp = false
        var globalOffsetMs = 0L

        for (line in rawLines) {
            val trimmed = line.trim()
            if (trimmed.isEmpty()) continue

            val offsetMatch = offsetHeaderRegex.matchEntire(trimmed)
            if (offsetMatch != null) {
                globalOffsetMs = offsetMatch.groupValues[1].toLongOrNull() ?: 0L
                continue
            }

            val multiMatch = multiStampPrefixRegex.matchEntire(trimmed)
            if (multiMatch != null) {
                hasAnyTimestamp = true
                val stampsBlock = multiMatch.groupValues[1]
                val content = multiMatch.groupValues[2].trim()
                if (content.isNotEmpty() && !isCreditLine(content)) {
                    singleStampRegex.findAll(stampsBlock).forEach { m ->
                        val ms = (parseTimestampMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]) + globalOffsetMs)
                            .coerceAtLeast(0L)
                        parsed.add(ms to content)
                    }
                }
                continue
            }

            // Skip LRC metadata headers like [ar:...], [ti:...], [al:...], [by:...]
            if (metaTagRegex.matches(trimmed)) continue
        }

        if (!hasAnyTimestamp) {
            // Convert plain lyrics into evenly spaced pseudo-synced lines
            val nonBlank = rawLines
                .map { it.trim() }
                .filter { it.isNotEmpty() && !metaTagRegex.matches(it) }
            if (nonBlank.isEmpty()) return emptyList()
            val safeDuration = fallbackDurationMs.coerceAtLeast(nonBlank.size * 2_200L)
            val introPad = minOf(6_000L, safeDuration / 18L)
            val usableTotal = (safeDuration - introPad * 2L).coerceAtLeast(nonBlank.size * 1_800L)
            val step = max(1_800L, usableTotal / nonBlank.size)
            nonBlank.forEachIndexed { idx, txt ->
                parsed.add((introPad + idx * step) to txt)
            }
        }

        val sorted = parsed.sortedBy { it.first }
        // Pre-build bare lines so LyricsSyncEngine can measure the song's median vocal tempo.
        val tempoLines = sorted.map { (startMs, rawText) ->
            val stripped = wordRegex.replace(rawText) { it.groupValues[4] }
            LyricLine(startMs = startMs, text = stripped, words = emptyList())
        }
        val songTempo = LyricsSyncEngine.computeSongTempo(tempoLines)

        return sorted.mapIndexed { index, (startMs, rawText) ->
            val nextStart = sorted.getOrNull(index + 1)?.first
            val activeDuration = LyricsSyncEngine.estimateLineActiveDurationMs(
                text = tempoLines[index].text,
                startMs = startMs,
                nextStartMs = nextStart,
                songTempo = songTempo,
            )
            val enhancedMatches = wordRegex.findAll(rawText).toList()

            val words: List<LyricWord>
            val cleanText: String
            if (enhancedMatches.isNotEmpty()) {
                words = enhancedMatches.mapIndexed { wIdx, m ->
                    val wStart = (parseTimestampMs(m.groupValues[1], m.groupValues[2], m.groupValues[3]) + globalOffsetMs)
                        .coerceAtLeast(0L)
                    val nextW = enhancedMatches.getOrNull(wIdx + 1)?.let { nm ->
                        (parseTimestampMs(nm.groupValues[1], nm.groupValues[2], nm.groupValues[3]) + globalOffsetMs)
                            .coerceAtLeast(0L)
                    } ?: (startMs + activeDuration)
                    LyricWord(
                        text = m.groupValues[4].trim(),
                        startMs = wStart,
                        endMs = max(wStart + 90L, nextW),
                    )
                }.filter { it.text.isNotEmpty() }
                cleanText = words.joinToString(" ") { it.text }
            } else {
                cleanText = rawText
                val tokens = tokenizeUnicode(rawText)
                words = LyricsSyncEngine.buildWeightedWords(
                    tokens = tokens,
                    startMs = startMs,
                    lineActiveDurationMs = activeDuration,
                )
            }

            LyricLine(
                startMs = startMs,
                text = cleanText,
                words = words,
            )
        }
    }

    private fun parseTimestampMs(minStr: String, secStr: String, fracStr: String): Long {
        val minutes = minStr.toLongOrNull() ?: 0L
        val seconds = secStr.toLongOrNull() ?: 0L
        val fracMs = when (fracStr.length) {
            1 -> (fracStr.toLongOrNull() ?: 0L) * 100L
            2 -> (fracStr.toLongOrNull() ?: 0L) * 10L
            3 -> fracStr.toLongOrNull() ?: 0L
            else -> 0L
        }
        return minutes * 60_000L + seconds * 1_000L + fracMs
    }

    private fun isCreditLine(text: String): Boolean {
        val lower = text.trim().lowercase()
        if (lower.isEmpty()) return true
        val stripped = lower
            .replace("🎵", "")
            .replace("🎶", "")
            .replace("🎧", "")
            .replace("🎤", "")
            .trim()
        if (stripped.isEmpty()) return true
        // Skip pure music symbols or dot/dash fillers
        if (stripped.all { it == '♪' || it == '♫' || it == '♬' || it == '♩' || it == '.' || it == '-' || it == '—' || it == '·' || it == '•' || it.isWhitespace() }) {
            return true
        }
        return lower.startsWith("作词") ||
            lower.startsWith("作曲") ||
            lower.startsWith("编曲") ||
            lower.startsWith("制作人") ||
            lower.startsWith("lrc by") ||
            lower.startsWith("synced by") ||
            lower.startsWith("lyrics by")
    }

    private fun tokenizeUnicode(text: String): List<String> {
        val spaceTokens = text.split(spaceRegex).filter { it.isNotBlank() }
        if (spaceTokens.size > 1) return spaceTokens
        val single = spaceTokens.firstOrNull() ?: return emptyList()
        // For CJK / Thai / no-space scripts, split cleanly into short readable chunks
        val hasNoSpaceScript = single.any { ch ->
            val code = ch.code
            code in 0x0E00..0x0E7F || // Thai
                code in 0x3040..0x30FF || // Kana
                code in 0x3400..0x9FFF    // CJK
        }
        return if (hasNoSpaceScript && single.length > 6) {
            single.chunked(3)
        } else {
            listOf(single)
        }
    }

    fun formatTimestamp(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        val hundredths = (clamped % 1000L) / 10L
        return String.format(java.util.Locale.US, "[%02d:%02d.%02d]", minutes, seconds, hundredths)
    }

    fun formatClock(ms: Long): String {
        val clamped = ms.coerceAtLeast(0L)
        val totalSeconds = clamped / 1000L
        val minutes = totalSeconds / 60L
        val seconds = totalSeconds % 60L
        return String.format(java.util.Locale.US, "%d:%02d", minutes, seconds)
    }

    fun findActiveLineIndex(lines: List<LyricLine>, positionMs: Long): Int {
        if (lines.isEmpty()) return -1
        var low = 0
        var high = lines.lastIndex
        var result = 0
        while (low <= high) {
            val mid = (low + high) ushr 1
            if (lines[mid].startMs <= positionMs) {
                result = mid
                low = mid + 1
            } else {
                high = mid - 1
            }
        }
        return result
    }
}
