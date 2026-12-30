package com.example.data

import android.graphics.Bitmap
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import com.example.ui.theme.AmberAccent
import com.example.ui.theme.CrimsonBright
import com.example.ui.theme.CrimsonPrimary
import com.example.ui.theme.CyanAccent
import com.example.ui.theme.LyriclyBlue
import com.example.ui.theme.LyriclyBlueBright
import com.example.ui.theme.PearlWhiteAccent
import com.example.ui.theme.PearlWhiteBright
import com.example.ui.theme.SlateGrayAccent
import com.example.ui.theme.SlateGrayBright
import com.example.ui.theme.SpotifyGreen
import com.example.ui.theme.StudioGlowBg
import com.example.ui.theme.VioletAccent
import com.example.ui.theme.WarmBrownAccent
import com.example.ui.theme.WarmBrownBright

enum class AppLanguage(val code: String) {
    EN("EN"),
    ID("ID"),
}

enum class LyricAnimationStyle(val labelEn: String, val labelId: String, val supportsRandomPos: Boolean = false) {
    // Kept classic & clean styles (8)
    TORN_NOTES("Torn Notes", "Kertas Sobek", supportsRandomPos = false),
    DANCING_SCATTER("Dancing Words", "Menari Bebas", supportsRandomPos = true),
    COMIC_POP("Cartoon Pop", "Kartun Pop!", supportsRandomPos = true),
    SNOW_BLIZZARD("Snow Blizzard", "Badai Salju", supportsRandomPos = true),
    DARK_MOON_MONSTER("Dark Moon", "Bulan & Monster", supportsRandomPos = true),
    TYPEWRITER("Typewriter", "Mesin Tik", supportsRandomPos = false),
    FROSTED_GLASS_PILL("Frosted Glass", "Kaca Buram", supportsRandomPos = false),
    CHERRY_BLOSSOM("Cherry Blossom", "Kelopak Sakura", supportsRandomPos = true),
    // 11 New Menari Bebas Variants
    POLAROID_SCATTER("Polaroid Scatter", "Polaroid Scatter", supportsRandomPos = true),
    MAGAZINE_CUTOUT("Magazine Cutout", "Potongan Majalah", supportsRandomPos = true),
    NEON_STICKER_DANCE("Neon Sticker", "Stiker Neon", supportsRandomPos = true),
    CHALKBOARD_DANCE("Chalkboard Dance", "Kapur Papan", supportsRandomPos = true),
    WATERCOLOR_SPLASH("Watercolor Splash", "Cat Air Menari", supportsRandomPos = true),
    RETRO_TAPE_LABELS("Retro Tape", "Label Kaset Retro", supportsRandomPos = true),
    PASTEL_CLOUD_CHIPS("Pastel Cloud", "Awan Pastel", supportsRandomPos = true),
    STARDUST_NIGHT("Stardust Night", "Taburan Bintang", supportsRandomPos = true),
    ORIGAMI_FOLD("Origami Fold", "Lipatan Origami", supportsRandomPos = true),
    BOTANICAL_LEAF("Botanical Leaf", "Daun Estetik", supportsRandomPos = true),
    CYBER_GLITCH_DANCE("Cyber Glitch", "Glitch Cyber", supportsRandomPos = true),
}

enum class LyricColorMode(
    val labelEn: String,
    val labelId: String,
    val swatchesArgb: List<Int>,
) {
    FOLLOW_ACCENT("Follow Theme Accent", "Ikuti Aksen Tema", listOf(0xFF38BDF8.toInt(), 0xFF818CF8.toInt(), 0xFFFFFFFF.toInt())),
    MOOD_AUTO("Auto Lyric Mood", "Otomatis Suasana Lirik", listOf(0xFF60A5FA.toInt(), 0xFFF472B6.toInt(), 0xFFFBBF24.toInt())),
    WORD_SHIFT("Shift Per Word", "Ganti Warna Tiap Kata", listOf(0xFFFB7185.toInt(), 0xFF34D399.toInt(), 0xFFA78BFA.toInt())),
    HARMONIC_GRADIENT("Harmonic Gradient", "Gradasi Dua Warna", listOf(0xFF38BDF8.toInt(), 0xFFC084FC.toInt(), 0xFFF472B6.toInt())),
    PASTEL_SOFT("Soft Pastel", "Pastel Lembut", listOf(0xFFFBCFE8.toInt(), 0xFFBAE6FD.toInt(), 0xFFBBF7D0.toInt())),
    SUNSET_WARM("Sunset Warm", "Sunset Hangat", listOf(0xFFFCD34D.toInt(), 0xFFFB7185.toInt(), 0xFFF97316.toInt())),
    OCEAN_NEON("Ocean Neon", "Ocean Neon", listOf(0xFF22D3EE.toInt(), 0xFF60A5FA.toInt(), 0xFFC084FC.toInt())),
    RETRO_CREAM("Retro Cream", "Retro Krem", listOf(0xFFFDE68A.toInt(), 0xFF86EFAC.toInt(), 0xFFFB923C.toInt())),
    MONO_CONTRAST("Mono Contrast", "Mono Kontras", listOf(0xFFFFFFFF.toInt(), 0xFFE2E8F0.toInt(), 0xFF38BDF8.toInt())),
    CLASSIC_WHITE("Classic White", "Putih Polos", listOf(0xFFFFFFFF.toInt(), 0xFFE5E7EB.toInt(), 0xFFCBD5E1.toInt())),
}

enum class IdleMotionStyle(val labelEn: String, val labelId: String) {
    OFF("Off", "Mati"),
    GENTLE_SWAY("Gentle Sway", "Ayunan Halus"),
    BREATHING("Breathing", "Bernapas"),
    FLOATING("Floating", "Mengambang"),
}

enum class DriftMotionStyle(val labelEn: String, val labelId: String) {
    OFF("Off", "Mati"),
    HORIZONTAL("Horizontal", "Horizontal"),
    DIAGONAL("Diagonal", "Diagonal"),
    VERTICAL("Vertical", "Vertikal"),
}

enum class NowPlayingLayout(val labelEn: String, val labelId: String) {
    VINYL("Vinyl", "Vinyl"),
    GLASS_CARD("Glass Card", "Kartu Kaca"),
    MINIMAL_PILL("Minimal Pill", "Pil Minimal"),
    TAPE_DECK("Tape Deck", "Kaset Retro"),
    WAVE_BAR("Wave Bar", "Bar Gelombang"),
}

enum class LyricFontStyle(val labelEn: String, val labelId: String) {
    MARKER_NOTE("Marker Note", "Spidol Catatan"),
    MODERN_DISPLAY("Space Grotesk", "Space Grotesk"),
    EDITORIAL_SANS("Plus Jakarta", "Plus Jakarta"),
    MONO_TYPE("JetBrains Mono", "JetBrains Mono"),
    EXPRESSIVE_BOLD("Syne Bold", "Syne Bold"),
}

enum class LyricTextAlign(val labelEn: String, val labelId: String) {
    LEFT("Left", "Kiri"),
    CENTER("Center", "Tengah"),
    RIGHT("Right", "Kanan"),
}

enum class AppBackgroundPreset(
    val labelEn: String,
    val labelId: String,
    val swatchColor: Color,
    val isLight: Boolean = false,
) {
    OCEAN_BLUE("Ocean Blue", "Biru", Color(0xFF22364E), isLight = false),
    SOFT_GRAY("Slate Gray", "Abu", Color(0xFF3A414E), isLight = false),
    PEARL_WHITE("Pearl Light", "Putih", Color(0xFFF1F5F9), isLight = true),
    WARM_BROWN("Warm Brown", "Coklat", Color(0xFF4B382F), isLight = false),
    OBSIDIAN("Dark", "Gelap", Color(0xFF1A1112), isLight = false),
}

enum class AccentPreset(
    val labelEn: String,
    val labelId: String,
    val color: Color,
    val bright: Color,
    val glow: Color,
    val argb: Int,
) {
    BLUE("Blue", "Biru", LyriclyBlue, LyriclyBlueBright, Color(0xFF173152), 0xFF2F80ED.toInt()),
    SLATE_GRAY("Gray", "Abu", SlateGrayAccent, SlateGrayBright, Color(0xFF28303D), 0xFF64748B.toInt()),
    BROWN("Brown", "Coklat", WarmBrownAccent, WarmBrownBright, Color(0xFF3D2B22), 0xFF8D6E63.toInt()),
    WHITE("White", "Putih", PearlWhiteAccent, PearlWhiteBright, Color(0xFF2C3542), 0xFFE2E8F0.toInt()),
    CRIMSON("Crimson", "Merah", CrimsonPrimary, CrimsonBright, StudioGlowBg, 0xFFF21B24.toInt()),
    EMERALD("Spotify", "Spotify", SpotifyGreen, Color(0xFF4FF58A), Color(0xFF072614), 0xFF1ED760.toInt()),
    VIOLET("Violet", "Ungu", VioletAccent, Color(0xFFBA8CFF), Color(0xFF1B0A2E), 0xFF9B5CFF.toInt()),
    AMBER("Amber", "Amber", AmberAccent, Color(0xFFFFCA6B), Color(0xFF2B1805), 0xFFFFA726.toInt()),
    CYAN("Ice Cyan", "Biru Es", CyanAccent, Color(0xFF66E6FF), Color(0xFF052029), 0xFF00D4FF.toInt()),
}

enum class MusicSource(val displayName: String) {
    SPOTIFY("Spotify"),
    YOUTUBE_MUSIC("YouTube Music"),
    OFFLINE("Offline"),
    OTHER("Media"),
    PREVIEW("Preview"),
}

enum class OfflineRepeatMode {
    OFF,
    ALL,
    ONE,
}

@Immutable
data class OfflinePlaybackInfo(
    val activeTrackId: String? = null,
    val activePlaylistId: String? = null,
    val isPlaying: Boolean = false,
    val repeatMode: OfflineRepeatMode = OfflineRepeatMode.ALL,
    val shuffleEnabled: Boolean = false,
)

@Immutable
data class LyricWord(
    val text: String,
    val startMs: Long,
    val endMs: Long,
)

@Immutable
data class LyricLine(
    val startMs: Long,
    val text: String,
    val words: List<LyricWord>,
)

enum class LyricsLoadStatus {
    IDLE,
    LOADING,
    SYNCED_ONLINE,
    PLAIN_ONLINE,
    CUSTOM_SAVED,
    SAMPLE_PREVIEW,
    NOT_FOUND,
    OFFLINE,
}

@Immutable
data class LyricsSearchResult(
    val id: String,
    val title: String,
    val artist: String,
    val album: String = "",
    val durationMs: Long = 0L,
    val rawLrc: String,
    val isSynced: Boolean,
    val provider: String,
    val matchPct: Int = 0,
    val durationDiffSec: Int? = null,
)

@Immutable
data class LyricsState(
    val songKey: String = "",
    val lines: List<LyricLine> = emptyList(),
    val rawLrc: String = "",
    val status: LyricsLoadStatus = LyricsLoadStatus.IDLE,
    val provider: String = "",
)

@Immutable
data class MediaTrackInfo(
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0L,
    val positionMs: Long = 0L,
    val isPlaying: Boolean = false,
    val playbackSpeed: Float = 1f,
    val positionUpdateElapsedMs: Long = 0L,
    val source: MusicSource = MusicSource.OTHER,
    val packageName: String = "",
    val albumArt: Bitmap? = null,
    val offlineTrackId: String? = null,
) {
    val songKey: String
        get() = "${artist.trim().replace(Regex("\\s+"), " ").lowercase()}|${title.trim().replace(Regex("\\s+"), " ").lowercase()}"

    val isLiveSession: Boolean
        get() = source != MusicSource.PREVIEW
}

@Immutable
data class PermissionStatus(
    val hasOverlayPermission: Boolean = false,
    val hasNotificationListenerPermission: Boolean = false,
    val hasPostNotificationPermission: Boolean = true,
    val isListenerConnected: Boolean = false,
) {
    val allCoreGranted: Boolean
        get() = hasOverlayPermission && hasNotificationListenerPermission
}

@Immutable
data class OverlaySettings(
    val language: AppLanguage = AppLanguage.EN,
    val lyricsWindowEnabled: Boolean = false,
    val previewEnabled: Boolean = true,
    // Lyrics Animation & Timing
    val animationStyle: LyricAnimationStyle = LyricAnimationStyle.TORN_NOTES,
    val lyricColorMode: LyricColorMode = LyricColorMode.FOLLOW_ACCENT,
    val idleMotion: IdleMotionStyle = IdleMotionStyle.OFF,
    val driftMotion: DriftMotionStyle = DriftMotionStyle.OFF,
    val tornNotes60Fps: Boolean = true,
    val randomPosition: Boolean = false,
    val followBeat: Boolean = false,
    val wordByWord: Boolean = true,
    val singleWordOnly: Boolean = false,
    val typewriterEnabled: Boolean = false,
    val lyricsOffsetSec: Float = 0f,
    // Tilt 3D & Paper Shape
    val tiltYDeg: Float = -18f,
    val tiltXDeg: Float = 0f,
    val tiltZDeg: Float = 0f,
    val perspectivePct: Float = 100f,
    val paperSquashY: Float = 1.0f,
    val lyricsWidthPct: Float = 100f,
    val textAlign: LyricTextAlign = LyricTextAlign.CENTER,
    // Now Playing Overlay
    val nowPlayingLayout: NowPlayingLayout = NowPlayingLayout.VINYL,
    val flipHorizontal: Boolean = false,
    val showNowPlayingOverlay: Boolean = false,
    val clickThrough: Boolean = true,
    val noBox: Boolean = false,
    val alwaysOnTop: Boolean = true,
    val floatingShortcutEnabled: Boolean = true,
    val shortcutEdgeLeft: Boolean = false,
    val shortcutYFrac: Float = 0.44f,
    val overlayOpacity: Float = 0.88f,
    val overlayScale: Float = 1.0f,
    // Branding
    val backgroundPreset: AppBackgroundPreset = AppBackgroundPreset.OCEAN_BLUE,
    val accentPreset: AccentPreset = AccentPreset.BLUE,
    val fontStyle: LyricFontStyle = LyricFontStyle.MARKER_NOTE,
    val fontSizeSp: Float = 22f,
    val cornerRadiusDp: Float = 16f,
    val paperRoughness: Float = 0.72f,
    val showSourceBadge: Boolean = true,
    val showWatermark: Boolean = false,
    val watermarkText: String = "Lyricly",
    // Detection
    val detectSpotify: Boolean = true,
    val detectYouTubeMusic: Boolean = true,
    val detectOtherPlayers: Boolean = true,
    val autoFetchLyrics: Boolean = true,
    val autoConnectOverlay: Boolean = true,
    // Persisted Overlay Coordinates (legacy pixel offsets + responsive screen fractions)
    val lyricsOffsetX: Int = 0,
    val lyricsOffsetY: Int = -220,
    val lyricsXFrac: Float = 0.5f,
    val lyricsYFrac: Float = 0.16f,
    val nowPlayingOffsetX: Int = 0,
    val nowPlayingOffsetY: Int = 340,
    val nowPlayingXFrac: Float = 0.5f,
    val nowPlayingYFrac: Float = 0.84f,
) {
    fun withResetTilt(): OverlaySettings = copy(
        tiltYDeg = 0f,
        tiltXDeg = 0f,
        tiltZDeg = 0f,
        perspectivePct = 100f,
        paperSquashY = 1.0f,
        lyricsWidthPct = 100f,
    )

    fun withFlatPaperTopPreset(): OverlaySettings = copy(
        tiltXDeg = 46f,
        tiltYDeg = 0f,
        tiltZDeg = 0f,
        perspectivePct = 120f,
        paperSquashY = 0.62f,
        lyricsWidthPct = 115f,
        lyricsXFrac = 0.5f,
        lyricsYFrac = 0.09f,
        overlayScale = 0.88f,
    )

    fun withSlantedPaperPreset(): OverlaySettings = copy(
        tiltXDeg = 32f,
        tiltYDeg = -22f,
        tiltZDeg = -4f,
        perspectivePct = 115f,
        paperSquashY = 0.72f,
        lyricsWidthPct = 95f,
        overlayScale = 0.92f,
    )

    fun withGamingCornerPreset(): OverlaySettings = copy(
        tiltXDeg = 22f,
        tiltYDeg = -14f,
        tiltZDeg = 0f,
        perspectivePct = 105f,
        paperSquashY = 0.68f,
        lyricsWidthPct = 82f,
        lyricsXFrac = 0.74f,
        lyricsYFrac = 0.11f,
        overlayScale = 0.8f,
        overlayOpacity = 0.78f,
        clickThrough = true,
    )

    fun withResetNowPlaying(): OverlaySettings = copy(
        nowPlayingLayout = NowPlayingLayout.VINYL,
        flipHorizontal = false,
        clickThrough = true,
        noBox = false,
        alwaysOnTop = true,
        overlayOpacity = 0.88f,
        overlayScale = 1.0f,
    )
}
