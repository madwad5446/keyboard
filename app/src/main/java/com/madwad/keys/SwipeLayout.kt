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

    private fun addPoints(e: MotionEvent) {
        for (h in 0 until e.historySize) pts.add(PointF(e.getHistoricalX(h), e.getHistoricalY(h)))
        pts.add(PointF(e.x, e.y))
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                pts.clear()
                swiping = false
                tracking = ui.swipeActive() && ui.isOnLetter(e.x, e.y)
                downX = e.x
                downY = e.y
                if (tracking) pts.add(PointF(e.x, e.y))
            }
            MotionEvent.ACTION_MOVE -> if (tracking && e.pointerCount == 1) {
                addPoints(e)
                if (!ui.popupShowing() && hypot(e.x - downX, e.y - downY) > ui.swipeThreshold()) {
                    swiping = true
                    rebuildTrail()
                    invalidate()
                    return true
                }
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> tracking = false
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (!swiping) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                addPoints(e)
                rebuildTrail()
                invalidate()
            }
            MotionEvent.ACTION_UP -> {
                addPoints(e)
                val path = ArrayList(pts)
                reset()
                ui.onSwipe(path)
            }
            MotionEvent.ACTION_CANCEL -> reset()
        }
        return true
    }

    private fun reset() {
        swiping = false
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
