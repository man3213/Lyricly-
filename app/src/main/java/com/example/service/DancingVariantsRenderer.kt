package com.example.service

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.LyricAnimationStyle
import com.example.data.LyricLine
import com.example.data.LyricTextAlign
import com.example.data.LyricWord
import com.example.data.ResolvedLyricColors
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.random.Random

/**
 * Pure GPU-vector renderer for all 11 free-dancing ("Menari Bebas") scatter variants.
 * Shares the same non-overlapping, frame-clamped lane layout so words dance gracefully
 * without ever colliding or leaving the overlay bounds. Zero offscreen bitmaps.
 */
class DancingVariantsRenderer {

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val shadowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val decoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val rect = RectF()
    private val path = Path()

    fun supports(style: LyricAnimationStyle): Boolean = when (style) {
        LyricAnimationStyle.POLAROID_SCATTER,
        LyricAnimationStyle.MAGAZINE_CUTOUT,
        LyricAnimationStyle.NEON_STICKER_DANCE,
        LyricAnimationStyle.CHALKBOARD_DANCE,
        LyricAnimationStyle.WATERCOLOR_SPLASH,
        LyricAnimationStyle.RETRO_TAPE_LABELS,
        LyricAnimationStyle.PASTEL_CLOUD_CHIPS,
        LyricAnimationStyle.STARDUST_NIGHT,
        LyricAnimationStyle.ORIGAMI_FOLD,
        LyricAnimationStyle.BOTANICAL_LEAF,
        LyricAnimationStyle.CYBER_GLITCH_DANCE -> true
        else -> false
    }

    fun hasAmbientBackdrop(style: LyricAnimationStyle): Boolean =
        style == LyricAnimationStyle.STARDUST_NIGHT ||
            style == LyricAnimationStyle.BOTANICAL_LEAF ||
            style == LyricAnimationStyle.PASTEL_CLOUD_CHIPS ||
            style == LyricAnimationStyle.WATERCOLOR_SPLASH

    fun draw(
        style: LyricAnimationStyle,
        canvas: Canvas,
        line: LyricLine,
        words: List<LyricWord>,
        activeWordIdx: Int,
        wordEnterFrac: Float,
        textPaint: Paint,
        resolvedColors: ResolvedLyricColors,
        baseAlpha: Int,
        singleWordOnly: Boolean,
        viewW: Float,
        viewH: Float,
        cx: Float,
        cy: Float,
        maxContentW: Float,
        density: Float,
        elapsedSec: Float,
        align: LyricTextAlign,
    ): Float {
        if (words.isEmpty()) return cy
        val baseSize = textPaint.textSize
        textPaint.textAlign = Paint.Align.CENTER

        val frameLeft = (cx - maxContentW / 2f).coerceAtLeast(8f * density)
        val frameRight = (cx + maxContentW / 2f).coerceAtMost(viewW - 8f * density)
        val frameTop = (viewH * 0.10f).coerceAtLeast(10f * density)
        val frameBottom = (viewH * 0.90f).coerceAtMost(viewH - 10f * density)
        val frameW = (frameRight - frameLeft).coerceAtLeast(80f * density)
        val frameH = (frameBottom - frameTop).coerceAtLeast(60f * density)

        // Subtle living ambient backdrops for selected atmospheric scatter styles
        drawBackdrop(style, canvas, frameLeft, frameTop, frameRight, frameBottom, resolvedColors, baseAlpha, density, elapsedSec)

        // Show up to 5 recent dancing words (or 1 word exclusively in singleWordOnly mode)
        val startIdx: Int
        val endIdx: Int
        if (singleWordOnly) {
            startIdx = activeWordIdx.coerceIn(0, words.lastIndex)
            endIdx = startIdx
        } else {
            val maxVisible = if (words.size <= 4) words.size else 5
            endIdx = activeWordIdx.coerceIn(0, words.lastIndex)
            startIdx = (endIdx - maxVisible + 1).coerceAtLeast(0)
        }
        val visibleCount = (endIdx - startIdx + 1).coerceAtLeast(1)
        val laneStep = (frameH / visibleCount.toFloat()).coerceAtLeast(28f * density)

        val padX = when (style) {
            LyricAnimationStyle.POLAROID_SCATTER -> 13f * density
            LyricAnimationStyle.PASTEL_CLOUD_CHIPS -> 16f * density
            LyricAnimationStyle.ORIGAMI_FOLD -> 14f * density
            else -> 12f * density
        }
        val padY = when (style) {
            LyricAnimationStyle.POLAROID_SCATTER -> 9f * density
            else -> 6.5f * density
        }

        var maxBottom = cy
        for (idx in startIdx..endIdx) {
            val w = words[idx]
            val slot = idx - startIdx
            val isCurrent = idx == activeWordIdx
            val age = endIdx - idx
            val wordAlpha = when {
                singleWordOnly -> baseAlpha
                isCurrent -> baseAlpha
                age == 1 -> (baseAlpha * 0.90f).toInt()
                else -> (baseAlpha * 0.78f).toInt()
            }
            val sizeScale = if (singleWordOnly) 1.18f else if (isCurrent) 1.07f else (0.89f - (age - 1) * 0.045f).coerceAtLeast(0.76f)
            textPaint.textSize = (baseSize * sizeScale).coerceIn(12f * density, viewH * 0.34f)
            val fm = textPaint.fontMetrics
            val textW = textPaint.measureText(w.text)
            val extraBottom = if (style == LyricAnimationStyle.POLAROID_SCATTER) 10f * density else 0f
            val chipW = (textW + padX * 2f).coerceAtMost(frameW * 0.92f)
            val chipH = ((fm.descent - fm.ascent) + padY * 1.8f + extraBottom)
                .coerceAtMost(laneStep * 0.94f)
                .coerceAtLeast(26f * density)

            val rng = Random((line.startMs.toInt() * 37) + idx * 71)
            val laneCy = if (singleWordOnly) cy else frameTop + laneStep * (slot + 0.5f)
            val baseRot = when (style) {
                LyricAnimationStyle.POLAROID_SCATTER -> rng.nextFloat() * 14f - 7f
                LyricAnimationStyle.MAGAZINE_CUTOUT -> rng.nextFloat() * 12f - 6f
                LyricAnimationStyle.RETRO_TAPE_LABELS -> rng.nextFloat() * 9f - 4.5f
                LyricAnimationStyle.CYBER_GLITCH_DANCE -> rng.nextFloat() * 5f - 2.5f
                LyricAnimationStyle.PASTEL_CLOUD_CHIPS -> rng.nextFloat() * 4f - 2f
                else -> rng.nextFloat() * 9f - 4.5f
            }
            val baseXFrac = if (singleWordOnly) {
                0.5f
            } else {
                when (align) {
                    LyricTextAlign.LEFT -> if (slot % 2 == 0) 0.14f else 0.42f
                    LyricTextAlign.RIGHT -> if (slot % 2 == 0) 0.86f else 0.58f
                    LyricTextAlign.CENTER -> when (slot % 3) {
                        0 -> 0.25f + rng.nextFloat() * 0.15f
                        1 -> 0.57f + rng.nextFloat() * 0.16f
                        else -> 0.40f + rng.nextFloat() * 0.18f
                    }
                }
            }
            val minX = frameLeft + chipW / 2f + 2f * density
            val maxX = (frameRight - chipW / 2f - 2f * density).coerceAtLeast(minX)
            val driftX = sin(elapsedSec * 2.0f + idx * 1.4f) * (if (singleWordOnly) 3f else 5.5f) * density
            val bobY = sin(elapsedSec * 3.1f + idx * 1.1f) * (if (isCurrent) 3.8f else 1.8f) * density
            val px = (minX + (maxX - minX) * baseXFrac + driftX).coerceIn(minX, maxX)
            val py = (laneCy + bobY).coerceIn(frameTop + chipH / 2f, (frameBottom - chipH / 2f).coerceAtLeast(frameTop + chipH / 2f))

            val enterEase = if (isCurrent) easeOutBackSoft(wordEnterFrac) else 1f
            val alpha = if (isCurrent) (wordAlpha * wordEnterFrac.coerceIn(0.32f, 1f)).toInt() else wordAlpha
            val paletteColor = resolvedColors.chipPalette[idx % resolvedColors.chipPalette.size]
            val inkColor = if (isCurrent) resolvedColors.activeInk else resolvedColors.primaryInk

            canvas.save()
            canvas.translate(px, py + if (isCurrent) (1f - enterEase) * 5f * density else 0f)
            canvas.rotate(baseRot + sin(elapsedSec * 1.9f + idx) * 1.8f)
            val sc = if (isCurrent) 0.86f + 0.14f * enterEase else 1f
            canvas.scale(sc, sc)

            drawChipBody(
                style = style,
                canvas = canvas,
                text = w.text,
                textPaint = textPaint,
                w = chipW,
                h = chipH,
                alpha = alpha,
                wordIdx = idx,
                seed = (line.startMs.toInt() * 19) + idx * 97,
                density = density,
                paletteColor = paletteColor,
                inkColor = inkColor,
                secondaryInk = resolvedColors.secondaryInk,
                isCurrent = isCurrent,
                enterFrac = wordEnterFrac,
                elapsedSec = elapsedSec,
            )
            canvas.restore()

            val b = py + chipH / 2f
            if (b > maxBottom) maxBottom = b
        }
        textPaint.textSize = baseSize
        return maxBottom.coerceAtMost(frameBottom)
    }

    private fun drawBackdrop(
        style: LyricAnimationStyle,
        canvas: Canvas,
        left: Float,
        top: Float,
        right: Float,
        bottom: Float,
        colors: ResolvedLyricColors,
        baseAlpha: Int,
        density: Float,
        elapsedSec: Float,
    ) {
        val w = right - left
        val h = bottom - top
        when (style) {
            LyricAnimationStyle.STARDUST_NIGHT -> {
                for (i in 0 until 12) {
                    val twinkle = 0.25f + 0.75f * ((sin(elapsedSec * (2.2f + (i % 4) * 0.6f) + i * 1.7f) + 1f) * 0.5f)
                    val sx = left + w * ((i * 0.618f + 0.09f) % 1f)
                    val sy = top + h * ((i * 0.371f + 0.12f) % 1f)
                    val sr = (1.3f + (i % 3) * 0.9f) * density
                    decoPaint.color = withAlpha(colors.chipPalette[i % colors.chipPalette.size], (baseAlpha * 0.58f * twinkle).toInt())
                    canvas.drawCircle(sx, sy, sr, decoPaint)
                }
            }
            LyricAnimationStyle.BOTANICAL_LEAF -> {
                for (i in 0 until 6) {
                    val phase = (elapsedSec * (0.14f + (i % 3) * 0.04f) + i * 0.27f) % 1f
                    val lx = left + w * ((i * 0.43f + phase * 0.35f) % 1f) + sin(elapsedSec * 1.3f + i) * 10f * density
                    val ly = top + phase * h
                    val a = (baseAlpha * 0.45f * sin(phase * PI.toFloat())).toInt().coerceIn(0, 255)
                    drawMiniLeaf(canvas, lx, ly, (5.5f + (i % 2) * 2.2f) * density, elapsedSec * 28f + i * 55f, a)
                }
            }
            LyricAnimationStyle.PASTEL_CLOUD_CHIPS -> {
                for (i in 0 until 3) {
                    val drift = sin(elapsedSec * (0.5f + i * 0.18f) + i * 2f) * 12f * density
                    val cx = left + w * (0.20f + i * 0.30f) + drift
                    val cy = top + h * (0.25f + (i % 2) * 0.48f)
                    decoPaint.color = withAlpha(0xFFFFFFFF.toInt(), (baseAlpha * 0.10f).toInt())
                    canvas.drawCircle(cx, cy, 16f * density, decoPaint)
                    canvas.drawCircle(cx + 12f * density, cy + 3f * density, 12f * density, decoPaint)
                    canvas.drawCircle(cx - 12f * density, cy + 4f * density, 11f * density, decoPaint)
                }
            }
            LyricAnimationStyle.WATERCOLOR_SPLASH -> {
                for (i in 0 until 3) {
                    val cx = left + w * (0.22f + i * 0.28f) + sin(elapsedSec * 0.6f + i) * 8f * density
                    val cy = top + h * (0.34f + (i % 2) * 0.32f)
                    decoPaint.color = withAlpha(colors.chipPalette[i % colors.chipPalette.size], (baseAlpha * 0.14f).toInt())
                    canvas.drawOval(cx - 32f * density, cy - 18f * density, cx + 32f * density, cy + 18f * density, decoPaint)
                }
            }
            else -> Unit
        }
    }

    private fun drawChipBody(
        style: LyricAnimationStyle,
        canvas: Canvas,
        text: String,
        textPaint: Paint,
        w: Float,
        h: Float,
        alpha: Int,
        wordIdx: Int,
        seed: Int,
        density: Float,
        paletteColor: Int,
        inkColor: Int,
        secondaryInk: Int,
        isCurrent: Boolean,
        enterFrac: Float,
        elapsedSec: Float,
    ) {
        val fm = textPaint.fontMetrics
        val baseline = -(fm.ascent + fm.descent) / 2f

        when (style) {
            LyricAnimationStyle.POLAROID_SCATTER -> {
                val frameShift = -3.5f * density
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                // Soft card shadow
                shadowPaint.color = Color.argb((alpha * 0.42f).toInt(), 0, 0, 0)
                canvas.drawRoundRect(rect.left + 2f * density, rect.top + 3.5f * density, rect.right + 2f * density, rect.bottom + 4.5f * density, 4f * density, 4f * density, shadowPaint)
                // Off-white polaroid border
                bgPaint.color = Color.argb((alpha * 0.96f).toInt(), 250, 249, 245)
                canvas.drawRoundRect(rect, 4f * density, 4f * density, bgPaint)
                // Inner photo tint window
                val inner = RectF(rect.left + 4.5f * density, rect.top + 4.5f * density, rect.right - 4.5f * density, rect.bottom - 10.5f * density)
                bgPaint.color = withAlpha(blendTowardDark(paletteColor, 0.72f), (alpha * 0.96f).toInt())
                canvas.drawRect(inner, bgPaint)
                textPaint.color = withAlpha(if (isCurrent) blendTowardWhite(paletteColor, 0.55f) else Color.WHITE, alpha)
                canvas.drawText(text, 0f, baseline + frameShift, textPaint)
            }

            LyricAnimationStyle.MAGAZINE_CUTOUT -> {
                val alt = (wordIdx and 1) == 0
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                // Crisp offset editorial shadow
                shadowPaint.color = Color.argb((alpha * 0.72f).toInt(), 10, 12, 18)
                canvas.drawRect(rect.left + 3f * density, rect.top + 3f * density, rect.right + 3f * density, rect.bottom + 3f * density, shadowPaint)
                val fill = if (alt) paletteColor else Color.rgb(248, 246, 240)
                bgPaint.color = withAlpha(fill, (alpha * 0.96f).toInt())
                canvas.drawRect(rect, bgPaint)
                textPaint.color = withAlpha(if (alt && luminanceLite(paletteColor) < 0.55f) Color.WHITE else Color.rgb(18, 20, 26), alpha)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.NEON_STICKER_DANCE -> {
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                val r = 10f * density
                bgPaint.color = Color.argb((alpha * 0.56f).toInt(), 10, 12, 22)
                canvas.drawRoundRect(rect, r, r, bgPaint)
                // Outer soft neon halo
                strokePaint.strokeWidth = (if (isCurrent) 4.2f else 2.6f) * density
                strokePaint.color = withAlpha(paletteColor, (alpha * (if (isCurrent) 0.44f else 0.24f)).toInt())
                canvas.drawRoundRect(rect, r, r, strokePaint)
                // Crisp inner neon filament
                strokePaint.strokeWidth = (if (isCurrent) 1.7f else 1.2f) * density
                strokePaint.color = withAlpha(blendTowardWhite(paletteColor, 0.35f), alpha)
                canvas.drawRoundRect(rect, r, r, strokePaint)
                textPaint.color = withAlpha(blendTowardWhite(inkColor, if (isCurrent) 0.2f else 0.45f), alpha)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.CHALKBOARD_DANCE -> {
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                bgPaint.color = Color.argb((alpha * 0.72f).toInt(), 28, 36, 33)
                canvas.drawRoundRect(rect, 8f * density, 8f * density, bgPaint)
                strokePaint.strokeWidth = 1f * density
                strokePaint.color = Color.argb((alpha * 0.34f).toInt(), 240, 244, 238)
                canvas.drawRoundRect(rect, 8f * density, 8f * density, strokePaint)
                // Dusty chalk text
                textPaint.color = withAlpha(blendTowardWhite(inkColor, 0.45f), alpha)
                canvas.drawText(text, 0f, baseline, textPaint)
                // Underline accent chalk stroke under active word
                if (isCurrent) {
                    val ulY = h / 2f - 4.5f * density
                    strokePaint.strokeWidth = 1.8f * density
                    strokePaint.color = withAlpha(paletteColor, (alpha * 0.88f).toInt())
                    canvas.drawLine(-w * 0.36f, ulY, w * 0.36f, ulY - 1.2f * density, strokePaint)
                }
            }

            LyricAnimationStyle.WATERCOLOR_SPLASH -> {
                // Soft overlapping organic watercolor blobs behind word
                decoPaint.color = withAlpha(paletteColor, (alpha * (if (isCurrent) 0.72f else 0.48f)).toInt())
                canvas.drawOval(-w * 0.50f, -h * 0.44f, w * 0.42f, h * 0.46f, decoPaint)
                decoPaint.color = withAlpha(secondaryInk, (alpha * (if (isCurrent) 0.52f else 0.30f)).toInt())
                canvas.drawOval(-w * 0.36f, -h * 0.50f, w * 0.52f, h * 0.36f, decoPaint)
                drawSoftShadow(canvas, text, baseline, textPaint, (alpha * 0.55f).toInt(), density)
                textPaint.color = Color.argb(alpha, 255, 255, 255)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.RETRO_TAPE_LABELS -> {
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                bgPaint.color = Color.argb((alpha * 0.94f).toInt(), 245, 236, 214)
                canvas.drawRoundRect(rect, 3f * density, 3f * density, bgPaint)
                // Vintage top color stripe across tape label
                bgPaint.color = withAlpha(paletteColor, (alpha * 0.95f).toInt())
                canvas.drawRect(rect.left, rect.top, rect.right, rect.top + 6.5f * density, bgPaint)
                // Bottom subtle stripe
                bgPaint.color = withAlpha(secondaryInk, (alpha * 0.70f).toInt())
                canvas.drawRect(rect.left, rect.bottom - 3f * density, rect.right, rect.bottom, bgPaint)
                textPaint.color = Color.argb(alpha, 34, 28, 24)
                canvas.drawText(text, 0f, baseline + 1.5f * density, textPaint)
            }

            LyricAnimationStyle.PASTEL_CLOUD_CHIPS -> {
                val r = h / 2f
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                shadowPaint.color = Color.argb((alpha * 0.22f).toInt(), 0, 0, 0)
                canvas.drawRoundRect(rect.left, rect.top + 2.5f * density, rect.right, rect.bottom + 3.5f * density, r, r, shadowPaint)
                bgPaint.color = withAlpha(blendTowardWhite(paletteColor, 0.52f), (alpha * 0.92f).toInt())
                canvas.drawRoundRect(rect, r, r, bgPaint)
                strokePaint.strokeWidth = 1.1f * density
                strokePaint.color = Color.argb((alpha * 0.75f).toInt(), 255, 255, 255)
                canvas.drawRoundRect(rect, r, r, strokePaint)
                textPaint.color = Color.argb(alpha, 30, 34, 48)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.STARDUST_NIGHT -> {
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                bgPaint.shader = LinearGradient(
                    -w / 2f, -h / 2f, w / 2f, h / 2f,
                    intArrayOf(
                        Color.argb((alpha * 0.78f).toInt(), 20, 20, 44),
                        Color.argb((alpha * 0.68f).toInt(), 32, 26, 62),
                    ),
                    null,
                    Shader.TileMode.CLAMP,
                )
                canvas.drawRoundRect(rect, 12f * density, 12f * density, bgPaint)
                bgPaint.shader = null
                strokePaint.strokeWidth = 1.1f * density
                strokePaint.color = withAlpha(paletteColor, (alpha * (if (isCurrent) 0.85f else 0.42f)).toInt())
                canvas.drawRoundRect(rect, 12f * density, 12f * density, strokePaint)
                // Tiny sparkle star perched on top corner of active word
                if (isCurrent) {
                    val twinkle = 0.7f + 0.3f * sin(elapsedSec * 7f + wordIdx)
                    decoPaint.color = withAlpha(0xFFFDE68A.toInt(), (alpha * twinkle).toInt())
                    canvas.drawCircle(w / 2f - 4f * density, -h / 2f + 2f * density, 2.5f * density, decoPaint)
                }
                textPaint.color = withAlpha(inkColor, alpha)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.ORIGAMI_FOLD -> {
                val cut = 7.5f * density
                path.reset()
                path.moveTo(-w / 2f + cut, -h / 2f)
                path.lineTo(w / 2f, -h / 2f)
                path.lineTo(w / 2f - cut, h / 2f)
                path.lineTo(-w / 2f, h / 2f)
                path.close()
                // Crisp paper shadow
                canvas.save()
                canvas.translate(2.5f * density, 3f * density)
                shadowPaint.color = Color.argb((alpha * 0.45f).toInt(), 0, 0, 0)
                canvas.drawPath(path, shadowPaint)
                canvas.restore()
                bgPaint.color = withAlpha(blendTowardWhite(paletteColor, 0.36f), (alpha * 0.96f).toInt())
                canvas.drawPath(path, bgPaint)
                // Diagonal geometric crease highlight
                decoPaint.color = Color.argb((alpha * 0.22f).toInt(), 255, 255, 255)
                canvas.save()
                canvas.clipPath(path)
                val crease = Path().apply {
                    moveTo(-w / 2f, -h / 2f)
                    lineTo(w * 0.10f, -h / 2f)
                    lineTo(-w * 0.08f, h / 2f)
                    lineTo(-w / 2f, h / 2f)
                    close()
                }
                canvas.drawPath(crease, decoPaint)
                canvas.restore()
                textPaint.color = Color.argb(alpha, 24, 28, 36)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.BOTANICAL_LEAF -> {
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                bgPaint.color = Color.argb((alpha * 0.88f).toInt(), 24, 42, 34)
                canvas.drawRoundRect(rect, 14f * density, 14f * density, bgPaint)
                strokePaint.strokeWidth = 1.1f * density
                strokePaint.color = withAlpha(Color.rgb(167, 243, 208), (alpha * 0.56f).toInt())
                canvas.drawRoundRect(rect, 14f * density, 14f * density, strokePaint)
                drawMiniLeaf(canvas, -w / 2f + 2f * density, -h / 2f + 1f * density, 5.2f * density, -35f, (alpha * 0.88f).toInt())
                textPaint.color = withAlpha(blendTowardWhite(inkColor, 0.35f), alpha)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            LyricAnimationStyle.CYBER_GLITCH_DANCE -> {
                rect.set(-w / 2f, -h / 2f, w / 2f, h / 2f)
                bgPaint.color = Color.argb((alpha * 0.78f).toInt(), 12, 14, 24)
                canvas.drawRect(rect, bgPaint)
                strokePaint.strokeWidth = 1.2f * density
                strokePaint.color = withAlpha(paletteColor, (alpha * 0.75f).toInt())
                canvas.drawRect(rect, strokePaint)
                // Sharp cyan/magenta RGB split that snaps cleanly to aligned crisp text
                val glitchAmt = if (isCurrent && enterFrac < 0.55f) (1f - enterFrac / 0.55f) * 3.8f * density else 0f
                if (glitchAmt > 0.25f) {
                    textPaint.color = Color.argb((alpha * 0.75f).toInt(), 34, 211, 238)
                    canvas.drawText(text, -glitchAmt, baseline, textPaint)
                    textPaint.color = Color.argb((alpha * 0.75f).toInt(), 244, 63, 94)
                    canvas.drawText(text, glitchAmt, baseline, textPaint)
                }
                textPaint.color = withAlpha(inkColor, alpha)
                canvas.drawText(text, 0f, baseline, textPaint)
            }

            else -> Unit
        }
    }

    private fun drawMiniLeaf(canvas: Canvas, x: Float, y: Float, size: Float, angleDeg: Float, alpha: Int) {
        if (alpha <= 4) return
        canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angleDeg)
        path.reset()
        path.moveTo(0f, -size)
        path.cubicTo(size * 0.9f, -size * 0.3f, size * 0.7f, size * 0.7f, 0f, size)
        path.cubicTo(-size * 0.7f, size * 0.7f, -size * 0.9f, -size * 0.3f, 0f, -size)
        path.close()
        decoPaint.color = Color.argb(alpha, 134, 239, 172)
        canvas.drawPath(path, decoPaint)
        canvas.restore()
    }

    private fun drawSoftShadow(canvas: Canvas, text: String, baseline: Float, textPaint: Paint, alpha: Int, density: Float) {
        if (alpha <= 4) return
        textPaint.color = Color.argb(alpha, 0, 0, 0)
        canvas.drawText(text, 1f * density, baseline + 1.5f * density, textPaint)
    }

    private fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha.coerceIn(0, 255), Color.red(color), Color.green(color), Color.blue(color))

    private fun blendTowardWhite(color: Int, frac: Float): Int {
        val f = frac.coerceIn(0f, 1f)
        return Color.rgb(
            (Color.red(color) + (255 - Color.red(color)) * f).toInt().coerceIn(0, 255),
            (Color.green(color) + (255 - Color.green(color)) * f).toInt().coerceIn(0, 255),
            (Color.blue(color) + (255 - Color.blue(color)) * f).toInt().coerceIn(0, 255),
        )
    }

    private fun blendTowardDark(color: Int, frac: Float): Int {
        val f = (1f - frac.coerceIn(0f, 1f))
        return Color.rgb(
            (Color.red(color) * f).toInt().coerceIn(0, 255),
            (Color.green(color) * f).toInt().coerceIn(0, 255),
            (Color.blue(color) * f).toInt().coerceIn(0, 255),
        )
    }

    private fun luminanceLite(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    private fun easeOutBackSoft(t: Float): Float {
        val c = t.coerceIn(0f, 1f) - 1f
        return 1f + 2.1f * c * c * c + 1.1f * c * c
    }
}
