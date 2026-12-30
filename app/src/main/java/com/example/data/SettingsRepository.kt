package com.example.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class SettingsRepository private constructor(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<OverlaySettings> = _settings.asStateFlow()

    fun update(transform: (OverlaySettings) -> OverlaySettings) {
        val next = transform(_settings.value)
        _settings.value = next
        persist(next)
    }

    fun resetPositions() {
        update {
            it.copy(
                lyricsOffsetX = 0,
                lyricsOffsetY = -220,
                lyricsXFrac = 0.5f,
                lyricsYFrac = 0.16f,
                nowPlayingOffsetX = 0,
                nowPlayingOffsetY = 340,
                nowPlayingXFrac = 0.5f,
                nowPlayingYFrac = 0.84f,
            )
        }
    }

    private fun load(): OverlaySettings {
        return OverlaySettings(
            language = enumOrDefault(prefs.getString("language", null), AppLanguage.ID),
            lyricsWindowEnabled = prefs.getBoolean("lyricsWindowEnabled", false),
            previewEnabled = prefs.getBoolean("previewEnabled", true),
            animationStyle = when (val rawAnim = prefs.getString("animationStyle", null)) {
                "MARKER_TAG", "GRAFFITI_SPRAY", "STICKER_BOMB",
                "ELASTIC_SNAP", "BOUNCE_WAVE", "FLOAT_FADE" -> LyricAnimationStyle.DANCING_SCATTER
                "TORN_FIBER_BW", "KARAOKE_WIPE", "MINIMAL_UNDERLINE",
                "EDITORIAL_HIGHLIGHT", "FOCUS_BLUR_REVEAL", "RAINDROP_GLASS",
                "MIRROR_REFLECTION", "FLIP_CARD_3D", "CINEMA_SUBTITLE",
                "LIQUID_WAVE", "SPLIT_CURTAIN" -> LyricAnimationStyle.TORN_NOTES
                else -> enumOrDefault(rawAnim, LyricAnimationStyle.TORN_NOTES)
            },
            lyricColorMode = enumOrDefault(prefs.getString("lyricColorMode", null), LyricColorMode.FOLLOW_ACCENT),
            idleMotion = enumOrDefault(prefs.getString("idleMotion", null), IdleMotionStyle.OFF),
            driftMotion = enumOrDefault(prefs.getString("driftMotion", null), DriftMotionStyle.OFF),
            tornNotes60Fps = prefs.getBoolean("tornNotes60Fps", true),
            randomPosition = prefs.getBoolean("randomPosition", false),
            followBeat = prefs.getBoolean("followBeat", false),
            wordByWord = prefs.getBoolean("wordByWord", true),
            singleWordOnly = prefs.getBoolean("singleWordOnly", false),
            typewriterEnabled = prefs.getBoolean("typewriterEnabled", false),
            lyricsOffsetSec = prefs.getFloat("lyricsOffsetSec", 0f),
            tiltYDeg = prefs.getFloat("tiltYDeg", -18f),
            tiltXDeg = prefs.getFloat("tiltXDeg", 0f),
            tiltZDeg = prefs.getFloat("tiltZDeg", 0f),
            perspectivePct = prefs.getFloat("perspectivePct", 100f),
            paperSquashY = prefs.getFloat("paperSquashY", 1.0f),
            lyricsWidthPct = prefs.getFloat("lyricsWidthPct", 100f),
            textAlign = enumOrDefault(prefs.getString("textAlign", null), LyricTextAlign.CENTER),
            nowPlayingLayout = enumOrDefault(
                prefs.getString("nowPlayingLayout", null),
                NowPlayingLayout.VINYL,
            ),
            flipHorizontal = prefs.getBoolean("flipHorizontal", false),
            showNowPlayingOverlay = prefs.getBoolean("showNowPlayingOverlay", false),
            // Always start in safe pass-through mode so overlays never block game controls unintentionally.
            clickThrough = true,
            noBox = prefs.getBoolean("noBox", false),
            alwaysOnTop = prefs.getBoolean("alwaysOnTop", true),
            floatingShortcutEnabled = prefs.getBoolean("floatingShortcutEnabled", true),
            shortcutEdgeLeft = prefs.getBoolean("shortcutEdgeLeft", false),
            shortcutYFrac = prefs.getFloat("shortcutYFrac", 0.44f),
            overlayOpacity = prefs.getFloat("overlayOpacity", 0.88f),
            overlayScale = prefs.getFloat("overlayScale", 1.0f),
            backgroundPreset = enumOrDefault(
                prefs.getString("backgroundPreset", null),
                AppBackgroundPreset.OCEAN_BLUE,
            ),
            accentPreset = enumOrDefault(prefs.getString("accentPreset", null), AccentPreset.BLUE),
            fontStyle = enumOrDefault(prefs.getString("fontStyle", null), LyricFontStyle.MARKER_NOTE),
            fontSizeSp = prefs.getFloat("fontSizeSp", 22f),
            cornerRadiusDp = prefs.getFloat("cornerRadiusDp", 16f),
            paperRoughness = prefs.getFloat("paperRoughness", 0.72f),
            showSourceBadge = prefs.getBoolean("showSourceBadge", true),
            showWatermark = prefs.getBoolean("showWatermark", false),
            watermarkText = prefs.getString("watermarkText", "Lyricly") ?: "Lyricly",
            detectSpotify = prefs.getBoolean("detectSpotify", true),
            detectYouTubeMusic = prefs.getBoolean("detectYouTubeMusic", true),
            detectOtherPlayers = prefs.getBoolean("detectOtherPlayers", true),
            autoFetchLyrics = prefs.getBoolean("autoFetchLyrics", true),
            autoConnectOverlay = prefs.getBoolean("autoConnectOverlay", true),
            lyricsOffsetX = prefs.getInt("lyricsOffsetX", 0),
            lyricsOffsetY = prefs.getInt("lyricsOffsetY", -220),
            lyricsXFrac = prefs.getFloat("lyricsXFrac", 0.5f),
            lyricsYFrac = prefs.getFloat("lyricsYFrac", 0.16f),
            nowPlayingOffsetX = prefs.getInt("nowPlayingOffsetX", 0),
            nowPlayingOffsetY = prefs.getInt("nowPlayingOffsetY", 340),
            nowPlayingXFrac = prefs.getFloat("nowPlayingXFrac", 0.5f),
            nowPlayingYFrac = prefs.getFloat("nowPlayingYFrac", 0.84f),
        )
    }

    private fun persist(s: OverlaySettings) {
        prefs.edit()
            .putString("language", s.language.name)
            .putBoolean("lyricsWindowEnabled", s.lyricsWindowEnabled)
            .putBoolean("previewEnabled", s.previewEnabled)
            .putString("animationStyle", s.animationStyle.name)
            .putString("lyricColorMode", s.lyricColorMode.name)
            .putString("idleMotion", s.idleMotion.name)
            .putString("driftMotion", s.driftMotion.name)
            .putBoolean("tornNotes60Fps", s.tornNotes60Fps)
            .putBoolean("randomPosition", s.randomPosition)
            .putBoolean("followBeat", s.followBeat)
            .putBoolean("wordByWord", s.wordByWord)
            .putBoolean("singleWordOnly", s.singleWordOnly)
            .putBoolean("typewriterEnabled", s.typewriterEnabled)
            .putFloat("lyricsOffsetSec", s.lyricsOffsetSec)
            .putFloat("tiltYDeg", s.tiltYDeg)
            .putFloat("tiltXDeg", s.tiltXDeg)
            .putFloat("tiltZDeg", s.tiltZDeg)
            .putFloat("perspectivePct", s.perspectivePct)
            .putFloat("paperSquashY", s.paperSquashY)
            .putFloat("lyricsWidthPct", s.lyricsWidthPct)
            .putString("textAlign", s.textAlign.name)
            .putString("nowPlayingLayout", s.nowPlayingLayout.name)
            .putBoolean("flipHorizontal", s.flipHorizontal)
            .putBoolean("showNowPlayingOverlay", s.showNowPlayingOverlay)
            .putBoolean("noBox", s.noBox)
            .putBoolean("alwaysOnTop", s.alwaysOnTop)
            .putBoolean("floatingShortcutEnabled", s.floatingShortcutEnabled)
            .putBoolean("shortcutEdgeLeft", s.shortcutEdgeLeft)
            .putFloat("shortcutYFrac", s.shortcutYFrac)
            .putFloat("overlayOpacity", s.overlayOpacity)
            .putFloat("overlayScale", s.overlayScale)
            .putString("backgroundPreset", s.backgroundPreset.name)
            .putString("accentPreset", s.accentPreset.name)
            .putString("fontStyle", s.fontStyle.name)
            .putFloat("fontSizeSp", s.fontSizeSp)
            .putFloat("cornerRadiusDp", s.cornerRadiusDp)
            .putFloat("paperRoughness", s.paperRoughness)
            .putBoolean("showSourceBadge", s.showSourceBadge)
            .putBoolean("showWatermark", s.showWatermark)
            .putString("watermarkText", s.watermarkText)
            .putBoolean("detectSpotify", s.detectSpotify)
            .putBoolean("detectYouTubeMusic", s.detectYouTubeMusic)
            .putBoolean("detectOtherPlayers", s.detectOtherPlayers)
            .putBoolean("autoFetchLyrics", s.autoFetchLyrics)
            .putBoolean("autoConnectOverlay", s.autoConnectOverlay)
            .putInt("lyricsOffsetX", s.lyricsOffsetX)
            .putInt("lyricsOffsetY", s.lyricsOffsetY)
            .putFloat("lyricsXFrac", s.lyricsXFrac)
            .putFloat("lyricsYFrac", s.lyricsYFrac)
            .putInt("nowPlayingOffsetX", s.nowPlayingOffsetX)
            .putInt("nowPlayingOffsetY", s.nowPlayingOffsetY)
            .putFloat("nowPlayingXFrac", s.nowPlayingXFrac)
            .putFloat("nowPlayingYFrac", s.nowPlayingYFrac)
            .apply()
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String?, fallback: T): T {
        return raw?.let { name -> enumValues<T>().firstOrNull { it.name == name } } ?: fallback
    }

    companion object {
        private const val PREFS_NAME = "lyricly_studio_prefs"

        @Volatile
        private var INSTANCE: SettingsRepository? = null

        fun getInstance(context: Context): SettingsRepository {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: SettingsRepository(context).also { INSTANCE = it }
            }
        }
    }
}
