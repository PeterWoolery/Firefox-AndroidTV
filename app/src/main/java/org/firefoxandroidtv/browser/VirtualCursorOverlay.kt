package org.firefoxandroidtv.browser

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.SystemClock
import android.util.AttributeSet
import android.view.InputDevice
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View

/**
 * D-pad controlled virtual mouse cursor drawn on top of GeckoEngineView.
 * Supports smooth accelerated pointer movement, hover events, click & hold,
 * edge auto-scrolling, and escaping upward to the top toolbar.
 */
class VirtualCursorOverlay @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : View(context, attrs) {

    var targetView: View? = null
    var onEscapeToToolbar: (() -> Unit)? = null

    var cursorEnabled: Boolean = true
        set(value) {
            field = value
            if (!value) {
                clearPressedDirections()
                releaseActiveTouch()
            }
            invalidate()
        }

    var cursorActive: Boolean = false
        set(value) {
            field = value
            if (!value) {
                clearPressedDirections()
                releaseActiveTouch()
            }
            invalidate()
        }

    private var cursorX: Float = -1f
    private var cursorY: Float = -1f
    private val density = resources.displayMetrics.density

    private var upHeld = false
    private var downHeld = false
    private var leftHeld = false
    private var rightHeld = false
    private var moveStartTimeMs = 0L
    private var topEdgeHoldStartMs = 0L
    private var lastScrollTimeMs = 0L
    private var loopRunning = false

    private var touchDownTimeMs: Long = -1L

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#1C1B22")
        style = Paint.Style.STROKE
        strokeWidth = 2.5f * density
        strokeJoin = Paint.Join.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#00DDFF")
        style = Paint.Style.STROKE
        strokeWidth = 2f * density
    }
    private val pointerPath = Path()

    private val frameRunnable = object : Runnable {
        override fun run() {
            if (!cursorEnabled || !cursorActive || !anyDirectionHeld()) {
                loopRunning = false
                topEdgeHoldStartMs = 0L
                return
            }
            stepCursor()
            postOnAnimation(this)
        }
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w > 0 && h > 0) {
            if (cursorX < 0f || cursorY < 0f) {
                cursorX = w * 0.5f
                cursorY = h * 0.35f
            } else {
                cursorX = cursorX.coerceIn(0f, w.toFloat())
                cursorY = cursorY.coerceIn(0f, h.toFloat())
            }
        }
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (!cursorEnabled || !cursorActive || width <= 0 || height <= 0) return

        val s = density
        pointerPath.reset()
        pointerPath.moveTo(cursorX, cursorY)
        pointerPath.lineTo(cursorX, cursorY + 22f * s)
        pointerPath.lineTo(cursorX + 6.5f * s, cursorY + 16.5f * s)
        pointerPath.lineTo(cursorX + 11f * s, cursorY + 25f * s)
        pointerPath.lineTo(cursorX + 14.5f * s, cursorY + 23f * s)
        pointerPath.lineTo(cursorX + 10f * s, cursorY + 14.5f * s)
        pointerPath.lineTo(cursorX + 17f * s, cursorY + 14.5f * s)
        pointerPath.close()

        if (touchDownTimeMs > 0L) {
            canvas.drawCircle(cursorX, cursorY, 12f * s, ringPaint)
        }
        canvas.drawPath(pointerPath, strokePaint)
        canvas.drawPath(pointerPath, fillPaint)
    }

    fun handleKeyEvent(event: KeyEvent): Boolean {
        if (!cursorEnabled || !cursorActive) return false

        val isDown = event.action == KeyEvent.ACTION_DOWN
        val isUp = event.action == KeyEvent.ACTION_UP

        when (event.keyCode) {
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isDown) {
                    if (!upHeld && cursorY <= 4f && event.repeatCount == 0) {
                        // Tapping UP while already parked at the very top jumps to toolbar
                        clearPressedDirections()
                        onEscapeToToolbar?.invoke()
                        return true
                    }
                    setDirectionHeld(up = true)
                } else if (isUp) {
                    upHeld = false
                    topEdgeHoldStartMs = 0L
                }
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isDown) setDirectionHeld(down = true) else if (isUp) downHeld = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_LEFT -> {
                if (isDown) setDirectionHeld(left = true) else if (isUp) leftHeld = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                if (isDown) setDirectionHeld(right = true) else if (isUp) rightHeld = false
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER,
            KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                if (isDown && event.repeatCount == 0) {
                    dispatchTouchDown()
                } else if (isUp) {
                    dispatchTouchUp()
                }
                return true
            }
            KeyEvent.KEYCODE_PAGE_DOWN,
            KeyEvent.KEYCODE_CHANNEL_DOWN,
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> {
                if (isDown) dispatchWheelScroll(-4.0f)
                return true
            }
            KeyEvent.KEYCODE_PAGE_UP,
            KeyEvent.KEYCODE_CHANNEL_UP,
            KeyEvent.KEYCODE_MEDIA_REWIND -> {
                if (isDown) dispatchWheelScroll(4.0f)
                return true
            }
        }
        return false
    }

    private fun setDirectionHeld(
        up: Boolean = false,
        down: Boolean = false,
        left: Boolean = false,
        right: Boolean = false,
    ) {
        val wasHeld = anyDirectionHeld()
        if (up) upHeld = true
        if (down) downHeld = true
        if (left) leftHeld = true
        if (right) rightHeld = true
        if (!wasHeld) {
            moveStartTimeMs = SystemClock.uptimeMillis()
        }
        if (!loopRunning) {
            loopRunning = true
            postOnAnimation(frameRunnable)
        }
    }

    private fun anyDirectionHeld(): Boolean = upHeld || downHeld || leftHeld || rightHeld

    private fun clearPressedDirections() {
        upHeld = false
        downHeld = false
        leftHeld = false
        rightHeld = false
        loopRunning = false
        topEdgeHoldStartMs = 0L
    }

    private fun stepCursor() {
        if (width <= 0 || height <= 0) return

        val now = SystemClock.uptimeMillis()
        val heldSec = ((now - moveStartTimeMs).coerceAtLeast(0L)) / 1000f
        val speedDp = (6.5f + heldSec * 22f).coerceAtMost(24f)
        val step = speedDp * density

        var dx = 0f
        var dy = 0f
        if (leftHeld) dx -= step
        if (rightHeld) dx += step
        if (upHeld) dy -= step
        if (downHeld) dy += step

        // Normalize diagonal speed
        if (dx != 0f && dy != 0f) {
            dx *= 0.7071f
            dy *= 0.7071f
        }

        val prevX = cursorX
        val prevY = cursorY
        cursorX = (cursorX + dx).coerceIn(0f, (width - 1).toFloat())
        cursorY = (cursorY + dy).coerceIn(0f, (height - 1).toFloat())

        // Edge scrolling when pushing near top or bottom of page
        val edgeZone = height * 0.07f
        if (downHeld && cursorY >= height - edgeZone) {
            throttledWheelScroll(-1.8f, now)
        } else if (upHeld && cursorY <= edgeZone) {
            throttledWheelScroll(1.8f, now)
            if (cursorY <= 2f) {
                if (topEdgeHoldStartMs == 0L) {
                    topEdgeHoldStartMs = now
                } else if (now - topEdgeHoldStartMs > 650L) {
                    clearPressedDirections()
                    onEscapeToToolbar?.invoke()
                    return
                }
            }
        } else {
            topEdgeHoldStartMs = 0L
        }

        if (cursorX != prevX || cursorY != prevY) {
            if (touchDownTimeMs > 0L) {
                dispatchTouchMove()
            } else {
                dispatchHoverMove()
            }
            invalidate()
        }
    }

    private fun throttledWheelScroll(vScroll: Float, now: Long) {
        if (now - lastScrollTimeMs >= 45L) {
            lastScrollTimeMs = now
            dispatchWheelScroll(vScroll)
        }
    }

    private fun dispatchTouchDown() {
        val target = targetView ?: return
        val now = SystemClock.uptimeMillis()
        touchDownTimeMs = now
        val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, cursorX, cursorY, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
        invalidate()
    }

    private fun dispatchTouchMove() {
        val target = targetView ?: return
        if (touchDownTimeMs <= 0L) return
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(touchDownTimeMs, now, MotionEvent.ACTION_MOVE, cursorX, cursorY, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
    }

    private fun dispatchTouchUp() {
        val target = targetView ?: return
        val downTime = if (touchDownTimeMs > 0L) touchDownTimeMs else SystemClock.uptimeMillis()
        val now = SystemClock.uptimeMillis()
        touchDownTimeMs = -1L
        val ev = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_UP, cursorX, cursorY, 0)
        ev.source = InputDevice.SOURCE_TOUCHSCREEN
        target.dispatchTouchEvent(ev)
        ev.recycle()
        invalidate()
    }

    private fun releaseActiveTouch() {
        if (touchDownTimeMs > 0L) {
            val target = targetView
            val downTime = touchDownTimeMs
            touchDownTimeMs = -1L
            if (target != null) {
                val now = SystemClock.uptimeMillis()
                val ev = MotionEvent.obtain(downTime, now, MotionEvent.ACTION_CANCEL, cursorX, cursorY, 0)
                ev.source = InputDevice.SOURCE_TOUCHSCREEN
                target.dispatchTouchEvent(ev)
                ev.recycle()
            }
        }
    }

    private fun dispatchHoverMove() {
        val target = targetView ?: return
        val now = SystemClock.uptimeMillis()
        val ev = MotionEvent.obtain(now, now, MotionEvent.ACTION_HOVER_MOVE, cursorX, cursorY, 0)
        ev.source = InputDevice.SOURCE_MOUSE
        target.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }

    private fun dispatchWheelScroll(vScroll: Float) {
        val target = targetView ?: return
        val now = SystemClock.uptimeMillis()
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_MOUSE
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = cursorX
                y = cursorY
                setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
            }
        )
        val ev = MotionEvent.obtain(
            now,
            now,
            MotionEvent.ACTION_SCROLL,
            1,
            props,
            coords,
            0,
            0,
            1.0f,
            1.0f,
            0,
            0,
            InputDevice.SOURCE_MOUSE,
            0,
        )
        target.dispatchGenericMotionEvent(ev)
        ev.recycle()
    }
}
