package com.kerenpandi.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Path
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin

/** Shared palette: mirrors the Aluminium OS (Material You) colours in [Al]. */
object Ui {
    var dark = false

    val TEXT: Int get() = Al.text
    val TEXT2: Int get() = Al.text2
    val PANEL: Int get() = Al.panel
    val CARD: Int get() = Al.card
    val FILL: Int get() = Al.tile
    val SEP: Int get() = Al.divider
    val HAIR: Int get() = if (dark) 0x26FFFFFF else 0x14000000
    val BLUE: Int get() = Al.accent
    val RIPPLE: Int get() = Al.ripple
    const val RED = 0xFFE5484D.toInt()
    const val GREEN = 0xFF35C25A.toInt()
    const val ORANGE = 0xFFFF9500.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    val BAR: Int get() = Al.shelf
    val BAR_TEXT: Int get() = Al.text
    val BAR_TEXT2: Int get() = Al.text2
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()

fun Context.rounded(color: Int, radiusDp: Number, stroke: Int = Color.TRANSPARENT): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1).coerceAtLeast(1), stroke)
    }

fun Context.ripple(color: Int, radiusDp: Number, stroke: Int = Color.TRANSPARENT, rippleColor: Int = Ui.RIPPLE): RippleDrawable {
    val content = rounded(color, radiusDp, stroke)
    val mask = rounded(Color.WHITE, radiusDp)
    return RippleDrawable(ColorStateList.valueOf(rippleColor), content, mask)
}

/** Superellipse (n=5) — very close to the iOS icon "squircle". */
fun squirclePath(size: Float): Path {
    val p = Path()
    val c = size / 2f
    val n = 5.0
    val steps = 160
    for (i in 0..steps) {
        val t = 2 * PI * i / steps
        val ct = cos(t)
        val st = sin(t)
        val x = c + c * sign(ct) * abs(ct).pow(2.0 / n)
        val y = c + c * sign(st) * abs(st).pow(2.0 / n)
        if (i == 0) p.moveTo(x.toFloat(), y.toFloat()) else p.lineTo(x.toFloat(), y.toFloat())
    }
    p.close()
    return p
}
