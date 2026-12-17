package com.madwad.keys

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.view.MotionEvent
import android.widget.LinearLayout
import kotlin.math.hypot

/**
 * The key area. Taps go straight to the keys; once a finger that started on a
 * letter moves far enough, this layout takes over the touch, draws a trail and
 * hands the path to the keyboard as a swipe.
 */
@SuppressLint("ViewConstructor")
class SwipeLayout(ctx: Context, private val ui: KeyboardUi) : LinearLayout(ctx) {
    private val pts = ArrayList<PointF>()
    private val trail = Path()
    private var downX = 0f
    private var downY = 0f
    private var tracking = false
    private var swiping = false
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }

    init {
        orientation = VERTICAL
        setWillNotDraw(false)
    }

    private var pointerId = -1
    /** True when the finger landed in a gap that no key claimed, so this layout owns it. */
    private var ownGesture = false

    private fun addPoints(e: MotionEvent) {
        val idx = e.findPointerIndex(pointerId)
        if (idx < 0) return
        for (h in 0 until e.historySize) pts.add(PointF(e.getHistoricalX(idx, h), e.getHistoricalY(idx, h)))
        pts.add(PointF(e.getX(idx), e.getY(idx)))
    }

    private fun startTracking(e: MotionEvent, idx: Int) {
        pts.clear()
        swiping = false
        ownGesture = false
        val x = e.getX(idx)
        val y = e.getY(idx)
        tracking = ui.swipeActive() && ui.isOnLetter(x, y)
        pointerId = e.getPointerId(idx)
        downX = x
        downY = y
        if (tracking) pts.add(PointF(x, y))
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> startTracking(e, 0)
            // Another thumb touched down while one was still on a key: follow the new finger.
            MotionEvent.ACTION_POINTER_DOWN -> startTracking(e, e.actionIndex)
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val idx = e.findPointerIndex(pointerId)
                if (idx >= 0) {
                    addPoints(e)
                    if (!ui.popupShowing() && hypot(e.getX(idx) - downX, e.getY(idx) - downY) > ui.swipeThreshold()) {
                        swiping = true
                        rebuildTrail()
                        invalidate()
                        return true
                    }
                }
            }
            MotionEvent.ACTION_POINTER_UP -> if (e.getPointerId(e.actionIndex) == pointerId) tracking = false
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            // Only reached when the finger landed between keys (no key took it).
            MotionEvent.ACTION_DOWN -> {
                if (!tracking) return false
                ownGesture = true
                return true
            }
            MotionEvent.ACTION_MOVE -> {
                if (!swiping && !(ownGesture && tracking)) return swiping || ownGesture
                addPoints(e)
                if (!swiping) {
                    val idx = e.findPointerIndex(pointerId)
                    if (idx >= 0 && hypot(e.getX(idx) - downX, e.getY(idx) - downY) > ui.swipeThreshold()) {
                        swiping = true
                    }
                }
                if (swiping) {
                    rebuildTrail()
                    invalidate()
                }
            }
            MotionEvent.ACTION_POINTER_UP, MotionEvent.ACTION_UP -> {
                if (e.getPointerId(e.actionIndex) == pointerId) {
                    if (swiping) {
                        val idx = e.actionIndex
                        pts.add(PointF(e.getX(idx), e.getY(idx)))
                        val path = ArrayList(pts)
                        reset()
                        ui.onSwipe(path)
                    } else if (ownGesture && tracking) {
                        // A tap in the gap between keys types the nearest letter.
                        val x = downX
                        val y = downY
                        reset()
                        ui.tapNearestLetter(x, y)
                    } else {
                        reset()
                    }
                } else if (e.actionMasked == MotionEvent.ACTION_UP) {
                    reset()
                }
            }
            MotionEvent.ACTION_CANCEL -> reset()
        }
        return true
    }

    private fun reset() {
        swiping = false
        ownGesture = false
        tracking = false
        pts.clear()
        trail.reset()
        invalidate()
    }

    private fun rebuildTrail() {
        trail.reset()
        if (pts.isEmpty()) return
        trail.moveTo(pts[0].x, pts[0].y)
        for (i in 1 until pts.size) trail.lineTo(pts[i].x, pts[i].y)
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (swiping && pts.size > 1) {
            paint.color = ui.trailColor()
            paint.strokeWidth = resources.displayMetrics.density * 6f
            canvas.drawPath(trail, paint)
        }
    }
}
