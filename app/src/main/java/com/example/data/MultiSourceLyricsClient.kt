package com.example.data

import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.text.Normalizer
import java.util.concurrent.TimeUnit
import kotlin.math.abs

object TrackNormalizer {
    private val bracketNoiseRegex = Regex(
        """[\(\[【「『]\s*(?:official(?:\s+(?:music\s*)?video|\s+audio|\s+lyric(?:\s*video)?|\s+visualizer)?|music\s*video|lyric\s*video|lyrics?\s*video|video\s*lirik|lirik\s*video|lirik(?:\s+terjemahan)?|lyrics?(?:\s+terjemahan)?|terjemahan(?:\s+indonesia)?|indo\s*sub|sub\s*indo|english\s*sub|eng\s*sub|romaji|kanji|color\s*coded|audio\s*resmi|audio|visualizer|live(?:\s+session|\s+at.*)?|acoustic|akustik|cover|sped\s*up|speed\s*up|slowed(?:\s*\+\s*reverb|\s+reverb)?|reverb|nightcore|8d\s*audio|remix|remaster(?:ed)?(?:\s+\d{4})?|single\s*version|radio\s*edit|mv|m/v|hq|hd|4k|320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|mp3|flac|m4a|wav|ogg|topic|feat\.?.*|ft\.?.*|with\s+.*|prod\.?.*|ost\.?.*|from\s+.*|ver\.?.*|version.*)\s*[\)\]】」』]""",
        RegexOption.IGNORE_CASE,
    )
    private val dashNoiseRegex = Regex(
        """\s*[-–—|]\s*(?:remaster(?:ed)?(?:\s+\d{4})?|single(?:\s+version)?|radio\s+edit|live(?:\s+session|\s+at.*)?|acoustic|akustik|sped\s+up|speed\s+up|slowed.*|nightcore|from\s+.*|ost\s*.*|official.*|lyric.*|lirik.*|terjemahan.*|sub\s*indo.*|bonus\s+track|deluxe.*|extended.*|version.*|320\s*kbps|128\s*kbps|mp3|flac|hq|hd|4k|topic)$""",
        RegexOption.IGNORE_CASE,
    )
    private val tailFileNoiseRegex = Regex(
        """\s+(?:320\s*kbps|256\s*kbps|192\s*kbps|128\s*kbps|official\s+audio|official\s+video|lyric\s+video|lirik\s+video|hq|hd|4k)$""",
        RegexOption.IGNORE_CASE,
    )
    private val featTailRegex = Regex("""\s+(?:feat\.?|ft\.?|with)\s+.*$""", RegexOption.IGNORE_CASE)
    private val multiArtistSplitRegex = Regex("""\s*(?:,|&|/|、|＆|\bx\b|\bX\b|\bfeat\.?\b|\bft\.?\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE)
    private val nonWordRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val combiningMarksRegex = Regex("""\p{Mn}+""")
    private val genericArtistRegex = Regex(
        """^(?:offline|unknown(?:\s+artist)?|<unknown>|various(?:\s+artists)?|artis\s+tidak\s+diketahui|none|n/a|-)$""",
        RegexOption.IGNORE_CASE,
    )
    private val versionTagPatterns = listOf(
        "live" to Regex("""\blive\b""", RegexOption.IGNORE_CASE),
        "acoustic" to Regex("""\b(?:acoustic|akustik)\b""", RegexOption.IGNORE_CASE),
        "remix" to Regex("""\bremix\b""", RegexOption.IGNORE_CASE),
        "slowed" to Regex("""\b(?:slowed|reverb)\b""", RegexOption.IGNORE_CASE),
        "sped_up" to Regex("""\b(?:sped\s*up|speed\s*up|nightcore)\b""", RegexOption.IGNORE_CASE),
        "cover" to Regex("""\bcover\b""", RegexOption.IGNORE_CASE),
        "karaoke" to Regex("""\b(?:karaoke|no\s*vocal|off\s*vocal)\b""", RegexOption.IGNORE_CASE),
        "instrumental" to Regex("""\binstrumental\b""", RegexOption.IGNORE_CASE),
        "8d" to Regex("""\b8d\b""", RegexOption.IGNORE_CASE),
    )
    private val creditLineRegex = Regex("""^(?:\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?\]\s*)*(?:作词|作曲|编曲|混音|母带|制作|lyricist|composer|arranger|produced|mixed|by)\s*[:：]""", RegexOption.IGNORE_CASE)
    private val timestampPrefixRegex = Regex("""\[\d{1,2}:\d{2}(?:[.:]\d{1,3})?\]""")

    fun sanitizeArtist(raw: String): String {
        val cleaned = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .replace(Regex("""\s*-\s*topic$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("\\s+"), " ")
            .trim()
        return if (cleaned.isEmpty() || genericArtistRegex.matches(cleaned)) "" else cleaned
    }

    /**
     * Handles offline filenames and YouTube-style titles like "Nadin Amizah - Sorai (Official Audio)"
     * when artist metadata is blank or placeholder ("Offline" / "Unknown").
     */
    fun extractArtistAndTitle(rawTitle: String, rawArtist: String): Pair<String, String> {
        val cleanArtistInput = sanitizeArtist(rawArtist)
        val normalizedTitle = Normalizer.normalize(rawTitle, Normalizer.Form.NFKC)
            .replace('_', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        if (cleanArtistInput.isEmpty()) {
            val sep = listOf(" - ", " – ", " — ", " | ").firstOrNull { normalizedTitle.contains(it) }
            if (sep != null) {
                val left = normalizedTitle.substringBefore(sep).trim()
                val right = normalizedTitle.substringAfter(sep).trim()
                if (left.length in 2..48 && right.isNotEmpty() && !right.matches(Regex("""^(?:official|lyric|lirik|audio|video|remix|live|acoustic|akustik|sped\s*up|slowed).*$""", RegexOption.IGNORE_CASE))) {
                    return left to right
                }
            }
        }
        return cleanArtistInput to normalizedTitle
    }

    fun buildCleanSearchQuery(title: String, artist: String): String {
        val (resolvedArtist, resolvedTitle) = extractArtistAndTitle(title, artist)
        val cleanT = cleanTitle(resolvedTitle)
        val primaryA = primaryArtist(resolvedArtist)
        return listOf(cleanT, primaryA).filter { it.isNotBlank() }.joinToString(" ").trim()
    }

    fun cleanTitle(raw: String): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC)
            .replace('_', ' ')
        return normalized
            .replace(bracketNoiseRegex, " ")
            .replace(dashNoiseRegex, "")
            .replace(featTailRegex, "")
            .replace(tailFileNoiseRegex, "")
            .replace(Regex("\\s+"), " ")
            .trim()
            .ifEmpty { raw.trim() }
    }

    fun coreTitle(raw: String): String {
        val cleaned = cleanTitle(raw)
        val beforeDash = cleaned.substringBefore(" - ").substringBefore(" – ").substringBefore(" | ").trim()
        return beforeDash.ifEmpty { cleaned }
    }

    fun primaryArtist(raw: String): String {
        val normalized = sanitizeArtist(raw)
        if (normalized.isEmpty()) return ""
        return normalized.split(multiArtistSplitRegex).firstOrNull()?.trim().orEmpty().ifEmpty { normalized }
    }

    fun allArtists(raw: String): List<String> {
        val normalized = sanitizeArtist(raw)
        if (normalized.isEmpty()) return emptyList()
        return normalized.split(multiArtistSplitRegex)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
    }

    fun comparableKey(raw: String): String {
        val nfd = Normalizer.normalize(raw, Normalizer.Form.NFD)
        val noDiacritics = combiningMarksRegex.replace(nfd, "")
        return nonWordRegex.replace(noDiacritics.lowercase(), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
    }

    fun tokenSimilarity(a: String, b: String): Float {
        val ka = comparableKey(a)
        val kb = comparableKey(b)
        if (ka.isEmpty() || kb.isEmpty()) return 0f
        if (ka == kb) return 1f
        if (ka.contains(kb) || kb.contains(ka)) return 0.86f
        val ta = ka.split(" ").filter { it.isNotBlank() }.toSet()
        val tb = kb.split(" ").filter { it.isNotBlank() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        val intersection = ta.count { it in tb }.toFloat()
        val union = (ta + tb).size.toFloat()
        return if (union > 0f) intersection / union else 0f
    }

    fun detectVersionTags(raw: String): Set<String> {
        if (raw.isBlank()) return emptySet()
        return buildSet {
            for ((tag, regex) in versionTagPatterns) {
                if (regex.containsMatchIn(raw)) add(tag)
            }
        }
    }

    fun isUsableLyric(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.length < 24) return false
        val meaningfulLines = trimmed.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !creditLineRegex.matches(it) }
            .map { it.replace(timestampPrefixRegex, "").trim() }
            .filter { it.length >= 2 }
            .count()
        return meaningfulLines >= 3
    }

    fun scoreCandidate(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candTitle: String,
        candArtist: String,
        candDurationMs: Long,
        isSynced: Boolean,
        isInstrumental: Boolean = false,
        rawQueryTitle: String = queryTitle,
    ): Float {
        if (isInstrumental) return -1000f
        val titleSim = maxOf(
            tokenSimilarity(queryTitle, candTitle),
            tokenSimilarity(coreTitle(queryTitle), coreTitle(candTitle)),
        )
        if (titleSim < 0.30f) return -100f

        val cleanQueryArtist = sanitizeArtist(queryArtist)
        val artistSim = if (cleanQueryArtist.isBlank()) {
            0.55f
        } else {
            val primarySim = tokenSimilarity(primaryArtist(cleanQueryArtist), candArtist)
            val fullSim = tokenSimilarity(cleanQueryArtist, candArtist)
            val anyArtistSim = allArtists(cleanQueryArtist).maxOfOrNull { tokenSimilarity(it, candArtist) } ?: 0f
            maxOf(primarySim, fullSim, anyArtistSim)
        }

        val durationBonus = if (queryDurationMs > 10_000L && candDurationMs > 10_000L) {
            val diffSec = abs(queryDurationMs - candDurationMs) / 1000f
            when {
                diffSec <= 2.0f -> 44f
                diffSec <= 4.0f -> 34f
                diffSec <= 8.0f -> 20f
                diffSec <= 15.0f -> 4f
                diffSec <= 25.0f -> -18f
                else -> -42f
            }
        } else {
            0f
        }

        // Strongly penalize picking a remix/live/slowed/karaoke version when the user's track is normal (or vice-versa)
        val queryTags = detectVersionTags(rawQueryTitle)
        val candTags = detectVersionTags(candTitle)
        val versionAdjustment = when {
            queryTags == candTags && queryTags.isNotEmpty() -> 18f
            queryTags != candTags -> {
                val mismatchCount = (queryTags union candTags).size - (queryTags intersect candTags).size
                -26f * mismatchCount
            }
            else -> 0f
        }

        val syncedBonus = if (isSynced) 45f else 0f
        return syncedBonus + (titleSim * 52f) + (artistSim * 36f) + durationBonus + versionAdjustment
    }

    /**
     * Converts raw ranking score into a clean 0..100 confidence percentage for UI badges.
     */
    fun toMatchPercent(
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        candTitle: String,
        candArtist: String,
        candDurationMs: Long,
        rawQueryTitle: String = queryTitle,
    ): Int {
        val scoreNoSync = scoreCandidate(
            queryTitle = queryTitle,
            queryArtist = queryArtist,
            queryDurationMs = queryDurationMs,
            candTitle = candTitle,
            candArtist = candArtist,
            candDurationMs = candDurationMs,
            isSynced = false,
            rawQueryTitle = rawQueryTitle,
        )
        val maxPossible = 52f + 36f + (if (queryDurationMs > 10_000L && candDurationMs > 10_000L) 44f else 0f) +
            (if (detectVersionTags(rawQueryTitle).isNotEmpty()) 18f else 0f)
        if (scoreNoSync <= 0f || maxPossible <= 0f) return 0
        return ((scoreNoSync / maxPossible) * 100f).toInt().coerceIn(1, 100)
    }

    fun durationDiffSec(queryDurationMs: Long, candDurationMs: Long): Int? {
        if (queryDurationMs <= 10_000L || candDurationMs <= 10_000L) return null
        return ((abs(queryDurationMs - candDurationMs) + 500L) / 1000L).toInt()
    }
}

class MultiSourceLyricsClient(
    private val lrcLibApi: LrcLibApi,
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(3500, TimeUnit.MILLISECONDS)
        .readTimeout(4200, TimeUnit.MILLISECONDS)
        .callTimeout(5500, TimeUnit.MILLISECONDS)
        .build()

    suspend fun findBestLyrics(track: MediaTrackInfo): LyricsSearchResult? = coroutineScope {
        val (resolvedArtist, resolvedTitle) = TrackNormalizer.extractArtistAndTitle(track.title, track.artist)
        val cleanTitle = TrackNormalizer.cleanTitle(resolvedTitle)
        val coreTitle = TrackNormalizer.coreTitle(resolvedTitle)
        val primaryArtist = TrackNormalizer.primaryArtist(resolvedArtist)
        val durationSec = if (track.durationMs > 5_000L) (track.durationMs / 1000L).toInt() else null

        val normalizedTrack = track.copy(title = resolvedTitle, artist = resolvedArtist)

        // Launch primary sources IN PARALLEL to minimize latency while keeping full cross-source accuracy
        val exactLrcLibJob = async(Dispatchers.IO) {
            tryGetLrcLib(resolvedArtist, cleanTitle, track.album.takeIf { it.isNotBlank() }, durationSec)
                ?: if (primaryArtist.isNotBlank()) {
                    tryGetLrcLib(primaryArtist, coreTitle, null, durationSec)
                } else {
                    null
                }
        }
        val searchLrcLibJob = async(Dispatchers.IO) {
            val lrcLibCandidates = mutableListOf<LrcLibTrackResponse>()
            runCatching {
                lrcLibCandidates.addAll(lrcLibApi.searchLyrics(cleanTitle, primaryArtist.takeIf { it.isNotBlank() }))
            }
            if (lrcLibCandidates.none { !it.syncedLyrics.isNullOrBlank() }) {
                val q = listOf(coreTitle, primaryArtist).filter { it.isNotBlank() }.joinToString(" ")
                if (q.isNotBlank()) {
                    runCatching { lrcLibCandidates.addAll(lrcLibApi.searchFreeText(q)) }
                }
            }
            pickBestLrcLib(lrcLibCandidates.distinctBy { it.id ?: it.hashCode().toLong() }, normalizedTrack, resolvedTitle)
        }
        val netEaseJob = async(Dispatchers.IO) {
            runCatching { searchNetEase(coreTitle, primaryArtist, track.durationMs, resolvedTitle) }.getOrNull()
        }

        // Only short-circuit early when exact LRCLIB hit is synced AND matches duration tightly (<= 3.5s)!
        val exactResult = exactLrcLibJob.await()
        if (exactResult != null && exactResult.isSynced && TrackNormalizer.isUsableLyric(exactResult.rawLrc)) {
            val durDiff = TrackNormalizer.durationDiffSec(track.durationMs, exactResult.durationMs)
            val versionOk = TrackNormalizer.detectVersionTags(resolvedTitle) == TrackNormalizer.detectVersionTags(exactResult.title)
            if ((durDiff == null || durDiff <= 3) && versionOk) {
                searchLrcLibJob.cancel()
                netEaseJob.cancel()
                return@coroutineScope decorateResult(exactResult, cleanTitle, resolvedArtist, track.durationMs, resolvedTitle)
            }
        }

        // Otherwise wait for all parallel sources and pick the highest precision score!
        val searchResult = searchLrcLibJob.await()
        val netEaseResult = netEaseJob.await()

        val pool = listOfNotNull(exactResult, searchResult, netEaseResult)
            .filter { TrackNormalizer.isUsableLyric(it.rawLrc) }

        val bestFromPool = pool.maxByOrNull { cand ->
            TrackNormalizer.scoreCandidate(
                queryTitle = cleanTitle,
                queryArtist = resolvedArtist,
                queryDurationMs = track.durationMs,
                candTitle = cand.title,
                candArtist = cand.artist,
                candDurationMs = cand.durationMs,
                isSynced = cand.isSynced,
                rawQueryTitle = resolvedTitle,
            )
        }

        if (bestFromPool != null && bestFromPool.isSynced) {
            return@coroutineScope decorateResult(bestFromPool, cleanTitle, resolvedArtist, track.durationMs, resolvedTitle)
        }

        // Fallback: broader LRCLIB title-only search if nothing synced yet
        val broadResult = if (coreTitle.length >= 3) {
            withContext(Dispatchers.IO) {
                val list = runCatching { lrcLibApi.searchFreeText(coreTitle) }.getOrDefault(emptyList())
                pickBestLrcLib(list, normalizedTrack, resolvedTitle)
            }
        } else {
            null
        }
        if (broadResult != null && broadResult.isSynced && TrackNormalizer.isUsableLyric(broadResult.rawLrc)) {
            return@coroutineScope decorateResult(broadResult, cleanTitle, resolvedArtist, track.durationMs, resolvedTitle)
        }

        // Best plain lyrics found across all sources
        val bestPlain = bestFromPool ?: broadResult ?: run {
            if (primaryArtist.isNotBlank() && coreTitle.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    runCatching { fetchLyricsOvh(primaryArtist, coreTitle) }.getOrNull()
                }
            } else {
                null
            }
        }
        return@coroutineScope bestPlain?.let {
            decorateResult(it, cleanTitle, resolvedArtist, track.durationMs, resolvedTitle)
        }
    }

    suspend fun searchInteractive(
        query: String,
        targetTrack: MediaTrackInfo? = null,
    ): List<LyricsSearchResult> = coroutineScope {
        val rawQuery = query.trim()
        if (rawQuery.length < 2) return@coroutineScope emptyList()
        val cleanedQuery = TrackNormalizer.cleanTitle(rawQuery).ifBlank { rawQuery }

        val targetPair = if (targetTrack != null) {
            TrackNormalizer.extractArtistAndTitle(targetTrack.title, targetTrack.artist)
        } else {
            "" to cleanedQuery
        }
        val queryTitle = TrackNormalizer.cleanTitle(targetPair.second).ifBlank { cleanedQuery }
        val queryArtist = targetPair.first
        val queryDurationMs = targetTrack?.durationMs ?: 0L
        val rawRefTitle = targetPair.second.ifBlank { rawQuery }

        // Search LRCLIB and NetEase IN PARALLEL for instant interactive results
        val lrcLibJob = async(Dispatchers.IO) {
            buildList {
                runCatching {
                    lrcLibApi.searchFreeText(cleanedQuery).take(14).forEach { r ->
                        val raw = r.syncedLyrics?.takeIf { it.isNotBlank() }
                            ?: r.plainLyrics?.takeIf { it.isNotBlank() }
                            ?: return@forEach
                        if (!TrackNormalizer.isUsableLyric(raw)) return@forEach
                        val synced = !r.syncedLyrics.isNullOrBlank()
                        add(
                            LyricsSearchResult(
                                id = "lrclib_${r.id ?: raw.hashCode()}",
                                title = r.trackName.orEmpty().ifBlank { cleanedQuery },
                                artist = r.artistName.orEmpty(),
                                album = r.albumName.orEmpty(),
                                durationMs = ((r.duration ?: 0.0) * 1000.0).toLong(),
                                rawLrc = raw,
                                isSynced = synced,
                                provider = "LRCLIB",
                            )
                        )
                    }
                }
            }
        }

        val netEaseJob = async(Dispatchers.IO) {
            runCatching { searchNetEaseList(cleanedQuery, limit = 8) }.getOrDefault(emptyList())
        }

        val combined = (lrcLibJob.await() + netEaseJob.await())
            .distinctBy { "${it.provider}_${TrackNormalizer.comparableKey(it.title)}_${TrackNormalizer.comparableKey(it.artist)}_${it.durationMs / 3000L}_${it.isSynced}" }

        combined
            .map { item ->
                val rankScore = TrackNormalizer.scoreCandidate(
                    queryTitle = queryTitle,
                    queryArtist = queryArtist,
                    queryDurationMs = queryDurationMs,
                    candTitle = item.title,
                    candArtist = item.artist,
                    candDurationMs = item.durationMs,
                    isSynced = item.isSynced,
                    rawQueryTitle = rawRefTitle,
                )
                val decorated = decorateResult(item, queryTitle, queryArtist, queryDurationMs, rawRefTitle)
                rankScore to decorated
            }
            .sortedWith(compareByDescending<Pair<Float, LyricsSearchResult>> { it.first }.thenByDescending { it.second.isSynced })
            .map { it.second }
    }

    private fun decorateResult(
        item: LyricsSearchResult,
        queryTitle: String,
        queryArtist: String,
        queryDurationMs: Long,
        rawQueryTitle: String,
    ): LyricsSearchResult = item.copy(
        matchPct = TrackNormalizer.toMatchPercent(
            queryTitle = queryTitle,
            queryArtist = queryArtist,
            queryDurationMs = queryDurationMs,
            candTitle = item.title,
            candArtist = item.artist,
            candDurationMs = item.durationMs,
            rawQueryTitle = rawQueryTitle,
        ),
        durationDiffSec = TrackNormalizer.durationDiffSec(queryDurationMs, item.durationMs),
    )

    private suspend fun tryGetLrcLib(
        artist: String,
        title: String,
        album: String?,
        durationSec: Int?,
    ): LyricsSearchResult? {
        if (artist.isBlank() || title.isBlank()) return null
        return runCatching {
            val res = lrcLibApi.getLyrics(
                artistName = artist,
                trackName = title,
                albumName = album,
                durationSeconds = durationSec,
            )
            val synced = res.syncedLyrics?.takeIf { it.isNotBlank() }
            val plain = res.plainLyrics?.takeIf { it.isNotBlank() }
            val raw = synced ?: plain ?: return@runCatching null
            if (!TrackNormalizer.isUsableLyric(raw)) return@runCatching null
            LyricsSearchResult(
                id = "lrclib_${res.id ?: raw.hashCode()}",
                title = res.trackName.orEmpty().ifBlank { title },
                artist = res.artistName.orEmpty().ifBlank { artist },
                album = res.albumName.orEmpty(),
                durationMs = ((res.duration ?: 0.0) * 1000.0).toLong(),
                rawLrc = raw,
                isSynced = synced != null,
                provider = "LRCLIB",
            )
        }.getOrNull()
    }

    private fun pickBestLrcLib(
        candidates: List<LrcLibTrackResponse>,
        track: MediaTrackInfo,
        rawQueryTitle: String = track.title,
    ): LyricsSearchResult? {
        val coreTitle = TrackNormalizer.coreTitle(track.title)
        val scored = candidates.mapNotNull { item ->
            val raw = item.syncedLyrics?.takeIf { it.isNotBlank() }
                ?: item.plainLyrics?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            if (!TrackNormalizer.isUsableLyric(raw)) return@mapNotNull null
            val isSynced = !item.syncedLyrics.isNullOrBlank()
            val candDurationMs = ((item.duration ?: 0.0) * 1000.0).toLong()
            val score = TrackNormalizer.scoreCandidate(
                queryTitle = coreTitle,
                queryArtist = track.artist,
                queryDurationMs = track.durationMs,
                candTitle = item.trackName.orEmpty(),
                candArtist = item.artistName.orEmpty(),
                candDurationMs = candDurationMs,
                isSynced = isSynced,
                isInstrumental = item.instrumental == true,
                rawQueryTitle = rawQueryTitle,
            )
            if (score < 28f) null else (score to LyricsSearchResult(
                id = "lrclib_${item.id ?: raw.hashCode()}",
                title = item.trackName.orEmpty().ifBlank { track.title },
                artist = item.artistName.orEmpty().ifBlank { track.artist },
                album = item.albumName.orEmpty(),
                durationMs = candDurationMs,
                rawLrc = raw,
                isSynced = isSynced,
                provider = "LRCLIB",
            ))
        }
        return scored.maxByOrNull { it.first }?.second
    }

    private fun searchNetEase(
        title: String,
        artist: String,
        durationMs: Long,
        rawQueryTitle: String = title,
    ): LyricsSearchResult? {
        val q = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        if (q.isBlank()) return null
        val encoded = Uri.encode(q)
        val url = "https://music.163.com/api/search/get?s=$encoded&type=1&limit=10"
        val body = executeGet(url, referer = "https://music.163.com/") ?: return null
        val root = JSONObject(body)
        val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return null

        data class NetEaseMeta(val id: Long, val title: String, val artist: String, val durationMs: Long, val score: Float)
        val topCandidates = mutableListOf<NetEaseMeta>()

        for (i in 0 until songs.length()) {
            val s = songs.optJSONObject(i) ?: continue
            val sId = s.optLong("id", -1L)
            if (sId <= 0L) continue
            val sTitle = s.optString("name", "")
            val sDur = s.optLong("duration", 0L)
            val artistsArr = s.optJSONArray("artists")
            val sArtists = buildList {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        artistsArr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }.joinToString(", ")

            val score = TrackNormalizer.scoreCandidate(
                queryTitle = title,
                queryArtist = artist,
                queryDurationMs = durationMs,
                candTitle = sTitle,
                candArtist = sArtists,
                candDurationMs = sDur,
                isSynced = true,
                rawQueryTitle = rawQueryTitle,
            )
            if (score >= 30f) {
                topCandidates.add(NetEaseMeta(sId, sTitle, sArtists, sDur, score))
            }
        }

        // Check up to top 3 metadata matches in case #1 lacks synced lyrics or is a stub!
        var bestPlainFallback: LyricsSearchResult? = null
        for (cand in topCandidates.sortedByDescending { it.score }.take(3)) {
            val lrcTuple = fetchNetEaseLyric(cand.id) ?: continue
            if (!TrackNormalizer.isUsableLyric(lrcTuple.first)) continue
            val result = LyricsSearchResult(
                id = "netease_${cand.id}",
                title = cand.title,
                artist = cand.artist,
                durationMs = cand.durationMs,
                rawLrc = lrcTuple.first,
                isSynced = lrcTuple.second,
                provider = "NetEase",
            )
            if (lrcTuple.second) return result
            if (bestPlainFallback == null) bestPlainFallback = result
        }
        return bestPlainFallback
    }

    private fun searchNetEaseList(query: String, limit: Int): List<LyricsSearchResult> {
        val encoded = Uri.encode(query)
        val url = "https://music.163.com/api/search/get?s=$encoded&type=1&limit=$limit"
        val body = executeGet(url, referer = "https://music.163.com/") ?: return emptyList()
        val songs = JSONObject(body).optJSONObject("result")?.optJSONArray("songs") ?: return emptyList()
        val out = mutableListOf<LyricsSearchResult>()
        for (i in 0 until minOf(songs.length(), limit)) {
            val s = songs.optJSONObject(i) ?: continue
            val sId = s.optLong("id", -1L)
            if (sId <= 0L) continue
            val sTitle = s.optString("name", "")
            val sDur = s.optLong("duration", 0L)
            val artistsArr = s.optJSONArray("artists")
            val sArtists = buildList {
                if (artistsArr != null) {
                    for (j in 0 until artistsArr.length()) {
                        artistsArr.optJSONObject(j)?.optString("name")?.takeIf { it.isNotBlank() }?.let(::add)
                    }
                }
            }.joinToString(", ")
            val lrcTuple = fetchNetEaseLyric(sId) ?: continue
            if (!TrackNormalizer.isUsableLyric(lrcTuple.first)) continue
            out.add(
                LyricsSearchResult(
                    id = "netease_$sId",
                    title = sTitle,
                    artist = sArtists,
                    durationMs = sDur,
                    rawLrc = lrcTuple.first,
                    isSynced = lrcTuple.second,
                    provider = "NetEase",
                )
            )
            if (out.size >= 5) break
        }
        return out
    }

    private fun fetchNetEaseLyric(songId: Long): Pair<String, Boolean>? {
        val url = "https://music.163.com/api/song/lyric?id=$songId&lv=1&kv=1&tv=-1"
        val body = executeGet(url, referer = "https://music.163.com/") ?: return null
        val root = JSONObject(body)
        val raw = root.optJSONObject("lrc")?.optString("lyric")?.trim().orEmpty()
        if (raw.isEmpty()) return null
        val isSynced = raw.contains(Regex("""\[\d{1,2}:\d{2}"""))
        return raw to isSynced
    }

    private fun fetchLyricsOvh(artist: String, title: String): LyricsSearchResult? {
        val encodedArtist = Uri.encode(artist)
        val encodedTitle = Uri.encode(title)
        val url = "https://api.lyrics.ovh/v1/$encodedArtist/$encodedTitle"
        val body = executeGet(url) ?: return null
        val lyrics = JSONObject(body).optString("lyrics").trim()
        if (!TrackNormalizer.isUsableLyric(lyrics)) return null
        return LyricsSearchResult(
            id = "ovh_${artist}_$title",
            title = title,
            artist = artist,
            rawLrc = lyrics,
            isSynced = false,
            provider = "Lyrics.ovh",
        )
    }

    private fun executeGet(url: String, referer: String? = null): String? {
        val reqBuilder = Request.Builder()
            .url(url)
            .header(
                "User-Agent",
                "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0 Mobile Safari/537.36",
            )
        if (referer != null) {
            reqBuilder.header("Referer", referer)
        }
        return runCatching {
            httpClient.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) null else resp.body?.string()
            }
        }.getOrNull()
    }
}
