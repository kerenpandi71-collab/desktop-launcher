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

/** Samsung DeX style analog clock: dark navy face, minute ticks, blue seconds hand. */
class AnalogClockView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }

    override fun onDraw(canvas: Canvas) {
        val size = minOf(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f
        val cy = height / 2f
        val r = size / 2f
        p.style = Paint.Style.FILL
        p.shader = android.graphics.RadialGradient(cx - r * 0.3f, cy - r * 0.3f, r * 1.4f,
            0xFF2A3647.toInt(), 0xFF131B26.toInt(), android.graphics.Shader.TileMode.CLAMP)
        canvas.drawCircle(cx, cy, r, p)
        p.shader = null
        p.style = Paint.Style.STROKE
        for (i in 0 until 60) {
            val a = Math.toRadians(i * 6.0 - 90)
            val major = i % 5 == 0
            val quarter = i % 15 == 0
            val inner = r * (if (quarter) 0.80f else if (major) 0.86f else 0.90f)
            val outer = r * 0.95f
            p.strokeWidth = r * (if (quarter) 0.022f else if (major) 0.012f else 0.006f)
            p.color = if (quarter) 0xFFFFFFFF.toInt() else if (major) 0xCCFFFFFF.toInt() else 0x66FFFFFF
            canvas.drawLine(cx + inner * cos(a).toFloat(), cy + inner * sin(a).toFloat(),
                cx + outer * cos(a).toFloat(), cy + outer * sin(a).toFloat(), p)
        }
        val cal = Calendar.getInstance()
        val s = cal.get(Calendar.SECOND)
        val m = cal.get(Calendar.MINUTE) + s / 60f
        val h = cal.get(Calendar.HOUR) + m / 60f
        fun hand(angleDeg: Float, len: Float, w: Float, color: Int, tail: Float = 0f) {
            val a = Math.toRadians(angleDeg - 90.0)
            p.color = color; p.strokeWidth = w
            canvas.drawLine(cx - tail * cos(a).toFloat(), cy - tail * sin(a).toFloat(),
                cx + len * cos(a).toFloat(), cy + len * sin(a).toFloat(), p)
        }
        hand(h * 30f, r * 0.48f, r * 0.04f, 0xFFF2F4F8.toInt())
        hand(m * 6f, r * 0.70f, r * 0.028f, 0xFFF2F4F8.toInt())
        hand(s * 6f, r * 0.80f, r * 0.012f, 0xFF4C8DF6.toInt(), r * 0.12f)
        p.style = Paint.Style.FILL
        p.color = 0xFF4C8DF6.toInt()
        canvas.drawCircle(cx, cy, r * 0.03f, p)
    }
}

/** iOS Control Center style slider. */
class SliderView(ctx: Context, private val iconRes: Int) : View(ctx) {
    var value = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onTapWhenLocked: (() -> Unit)? = null
    var locked = false
    var fillColor = 0
    var trackColor = 0
    var iconTint = 0xFF8E8E93.toInt()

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
        p.color = if (trackColor != 0) trackColor else Ui.FILL
        canvas.drawRect(rect, p)
        p.color = if (fillColor != 0) fillColor else if (Ui.dark) 0xFFEBEBF5.toInt() else 0xFFFFFFFF.toInt()
        canvas.drawRect(0f, 0f, width * value, height.toFloat(), p)
        canvas.restore()
        icon?.let {
            val s = (height * 0.45f).toInt()
            val l = (height - s) / 2
            it.setBounds(l + context.dp(4), l, l + context.dp(4) + s, l + s)
            it.setTint(iconTint)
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
