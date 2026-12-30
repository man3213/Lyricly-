package com.example.service

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import android.widget.LinearLayout
import com.example.R
import com.example.data.OverlaySettings
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Compact floating accessibility-style quick shortcut bar backed by TYPE_APPLICATION_OVERLAY
 * (no restricted AccessibilityService permission required).
 *
 * After 5 seconds of inactivity it automatically collapses, slides flush against the phone edge,
 * and fades to subtle transparency so it stays out of the way during gaming or video playback.
 */
@SuppressLint("ViewConstructor")
class FloatingShortcutView(
    context: Context,
    private val onToggleLyrics: () -> Unit,
    private val onToggleLock: () -> Unit,
    private val onToggleSingleWord: () -> Unit,
    private val onCycleAnimationStyle: () -> Unit,
    private val onPlayPause: () -> Unit,
    private val onSkipNext: () -> Unit,
    private val onOpenApp: () -> Unit,
    private val onNudgeOffset: (deltaSec: Float) -> Unit,
    private val onResetOffset: () -> Unit,
    private val onOpenTapSync: () -> Unit,
    private val onDragMove: (dx: Int, dy: Int, isDown: Boolean) -> Unit,
    private val onDragCommitEdge: (snapLeft: Boolean) -> Unit,
    private val onLayoutModeChanged: (expanded: Boolean, dockedLeft: Boolean) -> Unit,
) : LinearLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density

    private var settings: OverlaySettings = OverlaySettings()
    private var isPlaying: Boolean = false
    private var isExpanded: Boolean = false
    private var dockFraction: Float = 0f // 0f = active bubble, 1f = merged slim edge tab
    private var dockAnimator: ValueAnimator? = null

    private val handleView = ShortcutHandleView(context)
    private val barRow = LinearLayout(context)
    private val actionPanel = LinearLayout(context)
    private val styleToastView = android.widget.TextView(context)

    private lateinit var btnLyrics: ImageView
    private lateinit var btnLock: ImageView
    private lateinit var btnAnimStyle: ImageView
    private lateinit var btnSingleWord: ImageView
    private lateinit var btnPlayPause: ImageView
    private lateinit var btnNext: ImageView
    private lateinit var btnOpen: ImageView
    private lateinit var offsetReadoutChip: android.widget.TextView
    private lateinit var btnTapSync: android.widget.TextView

    private val autoDockRunnable = Runnable {
        styleToastView.visibility = View.GONE
        if (isExpanded) {
            setExpandedInternal(false, notifyLayout = true)
        }
        animateDockTo(1f)
    }

    private val hideToastRunnable = Runnable {
        styleToastView.visibility = View.GONE
    }

    init {
        orientation = VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        clipChildren = false
        clipToPadding = false

        barRow.orientation = HORIZONTAL
        barRow.gravity = Gravity.CENTER_VERTICAL
        barRow.clipChildren = false
        barRow.clipToPadding = false

        buildStyleToast()
        buildPanel()
        buildHandleTouch()
        addView(styleToastView)
        addView(barRow)
        rebuildChildOrder(dockLeft = settings.shortcutEdgeLeft)
        resetIdleTimer()
    }

    private fun buildStyleToast() {
        val padH = (10 * density).roundToInt()
        val padV = (3 * density).roundToInt()
        styleToastView.apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = (4 * density).roundToInt()
            }
            setPadding(padH, padV, padH, padV)
            textSize = 11f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            maxLines = 1
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 12f * density
                setColor(Color.argb(235, 16, 22, 34))
                setStroke((1f * density).roundToInt(), Color.argb(120, 255, 255, 255))
            }
            visibility = View.GONE
        }
    }

    private fun buildPanel() {
        actionPanel.orientation = VERTICAL
        actionPanel.gravity = Gravity.CENTER_HORIZONTAL
        val padH = (8 * density).roundToInt()
        val padV = (6 * density).roundToInt()
        actionPanel.setPadding(padH, padV, padH, padV)
        actionPanel.background = GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = 20f * density
            setColor(Color.argb(236, 16, 20, 30))
            setStroke((1f * density).roundToInt(), Color.argb(95, 255, 255, 255))
        }
        actionPanel.visibility = View.GONE

        val topRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        btnLyrics = makeActionButton(android.R.drawable.ic_menu_view, "Toggle lirik") {
            onToggleLyrics(); resetIdleTimer()
        }
        btnLock = makeActionButton(android.R.drawable.ic_lock_lock, "Kunci sentuhan") {
            onToggleLock(); resetIdleTimer()
        }
        btnAnimStyle = makeActionButton(android.R.drawable.ic_menu_gallery, "Ganti gaya animasi lirik") {
            onCycleAnimationStyle(); resetIdleTimer()
        }
        btnSingleWord = makeActionButton(android.R.drawable.ic_menu_sort_by_size, "Mode 1 kata") {
            onToggleSingleWord(); resetIdleTimer()
        }
        btnPlayPause = makeActionButton(android.R.drawable.ic_media_play, "Putar / jeda") {
            onPlayPause(); resetIdleTimer()
        }
        btnNext = makeActionButton(android.R.drawable.ic_media_next, "Lagu berikutnya") {
            onSkipNext(); resetIdleTimer()
        }
        btnOpen = makeActionButton(android.R.drawable.ic_menu_compass, "Buka Lyricly") {
            onOpenApp()
            setExpandedInternal(false, notifyLayout = true)
            resetIdleTimer()
        }

        topRow.addView(btnLyrics)
        topRow.addView(btnLock)
        topRow.addView(btnAnimStyle)
        topRow.addView(btnSingleWord)
        topRow.addView(btnPlayPause)
        topRow.addView(btnNext)
        topRow.addView(btnOpen)

        val syncRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                topMargin = (5 * density).roundToInt()
            }
        }

        val btnMinus = makeTextChip("−0.1s", "Perlambat lirik 0.1 detik") {
            onNudgeOffset(-0.1f); resetIdleTimer()
        }
        offsetReadoutChip = makeTextChip("0.00s", "Ketuk untuk reset offset lirik") {
            onResetOffset(); resetIdleTimer()
        }.apply {
            minWidth = (54 * density).roundToInt()
        }
        val btnPlus = makeTextChip("+0.1s", "Percepat lirik 0.1 detik") {
            onNudgeOffset(0.1f); resetIdleTimer()
        }
        btnTapSync = makeTextChip("Tap Sync", "Buka kalibrasi ketuk vokal") {
            onOpenTapSync()
            setExpandedInternal(false, notifyLayout = true)
            resetIdleTimer()
        }.apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, (28 * density).roundToInt()).apply {
                marginStart = (6 * density).roundToInt()
            }
        }

        syncRow.addView(btnMinus)
        syncRow.addView(offsetReadoutChip)
        syncRow.addView(btnPlus)
        syncRow.addView(btnTapSync)

        actionPanel.addView(topRow)
        actionPanel.addView(syncRow)
    }

    private fun makeTextChip(label: String, contentDesc: String, onClick: () -> Unit): android.widget.TextView {
        val padH = (9 * density).roundToInt()
        val heightPx = (28 * density).roundToInt()
        return android.widget.TextView(context).apply {
            layoutParams = LayoutParams(LayoutParams.WRAP_CONTENT, heightPx).apply {
                marginStart = (2 * density).roundToInt()
                marginEnd = (2 * density).roundToInt()
            }
            setPadding(padH, 0, padH, 0)
            gravity = Gravity.CENTER
            text = label
            textSize = 11f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            maxLines = 1
            contentDescription = contentDesc
            background = GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = 14f * density
                setColor(Color.argb(46, 255, 255, 255))
                setStroke((0.8f * density).roundToInt(), Color.argb(72, 255, 255, 255))
            }
            setOnClickListener { onClick() }
        }
    }

    private fun makeActionButton(iconRes: Int, contentDesc: String, onClick: () -> Unit): ImageView {
        val sizePx = (36 * density).roundToInt()
        val pad = (8 * density).roundToInt()
        return ImageView(context).apply {
            layoutParams = LayoutParams(sizePx, sizePx).apply {
                marginStart = (2 * density).roundToInt()
                marginEnd = (2 * density).roundToInt()
            }
            setPadding(pad, pad, pad, pad)
            setImageResource(iconRes)
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = contentDesc
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.argb(40, 255, 255, 255))
            }
            setColorFilter(Color.WHITE)
            setOnClickListener { onClick() }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildHandleTouch() {
        val handleW = (44 * density).roundToInt()
        val handleH = (52 * density).roundToInt()
        handleView.layoutParams = LayoutParams(handleW, handleH)
        handleView.contentDescription = "Pintasan cepat Lyricly"

        var downRawX = 0f
        var downRawY = 0f
        var dragging = false
        val touchSlop = 8f * density

        handleView.setOnTouchListener { _, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    handler.removeCallbacks(autoDockRunnable)
                    animateDockTo(0f, durationMs = 180L)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    dragging = false
                    onDragMove(0, 0, true)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!dragging && (abs(dx) > touchSlop || abs(dy) > touchSlop)) {
                        dragging = true
                        if (isExpanded) setExpandedInternal(false, notifyLayout = true)
                    }
                    if (dragging) {
                        onDragMove(dx.roundToInt(), dy.roundToInt(), false)
                    }
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (dragging) {
                        val dm = resources.displayMetrics
                        val snapLeft = event.rawX < (dm.widthPixels / 2f)
                        rebuildChildOrder(dockLeft = snapLeft)
                        onDragCommitEdge(snapLeft)
                    } else {
                        if (dockFraction > 0.4f) {
                            // First tap from faded edge state brings the bubble out cleanly
                            animateDockTo(0f, durationMs = 200L)
                            setExpandedInternal(true, notifyLayout = true)
                        } else {
                            setExpandedInternal(!isExpanded, notifyLayout = true)
                        }
                    }
                    resetIdleTimer()
                    true
                }
                else -> false
            }
        }
    }

    private fun rebuildChildOrder(dockLeft: Boolean) {
        gravity = if (dockLeft) Gravity.START or Gravity.CENTER_VERTICAL else Gravity.END or Gravity.CENTER_VERTICAL
        barRow.removeAllViews()
        if (dockLeft) {
            barRow.addView(handleView)
            barRow.addView(actionPanel)
        } else {
            barRow.addView(actionPanel)
            barRow.addView(handleView)
        }
        handleView.dockLeft = dockLeft
        handleView.invalidate()
    }

    fun updateState(newSettings: OverlaySettings, playing: Boolean) {
        val edgeChanged = settings.shortcutEdgeLeft != newSettings.shortcutEdgeLeft
        settings = newSettings
        isPlaying = playing
        if (edgeChanged) {
            rebuildChildOrder(dockLeft = newSettings.shortcutEdgeLeft)
        }
        refreshButtonVisuals()
        handleView.updateColors(
            accentArgb = newSettings.accentPreset.argb,
            lyricsActive = newSettings.lyricsWindowEnabled,
            locked = newSettings.clickThrough,
            dockLeft = newSettings.shortcutEdgeLeft,
        )
    }

    fun showStyleToast(label: String) {
        styleToastView.text = label
        styleToastView.visibility = View.VISIBLE
        handler.removeCallbacks(hideToastRunnable)
        handler.postDelayed(hideToastRunnable, 1_700L)
    }

    private fun refreshButtonVisuals() {
        val accent = settings.accentPreset.argb
        tintToggleButton(btnLyrics, settings.lyricsWindowEnabled, accent)
        tintToggleButton(btnLock, settings.clickThrough, Color.parseColor("#22C55E"))
        tintToggleButton(btnAnimStyle, true, accent)
        tintToggleButton(btnSingleWord, settings.singleWordOnly, accent)
        btnPlayPause.setImageResource(
            if (isPlaying) android.R.drawable.ic_media_pause else android.R.drawable.ic_media_play
        )
        btnPlayPause.setColorFilter(if (isPlaying) accent else Color.WHITE)
        btnNext.setColorFilter(Color.WHITE)
        btnOpen.setColorFilter(Color.WHITE)

        val offset = settings.lyricsOffsetSec
        offsetReadoutChip.text = if (abs(offset) < 0.005f) {
            "0.00s"
        } else {
            String.format(java.util.Locale.US, "%+.2fs", offset)
        }
        (offsetReadoutChip.background as? GradientDrawable)?.apply {
            if (abs(offset) < 0.005f) {
                setColor(Color.argb(38, 255, 255, 255))
            } else {
                setColor(Color.argb(95, Color.red(accent), Color.green(accent), Color.blue(accent)))
            }
        }
        (btnTapSync.background as? GradientDrawable)?.apply {
            setColor(Color.argb(72, Color.red(accent), Color.green(accent), Color.blue(accent)))
            setStroke((1f * density).roundToInt(), Color.argb(170, Color.red(accent), Color.green(accent), Color.blue(accent)))
        }
    }

    private fun tintToggleButton(view: ImageView, active: Boolean, activeColor: Int) {
        val bg = view.background as? GradientDrawable
        if (active) {
            bg?.setColor(Color.argb(85, Color.red(activeColor), Color.green(activeColor), Color.blue(activeColor)))
            view.setColorFilter(Color.WHITE)
        } else {
            bg?.setColor(Color.argb(32, 255, 255, 255))
            view.setColorFilter(Color.argb(175, 220, 226, 236))
        }
    }

    private fun setExpandedInternal(expand: Boolean, notifyLayout: Boolean) {
        if (isExpanded == expand) return
        isExpanded = expand
        actionPanel.visibility = if (expand) View.VISIBLE else View.GONE
        if (!expand) {
            handler.removeCallbacks(hideToastRunnable)
            styleToastView.visibility = View.GONE
        }
        if (expand) {
            animateDockTo(0f, durationMs = 180L)
        }
        if (notifyLayout) {
            onLayoutModeChanged(expand, settings.shortcutEdgeLeft)
        }
    }

    fun resetIdleTimer() {
        handler.removeCallbacks(autoDockRunnable)
        handler.postDelayed(autoDockRunnable, AUTO_DOCK_DELAY_MS)
    }

    private fun animateDockTo(target: Float, durationMs: Long = 320L) {
        dockAnimator?.cancel()
        val start = dockFraction
        if (abs(start - target) < 0.01f) {
            applyDockFraction(target)
            return
        }
        dockAnimator = ValueAnimator.ofFloat(start, target).apply {
            duration = durationMs
            interpolator = DecelerateInterpolator()
            addUpdateListener { anim ->
                applyDockFraction(anim.animatedValue as Float)
            }
            start()
        }
    }

    private fun applyDockFraction(frac: Float) {
        dockFraction = frac.coerceIn(0f, 1f)
        handleView.dockFraction = dockFraction
        // Fade gently when merged into the screen edge; full crispness when active
        alpha = if (isExpanded) 1f else (1f - dockFraction * 0.74f).coerceIn(0.26f, 1f)
        handleView.invalidate()
    }

    fun release() {
        handler.removeCallbacks(autoDockRunnable)
        handler.removeCallbacks(hideToastRunnable)
        dockAnimator?.cancel()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private class ShortcutHandleView(context: Context) : View(context) {
        private val density = resources.displayMetrics.density
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 1.3f * density
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        private val rect = RectF()

        var dockFraction: Float = 0f
        var dockLeft: Boolean = false
        private var accentArgb: Int = 0xFF2F80ED.toInt()
        private var lyricsActive: Boolean = true
        private var locked: Boolean = true

        fun updateColors(accentArgb: Int, lyricsActive: Boolean, locked: Boolean, dockLeft: Boolean) {
            this.accentArgb = accentArgb
            this.lyricsActive = lyricsActive
            this.locked = locked
            this.dockLeft = dockLeft
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val cy = h / 2f

            // Morph from 36dp circle bubble -> slim 10dp edge tab flush with the phone bezel
            val pillW = lerp(36f * density, 10f * density, dockFraction)
            val pillH = lerp(36f * density, 46f * density, dockFraction)
            val left = if (dockLeft) {
                lerp(4f * density, 0f, dockFraction)
            } else {
                lerp(w - 4f * density - pillW, w - pillW, dockFraction)
            }
            val top = cy - pillH / 2f
            rect.set(left, top, left + pillW, top + pillH)
            val corner = lerp(18f * density, 6f * density, dockFraction)

            bgPaint.color = Color.argb(
                lerpInt(228, 190, dockFraction),
                18,
                24,
                36,
            )
            canvas.drawRoundRect(rect, corner, corner, bgPaint)

            strokePaint.color = if (lyricsActive) {
                Color.argb(lerpInt(215, 160, dockFraction), Color.red(accentArgb), Color.green(accentArgb), Color.blue(accentArgb))
            } else {
                Color.argb(120, 255, 255, 255)
            }
            canvas.drawRoundRect(rect, corner, corner, strokePaint)

            if (dockFraction < 0.62f) {
                val contentAlpha = ((1f - dockFraction / 0.62f) * 255f).toInt().coerceIn(0, 255)
                textPaint.textSize = 15f * density
                textPaint.color = Color.argb(contentAlpha, 255, 255, 255)
                val cx = rect.centerX()
                canvas.drawText("♪", cx, cy + 5.5f * density, textPaint)

                // Tiny status dot: green when gaming touch-lock active, amber when unlocked for drag
                bgPaint.color = if (locked) {
                    Color.argb(contentAlpha, 34, 197, 94)
                } else {
                    Color.argb(contentAlpha, 245, 158, 11)
                }
                canvas.drawCircle(cx + 8.5f * density, cy - 8.5f * density, 3.3f * density, bgPaint)
            } else {
                // Subtle glowing vertical bar merged cleanly into screen edge
                val barAlpha = (((dockFraction - 0.5f) / 0.5f) * 210f).toInt().coerceIn(0, 210)
                bgPaint.color = Color.argb(
                    barAlpha,
                    Color.red(accentArgb),
                    Color.green(accentArgb),
                    Color.blue(accentArgb),
                )
                val barW = 2.6f * density
                val bx = if (dockLeft) left + 2f * density else rect.right - 2f * density - barW
                canvas.drawRoundRect(bx, top + 9f * density, bx + barW, rect.bottom - 9f * density, barW, barW, bgPaint)
            }
        }

        private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t
        private fun lerpInt(a: Int, b: Int, t: Float): Int = (a + (b - a) * t).roundToInt()
    }

    companion object {
        // Auto-merges with screen edge & fades after 5 seconds of inactivity.
        const val AUTO_DOCK_DELAY_MS = 5_000L
    }
}
