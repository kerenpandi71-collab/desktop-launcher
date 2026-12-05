package com.kerenpandi.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.view.MotionEvent
import android.view.View
import java.util.Calendar
import kotlin.math.cos
import kotlin.math.sin

/** iOS batteries widget ring. */
class RingView(ctx: Context) : View(ctx) {
    var level = -1
        set(v) { field = v; invalidate() }
    var charging = false
        set(v) { field = v; invalidate() }
    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val sw = context.dp(8).toFloat()
        val size = minOf(width, height).toFloat()
        val l = (width - size) / 2f + sw / 2
        val t = (height - size) / 2f + sw / 2
        rect.set(l, t, l + size - sw, t + size - sw)
        track.strokeWidth = sw; track.color = Ui.FILL
        arc.strokeWidth = sw
        arc.color = if (level in 0..20 && !charging) Ui.RED else Ui.GREEN
        canvas.drawArc(rect, 0f, 360f, false, track)
        if (level >= 0) canvas.drawArc(rect, -90f, 360f * level / 100f, false, arc)
        txt.color = Ui.TEXT
        txt.textSize = size * 0.24f
        val label = if (level >= 0) "$level" else "--"
        canvas.drawText(label, width / 2f, height / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
    }
}

/** iOS-style analog clock face. */
class AnalogClockView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val num = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL) }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        val cx = width / 2f
        val cy = height / 2f
        val r = size / 2f
        p.style = Paint.Style.FILL
        p.color = if (Ui.dark) 0xFF1C1C1E.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawCircle(cx, cy, r, p)
        num.color = Ui.TEXT
        num.textSize = r * 0.2f
        for (i in 1..12) {
            val a = Math.toRadians(i * 30.0 - 90)
            val x = cx + (r * 0.76f) * cos(a).toFloat()
            val y = cy + (r * 0.76f) * sin(a).toFloat() - (num.descent() + num.ascent()) / 2f
            canvas.drawText(i.toString(), x, y, num)
        }
        val cal = Calendar.getInstance()
        val s = cal.get(Calendar.SECOND)
        val m = cal.get(Calendar.MINUTE) + s / 60f
        val h = cal.get(Calendar.HOUR) + m / 60f
        fun hand(angleDeg: Float, len: Float, width: Float, color: Int, tail: Float = 0f) {
            val a = Math.toRadians(angleDeg - 90.0)
            p.color = color; p.strokeWidth = width; p.style = Paint.Style.STROKE
            canvas.drawLine(
                cx - tail * cos(a).toFloat(), cy - tail * sin(a).toFloat(),
                cx + len * cos(a).toFloat(), cy + len * sin(a).toFloat(), p
            )
        }
        hand(h * 30f, r * 0.45f, r * 0.075f, Ui.TEXT)
        hand(m * 6f, r * 0.66f, r * 0.055f, Ui.TEXT)
        hand(s * 6f, r * 0.72f, r * 0.022f, Ui.ORANGE, r * 0.14f)
        p.style = Paint.Style.FILL
        p.color = Ui.ORANGE
        canvas.drawCircle(cx, cy, r * 0.05f, p)
    }
}

/** iOS Control Center style slider. */
class SliderView(ctx: Context, private val iconRes: Int) : View(ctx) {
    var value = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onTapWhenLocked: (() -> Unit)? = null
    var locked = false

    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val path = Path()
    private val rect = RectF()
    private val icon = ctx.getDrawable(iconRes)?.mutate()

    override fun onDraw(canvas: Canvas) {
        val r = height / 2f
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        path.reset(); path.addRoundRect(rect, r, r, Path.Direction.CW)
        canvas.save()
        canvas.clipPath(path)
        p.color = Ui.FILL
        canvas.drawRect(rect, p)
        p.color = if (Ui.dark) 0xFFEBEBF5.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawRect(0f, 0f, width * value, height.toFloat(), p)
        canvas.restore()
        icon?.let {
            val s = (height * 0.45f).toInt()
            val l = (height - s) / 2
            it.setBounds(l + context.dp(4), l, l + context.dp(4) + s, l + s)
            it.setTint(0xFF8E8E93.toInt())
            it.draw(canvas)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (locked) {
            if (e.actionMasked == MotionEvent.ACTION_UP) onTapWhenLocked?.invoke()
            return true
        }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> {
                value = e.x / width
                onChange?.invoke(value)
            }
        }
        return true
    }
}
