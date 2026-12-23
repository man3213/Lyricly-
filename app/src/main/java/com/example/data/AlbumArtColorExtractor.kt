package com.example.data

import android.graphics.Bitmap
import android.graphics.Color
import android.util.LruCache
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Ultra-lightweight, zero-dependency dominant/vibrant color extractor for album artwork.
 * Samples a compact grid directly on small in-memory bitmaps and caches by songKey so
 * per-frame overlay rendering does zero extra work.
 */
object AlbumArtColorExtractor {

    private const val MAX_GRID = 18
    private val cache = LruCache<String, Int>(20)

    fun extractTintArgb(track: MediaTrackInfo?): Int? {
        if (track == null) return null
        val bitmap = track.albumArt?.takeIf { !it.isRecycled && it.width > 0 && it.height > 0 } ?: return null
        val cacheKey = "${track.songKey}#${bitmap.generationId}"
        cache.get(cacheKey)?.let { cached ->
            return if (cached == 0) null else cached
        }

        val extracted = runCatching {
            val safeBitmap = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O &&
                bitmap.config == Bitmap.Config.HARDWARE
            ) {
                bitmap.copy(Bitmap.Config.ARGB_8888, false) ?: return@runCatching null
            } else {
                bitmap
            }
            val pixels = sampleGrid(safeBitmap)
            if (safeBitmap !== bitmap && !safeBitmap.isRecycled) {
                safeBitmap.recycle()
            }
            scoreAndSelectVibrantColor(pixels)
        }.getOrNull()

        cache.put(cacheKey, extracted ?: 0)
        return extracted
    }

    fun clearCache() {
        cache.evictAll()
    }

    private fun sampleGrid(bitmap: Bitmap): IntArray {
        val w = bitmap.width
        val h = bitmap.height
        val cols = min(MAX_GRID, w)
        val rows = min(MAX_GRID, h)
        val out = IntArray(cols * rows)
        var idx = 0
        for (ry in 0 until rows) {
            val y = ((ry + 0.5f) * h / rows).toInt().coerceIn(0, h - 1)
            for (rx in 0 until cols) {
                val x = ((rx + 0.5f) * w / cols).toInt().coerceIn(0, w - 1)
                out[idx++] = bitmap.getPixel(x, y)
            }
        }
        return out
    }

    /**
     * Pure JVM-testable HSV bucket scoring that selects the richest readable accent color
     * while avoiding pure black, pure white, and muddy gray backgrounds.
     */
    fun scoreAndSelectVibrantColor(pixels: IntArray): Int? {
        if (pixels.isEmpty()) return null
        val bucketCount = 12 // 30-degree hue buckets
        val bucketWeight = FloatArray(bucketCount)
        val bucketR = FloatArray(bucketCount)
        val bucketG = FloatArray(bucketCount)
        val bucketB = FloatArray(bucketCount)

        var fallbackR = 0f
        var fallbackG = 0f
        var fallbackB = 0f
        var fallbackW = 0f

        for (px in pixels) {
            val a = (px ushr 24) and 0xFF
            if (a < 180) continue
            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            val rf = r / 255f
            val gf = g / 255f
            val bf = b / 255f
            val cMax = max(rf, max(gf, bf))
            val cMin = min(rf, min(gf, bf))
            val delta = cMax - cMin
            val sat = if (cMax <= 0.001f) 0f else delta / cMax
            val lum = 0.2126f * rf + 0.7152f * gf + 0.0722f * bf

            // Skip extreme blacks and blown-out whites
            if (lum < 0.08f || lum > 0.94f) continue

            // Keep weighted average fallback in case album cover is monochromatic
            val midBonus = 1f - abs(lum - 0.5f) * 1.4f
            val baseW = midBonus.coerceAtLeast(0.1f)
            fallbackR += r * baseW
            fallbackG += g * baseW
            fallbackB += b * baseW
            fallbackW += baseW

            if (sat < 0.16f || delta < 0.06f) continue

            val hueDeg = when {
                cMax == rf -> ((gf - bf) / delta).mod(6f) * 60f
                cMax == gf -> (((bf - rf) / delta) + 2f) * 60f
                else -> (((rf - gf) / delta) + 4f) * 60f
            }
            val bucket = ((hueDeg / 30f).toInt()).coerceIn(0, bucketCount - 1)
            val vibWeight = (sat * sat * 2.4f + 0.25f) * (0.55f + 0.45f * midBonus.coerceAtLeast(0f))
            bucketWeight[bucket] += vibWeight
            bucketR[bucket] += r * vibWeight
            bucketG[bucket] += g * vibWeight
            bucketB[bucket] += b * vibWeight
        }

        var bestBucket = -1
        var bestWeight = 0f
        for (i in 0 until bucketCount) {
            if (bucketWeight[i] > bestWeight) {
                bestWeight = bucketWeight[i]
                bestBucket = i
            }
        }

        val (rawR, rawG, rawB) = if (bestBucket >= 0 && bestWeight > 0.1f) {
            Triple(
                bucketR[bestBucket] / bestWeight,
                bucketG[bestBucket] / bestWeight,
                bucketB[bestBucket] / bestWeight,
            )
        } else if (fallbackW > 0.1f) {
            Triple(fallbackR / fallbackW, fallbackG / fallbackW, fallbackB / fallbackW)
        } else {
            return null
        }

        return normalizeReadableAccent(rawR, rawG, rawB)
    }

    /** Ensures the extracted accent stays crisp and readable on dark overlay surfaces. */
    private fun normalizeReadableAccent(r: Float, g: Float, b: Float): Int {
        var ri = r.coerceIn(0f, 255f)
        var gi = g.coerceIn(0f, 255f)
        var bi = b.coerceIn(0f, 255f)
        val lum = (0.2126f * ri + 0.7152f * gi + 0.0722f * bi) / 255f
        if (lum < 0.36f) {
            val lift = ((0.44f - lum) / (1f - lum)).coerceIn(0f, 0.55f)
            ri += (255f - ri) * lift
            gi += (255f - gi) * lift
            bi += (255f - bi) * lift
        } else if (lum > 0.86f) {
            val darken = 0.78f
            ri *= darken
            gi *= darken
            bi *= darken
        }
        return (0xFF shl 24) or
            ((ri.toInt().coerceIn(0, 255)) shl 16) or
            ((gi.toInt().coerceIn(0, 255)) shl 8) or
            bi.toInt().coerceIn(0, 255)
    }

    fun deriveBrightArgb(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val nr = (r + (255 - r) * 0.36f).toInt().coerceIn(0, 255)
        val ng = (g + (255 - g) * 0.36f).toInt().coerceIn(0, 255)
        val nb = (b + (255 - b) * 0.36f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
    }

    fun deriveGlowArgb(argb: Int): Int {
        val r = (argb ushr 16) and 0xFF
        val g = (argb ushr 8) and 0xFF
        val b = argb and 0xFF
        val nr = (r * 0.24f + 12f).toInt().coerceIn(0, 255)
        val ng = (g * 0.24f + 16f).toInt().coerceIn(0, 255)
        val nb = (b * 0.24f + 26f).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (nr shl 16) or (ng shl 8) or nb
    }
}
