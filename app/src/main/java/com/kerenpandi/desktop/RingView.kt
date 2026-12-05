package com.kerenpandi.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.view.View

/** Battery ring like the iPadOS batteries widget. */
class RingView(ctx: Context) : View(ctx) {
    var level = -1
        set(v) { field = v; invalidate() }
    var charging = false
        set(v) { field = v; invalidate() }

    private val track = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; color = 0x33FFFFFF
    }
    private val arc = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val txt = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Ui.TEXT; textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD
    }
    private val rect = RectF()

    override fun onDraw(canvas: Canvas) {
        val sw = context.dp(7).toFloat()
        val size = minOf(width, height).toFloat()
        val l = (width - size) / 2f + sw
        val t = (height - size) / 2f + sw
        rect.set(l, t, l + size - sw * 2, t + size - sw * 2)
        track.strokeWidth = sw
        arc.strokeWidth = sw
        arc.color = when {
            charging -> 0xFF34C759.toInt()
            level in 0..20 -> 0xFFFF453A.toInt()
            else -> 0xFF30D158.toInt()
        }
        canvas.drawArc(rect, 0f, 360f, false, track)
        if (level >= 0) canvas.drawArc(rect, -90f, 360f * level / 100f, false, arc)
        txt.textSize = size * 0.22f
        val label = if (level >= 0) "$level%" else "--"
        canvas.drawText(label, width / 2f, height / 2f - (txt.descent() + txt.ascent()) / 2f, txt)
    }
}
