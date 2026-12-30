package com.example

import com.example.data.LrcParser
import com.example.data.LyricsSyncEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

    @Test
    fun `slow ballad with long instrumental gap caps active word span`() {
        val lrc = """
            [00:05.00]I wait for you in the quiet rain
            [00:10.50]Your shadow fades across the glass
            [00:16.00]Hold me close before dawn
            [00:34.00]We finally wake in morning light
        """.trimIndent()

        val lines = LrcParser.parse(lrc)
        assertEquals(4, lines.size)
        val tempo = LyricsSyncEngine.computeSongTempo(lines)
        assertTrue("Expected slow or moderate tempo profile, got ${tempo.medianMsPerSyllable}", tempo.medianMsPerSyllable >= 240f)

        // Line index 2 has an 18-second instrumental gap until line 3 — words must finish well before 18s!
        val gapLine = lines[2]
        val wordSpanMs = gapLine.words.last().endMs - gapLine.startMs
        assertTrue("Instrumental gap should be capped tightly, got ${wordSpanMs}ms", wordSpanMs < 11_000L)
        assertTrue("Word span should still cover normal singing time, got ${wordSpanMs}ms", wordSpanMs > 2_000L)
    }

    @Test
    fun `fast rap lines stay snappy without artificial 900ms inflation`() {
        val lrc = """
            [00:00.00]Run it up fast never looking back
            [00:01.10]Heartbeat racing on the midnight track
            [00:02.15]Go!
            [00:02.60]Flip the tempo catch the spark right now
        """.trimIndent()

        val lines = LrcParser.parse(lrc)
        assertEquals(4, lines.size)
        val tempo = LyricsSyncEngine.computeSongTempo(lines)
        assertTrue("Expected fast tempo profile, got ${tempo.medianMsPerSyllable}", tempo.isFastSong)

        val adLib = lines[2]
        val adLibSpan = adLib.words.last().endMs - adLib.startMs
        assertTrue("Fast ad-lib should stay under 600ms, got ${adLibSpan}ms", adLibSpan < 600L)

        val rapProfile = LyricsSyncEngine.computeLineTimingProfile(
            line = lines[0],
            nextLineStartMs = lines[1].startMs,
            words = lines[0].words,
            songTempo = tempo,
            playbackSpeed = 1f,
        )
        assertTrue(rapProfile.isFastLine)
        assertTrue("Fast word enter anim should be snappy (<100ms), got ${rapProfile.wordEnterMs}", rapProfile.wordEnterMs <= 95L)
        assertTrue("Fast word lookahead should be tight (<75ms), got ${rapProfile.wordLookaheadMs}", rapProfile.wordLookaheadMs <= 75L)
    }

    @Test
    fun `playback speed scales transition timing inversely`() {
        val lrc = """
            [00:00.00]Hold the night and breathe
            [00:03.20]Stay right here with me
        """.trimIndent()
        val lines = LrcParser.parse(lrc)
        val tempo = LyricsSyncEngine.computeSongTempo(lines)

        val normal = LyricsSyncEngine.computeLineTimingProfile(lines[0], lines[1].startMs, lines[0].words, tempo, 1.0f)
        val spedUp = LyricsSyncEngine.computeLineTimingProfile(lines[0], lines[1].startMs, lines[0].words, tempo, 1.5f)
        val slowed = LyricsSyncEngine.computeLineTimingProfile(lines[0], lines[1].startMs, lines[0].words, tempo, 0.75f)

        assertTrue(spedUp.wordEnterMs <= normal.wordEnterMs)
        assertTrue(slowed.wordEnterMs >= normal.wordEnterMs)
        assertTrue(spedUp.lineLeadMs >= normal.lineLeadMs)
    }

    @Test
    fun `typewriter finishes cleanly before end of singing window`() {
        val text = "Menari bebas"
        val start = LyricsSyncEngine.computeTypewriterText(text, effectivePosMs = 1_000L, spanStartMs = 1_000L, spanDurationMs = 1_000L)
        val mid = LyricsSyncEngine.computeTypewriterText(text, effectivePosMs = 1_450L, spanStartMs = 1_000L, spanDurationMs = 1_000L)
        val late = LyricsSyncEngine.computeTypewriterText(text, effectivePosMs = 1_920L, spanStartMs = 1_000L, spanDurationMs = 1_000L)

        assertTrue(start.isNotEmpty())
        assertTrue(mid.length in (start.length + 1) until text.length)
        assertEquals(text, late)

        // Fast word starts visibly rather than blank
        val fastStart = LyricsSyncEngine.computeTypewriterText("Cepat", effectivePosMs = 2_000L, spanStartMs = 2_000L, spanDurationMs = 180L)
        assertTrue(fastStart.isNotEmpty())
    }

    @Test
    fun `parser filters music symbols and credits while respecting offset header`() {
        val lrc = """
            [offset:250]
            [00:00.00]♪ ♪ ♪
            [00:01.00]Lyrics by someone
            [00:02.00]Aku milikmu
            [00:05.00]<00:05.00>Se<00:05.40>la<00:05.80>ma<00:06.10>nya
        """.trimIndent()

        val lines = LrcParser.parse(lrc)
        assertEquals(2, lines.size)
        assertEquals(2_250L, lines[0].startMs)
        assertEquals("Aku milikmu", lines[0].text)
        assertFalse(lines[0].words.isEmpty())
        assertEquals(4, lines[1].words.size)
    }

    @Test
    fun `animation catalog keeps exact 8 plus 11 new dancing variants totaling 19`() {
        val entries = com.example.data.LyricAnimationStyle.entries
        val names = entries.map { it.name }.toSet()
        assertEquals(19, names.size)

        val kept = listOf(
            "TORN_NOTES", "DANCING_SCATTER", "COMIC_POP", "SNOW_BLIZZARD",
            "DARK_MOON_MONSTER", "TYPEWRITER", "FROSTED_GLASS_PILL", "CHERRY_BLOSSOM",
        )
        kept.forEach { assertTrue("Missing kept style $it", names.contains(it)) }

        val added = listOf(
            "POLAROID_SCATTER", "MAGAZINE_CUTOUT", "NEON_STICKER_DANCE",
            "CHALKBOARD_DANCE", "WATERCOLOR_SPLASH", "RETRO_TAPE_LABELS",
            "PASTEL_CLOUD_CHIPS", "STARDUST_NIGHT", "ORIGAMI_FOLD",
            "BOTANICAL_LEAF", "CYBER_GLITCH_DANCE",
        )
        added.forEach { assertTrue("Missing new style $it", names.contains(it)) }

        val deleted = listOf(
            "TORN_FIBER_BW", "GRAFFITI_SPRAY", "FLOAT_FADE", "BOUNCE_WAVE",
            "KARAOKE_WIPE", "MINIMAL_UNDERLINE", "EDITORIAL_HIGHLIGHT",
            "FOCUS_BLUR_REVEAL", "RAINDROP_GLASS", "MIRROR_REFLECTION",
            "FLIP_CARD_3D", "CINEMA_SUBTITLE", "ELASTIC_SNAP",
            "LIQUID_WAVE", "SPLIT_CURTAIN", "CANDY_RIBBON",
        )
        deleted.forEach { assertFalse("Deleted style still present: $it", names.contains(it)) }

        entries.forEach {
            assertTrue("Empty EN label for ${it.name}", it.labelEn.isNotBlank())
            assertTrue("Empty ID label for ${it.name}", it.labelId.isNotBlank())
        }
    }

    @Test
    fun `lyric color modes cover 10 options and auto mood detects ID and EN lyrics`() {
        val modes = com.example.data.LyricColorMode.entries
        assertEquals(10, modes.size)
        modes.forEach {
            assertTrue("Expected swatches for ${it.name}", it.swatchesArgb.size >= 3)
            assertTrue(it.labelId.isNotBlank())
            assertTrue(it.labelEn.isNotBlank())
        }
        assertEquals(com.example.data.LyricMood.SAD, com.example.data.LyricColorPalette.detectMood("Aku sedih sendiri di bawah hujan"))
        assertEquals(com.example.data.LyricMood.HAPPY, com.example.data.LyricColorPalette.detectMood("Let us dance and smile bright"))
        assertEquals(com.example.data.LyricMood.LOVE, com.example.data.LyricColorPalette.detectMood("Cinta abadi di dalam hati"))
        assertEquals(com.example.data.LyricMood.NIGHT, com.example.data.LyricColorPalette.detectMood("Beneath the moon and midnight stars"))
        assertEquals(com.example.data.LyricMood.ENERGY, com.example.data.LyricColorPalette.detectMood("Lari cepat bangkit seperti api"))

        // Verify Classic White stays pure white while Sunset Warm & Word Shift vary colors
        val white = com.example.data.LyricColorPalette.resolve(com.example.data.LyricColorMode.CLASSIC_WHITE, "test", 0, 0xFF38BDF8.toInt())
        assertEquals(0xFFFFFFFF.toInt(), white.activeInk)
        val w0 = com.example.data.LyricColorPalette.resolve(com.example.data.LyricColorMode.WORD_SHIFT, "test", 0, 0xFF38BDF8.toInt())
        val w1 = com.example.data.LyricColorPalette.resolve(com.example.data.LyricColorMode.WORD_SHIFT, "test", 1, 0xFF38BDF8.toInt())
        assertTrue("WORD_SHIFT must alternate colors across words", w0.activeInk != w1.activeInk)
    }

    @Test
    fun `offline songKey normalization matches trimmed lowercase artist and title`() {
        val a = com.example.data.OfflineMediaImporter.buildSongKey("  Nadin   Amizah ", "Sorai")
        val b = com.example.data.OfflineMediaImporter.buildSongKey("nadin amizah", "  sorai  ")
        assertEquals(a, b)
        assertEquals("nadin amizah|sorai", a)
    }

    @Test
    fun `offline track detects synced lrc versus plain text versus empty`() {
        val synced = com.example.data.OfflineTrackEntity(
            id = "1",
            songKey = "artist|song",
            title = "Song",
            artist = "Artist",
            audioPath = "/tmp/1.mp3",
            rawLrc = "[00:05.00]Hello world\n[00:08.50]Second line",
        )
        val plain = synced.copy(id = "2", rawLrc = "Just plain lyrics without timestamps")
        val empty = synced.copy(id = "3", rawLrc = "   ")

        assertTrue(synced.isSyncedLrc)
        assertFalse(plain.isSyncedLrc)
        assertFalse(empty.isSyncedLrc)
    }

    @Test
    fun `offline and online lyrics parse to identical timestamps and words`() {
        val raw = """
            [00:02.00]Langit malam tenang sekali
            [00:06.40]Bintang jatuh di sisi hati
            [00:11.00]Kita menyanyi tanpa jeda
        """.trimIndent()
        val durationMs = 20_000L

        val onlineLines = LrcParser.parse(raw, durationMs)
        val offlineLines = LrcParser.parse(raw.removePrefix("\uFEFF").replace("\r\n", "\n"), durationMs)

        assertEquals(onlineLines.size, offlineLines.size)
        for (i in onlineLines.indices) {
            assertEquals(onlineLines[i].startMs, offlineLines[i].startMs)
            assertEquals(onlineLines[i].text, offlineLines[i].text)
            assertEquals(onlineLines[i].words.size, offlineLines[i].words.size)
            for (j in onlineLines[i].words.indices) {
                assertEquals(onlineLines[i].words[j].startMs, offlineLines[i].words[j].startMs)
                assertEquals(onlineLines[i].words[j].endMs, offlineLines[i].words[j].endMs)
            }
        }
    }

    @Test
    fun `track normalizer splits artist and title from filename when artist is offline`() {
        val (artist, title) = com.example.data.TrackNormalizer.extractArtistAndTitle(
            rawTitle = "Nadin_Amizah - Sorai (Official Audio) [320kbps]",
            rawArtist = "Offline",
        )
        assertEquals("Nadin Amizah", artist)
        assertEquals("Sorai", com.example.data.TrackNormalizer.cleanTitle(title))
        assertEquals(
            "Sorai Nadin Amizah",
            com.example.data.TrackNormalizer.buildCleanSearchQuery(
                "Nadin Amizah - Sorai (Lirik Video) (Sub Indo)",
                "Offline",
            ),
        )
    }

    @Test
    fun `scoring strongly prefers exact duration and studio version over slowed or remix`() {
        val studioScore = com.example.data.TrackNormalizer.scoreCandidate(
            queryTitle = "Sorai",
            queryArtist = "Nadin Amizah",
            queryDurationMs = 278_000L,
            candTitle = "Sorai",
            candArtist = "Nadin Amizah",
            candDurationMs = 279_000L,
            isSynced = true,
            rawQueryTitle = "Sorai",
        )
        val slowedScore = com.example.data.TrackNormalizer.scoreCandidate(
            queryTitle = "Sorai",
            queryArtist = "Nadin Amizah",
            queryDurationMs = 278_000L,
            candTitle = "Sorai (Slowed + Reverb)",
            candArtist = "Nadin Amizah",
            candDurationMs = 315_000L,
            isSynced = true,
            rawQueryTitle = "Sorai",
        )
        val pct = com.example.data.TrackNormalizer.toMatchPercent(
            queryTitle = "Sorai",
            queryArtist = "Nadin Amizah",
            queryDurationMs = 278_000L,
            candTitle = "Sorai",
            candArtist = "Nadin Amizah",
            candDurationMs = 279_000L,
            rawQueryTitle = "Sorai",
        )
        assertTrue("Studio ($studioScore) should beat slowed ($slowedScore)", studioScore > slowedScore + 40f)
        assertTrue("Expected high match confidence >= 95%, got $pct%", pct >= 95)
    }

    @Test
    fun `usable lyric filter rejects credit stubs and accepts real lrc`() {
        val stub = "[00:00.00] 作曲 : Someone\n[00:01.00] 作词 : Someone"
        val real = """
            [00:05.00]Langit malam tenang
            [00:09.00]Bintang jatuh di sini
            [00:13.00]Kita bernyanyi bersama
        """.trimIndent()
        assertFalse(com.example.data.TrackNormalizer.isUsableLyric(stub))
        assertTrue(com.example.data.TrackNormalizer.isUsableLyric(real))
    }

    @Test
    fun `base probe lead always covers line lead across tempos and speeds`() {
        val sampleSongs = listOf(
            """
                [00:00.00]I wait alone in quiet rain
                [00:06.00]Watching soft lights fade away
                [00:12.50]Hold me still before the dawn
            """.trimIndent(),
            """
                [00:00.00]Walking down the city street tonight
                [00:02.80]Neon colors flashing bright and warm
                [00:05.60]Every heartbeat calling out your name
            """.trimIndent(),
            """
                [00:00.00]Run it up fast never looking back
                [00:01.05]Heartbeat racing on the midnight track
                [00:02.10]Flip the tempo catch the spark right now
            """.trimIndent(),
        )
        val speeds = listOf(0.75f, 1.0f, 1.5f)
        for (lrc in sampleSongs) {
            val lines = LrcParser.parse(lrc)
            val tempo = LyricsSyncEngine.computeSongTempo(lines)
            for (spd in speeds) {
                val probe = LyricsSyncEngine.computeBaseProbeLeadMs(tempo, spd)
                val profile = LyricsSyncEngine.computeLineTimingProfile(
                    line = lines[0],
                    nextLineStartMs = lines[1].startMs,
                    words = lines[0].words,
                    songTempo = tempo,
                    playbackSpeed = spd,
                )
                assertTrue(
                    "Probe lead ($probe) must be >= line lead (${profile.lineLeadMs}) at speed=$spd",
                    probe >= profile.lineLeadMs,
                )
            }
        }
    }

    @Test
    fun `online clock filter accepts 40ms drift and ignores tiny 15ms jitter`() {
        val accept = LyricsSyncEngine.shouldAcceptOnlineClockUpdate(
            sameSong = true,
            prevIsPlaying = true,
            prevSpeed = 1f,
            prevDurationMs = 180_000L,
            prevHasArt = true,
            prevInterpolatedPosMs = 10_000L,
            nextIsPlaying = true,
            nextSpeed = 1f,
            nextDurationMs = 180_000L,
            nextHasArt = true,
            nextPosMs = 10_040L,
        )
        val ignore = LyricsSyncEngine.shouldAcceptOnlineClockUpdate(
            sameSong = true,
            prevIsPlaying = true,
            prevSpeed = 1f,
            prevDurationMs = 180_000L,
            prevHasArt = true,
            prevInterpolatedPosMs = 10_000L,
            nextIsPlaying = true,
            nextSpeed = 1f,
            nextDurationMs = 180_000L,
            nextHasArt = true,
            nextPosMs = 10_015L,
        )
        assertTrue(accept)
        assertFalse(ignore)
    }

    @Test
    fun `tap sync offset calculation and outlier filtering match expected sign`() {
        // Vocal sang line timestamped at 12.50s when raw audio clock read 12.15s -> show lyrics +0.35s earlier
        assertEquals(0.35f, LyricsSyncEngine.computeTapOffsetSec(12_500L, 12_150L), 0.001f)
        // Lyrics appeared too early: vocal sang 12.50s when clock read 12.80s -> -0.30s
        assertEquals(-0.30f, LyricsSyncEngine.computeTapOffsetSec(12_500L, 12_800L), 0.001f)
        // Clamp and round to 0.05s increments
        assertEquals(5.0f, LyricsSyncEngine.roundOffsetSec(7.42f), 0.001f)
        assertEquals(-5.0f, LyricsSyncEngine.roundOffsetSec(-6.11f), 0.001f)
        assertEquals(0.25f, LyricsSyncEngine.roundOffsetSec(0.24f), 0.001f)
        // Reject one wild mis-tap outlier among 3 samples
        val avg = LyricsSyncEngine.computeAverageTapOffsetSec(listOf(0.35f, 0.40f, 2.50f))
        assertEquals(0.40f, avg, 0.01f)
    }
}
