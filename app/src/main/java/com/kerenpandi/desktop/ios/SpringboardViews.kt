package com.kerenpandi.desktop.ios

import com.example.liquidglass.*
import com.kerenpandi.desktop.R

import android.animation.ValueAnimator
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.Drawable
import android.text.TextUtils
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.SoundEffectConstants
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.LinearInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.content.ContextCompat
import java.util.WeakHashMap
import kotlin.math.PI
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/**
 * An iOS Home Screen icon: squircle bitmap, label, jiggle-mode "−" badge.
 * Handles tap, haptic long-press and the hand-off to drag mode itself.
 */
class AppIconView(context: Context, val iconSize: Int, showLabel: Boolean) : FrameLayout(context) {

    interface Listener {
        fun isEditMode(): Boolean
        fun onIconTap(view: AppIconView)
        fun onIconLongPress(view: AppIconView)
        fun onIconDragStart(view: AppIconView, rawX: Float, rawY: Float)
        fun onIconRemove(view: AppIconView)
    }

    var app: SpringboardApp? = null
        private set
    var listener: Listener? = null
    var fromDock = false

    val iconView = ImageView(context)
    val labelView = TextView(context)
    private val badge = TextView(context)
    private val iconFrame = FrameLayout(context)
    private val column = LinearLayout(context)

    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var lastY = 0f
    private var longPressed = false
    private var moved = false
    private var handedOff = false

    private val longPressRunnable = Runnable {
        longPressed = true
        parent?.requestDisallowInterceptTouchEvent(true)
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        setPressedLook(false)
        listener?.onIconLongPress(this)
    }

    init {
        clipChildren = false
        clipToPadding = false
        column.orientation = LinearLayout.VERTICAL
        column.gravity = Gravity.CENTER_HORIZONTAL
        column.clipChildren = false
        column.clipToPadding = false
        iconFrame.clipChildren = false
        iconFrame.clipToPadding = false
        iconView.scaleType = ImageView.ScaleType.FIT_CENTER
        iconFrame.addView(iconView, LayoutParams(iconSize, iconSize))
        val b = Sb.dp(context, 22f)
        badge.apply {
            text = "−"
            textSize = 17f
            gravity = Gravity.CENTER
            includeFontPadding = false
            setTextColor(Color.BLACK)
            typeface = Sb.font(700)
            background = Sb.circle(0xF2D1D1D6.toInt())
            visibility = View.GONE
            elevation = Sb.dpf(context, 2f)
            setOnClickListener { listener?.onIconRemove(this@AppIconView) }
        }
        iconFrame.addView(badge, LayoutParams(b, b, Gravity.TOP or Gravity.START).apply {
            leftMargin = -Sb.dp(context, 7f)
            topMargin = -Sb.dp(context, 7f)
        })
        column.addView(iconFrame, LinearLayout.LayoutParams(iconSize, iconSize))
        if (showLabel) {
            labelView.apply {
                textSize = 11.5f
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                includeFontPadding = false
                typeface = Sb.font(500)
                setShadowLayer(Sb.dpf(context, 2f), 0f, Sb.dpf(context, 0.5f), 0x66000000)
            }
            column.addView(labelView, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = Sb.dp(context, 5f)
                leftMargin = Sb.dp(context, 2f)
                rightMargin = Sb.dp(context, 2f)
            })
        }
        addView(column, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER))
        isClickable = true
        isFocusable = true
    }

    fun bind(entry: SpringboardApp) {
        if (app?.key != entry.key || app?.icon !== entry.icon) iconView.setImageBitmap(entry.icon)
        app = entry
        labelView.text = entry.label
        contentDescription = entry.label
    }

    fun setEditing(editing: Boolean) {
        badge.visibility = if (editing) View.VISIBLE else View.GONE
        if (!editing) rotation = 0f
    }

    private fun setPressedLook(pressed: Boolean) {
        if (pressed) iconView.setColorFilter(0x59000000, PorterDuff.Mode.SRC_ATOP) else iconView.clearColorFilter()
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        val l = listener ?: return super.onTouchEvent(e)
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY; lastX = downX; lastY = downY
                longPressed = false; moved = false; handedOff = false
                if (l.isEditMode()) {
                    parent?.requestDisallowInterceptTouchEvent(true)
                } else {
                    setPressedLook(true)
                    postDelayed(longPressRunnable, LONG_PRESS_MS)
                }
            }
            MotionEvent.ACTION_MOVE -> {
                lastX = e.rawX; lastY = e.rawY
                if (!handedOff && hypot(e.rawX - downX, e.rawY - downY) > slop) {
                    if (l.isEditMode() || longPressed) {
                        handedOff = true
                        removeCallbacks(longPressRunnable)
                        setPressedLook(false)
                        l.onIconDragStart(this, e.rawX, e.rawY)
                    } else if (!moved) {
                        moved = true
                        removeCallbacks(longPressRunnable)
                        setPressedLook(false)
                    }
                }
            }
            MotionEvent.ACTION_UP -> {
                removeCallbacks(longPressRunnable)
                setPressedLook(false)
                if (!handedOff && !longPressed && !moved && !l.isEditMode()) {
                    playSoundEffect(SoundEffectConstants.CLICK)
                    l.onIconTap(this)
                }
            }
            MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longPressRunnable)
                setPressedLook(false)
            }
        }
        return true
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPressRunnable)
        setPressedLook(false)
        super.onDetachedFromWindow()
    }

    companion object {
        const val LONG_PRESS_MS = 430L
    }
}

/** A fixed iOS grid page (4 columns). Cells never move; icons animate between them when the order changes. */
class HomePageView(context: Context) : ViewGroup(context) {
    var columns = 4
    var rows = 6
    var padH = 0
    var padTop = 0
    var padBottom = 0
    var animateNextLayout = false
    var onEmptyLongPress: ((Float, Float) -> Unit)? = null
    var onEmptyTap: (() -> Unit)? = null

    private val lastPositions = HashMap<String, IntArray>()
    private val slop = ViewConfiguration.get(context).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var longFired = false
    private val emptyLongPress = Runnable {
        longFired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        onEmptyLongPress?.invoke(downX, downY)
    }

    init {
        clipChildren = false
        clipToPadding = false
    }

    private fun cellW() = max(1, (width - padH * 2) / columns)
    private fun cellH() = max(1, (height - padTop - padBottom) / rows)

    fun cellIndexAt(x: Float, y: Float): Int {
        if (width == 0 || height == 0) return -1
        val col = ((x - padH) / cellW()).toInt().coerceIn(0, columns - 1)
        val row = ((y - padTop) / cellH()).toInt().coerceIn(0, rows - 1)
        return row * columns + col
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val h = MeasureSpec.getSize(heightMeasureSpec)
        setMeasuredDimension(w, h)
        val cw = max(1, (w - padH * 2) / columns)
        val ch = max(1, (h - padTop - padBottom) / rows)
        for (i in 0 until childCount) {
            getChildAt(i).measure(
                MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY)
            )
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val cw = cellW()
        val ch = cellH()
        val animate = animateNextLayout
        animateNextLayout = false
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val col = i % columns
            val row = i / columns
            val left = padH + col * cw
            val top = padTop + row * ch
            child.layout(left, top, left + cw, top + ch)
            val key = (child as? AppIconView)?.app?.key ?: continue
            val old = lastPositions[key]
            if (animate && old != null && (old[0] != left || old[1] != top)) {
                child.animate().cancel()
                child.translationX = (old[0] - left).toFloat() + child.translationX
                child.translationY = (old[1] - top).toFloat() + child.translationY
                child.animate().translationX(0f).translationY(0f).setDuration(280).setInterpolator(Sb.EASE_OUT).start()
            } else if (!animate) {
                child.translationX = 0f
                child.translationY = 0f
            }
            lastPositions[key] = intArrayOf(left, top)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; longFired = false
                postDelayed(emptyLongPress, 520)
            }
            MotionEvent.ACTION_MOVE -> if (hypot(e.x - downX, e.y - downY) > slop) removeCallbacks(emptyLongPress)
            MotionEvent.ACTION_UP -> {
                removeCallbacks(emptyLongPress)
                if (!longFired && hypot(e.x - downX, e.y - downY) <= slop) onEmptyTap?.invoke()
            }
            MotionEvent.ACTION_CANCEL -> removeCallbacks(emptyLongPress)
        }
        return true
    }
}

/** Grid with column/row spans, used for Control Center modules. Square units derived from the width. */
class SpanGrid(context: Context, private val columns: Int, private val gapPx: Int) : ViewGroup(context) {
    class LP(val col: Int, val row: Int, val colSpan: Int = 1, val rowSpan: Int = 1) : ViewGroup.LayoutParams(0, 0)

    private fun unit(width: Int) = max(1, (width - paddingLeft - paddingRight - gapPx * (columns - 1)) / columns)

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        val u = unit(w)
        var rowsUsed = 0
        for (i in 0 until childCount) {
            val lp = getChildAt(i).layoutParams as LP
            rowsUsed = max(rowsUsed, lp.row + lp.rowSpan)
            val cw = u * lp.colSpan + gapPx * (lp.colSpan - 1)
            val ch = u * lp.rowSpan + gapPx * (lp.rowSpan - 1)
            getChildAt(i).measure(MeasureSpec.makeMeasureSpec(cw, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(ch, MeasureSpec.EXACTLY))
        }
        val h = paddingTop + paddingBottom + if (rowsUsed == 0) 0 else rowsUsed * u + gapPx * (rowsUsed - 1)
        setMeasuredDimension(w, h)
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val u = unit(width)
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            val lp = child.layoutParams as LP
            val left = paddingLeft + lp.col * (u + gapPx)
            val top = paddingTop + lp.row * (u + gapPx)
            child.layout(left, top, left + child.measuredWidth, top + child.measuredHeight)
        }
    }

    override fun checkLayoutParams(p: ViewGroup.LayoutParams?) = p is LP
    override fun generateDefaultLayoutParams(): ViewGroup.LayoutParams = LP(0, 0)
    override fun generateLayoutParams(p: ViewGroup.LayoutParams?): ViewGroup.LayoutParams = LP(0, 0)
}

/** iOS Control Center slider: a tall rounded pill that fills from the bottom. */
class SbSlider(context: Context, iconRes: Int) : View(context) {
    var value = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onStart: (() -> Boolean)? = null

    private val icon: Drawable? = ContextCompat.getDrawable(context, iconRes)?.mutate()
    private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x3DFFFFFF }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.WHITE }
    private val clip = Path()
    private val rect = RectF()
    private var startY = 0f
    private var startValue = 0f
    private var active = false

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        clip.reset()
        rect.set(0f, 0f, w.toFloat(), h.toFloat())
        val r = min(w, h) / 2.4f
        clip.addRoundRect(rect, r, r, Path.Direction.CW)
    }

    override fun onDraw(canvas: Canvas) {
        canvas.save()
        canvas.clipPath(clip)
        canvas.drawRect(rect, bgPaint)
        val top = height * (1f - value)
        canvas.drawRect(0f, top, width.toFloat(), height.toFloat(), fillPaint)
        canvas.restore()
        icon?.let {
            val s = Sb.dp(context, 24f)
            val l = (width - s) / 2
            val t = height - s - Sb.dp(context, 16f)
            it.setBounds(l, t, l + s, t + s)
            it.setTint(if (top < t + s / 2) 0xFF3A3A3C.toInt() else Color.WHITE)
            it.draw(canvas)
        }
    }

    override fun onTouchEvent(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                active = onStart?.invoke() ?: true
                if (!active) return true
                parent?.requestDisallowInterceptTouchEvent(true)
                startY = e.y; startValue = value
                animate().scaleX(1.04f).scaleY(1.04f).setDuration(120).start()
            }
            MotionEvent.ACTION_MOVE -> if (active) {
                value = startValue - (e.y - startY) / height.coerceAtLeast(1)
                onChange?.invoke(value)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                animate().scaleX(1f).scaleY(1f).setDuration(220).setInterpolator(Sb.SPRING).start()
            }
        }
        return true
    }
}

/** Battery ring used by the Today View widget. */
class BatteryRingView(context: Context) : View(context) {
    var level = 1f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var charging = false
        set(v) { field = v; invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; color = 0x33FFFFFF }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val oval = RectF()

    override fun onDraw(canvas: Canvas) {
        val stroke = Sb.dpf(context, 6f)
        track.strokeWidth = stroke
        arc.strokeWidth = stroke
        arc.color = when {
            charging -> Sb.IOS_GREEN
            level <= 0.2f -> Sb.IOS_RED
            else -> Sb.IOS_GREEN
        }
        val s = min(width, height).toFloat()
        oval.set(stroke, stroke, s - stroke, s - stroke)
        oval.offset((width - s) / 2f, (height - s) / 2f)
        canvas.drawOval(oval, track)
        canvas.drawArc(oval, -90f, 360f * level, false, arc)
    }
}

/** One shared ticker drives the jiggle of every visible icon (cheaper than one animator per icon). */
class JiggleController {
    private val phases = WeakHashMap<View, Float>()
    private var targets: List<View> = emptyList()
    private var animator: ValueAnimator? = null

    fun start(views: List<View>) {
        targets = views
        views.forEach { if (!phases.containsKey(it)) phases[it] = Random.nextFloat() * (2 * PI).toFloat() }
        if (animator == null) {
            animator = ValueAnimator.ofFloat(0f, (2 * PI).toFloat()).apply {
                duration = 280
                repeatCount = ValueAnimator.INFINITE
                interpolator = LinearInterpolator()
                addUpdateListener { va ->
                    val t = va.animatedValue as Float
                    for (v in targets) {
                        val p = phases[v] ?: 0f
                        v.rotation = sin(t + p) * 1.7f
                    }
                }
                start()
            }
        }
    }

    fun stop() {
        animator?.cancel()
        animator = null
        targets.forEach { it.rotation = 0f }
        targets = emptyList()
    }
}

/** Utility: location of [view] relative to [ancestor]'s top-left, in pixels. */
fun Sb.offsetIn(view: View, ancestor: View): Rect {
    val a = IntArray(2)
    val b = IntArray(2)
    view.getLocationInWindow(a)
    ancestor.getLocationInWindow(b)
    val x = a[0] - b[0]
    val y = a[1] - b[1]
    return Rect(x, y, x + view.width, y + view.height)
}
