package com.kerenpandi.desktop

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.animation.OvershootInterpolator
import android.widget.LinearLayout
import kotlin.math.abs
import kotlin.math.max

/** macOS-style dock: icons magnify around the finger, tap/long-press resolved by position. */
class DockView(ctx: Context) : LinearLayout(ctx) {
    var onItemClick: ((View) -> Unit)? = null
    var onItemLongClick: ((View) -> Unit)? = null
    var onSwipeDown: (() -> Unit)? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var downX = 0f
    private var downY = 0f
    private var longFired = false
    private var target: View? = null
    private val maxScale = 1.42f

    private val longRunnable = Runnable {
        target?.let {
            longFired = true
            reset()
            performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS)
            onItemLongClick?.invoke(it)
        }
    }

    init {
        orientation = HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        clipChildren = false
        clipToPadding = false
    }

    override fun onInterceptTouchEvent(ev: MotionEvent): Boolean = true

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; longFired = false
                target = childAt(e.x)
                magnify(e.x)
                mainHandler.postDelayed(longRunnable, 450)
            }
            MotionEvent.ACTION_MOVE -> {
                if (abs(e.x - downX) > context.dp(10) || abs(e.y - downY) > context.dp(10)) mainHandler.removeCallbacks(longRunnable)
                if (!longFired) { magnify(e.x); target = childAt(e.x) }
            }
            MotionEvent.ACTION_UP -> {
                mainHandler.removeCallbacks(longRunnable)
                reset()
                if (e.y - downY > context.dp(28)) onSwipeDown?.invoke()
                else if (!longFired) childAt(e.x)?.let { onItemClick?.invoke(it) }
            }
            MotionEvent.ACTION_CANCEL -> {
                mainHandler.removeCallbacks(longRunnable)
                reset()
            }
        }
        return true
    }

    private fun childAt(x: Float): View? {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.tag != null && x >= c.left && x <= c.right) return c
        }
        return null
    }

    private fun magnify(x: Float) {
        val range = context.dp(105).toFloat()
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c.tag == null) continue
            val cx = (c.left + c.right) / 2f
            val f = max(0f, 1f - abs(x - cx) / range)
            val s = 1f + (maxScale - 1f) * f * f
            c.animate().cancel()
            c.pivotX = c.width / 2f
            c.pivotY = c.height.toFloat()
            c.scaleX = s
            c.scaleY = s
        }
    }

    fun reset() {
        for (i in 0 until childCount) {
            getChildAt(i).animate().scaleX(1f).scaleY(1f).setDuration(220)
                .setInterpolator(OvershootInterpolator(1.4f)).start()
        }
    }
}
