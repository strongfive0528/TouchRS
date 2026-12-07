package com.touchrs.app.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import com.touchrs.app.input.StickOutput
import com.touchrs.app.input.TouchVelocityMapper
import com.touchrs.app.model.InputParams
import java.io.File
import kotlin.math.max

/**
 * Full-screen in-app touchpad surface for dual-screen Android handhelds.
 *
 * - Maps single-finger drag velocity to virtual right stick (identical algorithm & historical
 *   sampling as the overlay mode).
 * - Renders an optional user-selected custom background (center-cropped + dim overlay), or a
 *   clean OLED-friendly dark dot grid when none is set.
 * - Holding 3 or more fingers for 650ms fills a visual exit ring and triggers [onExitRequested].
 */
@SuppressLint("ViewConstructor")
class FullscreenTouchPadView(
    context: Context,
    initialParams: InputParams,
    backgroundPath: String?,
    backgroundDim: Float,
    private val onStickOutput: (StickOutput) -> Unit,
    private val onExitRequested: () -> Unit,
) : View(context) {

    @Volatile
    private var params: InputParams = initialParams

    private val mapper = TouchVelocityMapper()
    private val handler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var touchX = 0f
    private var touchY = 0f
    private var currentStick = StickOutput.ZERO
    private var lastEmittedX = Int.MIN_VALUE
    private var lastEmittedY = Int.MIN_VALUE

    // Three-finger long-press exit state
    private var threeFingerDownAt = 0L
    private var exitProgress = 0f
    private var exitTriggered = false

    // Transient entry hint
    private val createdAt = SystemClock.uptimeMillis()

    // Custom background
    private var backgroundBitmap: Bitmap? = null
    private var bgDimAlpha: Int = (backgroundDim.coerceIn(0f, 0.85f) * 255f).toInt()
    private val bgMatrix = Matrix()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val dimPaint = Paint().apply { color = Color.BLACK }

    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(38, 128, 222, 234)
        style = Paint.Style.FILL
    }

    private val indicatorRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.argb(180, 128, 222, 234)
    }

    private val indicatorLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(215, 77, 208, 225)
    }

    private val indicatorDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(235, 224, 247, 250)
    }

    private val exitRingBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        color = Color.argb(90, 255, 255, 255)
    }

    private val exitRingFgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(240, 128, 222, 234)
    }

    private val exitBgCirclePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(175, 14, 20, 22)
    }

    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(215, 230, 242, 245)
        textAlign = Paint.Align.CENTER
        textSize = 14f * density
    }

    private val hintPillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.argb(145, 14, 20, 22)
        style = Paint.Style.FILL
    }

    private val exitOval = RectF()
    private val hintRect = RectF()

    private val idleWatchdog = object : Runnable {
        override fun run() {
            if (activePointerId == MotionEvent.INVALID_POINTER_ID) return
            val out = mapper.checkIdle(SystemClock.uptimeMillis(), params)
            dispatchStick(out)
            if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                handler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private val exitTickRunnable = object : Runnable {
        override fun run() {
            if (threeFingerDownAt == 0L || exitTriggered) return
            val elapsed = SystemClock.uptimeMillis() - threeFingerDownAt
            exitProgress = (elapsed.toFloat() / THREE_FINGER_EXIT_MS).coerceIn(0f, 1f)
            invalidate()
            if (elapsed >= THREE_FINGER_EXIT_MS) {
                exitTriggered = true
                forceZero()
                onExitRequested()
            } else {
                handler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    private val hintFadeRunnable = Runnable { invalidate() }

    init {
        loadBackground(backgroundPath)
        handler.postDelayed(hintFadeRunnable, HINT_DURATION_MS + 100L)
    }

    fun updateConfig(newParams: InputParams, backgroundPath: String?, backgroundDim: Float) {
        params = newParams
        bgDimAlpha = (backgroundDim.coerceIn(0f, 0.85f) * 255f).toInt()
        loadBackground(backgroundPath)
        updateBackgroundMatrix()
        invalidate()
    }

    private fun loadBackground(path: String?) {
        val old = backgroundBitmap
        if (path.isNullOrBlank()) {
            backgroundBitmap = null
            old?.recycle()
            return
        }
        val file = File(path)
        if (!file.isFile) {
            backgroundBitmap = null
            old?.recycle()
            return
        }
        val decoded = runCatching {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, opts)
            var sample = 1
            while (opts.outWidth / sample > 2400 || opts.outHeight / sample > 2400) {
                sample *= 2
            }
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        }.getOrNull()
        backgroundBitmap = decoded
        if (old != null && old != decoded) {
            old.recycle()
        }
    }

    private fun updateBackgroundMatrix() {
        val bmp = backgroundBitmap ?: return
        if (width <= 0 || height <= 0 || bmp.width <= 0 || bmp.height <= 0) return
        val scale = max(width.toFloat() / bmp.width, height.toFloat() / bmp.height)
        val dx = (width - bmp.width * scale) * 0.5f
        val dy = (height - bmp.height * scale) * 0.5f
        bgMatrix.reset()
        bgMatrix.postScale(scale, scale)
        bgMatrix.postTranslate(dx, dy)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        updateBackgroundMatrix()
    }

    fun forceZero() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        handler.removeCallbacks(idleWatchdog)
        val zero = mapper.reset()
        currentStick = zero
        lastEmittedX = 0
        lastEmittedY = 0
        onStickOutput(zero)
        invalidate()
    }

    private fun cancelThreeFingerExit() {
        if (threeFingerDownAt != 0L) {
            threeFingerDownAt = 0L
            exitProgress = 0f
            handler.removeCallbacks(exitTickRunnable)
            invalidate()
        }
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacks(hintFadeRunnable)
        cancelThreeFingerExit()
        forceZero()
        backgroundBitmap?.recycle()
        backgroundBitmap = null
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (exitTriggered) return true
        val currentParams = params
        val action = event.actionMasked

        // Monitor >= 3 simultaneous fingers for exit gesture
        val effectivePointers = when (action) {
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> 0
            MotionEvent.ACTION_POINTER_UP -> (event.pointerCount - 1).coerceAtLeast(0)
            else -> event.pointerCount
        }

        if (effectivePointers >= 3) {
            if (threeFingerDownAt == 0L) {
                // Pause stick deflection while user holds 3 fingers to exit
                forceZero()
                threeFingerDownAt = SystemClock.uptimeMillis()
                exitProgress = 0f
                handler.removeCallbacks(exitTickRunnable)
                handler.postDelayed(exitTickRunnable, WATCHDOG_INTERVAL_MS)
                invalidate()
            }
            return true
        } else {
            cancelThreeFingerExit()
        }

        when (action) {
            MotionEvent.ACTION_DOWN -> {
                val index = event.actionIndex
                activePointerId = event.getPointerId(index)
                touchX = event.getX(index)
                touchY = event.getY(index)
                val out = mapper.onTouchDown(touchX, touchY, event.eventTime)
                dispatchStick(out, force = true)
                handler.removeCallbacks(idleWatchdog)
                handler.postDelayed(idleWatchdog, WATCHDOG_INTERVAL_MS)
                invalidate()
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val index = event.findPointerIndex(activePointerId)
                if (index < 0) return true
                var out = currentStick
                for (h in 0 until event.historySize) {
                    out = mapper.onTouchSample(
                        xPx = event.getHistoricalX(index, h),
                        yPx = event.getHistoricalY(index, h),
                        timeMs = event.getHistoricalEventTime(h),
                        density = density,
                        params = currentParams,
                    )
                }
                touchX = event.getX(index)
                touchY = event.getY(index)
                out = mapper.onTouchSample(
                    xPx = touchX,
                    yPx = touchY,
                    timeMs = event.eventTime,
                    density = density,
                    params = currentParams,
                )
                dispatchStick(out)
                if (currentParams.showTouchFeedback) {
                    invalidate()
                }
                return true
            }

            MotionEvent.ACTION_POINTER_UP -> {
                val liftedId = event.getPointerId(event.actionIndex)
                if (liftedId == activePointerId) {
                    finishTouch()
                }
                return true
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                finishTouch()
                return true
            }
        }
        return true
    }

    private fun finishTouch() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        handler.removeCallbacks(idleWatchdog)
        val zero = mapper.onTouchUp()
        dispatchStick(zero, force = true)
        invalidate()
    }

    private fun dispatchStick(output: StickOutput, force: Boolean = false) {
        currentStick = output
        val sx = output.toShortX()
        val sy = output.toShortY()
        if (force || sx != lastEmittedX || sy != lastEmittedY) {
            lastEmittedX = sx
            lastEmittedY = sy
            onStickOutput(output)
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val bmp = backgroundBitmap
        if (bmp != null && !bmp.isRecycled) {
            canvas.drawColor(Color.BLACK)
            canvas.drawBitmap(bmp, bgMatrix, bgPaint)
            if (bgDimAlpha > 0) {
                dimPaint.alpha = bgDimAlpha
                canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), dimPaint)
            }
        } else {
            // Sleek dark OLED-friendly surface with subtle dot grid
            canvas.drawColor(Color.rgb(14, 20, 22))
            val step = 36f * density
            val r = 1.4f * density
            var y = step / 2f
            while (y < height) {
                var x = step / 2f
                while (x < width) {
                    canvas.drawCircle(x, y, r, dotPaint)
                    x += step
                }
                y += step
            }
        }

        // Live finger velocity feedback ring
        if (params.showTouchFeedback && activePointerId != MotionEvent.INVALID_POINTER_ID && threeFingerDownAt == 0L) {
            val ringRadius = 36f * density
            canvas.drawCircle(touchX, touchY, ringRadius, indicatorRingPaint)
            val tipX = touchX + currentStick.rx * ringRadius
            val tipY = touchY + currentStick.ry * ringRadius
            canvas.drawLine(touchX, touchY, tipX, tipY, indicatorLinePaint)
            canvas.drawCircle(tipX, tipY, 7.5f * density, indicatorDotPaint)
        }

        // Initial entry hint pill (auto-hides after HINT_DURATION_MS)
        val age = SystemClock.uptimeMillis() - createdAt
        if (age < HINT_DURATION_MS && threeFingerDownAt == 0L) {
            val hint = "全屏右摇杆模式 · 三指长按退出"
            val tw = textPaint.measureText(hint)
            val padH = 18f * density
            val padV = 10f * density
            val cx = width / 2f
            val cy = height - 48f * density
            hintRect.set(cx - tw / 2f - padH, cy - 12f * density - padV, cx + tw / 2f + padH, cy + 12f * density + padV)
            canvas.drawRoundRect(hintRect, 20f * density, 20f * density, hintPillPaint)
            val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
            canvas.drawText(hint, cx, textY, textPaint)
        }

        // Three-finger exit progress ring
        if (threeFingerDownAt != 0L) {
            val cx = width / 2f
            val cy = height / 2f
            val radius = 48f * density
            canvas.drawCircle(cx, cy, radius + 16f * density, exitBgCirclePaint)
            exitOval.set(cx - radius, cy - radius, cx + radius, cy + radius)
            canvas.drawArc(exitOval, 0f, 360f, false, exitRingBgPaint)
            canvas.drawArc(exitOval, -90f, 360f * exitProgress, false, exitRingFgPaint)
            val label = "松开取消 · 退出中"
            val labelY = cy + radius + 38f * density
            canvas.drawText(label, cx, labelY, textPaint)
        }
    }

    companion object {
        private const val WATCHDOG_INTERVAL_MS = 16L
        private const val THREE_FINGER_EXIT_MS = 650L
        private const val HINT_DURATION_MS = 3200L
    }
}
