package com.touchrs.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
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

/**
 * Transparent overlay touch region that captures pointer drags inside its bounds
 * and converts finger velocity to right-stick deflection.
 */
@SuppressLint("ViewConstructor")
class TouchPadOverlayView(
    context: Context,
    initialParams: InputParams,
    private val onStickOutput: (StickOutput) -> Unit,
) : View(context) {

    @Volatile
    private var params: InputParams = initialParams

    private val mapper = TouchVelocityMapper()
    private val mainHandler = Handler(Looper.getMainLooper())
    private val density = resources.displayMetrics.density

    private var activePointerId = MotionEvent.INVALID_POINTER_ID
    private var touchX = 0f
    private var touchY = 0f
    private var lastEmittedX = Int.MIN_VALUE
    private var lastEmittedY = Int.MIN_VALUE
    private var currentStick = StickOutput.ZERO

    private val borderRect = RectF()

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }

    private val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
        pathEffect = DashPathEffect(floatArrayOf(12f * density, 8f * density), 0f)
    }

    private val indicatorRingPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        color = Color.argb(180, 128, 222, 234)
    }

    private val indicatorDotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.argb(220, 224, 247, 250)
    }

    private val indicatorLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3f * density
        strokeCap = Paint.Cap.ROUND
        color = Color.argb(200, 77, 208, 225)
    }

    private val idleWatchdog = object : Runnable {
        override fun run() {
            if (activePointerId == MotionEvent.INVALID_POINTER_ID) return
            val out = mapper.checkIdle(SystemClock.uptimeMillis(), params)
            dispatchStick(out)
            if (activePointerId != MotionEvent.INVALID_POINTER_ID) {
                mainHandler.postDelayed(this, WATCHDOG_INTERVAL_MS)
            }
        }
    }

    fun updateParams(newParams: InputParams) {
        params = newParams
        invalidate()
    }

    fun forceZero() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        mainHandler.removeCallbacks(idleWatchdog)
        val zero = mapper.reset()
        currentStick = zero
        lastEmittedX = 0
        lastEmittedY = 0
        onStickOutput(zero)
        invalidate()
    }

    override fun onDetachedFromWindow() {
        forceZero()
        super.onDetachedFromWindow()
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val currentParams = params
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                val index = event.actionIndex
                activePointerId = event.getPointerId(index)
                touchX = event.getX(index)
                touchY = event.getY(index)
                val out = mapper.onTouchDown(touchX, touchY, event.eventTime)
                dispatchStick(out, force = true)
                mainHandler.removeCallbacks(idleWatchdog)
                mainHandler.postDelayed(idleWatchdog, WATCHDOG_INTERVAL_MS)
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
        return super.onTouchEvent(event)
    }

    private fun finishTouch() {
        activePointerId = MotionEvent.INVALID_POINTER_ID
        mainHandler.removeCallbacks(idleWatchdog)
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
        val p = params
        val opacity = p.overlayOpacity.coerceIn(0f, 0.8f)
        if (opacity > 0.005f) {
            val r = Color.red(p.overlayColorRgb)
            val g = Color.green(p.overlayColorRgb)
            val b = Color.blue(p.overlayColorRgb)
            val fillAlpha = (opacity * 255f).toInt().coerceIn(0, 220)
            val borderAlpha = (opacity * 255f + 45f).toInt().coerceIn(0, 240)
            fillPaint.color = Color.argb(fillAlpha, r, g, b)
            borderPaint.color = Color.argb(borderAlpha, r, g, b)

            val inset = 2f * density
            val radius = 14f * density
            borderRect.set(inset, inset, width - inset, height - inset)
            canvas.drawRoundRect(borderRect, radius, radius, fillPaint)
            canvas.drawRoundRect(borderRect, radius, radius, borderPaint)
        }

        if (p.showTouchFeedback && activePointerId != MotionEvent.INVALID_POINTER_ID) {
            val ringRadius = 32f * density
            canvas.drawCircle(touchX, touchY, ringRadius, indicatorRingPaint)
            val tipX = touchX + currentStick.rx * ringRadius
            val tipY = touchY + currentStick.ry * ringRadius
            canvas.drawLine(touchX, touchY, tipX, tipY, indicatorLinePaint)
            canvas.drawCircle(tipX, tipY, 7f * density, indicatorDotPaint)
        }
    }

    companion object {
        private const val WATCHDOG_INTERVAL_MS = 16L
    }
}
