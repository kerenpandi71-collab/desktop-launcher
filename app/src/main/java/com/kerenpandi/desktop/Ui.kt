package com.kerenpandi.desktop

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import kotlin.math.roundToInt

object Ui {
    const val SURFACE = 0xE61A1D25.toInt()
    const val SURFACE2 = 0xFF272B36.toInt()
    const val STROKE = 0x22FFFFFF
    const val TEXT = 0xFFF2F4F8.toInt()
    const val TEXT2 = 0xFFA9B0BF.toInt()
    const val ACCENT = 0xFF6F8CFF.toInt()
}

fun Context.dp(v: Number): Int = (v.toFloat() * resources.displayMetrics.density).roundToInt()

fun Context.rounded(color: Int, radiusDp: Number, stroke: Int = Ui.STROKE): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
        if (stroke != Color.TRANSPARENT) setStroke(dp(1), stroke)
    }

fun Context.ripple(color: Int, radiusDp: Number, stroke: Int = Color.TRANSPARENT): RippleDrawable {
    val content = rounded(color, radiusDp, stroke)
    val mask = rounded(Color.WHITE, radiusDp, Color.TRANSPARENT)
    return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), content, mask)
}
