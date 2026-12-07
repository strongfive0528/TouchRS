package com.touchrs.app.overlay

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.Handler
import android.os.Looper
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import kotlin.math.hypot

/**
 * Draggable floating quick-control ball:
 * - Short tap: toggles the touch area enabled/disabled.
 * - Drag: repositions anywhere on screen.
 * - Long press: opens TouchRS main activity.
 */
@SuppressLint("ViewConstructor")
class FloatingBallView(
    context: Context,
    private val onToggle: () -> Unit,
    private val onLongPress: () -> Unit,
    private val onMoveBy: (dx: Int, dy: Int) -> Unit,
    private val onDragEnd: () -> Unit,
) : View(context) {

    private val density = resources.displayMetrics.density
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val longPressTimeout = ViewConfiguration.getLongPressTimeout().toLong()
    private val handler = Handler(Looper.getMainLooper())

    private var active = true
    private var dragging = false
    private var longPressTriggered = false
    private var downRawX = 0f
    private var downRawY = 0f
    private var lastRawX = 0f
    private var lastRawY = 0f

    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
    }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textAlign = Paint.Align.CENTER
        textSize = 13f * density
        isFakeBoldText = true
    }

    private val longPressRunnable = Runnable {
        if (!dragging) {
            longPressTriggered = true
            onLongPress()
        }
    }

    fun setTouchPadActive(isActive: Boolean) {
        if (active != isActive) {
            active = isActive
            invalidate()
        }
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val sizePx = (BALL_SIZE_DP * density).toInt()
        setMeasuredDimension(sizePx, sizePx)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                dragging = false
                longPressTriggered = false
                downRawX = event.rawX
                downRawY = event.rawY
                lastRawX = event.rawX
                lastRawY = event.rawY
                handler.postDelayed(longPressRunnable, longPressTimeout)
                alpha = 0.95f
                return true
            }

            MotionEvent.ACTION_MOVE -> {
                val totalDist = hypot(event.rawX - downRawX, event.rawY - downRawY)
                if (!dragging && totalDist > touchSlop) {
                    dragging = true
                    handler.removeCallbacks(longPressRunnable)
                }
                if (dragging) {
                    val dx = (event.rawX - lastRawX).toInt()
                    val dy = (event.rawY - lastRawY).toInt()
                    if (dx != 0 || dy != 0) {
                        lastRawX = event.rawX
                        lastRawY = event.rawY
                        onMoveBy(dx, dy)
                    }
                }
                return true
            }

            MotionEvent.ACTION_UP -> {
                handler.removeCallbacks(longPressRunnable)
                alpha = 0.88f
                if (dragging) {
                    onDragEnd()
                } else if (!longPressTriggered) {
                    onToggle()
                }
                return true
            }

            MotionEvent.ACTION_CANCEL -> {
                handler.removeCallbacks(longPressRunnable)
                alpha = 0.88f
                return true
            }
        }
        return super.onTouchEvent(event)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = (minOf(width, height) / 2f) - 3f * density

        if (active) {
            bgPaint.color = Color.argb(220, 0, 131, 143) // Deep Cyan/Teal
            ringPaint.color = Color.argb(240, 128, 222, 234)
        } else {
            bgPaint.color = Color.argb(200, 69, 90, 100) // Muted BlueGrey
            ringPaint.color = Color.argb(180, 176, 190, 197)
        }

        canvas.drawCircle(cx, cy, radius, bgPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)

        val label = if (active) "RS" else "暂停"
        val textY = cy - (textPaint.descent() + textPaint.ascent()) / 2f
        canvas.drawText(label, cx, textY, textPaint)
    }

    companion object {
        const val BALL_SIZE_DP = 48
    }
}
