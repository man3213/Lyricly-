package com.example.service

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.SystemClock
import android.view.View
import androidx.core.content.res.ResourcesCompat
import com.example.R
import com.example.data.AlbumArtColorExtractor
import com.example.data.LrcParser
import com.example.data.MediaTrackInfo
import com.example.data.MusicSource
import com.example.data.NowPlayingLayout
import com.example.data.OverlaySettings
import com.example.data.PlaybackStateBus
import kotlin.math.sin

class NowPlayingOverlayView(context: Context) : View(context) {

    private var settings: OverlaySettings = OverlaySettings()
    private var liveTrack: MediaTrackInfo? = null
    private var defaultArt: Bitmap? = null
    private var defaultArtAttempted = false

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        color = Color.argb(120, 67, 93, 124)
    }
    private val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.space_grotesk) ?: Typeface.DEFAULT_BOLD
    }
    private val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.plus_jakarta_sans) ?: Typeface.DEFAULT
    }
    private val monoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = ResourcesCompat.getFont(context, R.font.jetbrains_mono) ?: Typeface.MONOSPACE
    }
    private val barPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val clipPath = Path()
    private val rect = RectF()
    private val artRect = RectF()
    private val startTimeMs = SystemClock.elapsedRealtime()

    private fun getDefaultArt(): Bitmap? {
        defaultArt?.let { if (!it.isRecycled) return it }
        if (defaultArtAttempted) return null
        defaultArtAttempted = true
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.RGB_565
            inSampleSize = 2
        }
        defaultArt = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.img_default_album_art, opts)
        }.getOrNull()
        return defaultArt
    }

    fun releaseResources() {
        defaultArt?.let { if (!it.isRecycled) it.recycle() }
        defaultArt = null
        defaultArtAttempted = false
    }

    override fun onDetachedFromWindow() {
        releaseResources()
        super.onDetachedFromWindow()
    }

    fun updateState(newSettings: OverlaySettings, newTrack: MediaTrackInfo?) {
        settings = newSettings
        liveTrack = newTrack
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val density = resources.displayMetrics.density
        val track = liveTrack ?: return
        val elapsedSec = (SystemClock.elapsedRealtime() - startTimeMs) / 1000f

        val posMs = PlaybackStateBus.interpolatedPositionMs(track)
        val safeDur = if (track.durationMs > 5_000L) track.durationMs else 1L
        val progress = (posMs.toFloat() / safeDur).coerceIn(0f, 1f)

        val alpha = (settings.overlayOpacity * 255f).toInt().coerceIn(50, 255)
        val accent = if (settings.albumArtTintEnabled) {
            AlbumArtColorExtractor.extractTintArgb(track) ?: settings.accentPreset.argb
        } else {
            settings.accentPreset.argb
        }
        val radius = settings.cornerRadiusDp * density
        val art = track.albumArt?.takeIf { !it.isRecycled } ?: getDefaultArt()

        val w = width.toFloat()
        val h = height.toFloat()
        val pad = 8f * density
        rect.set(pad, pad, w - pad, h - pad)

        canvas.save()
        if (!settings.noBox) {
            val isPill = settings.nowPlayingLayout == NowPlayingLayout.MINIMAL_PILL
            val r = if (isPill) rect.height() / 2f else radius
            bgPaint.color = Color.argb((alpha * 0.92f).toInt(), 22, 30, 43)
            canvas.drawRoundRect(rect, r, r, bgPaint)
            borderPaint.color = Color.argb((alpha * 0.7f).toInt(), 67, 93, 124)
            borderPaint.strokeWidth = 1.2f * density
            canvas.drawRoundRect(rect, r, r, borderPaint)
        }

        val flipped = settings.flipHorizontal
        val artSize = (rect.height() - 22f * density).coerceAtLeast(32f * density)
        val artLeft = if (flipped) rect.right - 12f * density - artSize else rect.left + 12f * density
        val artTop = rect.centerY() - artSize / 2f

        // Draw album art or spinning vinyl disc
        if (settings.nowPlayingLayout == NowPlayingLayout.VINYL) {
            // Subtle vinyl peeking out beside album art
            val discRadius = artSize * 0.45f
            val discCx = if (flipped) artLeft + 6f * density else artLeft + artSize - 6f * density
            val discCy = rect.centerY()
            barPaint.color = Color.argb(alpha, 16, 16, 18)
            canvas.drawCircle(discCx, discCy, discRadius, barPaint)
            borderPaint.color = Color.argb((alpha * 0.45f).toInt(), 255, 255, 255)
            borderPaint.strokeWidth = 1f * density
            canvas.drawCircle(discCx, discCy, discRadius * 0.68f, borderPaint)
            barPaint.color = accent
            barPaint.alpha = alpha
            canvas.drawCircle(discCx, discCy, discRadius * 0.22f, barPaint)
        }

        if (art != null) {
            artRect.set(artLeft, artTop, artLeft + artSize, artTop + artSize)
            canvas.save()
            clipPath.reset()
            val artRadius = if (settings.nowPlayingLayout == NowPlayingLayout.MINIMAL_PILL) artSize / 2f else 10f * density
            clipPath.addRoundRect(artRect, artRadius, artRadius, Path.Direction.CW)
            canvas.clipPath(clipPath)
            canvas.drawBitmap(art, null, artRect, null)
            canvas.restore()
        }

        val textStartX = if (flipped) rect.left + 16f * density else artLeft + artSize + 18f * density
        val textEndX = if (flipped) artLeft - 18f * density else rect.right - 16f * density
        val textMaxW = (textEndX - textStartX).coerceAtLeast(60f * density)

        // Pulsing dot + label
        val pulse = 0.6f + 0.4f * sin(elapsedSec * 5f).toFloat()
        barPaint.color = when (track.source) {
            MusicSource.SPOTIFY -> if (settings.showSourceBadge) Color.parseColor("#1ED760") else accent
            MusicSource.YOUTUBE_MUSIC -> if (settings.showSourceBadge) Color.parseColor("#FF0033") else accent
            else -> accent
        }
        barPaint.alpha = (alpha * pulse).toInt()
        val dotY = rect.top + 20f * density
        canvas.drawCircle(textStartX + 4f * density, dotY, 3.5f * density, barPaint)

        monoPaint.textSize = 9.5f * density
        monoPaint.color = Color.argb((alpha * 0.78f).toInt(), 215, 198, 200)
        val badgeText = if (settings.showSourceBadge && track.isLiveSession) {
            "NOW PLAYING • ${track.source.displayName.uppercase()}"
        } else if (track.isLiveSession) {
            "NOW PLAYING"
        } else {
            "PREVIEW MODE"
        }
        canvas.drawText(badgeText, textStartX + 12f * density, dotY + 3.5f * density, monoPaint)

        // Title
        titlePaint.textSize = 14.5f * density
        titlePaint.color = Color.argb(alpha, 252, 246, 246)
        val cleanTitle = ellipsize(track.title, titlePaint, textMaxW)
        canvas.drawText(cleanTitle, textStartX, dotY + 20f * density, titlePaint)

        // Artist
        bodyPaint.textSize = 11.5f * density
        bodyPaint.color = Color.argb((alpha * 0.74f).toInt(), 184, 162, 164)
        val cleanArtist = ellipsize(track.artist, bodyPaint, textMaxW)
        canvas.drawText(cleanArtist, textStartX, dotY + 35f * density, bodyPaint)

        // Wave bars or progress track
        val barTop = rect.bottom - 20f * density
        if (settings.nowPlayingLayout == NowPlayingLayout.WAVE_BAR) {
            val count = 18
            val gap = (textMaxW / count)
            for (i in 0 until count) {
                val frac = i.toFloat() / count
                val active = frac <= progress
                val waveH = (4f + kotlin.math.abs(sin(elapsedSec * 4.5f + i * 0.65f)) * 9f) * density
                barPaint.color = if (active) accent else Color.argb((alpha * 0.35f).toInt(), 255, 255, 255)
                barPaint.alpha = if (active) alpha else (alpha * 0.38f).toInt()
                val bx = textStartX + i * gap
                canvas.drawRoundRect(bx, barTop - waveH / 2f, bx + gap * 0.55f, barTop + waveH / 2f, 2f * density, 2f * density, barPaint)
            }
        } else {
            val barH = 3.5f * density
            barPaint.color = Color.argb((alpha * 0.3f).toInt(), 255, 255, 255)
            canvas.drawRoundRect(textStartX, barTop, textEndX, barTop + barH, barH, barH, barPaint)
            barPaint.color = accent
            barPaint.alpha = alpha
            canvas.drawRoundRect(
                textStartX,
                barTop,
                textStartX + textMaxW * progress,
                barTop + barH,
                barH,
                barH,
                barPaint,
            )
        }

        // Timestamps
        if (settings.nowPlayingLayout != NowPlayingLayout.MINIMAL_PILL) {
            monoPaint.textSize = 9f * density
            monoPaint.color = Color.argb((alpha * 0.68f).toInt(), 200, 182, 184)
            monoPaint.textAlign = Paint.Align.LEFT
            canvas.drawText(LrcParser.formatClock(posMs), textStartX, rect.bottom - 7f * density, monoPaint)
            monoPaint.textAlign = Paint.Align.RIGHT
            canvas.drawText(LrcParser.formatClock(track.durationMs), textEndX, rect.bottom - 7f * density, monoPaint)
            monoPaint.textAlign = Paint.Align.LEFT
        }

        canvas.restore()
        postInvalidateDelayed(if (track.isPlaying) 50L else 400L)
    }

    private fun ellipsize(text: String, paint: Paint, maxWidth: Float): String {
        if (paint.measureText(text) <= maxWidth) return text
        var end = text.length
        while (end > 1 && paint.measureText(text.substring(0, end) + "…") > maxWidth) {
            end--
        }
        return text.substring(0, end) + "…"
    }
}
