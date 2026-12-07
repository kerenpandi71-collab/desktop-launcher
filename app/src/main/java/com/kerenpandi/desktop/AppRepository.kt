package com.kerenpandi.desktop

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.LinearGradient
import android.graphics.Path
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import kotlin.math.max

data class AppInfo(val label: String, val component: ComponentName, val icon: Bitmap) {
    val key: String get() = component.flattenToString()
    val pkg: String get() = component.packageName
}

class AppRepository(private val ctx: Context) {
    fun load(): List<AppInfo> {
        val pm = ctx.packageManager
        val size = ctx.dp(60).coerceIn(112, 192)
        val shape = Prefs(ctx).iconShape
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .mapNotNull { ri ->
                runCatching {
                    AppInfo(
                        ri.loadLabel(pm).toString(),
                        ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                        IconShaper.shape(ri.loadIcon(pm), size, shape)
                    )
                }.getOrNull()
            }
            .distinctBy { it.key }
            .sortedBy { it.label.lowercase() }
    }
}

object IconShaper {
    /** 0 = squircle (iOS), 1 = circle (One UI / DeX), 2 = rounded square, 3 = teardrop, 4 = system (adaptive icon mask) */
    fun maskPath(shape: Int, size: Float): Path = when (shape) {
        1 -> Path().apply { addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW) }
        2 -> Path().apply { addRoundRect(RectF(0f, 0f, size, size), size * 0.22f, size * 0.22f, Path.Direction.CW) }
        3 -> Path().apply {
            val r = size / 2f
            addRoundRect(RectF(0f, 0f, size, size), floatArrayOf(r, r, r, r, size * 0.16f, size * 0.16f, r, r), Path.Direction.CW)
        }
        else -> squirclePath(size)
    }

    /** the device's own adaptive-icon mask (API 33+), scaled into the rendered icon canvas */
    private fun systemMask(d: Drawable, size: Int): Path? {
        if (Build.VERSION.SDK_INT < 33 || d !is AdaptiveIconDrawable) return null
        val mask = Path(d.iconMask ?: return null)
        val overhang = size / 6
        val s = (size + 2 * overhang) / 108f
        val mtx = Matrix()
        mtx.setScale(s, s)
        mtx.postTranslate(-overhang.toFloat(), -overhang.toFloat())
        mask.transform(mtx)
        return mask
    }

    fun shape(d: Drawable, size: Int, shape: Int = 0): Bitmap {
        val content = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(content)
        if (d is AdaptiveIconDrawable) {
            val o = size / 6
            val bg = d.background
            if (bg != null) { bg.setBounds(-o, -o, size + o, size + o); bg.draw(c) } else c.drawColor(Color.WHITE)
            d.foreground?.let { it.setBounds(-o, -o, size + o, size + o); it.draw(c) }
        } else {
            val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val rc = Canvas(raw)
            d.setBounds(0, 0, size, size)
            d.draw(rc)
            if (opaqueCorners(raw)) {
                c.drawBitmap(raw, 0f, 0f, null)
            } else {
                c.drawColor(Color.WHITE)
                val ins = (size * 0.17f).toInt()
                c.drawBitmap(raw, null, Rect(ins, ins, size - ins, size - ins), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            }
            raw.recycle()
        }
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val oc = Canvas(out)
        val fs = size.toFloat()
        // Respect the user's selected shape for every mode except "System".
        // Previously every adaptive icon was forcibly clipped to the device mask,
        // making the other shape selections appear broken for those apps.
        val sysMask = if (shape == 4) systemMask(d, size) else null
        val mask = sysMask ?: maskPath(shape, fs)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        oc.drawPath(mask, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        oc.drawBitmap(content, 0f, 0f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_ATOP)
        if (sysMask == null) {
            // liquid-glass gloss: soft light from the top, gentle shade at the bottom
            paint.shader = LinearGradient(0f, 0f, 0f, fs,
                intArrayOf(0x2EFFFFFF, 0x08FFFFFF, 0x00000000, 0x14000000),
                floatArrayOf(0f, 0.42f, 0.7f, 1f), Shader.TileMode.CLAMP)
            oc.drawRect(0f, 0f, fs, fs, paint)
            paint.shader = null
            paint.xfermode = null
            // hairline rim so icons separate from any wallpaper
            val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = max(1f, fs / 90f)
                shader = LinearGradient(0f, 0f, fs, fs, intArrayOf(0x66FFFFFF, 0x14FFFFFF, 0x33FFFFFF), null, Shader.TileMode.CLAMP)
            }
            oc.save()
            oc.clipPath(mask)
            oc.drawPath(mask, rim)
            oc.restore()
        }
        content.recycle()
        return out
    }

    private fun opaqueCorners(b: Bitmap): Boolean {
        val m = (b.width * 0.12f).toInt()
        val pts = listOf(m to m, b.width - 1 - m to m, m to b.height - 1 - m, b.width - 1 - m to b.height - 1 - m)
        return pts.all { (x, y) -> Color.alpha(b.getPixel(x, y)) > 230 }
    }
}
