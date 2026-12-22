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
        """[\(\[【「『]\s*(?:official|music\s*video|lyric\s*video|video\s*lirik|lirik\s*video|lirik|audio\s*resmi|audio|visualizer|live(?:\s+session|\s+at.*)?|acoustic|akustik|cover|sped\s*up|slowed.*|remix|remaster(?:ed)?(?:\s+\d{4})?|single\s*version|radio\s*edit|mv|m/v|feat\.?.*|ft\.?.*|with\s+.*|prod\.?.*|ost\.?.*|from\s+.*|ver\.?.*|version.*)\s*[\)\]】」』]""",
        RegexOption.IGNORE_CASE,
    )
    private val dashNoiseRegex = Regex(
        """\s*[-–—|]\s*(?:remaster(?:ed)?(?:\s+\d{4})?|single(?:\s+version)?|radio\s+edit|live(?:\s+session|\s+at.*)?|acoustic|akustik|sped\s+up|slowed.*|from\s+.*|ost\s*.*|official.*|lyric.*|lirik.*|bonus\s+track|deluxe.*|extended.*|version.*)$""",
        RegexOption.IGNORE_CASE,
    )
    private val featTailRegex = Regex("""\s+(?:feat\.?|ft\.?|with)\s+.*$""", RegexOption.IGNORE_CASE)
    private val multiArtistSplitRegex = Regex("""\s*(?:,|&|/|、|＆|\bx\b|\bX\b|\bfeat\.?\b|\bft\.?\b|\bwith\b)\s*""", RegexOption.IGNORE_CASE)
    private val nonWordRegex = Regex("""[^\p{L}\p{N}\s]""")
    private val combiningMarksRegex = Regex("""\p{Mn}+""")

    fun cleanTitle(raw: String): String {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC)
        return normalized
            .replace(bracketNoiseRegex, " ")
            .replace(dashNoiseRegex, "")
            .replace(featTailRegex, "")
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
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
        if (normalized.isEmpty()) return ""
        return normalized.split(multiArtistSplitRegex).firstOrNull()?.trim().orEmpty().ifEmpty { normalized }
    }

    fun allArtists(raw: String): List<String> {
        val normalized = Normalizer.normalize(raw, Normalizer.Form.NFKC).trim()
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
        if (ka.contains(kb) || kb.contains(ka)) return 0.85f
        val ta = ka.split(" ").filter { it.isNotBlank() }.toSet()
        val tb = kb.split(" ").filter { it.isNotBlank() }.toSet()
        if (ta.isEmpty() || tb.isEmpty()) return 0f
        val intersection = ta.count { it in tb }.toFloat()
        val union = (ta + tb).size.toFloat()
        return if (union > 0f) intersection / union else 0f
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
    ): Float {
        if (isInstrumental) return -1000f
        val titleSim = tokenSimilarity(queryTitle, candTitle)
        if (titleSim < 0.35f) return -100f

        val artistSim = if (queryArtist.isBlank()) {
            0.5f
        } else {
            val primarySim = tokenSimilarity(primaryArtist(queryArtist), candArtist)
            val fullSim = tokenSimilarity(queryArtist, candArtist)
            maxOf(primarySim, fullSim)
        }

        val durationBonus = if (queryDurationMs > 10_000L && candDurationMs > 10_000L) {
            val diffSec = abs(queryDurationMs - candDurationMs) / 1000f
            when {
                diffSec <= 2.5f -> 38f
                diffSec <= 5f -> 28f
                diffSec <= 10f -> 14f
                diffSec <= 20f -> 0f
                else -> -28f
            }
        } else {
            0f
        }

        val syncedBonus = if (isSynced) 45f else 0f
        return syncedBonus + (titleSim * 52f) + (artistSim * 34f) + durationBonus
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
        val cleanTitle = TrackNormalizer.cleanTitle(track.title)
        val coreTitle = TrackNormalizer.coreTitle(track.title)
        val fullArtist = track.artist.trim()
        val primaryArtist = TrackNormalizer.primaryArtist(fullArtist)
        val durationSec = if (track.durationMs > 5_000L) (track.durationMs / 1000L).toInt() else null

        // Launch primary sources IN PARALLEL to eliminate sequential network waterfall delay!
        val exactLrcLibJob = async(Dispatchers.IO) {
            tryGetLrcLib(fullArtist, cleanTitle, track.album.takeIf { it.isNotBlank() }, durationSec)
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
            pickBestLrcLib(lrcLibCandidates.distinctBy { it.id ?: it.hashCode().toLong() }, track)
        }
        val netEaseJob = async(Dispatchers.IO) {
            runCatching { searchNetEase(coreTitle, primaryArtist, track.durationMs) }.getOrNull()
        }

        // Return the earliest high-quality synced LRC immediately!
        val exactResult = exactLrcLibJob.await()
        if (exactResult != null && exactResult.isSynced) {
            searchLrcLibJob.cancel()
            netEaseJob.cancel()
            return@coroutineScope exactResult
        }

        val searchResult = searchLrcLibJob.await()
        if (searchResult != null && searchResult.isSynced) {
            netEaseJob.cancel()
            return@coroutineScope searchResult
        }

        val netEaseResult = netEaseJob.await()
        if (netEaseResult != null && netEaseResult.isSynced) {
            return@coroutineScope netEaseResult
        }

        // Fallback: broader LRCLIB title-only search if nothing synced yet
        val broadResult = if (coreTitle.length >= 3) {
            withContext(Dispatchers.IO) {
                val list = runCatching { lrcLibApi.searchFreeText(coreTitle) }.getOrDefault(emptyList())
                pickBestLrcLib(list, track)
            }
        } else {
            null
        }
        if (broadResult != null && broadResult.isSynced) return@coroutineScope broadResult

        // Best plain lyrics found across all sources
        exactResult ?: searchResult ?: netEaseResult ?: broadResult ?: run {
            if (primaryArtist.isNotBlank() && coreTitle.isNotBlank()) {
                withContext(Dispatchers.IO) {
                    runCatching { fetchLyricsOvh(primaryArtist, coreTitle) }.getOrNull()
                }
            } else {
                null
            }
        }
    }

    suspend fun searchInteractive(query: String): List<LyricsSearchResult> {
        val cleanQuery = query.trim()
        if (cleanQuery.length < 2) return emptyList()

        val results = mutableListOf<LyricsSearchResult>()

        // LRCLIB free-text search
        runCatching {
            lrcLibApi.searchFreeText(cleanQuery).take(12).forEach { r ->
                val raw = r.syncedLyrics?.takeIf { it.isNotBlank() }
                    ?: r.plainLyrics?.takeIf { it.isNotBlank() }
                    ?: return@forEach
                val synced = !r.syncedLyrics.isNullOrBlank()
                results.add(
                    LyricsSearchResult(
                        id = "lrclib_${r.id ?: raw.hashCode()}",
                        title = r.trackName.orEmpty().ifBlank { cleanQuery },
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

        // NetEase search for Indonesian / Asian / global coverage
        runCatching {
            results.addAll(searchNetEaseList(cleanQuery, limit = 8))
        }

        return results.sortedByDescending { it.isSynced }
    }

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
    ): LyricsSearchResult? {
        val coreTitle = TrackNormalizer.coreTitle(track.title)
        val scored = candidates.mapNotNull { item ->
            val raw = item.syncedLyrics?.takeIf { it.isNotBlank() }
                ?: item.plainLyrics?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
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

    private fun searchNetEase(title: String, artist: String, durationMs: Long): LyricsSearchResult? {
        val q = listOf(title, artist).filter { it.isNotBlank() }.joinToString(" ")
        if (q.isBlank()) return null
        val encoded = Uri.encode(q)
        val url = "https://music.163.com/api/search/get?s=$encoded&type=1&limit=8"
        val body = executeGet(url, referer = "https://music.163.com/") ?: return null
        val root = JSONObject(body)
        val songs = root.optJSONObject("result")?.optJSONArray("songs") ?: return null

        var bestId = -1L
        var bestTitle = ""
        var bestArtist = ""
        var bestDurationMs = 0L
        var bestScore = 30f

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
                isSynced = true, // prefer best metadata match before fetching LRC
            )
            if (score > bestScore) {
                bestScore = score
                bestId = sId
                bestTitle = sTitle
                bestArtist = sArtists
                bestDurationMs = sDur
            }
        }

        if (bestId <= 0L) return null
        val lrcTuple = fetchNetEaseLyric(bestId) ?: return null
        return LyricsSearchResult(
            id = "netease_$bestId",
            title = bestTitle,
            artist = bestArtist,
            durationMs = bestDurationMs,
            rawLrc = lrcTuple.first,
            isSynced = lrcTuple.second,
            provider = "NetEase",
        )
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
            if (out.size >= 4) break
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
        if (lyrics.length < 15) return null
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
