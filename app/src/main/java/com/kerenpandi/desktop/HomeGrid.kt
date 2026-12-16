package com.kerenpandi.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Free-placement desktop grid (like Samsung DeX / AOSP CellLayout).
 * Icons (1x1) and app widgets (NxM) live in cells, can be dragged to any free cell,
 * widgets can also be resized with edge handles.
 */
class HomeGrid(ctx: Context) : FrameLayout(ctx) {

    class LP(var cx: Int, var cy: Int, var sx: Int, var sy: Int, val id: String) : FrameLayout.LayoutParams(0, 0) {
        // live pixel deltas while resizing a widget
        var dl = 0; var dt = 0; var dr = 0; var db = 0
    }

    var cols = 4; private set
    var rows = 6; private set
    var cellW = 1; private set
    var cellH = 1; private set

    /** dropped past the left (-1) or right (+1) screen edge: owner may move it to another page */
    var onEdgeDrop: ((View, Int) -> Boolean)? = null
    /** called after an item moved / resized so the owner can persist it */
    var onChanged: ((View) -> Unit)? = null
    /** edit mode: icons/widgets follow the finger immediately, no long-press needed */
    var editMode = false
    private var editingBox: WidgetBox? = null
    private val ease = PathInterpolator(0.2f, 0f, 0f, 1f)

    init { clipChildren = false; clipToPadding = false }

    fun setGrid(c: Int, r: Int, cw: Int, ch: Int) { cols = c; rows = r; cellW = cw; cellH = ch; requestLayout() }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        setMeasuredDimension(cols * cellW, rows * cellH)
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as? LP ?: continue
            val w = max(1, lp.sx * cellW - lp.dl + lp.dr)
            val h = max(1, lp.sy * cellH - lp.dt + lp.db)
            c.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(h, MeasureSpec.EXACTLY))
        }
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            val lp = c.layoutParams as? LP ?: continue
            val x = lp.cx * cellW + lp.dl
            val y = lp.cy * cellH + lp.dt
            c.layout(x, y, x + c.measuredWidth, y + c.measuredHeight)
        }
    }

    fun isFree(cx: Int, cy: Int, sx: Int, sy: Int, ignore: View?): Boolean {
        val occupied = ArrayList<Int>()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child === ignore) continue
            val lp = child.layoutParams as? LP ?: continue
            occupied.add(lp.cx); occupied.add(lp.cy); occupied.add(lp.sx); occupied.add(lp.sy)
        }
        RustEngine.isAreaFree(cols, rows, cx, cy, sx, sy, occupied.toIntArray())?.let { return it }

        if (cx < 0 || cy < 0 || sx <= 0 || sy <= 0 || cx + sx > cols || cy + sy > rows) return false
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child === ignore) continue
            val lp = child.layoutParams as? LP ?: continue
            if (cx < lp.cx + lp.sx && cx + sx > lp.cx && cy < lp.cy + lp.sy && cy + sy > lp.cy) return false
        }
        return true
    }

    /** nearest free area to (px,py), or null when the grid is full */
    fun findFree(sx: Int, sy: Int, px: Int = 0, py: Int = 0, ignore: View? = null): IntArray? {
        val occupied = ArrayList<Int>()
        for (i in 0 until childCount) {
            val child = getChildAt(i)
            if (child === ignore) continue
            val lp = child.layoutParams as? LP ?: continue
            occupied.add(lp.cx); occupied.add(lp.cy); occupied.add(lp.sx); occupied.add(lp.sy)
        }
        RustEngine.findFreeCell(cols, rows, sx, sy, px, py, occupied.toIntArray())?.let { return it }

        var best: IntArray? = null
        var bestD = Int.MAX_VALUE
        for (y in 0..rows - sy) for (x in 0..cols - sx) {
            if (!isFree(x, y, sx, sy, ignore)) continue
            val d = (x - px) * (x - px) + (y - py) * (y - py)
            if (d < bestD) { bestD = d; best = intArrayOf(x, y) }
        }
        return best
    }

    private fun itemAt(cx: Int, cy: Int, ignore: View): View? {
        for (i in 0 until childCount) {
            val c = getChildAt(i)
            if (c === ignore) continue
            val lp = c.layoutParams as? LP ?: continue
            if (cx >= lp.cx && cx < lp.cx + lp.sx && cy >= lp.cy && cy < lp.cy + lp.sy) return c
        }
        return null
    }

    /** move v to the cell under its current translation; swaps with a same-size item */
    fun drop(v: View) {
        val lp = v.layoutParams as LP
        val px = v.left + v.translationX
        val py = v.top + v.translationY
        val centre = px + v.width / 2f
        val edge = when {
            centre < cellW * 0.25f -> -1
            centre > width - cellW * 0.25f -> 1
            else -> 0
        }
        if (edge != 0 && onEdgeDrop?.invoke(v, edge) == true) return
        val nx = (px / cellW).roundToInt().coerceIn(0, max(0, cols - lp.sx))
        val ny = (py / cellH).roundToInt().coerceIn(0, max(0, rows - lp.sy))
        var tx = lp.cx; var ty = lp.cy
        if (isFree(nx, ny, lp.sx, lp.sy, v)) { tx = nx; ty = ny }
        else {
            val other = itemAt(nx, ny, v)
            val olp = other?.layoutParams as? LP
            if (other != null && olp != null && olp.sx == lp.sx && olp.sy == lp.sy && olp.cx == nx && olp.cy == ny) {
                // swap
                val ox = other.left.toFloat(); val oy = other.top.toFloat()
                olp.cx = lp.cx; olp.cy = lp.cy
                other.translationX = ox - olp.cx * cellW; other.translationY = oy - olp.cy * cellH
                other.animate().translationX(0f).translationY(0f).setDuration(220).setInterpolator(ease).start()
                onChanged?.invoke(other)
                tx = nx; ty = ny
            }
        }
        lp.cx = tx; lp.cy = ty
        v.translationX = px - tx * cellW
        v.translationY = py - ty * cellH
        val sc = if (editMode) 0.94f else 1f
        v.animate().translationX(0f).translationY(0f).scaleX(sc).scaleY(sc).setDuration(220).setInterpolator(ease).start()
        v.elevation = 0f
        requestLayout()
        onChanged?.invoke(v)
    }

    fun endEdit() { editingBox?.setEditing(false); editingBox = null }

    internal fun beginEdit(b: WidgetBox) { if (editingBox !== b) endEdit(); editingBox = b }

    /** icon behaviour: tap = click, long-press = lift; drag = move, release without moving = menu */
    @SuppressLint("ClickableViewAccessibility")
    fun makeDraggable(v: View, onClick: () -> Unit, onMenu: (View) -> Unit) {
        val slop = ViewConfiguration.get(context).scaledTouchSlop
        var downX = 0f; var downY = 0f
        var lifted = false; var dragging = false; var cancelled = false
        val longRun = Runnable {
            lifted = true
            endEdit()
            v.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            v.isPressed = false
            v.elevation = 24f
            v.animate().scaleX(1.1f).scaleY(1.1f).setDuration(120).start()
            v.parent?.requestDisallowInterceptTouchEvent(true)
        }
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = e.rawX; downY = e.rawY; lifted = false; dragging = false; cancelled = false
                    // outside edit mode the desktop pager may still take a horizontal swipe
                    if (editMode) v.parent?.requestDisallowInterceptTouchEvent(true)
                    if (editMode) {
                        lifted = true; endEdit()
                        v.elevation = 24f
                        v.animate().scaleX(1.08f).scaleY(1.08f).setDuration(100).start()
                    } else {
                        v.isPressed = true
                        v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).setInterpolator(ease).start()
                        v.postDelayed(longRun, (ViewConfiguration.getLongPressTimeout() * 0.8f).toLong())
                    }
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX - downX; val dy = e.rawY - downY
                    val moved = abs(dx) > slop || abs(dy) > slop
                    if (!lifted) {
                        // tolerate finger jitter before the long-press fires
                        if (abs(dx) > slop * 2 || abs(dy) > slop * 2) { v.removeCallbacks(longRun); v.isPressed = false; cancelled = true }
                    } else {
                        if (!dragging && moved) dragging = true
                        if (dragging) { v.translationX = dx; v.translationY = dy }
                    }
                }
                MotionEvent.ACTION_UP -> {
                    v.removeCallbacks(longRun); v.isPressed = false
                    when {
                        dragging -> drop(v)
                        lifted && editMode -> settleEdit(v)
                        lifted -> { settle(v); onMenu(v) }
                        !cancelled -> { springBack(v); onClick() }
                    }
                }
                MotionEvent.ACTION_CANCEL -> {
                    v.removeCallbacks(longRun); v.isPressed = false
                    if (dragging) drop(v) else springBack(v)
                }
            }
            true
        }
    }

    private fun settleEdit(v: View) {
        v.elevation = 0f
        v.animate().scaleX(0.94f).scaleY(0.94f).translationX(0f).translationY(0f).setDuration(160).setInterpolator(ease).start()
    }

    private fun settle(v: View) {
        v.elevation = 0f
        v.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(160).setInterpolator(ease).start()
    }

    /** bouncy release: overshoots slightly then settles, like iOS key pop */
    private fun springBack(v: View) {
        v.elevation = 0f
        v.animate().scaleX(1f).scaleY(1f).translationX(0f).translationY(0f).setDuration(260).setInterpolator(OvershootInterpolator(2.2f)).start()
    }

    /** snap a resized widget box to whole cells */
    internal fun commitResize(b: WidgetBox) {
        val lp = b.layoutParams as LP
        val l = lp.cx * cellW + lp.dl
        val t = lp.cy * cellH + lp.dt
        val r = (lp.cx + lp.sx) * cellW + lp.dr
        val btm = (lp.cy + lp.sy) * cellH + lp.db
        var ncx = (l.toFloat() / cellW).roundToInt().coerceIn(0, cols - 1)
        var ncy = (t.toFloat() / cellH).roundToInt().coerceIn(0, rows - 1)
        val ncr = (r.toFloat() / cellW).roundToInt().coerceIn(ncx + 1, cols)
        val ncb = (btm.toFloat() / cellH).roundToInt().coerceIn(ncy + 1, rows)
        val nsx = ncr - ncx; val nsy = ncb - ncy
        lp.dl = 0; lp.dt = 0; lp.dr = 0; lp.db = 0
        if (isFree(ncx, ncy, nsx, nsy, b)) { lp.cx = ncx; lp.cy = ncy; lp.sx = nsx; lp.sy = nsy }
        else { ncx = lp.cx; ncy = lp.cy }
        requestLayout()
        onChanged?.invoke(b)
    }
}

/** Hosts an Android app widget; long-press enters edit mode (move, resize with handles, delete). */
@SuppressLint("ViewConstructor")
class WidgetBox(ctx: Context, private val grid: HomeGrid, private val onDelete: (WidgetBox) -> Unit) : FrameLayout(ctx) {
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private val d = resources.displayMetrics.density
    private val handleR = 7f * d
    private val hitZone = (26f * d).toInt()
    private val delR = 13f * d
    private var editing = false
    private var downX = 0f; private var downY = 0f
    private var fired = false
    private var mode = 0 // 0 none, 1 move, 2 left, 3 top, 4 right, 5 bottom
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2f * d; color = 0xFF7FB0FF.toInt() }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt() }
    private val del = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE5484D.toInt() }
    private val x = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); strokeWidth = 2.2f * d; strokeCap = Paint.Cap.ROUND }
    private val rf = RectF()

    private val longRun = Runnable {
        fired = true
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        setEditing(true)
        mode = 1
        parent?.requestDisallowInterceptTouchEvent(true)
    }

    init { setWillNotDraw(false); clipChildren = false }

    fun setEditing(on: Boolean) {
        editing = on
        if (on) grid.beginEdit(this)
        invalidate()
    }

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        if (!editing) return
        val i = handleR
        rf.set(i, i, width - i, height - i)
        canvas.drawRoundRect(rf, 16f * d, 16f * d, stroke)
        val cx = width / 2f; val cy = height / 2f
        for ((hx, hy) in listOf(i to cy, width - i to cy, cx to i, cx to height - i)) {
            canvas.drawCircle(hx, hy, handleR, fill)
            canvas.drawCircle(hx, hy, handleR, stroke)
        }
        // delete badge (top-left)
        val dx = delR + 2 * d; val dy = delR + 2 * d
        canvas.drawCircle(dx, dy, delR, del)
        val s = delR * 0.42f
        canvas.drawLine(dx - s, dy - s, dx + s, dy + s, x)
        canvas.drawLine(dx + s, dy - s, dx - s, dy + s, x)
    }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (editing) return true
        if (grid.editMode && e.actionMasked == MotionEvent.ACTION_DOWN) { setEditing(true); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downX = e.rawX; downY = e.rawY; fired = false; postDelayed(longRun, ViewConfiguration.getLongPressTimeout().toLong()) }
            MotionEvent.ACTION_MOVE -> if (abs(e.rawX - downX) > slop || abs(e.rawY - downY) > slop) removeCallbacks(longRun)
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> removeCallbacks(longRun)
        }
        return fired
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        val lp = layoutParams as HomeGrid.LP
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.rawX; downY = e.rawY
                if (!editing) { fired = false; postDelayed(longRun, ViewConfiguration.getLongPressTimeout().toLong()); return true }
                val ex = e.x; val ey = e.y
                if (ex < delR * 2.6f && ey < delR * 2.6f) { onDelete(this); return true }
                mode = when {
                    ex < hitZone -> 2
                    ex > width - hitZone -> 4
                    ey < hitZone -> 3
                    ey > height - hitZone -> 5
                    else -> 1
                }
                parent?.requestDisallowInterceptTouchEvent(true)
            }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - downX; val dy = e.rawY - downY
                if (!editing) { if (abs(dx) > slop || abs(dy) > slop) removeCallbacks(longRun); return true }
                val minW = grid.cellW; val minH = grid.cellH
                when (mode) {
                    1 -> { translationX = dx; translationY = dy }
                    2 -> { lp.dl = min(dx.toInt(), lp.sx * grid.cellW - minW).coerceAtLeast(-lp.cx * grid.cellW); requestLayout() }
                    4 -> { lp.dr = max(dx.toInt(), minW - lp.sx * grid.cellW).coerceAtMost((grid.cols - lp.cx - lp.sx) * grid.cellW); requestLayout() }
                    3 -> { lp.dt = min(dy.toInt(), lp.sy * grid.cellH - minH).coerceAtLeast(-lp.cy * grid.cellH); requestLayout() }
                    5 -> { lp.db = max(dy.toInt(), minH - lp.sy * grid.cellH).coerceAtMost((grid.rows - lp.cy - lp.sy) * grid.cellH); requestLayout() }
                }
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                removeCallbacks(longRun)
                if (editing) {
                    when (mode) {
                        1 -> if (translationX != 0f || translationY != 0f) grid.drop(this)
                        2, 3, 4, 5 -> grid.commitResize(this)
                    }
                }
                mode = 0
                fired = false
            }
        }
        return true
    }
}
