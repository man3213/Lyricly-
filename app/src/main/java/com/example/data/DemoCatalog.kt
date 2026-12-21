package com.example.data

object DemoCatalog {
    const val SAMPLE_TITLE = "A Sorrowful Reunion"
    const val SAMPLE_ARTIST = "Reality Club"
    const val SAMPLE_ALBUM = "What Do You Really Know?"
    const val SAMPLE_DURATION_MS = 253_000L

    val sampleLrc: String = """
        [00:00.00]alive in your settings
        [00:03.20]every word tilts through the night
        [00:06.80]floating softly above the beat
        [00:10.40]torn notes glowing crimson bright
        [00:14.00]holding onto every melody
        [00:17.80]spinning vinyl in quiet light
        [00:21.40]when the chorus finds us again
        [00:25.20]every lyric feels alive tonight
        [00:29.00]dancing echoes across the glass
        [00:32.80]time slows down between the lines
        [00:36.50]floating free in three dimensions
        [00:40.20]your soundtrack painted in the air
    """.trimIndent()

    fun sampleTrack(positionMs: Long = 0L, isPlaying: Boolean = true): MediaTrackInfo =
        MediaTrackInfo(
            title = SAMPLE_TITLE,
            artist = SAMPLE_ARTIST,
            album = SAMPLE_ALBUM,
            durationMs = SAMPLE_DURATION_MS,
            positionMs = positionMs,
            isPlaying = isPlaying,
            playbackSpeed = 1f,
            positionUpdateElapsedMs = android.os.SystemClock.elapsedRealtime(),
            source = MusicSource.PREVIEW,
            packageName = "",
            albumArt = null,
        )

    fun sampleLyricsState(): LyricsState {
        val lines = LrcParser.parse(sampleLrc, SAMPLE_DURATION_MS)
        return LyricsState(
            songKey = sampleTrack().songKey,
            lines = lines,
            rawLrc = sampleLrc,
            status = LyricsLoadStatus.SAMPLE_PREVIEW,
        )
    }
}
