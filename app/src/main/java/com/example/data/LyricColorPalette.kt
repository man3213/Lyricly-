package com.example.data

import kotlin.math.abs

enum class LyricMood {
    SAD,
    HAPPY,
    NIGHT,
    LOVE,
    ENERGY,
    CALM,
}

data class ResolvedLyricColors(
    val primaryInk: Int,
    val activeInk: Int,
    val secondaryInk: Int,
    val chipPalette: List<Int>,
    val useHorizontalGradient: Boolean,
    val mood: LyricMood = LyricMood.CALM,
)

/**
 * Zero-latency local lyric color & mood resolver powering all 10 LyricColorMode options.
 * Pure Kotlin (no Android framework dependency) so it stays fast and JVM unit-testable.
 */
object LyricColorPalette {

    private val sadWords = setOf(
        "sedih", "tangis", "airmata", "rindu", "pergi", "hilang", "luka", "sepi", "sendiri", "hujan", "kecewa", "patah", "sunyi",
        "sad", "cry", "tears", "miss", "gone", "lost", "pain", "hurt", "alone", "lonely", "rain", "broken", "sorry", "goodbye", "empty",
    )
    private val happyWords = setOf(
        "bahagia", "senang", "tawa", "senyum", "ceria", "menari", "pesta", "cerah", "pagi", "indah", "gembira", "bebas",
        "happy", "smile", "laugh", "joy", "dance", "party", "bright", "sunny", "morning", "free", "alive", "shine", "yay", "glad",
    )
    private val nightWords = setOf(
        "malam", "bulan", "bintang", "gelap", "mimpi", "tidur", "langit", "senja", "bayang", "tenang",
        "night", "moon", "star", "stars", "dark", "dream", "sleep", "midnight", "sky", "shadow", "silence", "ghost", "galaxy",
    )
    private val loveWords = setOf(
        "cinta", "sayang", "kasih", "rindu", "hati", "peluk", "ciuman", "kekasih", "manis", "abadi", "selamanya",
        "love", "heart", "baby", "darling", "kiss", "hold", "forever", "sweet", "hug", "dear", "yours", "soul",
    )
    private val energyWords = setOf(
        "lari", "terbang", "api", "panas", "keras", "gila", "bangkit", "lawan", "juara", "cepat", "ledak", "bara", "petir",
        "fire", "run", "jump", "burn", "wild", "fast", "fight", "power", "rise", "loud", "thunder", "boom", "energy", "go", "lit",
    )

    private val pastelList = listOf(0xFFFBCFE8.toInt(), 0xFFBAE6FD.toInt(), 0xFFBBF7D0.toInt(), 0xFFDDD6FE.toInt(), 0xFFFED7AA.toInt())
    private val sunsetList = listOf(0xFFFCD34D.toInt(), 0xFFFB923C.toInt(), 0xFFFB7185.toInt(), 0xFFFDE047.toInt(), 0xFFF43F5E.toInt())
    private val oceanList = listOf(0xFF22D3EE.toInt(), 0xFF60A5FA.toInt(), 0xFFA78BFA.toInt(), 0xFF2DD4BF.toInt(), 0xFF818CF8.toInt())
    private val retroList = listOf(0xFFFDE68A.toInt(), 0xFF86EFAC.toInt(), 0xFFFDBA74.toInt(), 0xFFE7E5E4.toInt(), 0xFFFDA4AF.toInt())
    private val wordShiftList = listOf(0xFF7DD3FC.toInt(), 0xFFF9A8D4.toInt(), 0xFFFCD34D.toInt(), 0xFF86EFAC.toInt(), 0xFFC4B5FD.toInt(), 0xFFFDBA74.toInt())

    private val tokenizeRegex = Regex("""[^a-zA-Z0-9]+""")

    fun detectMood(text: String): LyricMood {
        if (text.isBlank()) return LyricMood.CALM
        val tokens = text.lowercase().split(tokenizeRegex).filter { it.isNotEmpty() }
        var sad = 0; var happy = 0; var night = 0; var love = 0; var energy = 0
        for (tok in tokens) {
            when {
                tok in sadWords -> sad++
                tok in happyWords -> happy++
                tok in nightWords -> night++
                tok in loveWords -> love++
                tok in energyWords -> energy++
            }
        }
        val best = maxOf(sad, happy, night, love, energy)
        if (best == 0) return LyricMood.CALM
        return when (best) {
            love -> LyricMood.LOVE
            sad -> LyricMood.SAD
            happy -> LyricMood.HAPPY
            energy -> LyricMood.ENERGY
            else -> LyricMood.NIGHT
        }
    }

    fun resolve(
        mode: LyricColorMode,
        lineText: String,
        wordIdx: Int,
        accentArgb: Int,
    ): ResolvedLyricColors {
        val brightAccent = blendTowardWhite(accentArgb, 0.28f)
        val softAccent = blendTowardWhite(accentArgb, 0.56f)
        val safeIdx = abs(wordIdx)
        return when (mode) {
            LyricColorMode.CLASSIC_WHITE -> ResolvedLyricColors(
                primaryInk = 0xFFFFFFFF.toInt(),
                activeInk = 0xFFFFFFFF.toInt(),
                secondaryInk = 0xFFE2E8F0.toInt(),
                chipPalette = listOf(0xFFFFFFFF.toInt(), 0xFFF1F5F9.toInt(), 0xFFE2E8F0.toInt()),
                useHorizontalGradient = false,
            )
            LyricColorMode.MONO_CONTRAST -> ResolvedLyricColors(
                primaryInk = 0xFFF8FAFC.toInt(),
                activeInk = brightAccent,
                secondaryInk = softAccent,
                chipPalette = listOf(0xFFF8FAFC.toInt(), brightAccent, 0xFFE2E8F0.toInt()),
                useHorizontalGradient = false,
            )
            LyricColorMode.FOLLOW_ACCENT -> ResolvedLyricColors(
                primaryInk = softAccent,
                activeInk = brightAccent,
                secondaryInk = blendTowardWhite(shiftHueLite(accentArgb, 0.14f), 0.20f),
                chipPalette = listOf(brightAccent, softAccent, shiftHueLite(brightAccent, 0.08f)),
                useHorizontalGradient = false,
            )
            LyricColorMode.WORD_SHIFT -> {
                val active = wordShiftList[safeIdx % wordShiftList.size]
                val next = wordShiftList[(safeIdx + 2) % wordShiftList.size]
                ResolvedLyricColors(
                    primaryInk = 0xFFF8FAFC.toInt(),
                    activeInk = active,
                    secondaryInk = next,
                    chipPalette = wordShiftList,
                    useHorizontalGradient = false,
                )
            }
            LyricColorMode.HARMONIC_GRADIENT -> {
                val c1 = brightAccent
                val c2 = blendTowardWhite(shiftHueLite(accentArgb, 0.22f), 0.24f)
                ResolvedLyricColors(
                    primaryInk = c1,
                    activeInk = c2,
                    secondaryInk = c2,
                    chipPalette = listOf(c1, blendTowardWhite(c1, 0.4f), c2),
                    useHorizontalGradient = true,
                )
            }
            LyricColorMode.PASTEL_SOFT -> ResolvedLyricColors(
                primaryInk = pastelList[0],
                activeInk = pastelList[safeIdx % pastelList.size],
                secondaryInk = pastelList[1],
                chipPalette = pastelList,
                useHorizontalGradient = true,
            )
            LyricColorMode.SUNSET_WARM -> ResolvedLyricColors(
                primaryInk = sunsetList[0],
                activeInk = sunsetList[safeIdx % sunsetList.size],
                secondaryInk = sunsetList[2],
                chipPalette = sunsetList,
                useHorizontalGradient = true,
            )
            LyricColorMode.OCEAN_NEON -> ResolvedLyricColors(
                primaryInk = oceanList[0],
                activeInk = oceanList[safeIdx % oceanList.size],
                secondaryInk = oceanList[2],
                chipPalette = oceanList,
                useHorizontalGradient = true,
            )
            LyricColorMode.RETRO_CREAM -> ResolvedLyricColors(
                primaryInk = retroList[0],
                activeInk = retroList[safeIdx % retroList.size],
                secondaryInk = retroList[1],
                chipPalette = retroList,
                useHorizontalGradient = false,
            )
            LyricColorMode.MOOD_AUTO -> {
                val mood = detectMood(lineText)
                val (p, a, s, pal) = when (mood) {
                    LyricMood.SAD -> Quad(0xFF93C5FD.toInt(), 0xFF60A5FA.toInt(), 0xFFC4B5FD.toInt(), listOf(0xFF93C5FD.toInt(), 0xFFBAE6FD.toInt(), 0xFFC4B5FD.toInt()))
                    LyricMood.HAPPY -> Quad(0xFFFDE047.toInt(), 0xFFFBBF24.toInt(), 0xFFFB923C.toInt(), listOf(0xFFFDE047.toInt(), 0xFF86EFAC.toInt(), 0xFFFDBA74.toInt()))
                    LyricMood.NIGHT -> Quad(0xFFC4B5FD.toInt(), 0xFF818CF8.toInt(), 0xFF7DD3FC.toInt(), listOf(0xFFC4B5FD.toInt(), 0xFFA5B4FC.toInt(), 0xFF7DD3FC.toInt()))
                    LyricMood.LOVE -> Quad(0xFFF9A8D4.toInt(), 0xFFF472B6.toInt(), 0xFFFDA4AF.toInt(), listOf(0xFFFBCFE8.toInt(), 0xFFF9A8D4.toInt(), 0xFFFDA4AF.toInt()))
                    LyricMood.ENERGY -> Quad(0xFFFB7185.toInt(), 0xFFF97316.toInt(), 0xFFFACC15.toInt(), listOf(0xFFFB7185.toInt(), 0xFFFB923C.toInt(), 0xFFFDE047.toInt()))
                    LyricMood.CALM -> Quad(0xFFBAE6FD.toInt(), 0xFF99F6E4.toInt(), 0xFFE2E8F0.toInt(), listOf(0xFFE2E8F0.toInt(), 0xFFBAE6FD.toInt(), 0xFFBBF7D0.toInt()))
                }
                ResolvedLyricColors(
                    primaryInk = p,
                    activeInk = a,
                    secondaryInk = s,
                    chipPalette = pal,
                    useHorizontalGradient = mood != LyricMood.CALM,
                    mood = mood,
                )
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    fun blendTowardWhite(argb: Int, frac: Float): Int {
        val f = frac.coerceIn(0f, 1f)
        val r = ((argb shr 16) and 0xFF)
        val g = ((argb shr 8) and 0xFF)
        val b = (argb and 0xFF)
        val nr = (r + (255 - r) * f).toInt().coerceIn(0, 255)
        val ng = (g + (255 - g) * f).toInt().coerceIn(0, 255)
        val nb = (b + (255 - b) * f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    /** Lightweight RGB channel rotation producing clean harmonious analogous hues on pure JVM. */
    private fun shiftHueLite(argb: Int, amount: Float): Int {
        val r = ((argb shr 16) and 0xFF) / 255f
        val g = ((argb shr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        val t = (amount.coerceIn(0f, 1f) * 3f)
        val (nr, ng, nb) = when {
            t < 1f -> Triple(r * (1f - t) + b * t, g * (1f - t) + r * t, b * (1f - t) + g * t)
            else -> {
                val u = (t - 1f).coerceIn(0f, 1f)
                Triple(b * (1f - u) + g * u, r * (1f - u) + b * u, g * (1f - u) + r * u)
            }
        }
        return (0xFF shl 24) or
            (((nr * 255f).toInt().coerceIn(0, 255)) shl 16) or
            (((ng * 255f).toInt().coerceIn(0, 255)) shl 8) or
            ((nb * 255f).toInt().coerceIn(0, 255))
    }
}
