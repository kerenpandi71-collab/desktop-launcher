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

/** iOS-inspired palette that follows the system light/dark mode. */
object Ui {
    var dark = false

    val TEXT: Int get() = if (dark) 0xFFF5F5F7.toInt() else 0xFF1C1C1E.toInt()
    val TEXT2: Int get() = if (dark) 0x99EBEBF5.toInt() else 0x993C3C43.toInt()
    val PANEL: Int get() = if (dark) 0xF21C1C1E.toInt() else 0xF5F2F2F7.toInt()
    val CARD: Int get() = if (dark) 0xFF2C2C2E.toInt() else 0xFFFFFFFF.toInt()
    val FILL: Int get() = if (dark) 0x3D767680 else 0x1F767680
    val SEP: Int get() = if (dark) 0x33545458 else 0x1F3C3C43
    val HAIR: Int get() = if (dark) 0x26FFFFFF else 0x14000000
    val BLUE: Int get() = if (dark) 0xFF0A84FF.toInt() else 0xFF007AFF.toInt()
    val RIPPLE: Int get() = if (dark) 0x33FFFFFF else 0x1F000000
    const val RED = 0xFFFF3B30.toInt()
    const val GREEN = 0xFF34C759.toInt()
    const val ORANGE = 0xFFFF9500.toInt()
    const val WHITE = 0xFFFFFFFF.toInt()

    /** DeX-like taskbar: deep navy glass. */
    const val BAR = 0xE6111727.toInt()
    const val BAR_TEXT = 0xFFF2F4F8.toInt()
    const val BAR_TEXT2 = 0xB3DDE3EE.toInt()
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
