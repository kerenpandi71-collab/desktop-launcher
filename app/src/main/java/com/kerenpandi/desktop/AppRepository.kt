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
import android.graphics.Rect
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable

data class AppInfo(val label: String, val component: ComponentName, val icon: Bitmap) {
    val key: String get() = component.flattenToString()
    val pkg: String get() = component.packageName
}

class AppRepository(private val ctx: Context) {
    fun load(): List<AppInfo> {
        val pm = ctx.packageManager
        val size = ctx.dp(60).coerceIn(112, 192)
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        return pm.queryIntentActivities(intent, 0)
            .filter { it.activityInfo.packageName != ctx.packageName }
            .mapNotNull { ri ->
                runCatching {
                    AppInfo(
                        ri.loadLabel(pm).toString(),
                        ComponentName(ri.activityInfo.packageName, ri.activityInfo.name),
                        IconShaper.shape(ri.loadIcon(pm), size)
                    )
                }.getOrNull()
            }
            .distinctBy { it.key }
            .sortedBy { it.label.lowercase() }
    }
}

object IconShaper {
    fun shape(d: Drawable, size: Int): Bitmap {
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
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        oc.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        oc.drawBitmap(content, 0f, 0f, paint)
        content.recycle()
        return out
    }

    private fun opaqueCorners(b: Bitmap): Boolean {
        val m = (b.width * 0.12f).toInt()
        val pts = listOf(m to m, b.width - 1 - m to m, m to b.height - 1 - m, b.width - 1 - m to b.height - 1 - m)
        return pts.all { (x, y) -> Color.alpha(b.getPixel(x, y)) > 230 }
    }
}
