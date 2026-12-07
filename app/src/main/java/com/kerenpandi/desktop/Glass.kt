package com.kerenpandi.desktop

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Blurred + saturated copy of the home wallpaper ("liquid glass" backdrop).
 * Downscale to ~96px, 3-pass box blur (≈ gaussian) and a vibrancy boost.
 * Cheap enough for Helio G85: runs once per wallpaper change on a worker thread.
 */
object WallBlur {
    @Volatile var bitmap: Bitmap? = null
        private set

    fun load(ctx: Context) {
        val d: Drawable? = runCatching { WallpaperManager.getInstance(ctx).drawable }.getOrNull()
        if (d == null) { bitmap = null; return }
        val iw = (d.intrinsicWidth.takeIf { it > 0 } ?: 540)
        val ih = (d.intrinsicHeight.takeIf { it > 0 } ?: 960)
        val target = 96f
        val s = target / max(iw, ih)
        val w = max(8, (iw * s).roundToInt())
        val h = max(8, (ih * s).roundToInt())
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(small)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        // vibrancy: +45% saturation, slight brightness lift (iOS-like material)
        val cm = ColorMatrix().apply { setSaturation(1.45f) }
        cm.postConcat(ColorMatrix(floatArrayOf(
            1.04f, 0f, 0f, 0f, 6f,
            0f, 1.04f, 0f, 0f, 6f,
            0f, 0f, 1.04f, 0f, 6f,
            0f, 0f, 0f, 1f, 0f)))
        p.colorFilter = ColorMatrixColorFilter(cm)
        if (d is BitmapDrawable && d.bitmap != null) {
            c.drawBitmap(d.bitmap, null, Rect(0, 0, w, h), p)
        } else {
            val tmp = Bitmap.createBitmap(max(1, iw / 4), max(1, ih / 4), Bitmap.Config.ARGB_8888)
            d.setBounds(0, 0, tmp.width, tmp.height); d.draw(Canvas(tmp))
            c.drawBitmap(tmp, null, Rect(0, 0, w, h), p)
            tmp.recycle()
        }
        val px = IntArray(w * h)
        small.getPixels(px, 0, w, 0, 0, w, h)
        val r = max(2, w / 16)
        repeat(3) { boxBlur(px, w, h, r) }
        small.setPixels(px, 0, w, 0, 0, w, h)
        // upscale x3 with bilinear so the GPU sampler stays silky
        val up = Bitmap.createScaledBitmap(small, w * 3, h * 3, true)
        small.recycle()
        bitmap = up
    }

    private fun boxBlur(px: IntArray, w: Int, h: Int, r: Int) {
        val tmp = IntArray(px.size)
        pass(px, tmp, w, h, r, true)
        pass(tmp, px, w, h, r, false)
    }

    private fun pass(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int, horizontal: Boolean) {
        val len = if (horizontal) w else h
        val lines = if (horizontal) h else w
        val div = 2 * r + 1
        for (l in 0 until lines) {
            var ra = 0; var rr = 0; var rg = 0; var rb = 0
            fun idx(i: Int): Int { val c = min(len - 1, max(0, i)); return if (horizontal) l * w + c else c * w + l }
            for (i in -r..r) { val v = src[idx(i)]; ra += v ushr 24; rr += (v shr 16) and 255; rg += (v shr 8) and 255; rb += v and 255 }
            for (i in 0 until len) {
                dst[idx(i)] = ((ra / div) shl 24) or ((rr / div) shl 16) or ((rg / div) shl 8) or (rb / div)
                val o = src[idx(i - r)]; val n = src[idx(i + r + 1)]
                ra += (n ushr 24) - (o ushr 24)
                rr += ((n shr 16) and 255) - ((o shr 16) and 255)
                rg += ((n shr 8) and 255) - ((o shr 8) and 255)
                rb += (n and 255) - (o and 255)
            }
        }
    }
}

/**
 * Liquid-glass rounded material:
 *  1. blurred, saturated wallpaper sampled exactly behind the view
 *  2. tint layer
 *  3. specular sheen on the top edge (light coming from above)
 *  4. refraction rim: bright top-left edge fading to a softer bottom-right edge
 *  5. faint inner rim for depth
 * Outline is rounded so elevation shadows follow the shape.
 */
class GlassDrawable(
    private val host: View,
    private val tint: Int,
    private val radius: Float,
    private val stroke: Int = 0x26FFFFFF,
    private val strokeW: Float = 1.5f,
    private val useBlur: Boolean = true,
    private val sheen: Float = 1f
) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val ip = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rf = RectF()
    private val loc = IntArray(2)

    private val shaderM = Matrix()
    private var shaderBmp: Bitmap? = null
    private var shader: BitmapShader? = null
    private var sheenShader: Shader? = null
    private var rimShader: Shader? = null

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val a = (0x30 * sheen).toInt().coerceIn(0, 255)
        sheenShader = LinearGradient(0f, b.top.toFloat(), 0f, b.top + min(b.height() * 0.55f, radius * 2.4f + 1f),
            intArrayOf(Color.argb(a, 255, 255, 255), Color.argb(a / 4, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.45f, 1f), Shader.TileMode.CLAMP)
        val sa = Color.alpha(stroke)
        val bright = Color.argb(min(255, (sa * 2.6f).toInt() + 40), 255, 255, 255)
        val mid = Color.argb(max(8, sa / 3), 255, 255, 255)
        val low = Color.argb(min(255, (sa * 1.3f).toInt()), 255, 255, 255)
        rimShader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(bright, mid, mid, low), floatArrayOf(0f, 0.35f, 0.7f, 1f), Shader.TileMode.CLAMP)
    }

    override fun draw(canvas: Canvas) {
        val b = bounds
        if (b.isEmpty) return
        rf.set(b)
        val bmp = if (useBlur) WallBlur.bitmap?.takeIf { !it.isRecycled } else null
        if (bmp != null) {
            if (shaderBmp !== bmp) {
                shaderBmp = bmp
                shader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            host.getLocationOnScreen(loc)
            val dm = host.resources.displayMetrics
            val sw = host.rootView.width.takeIf { it > 0 } ?: dm.widthPixels
            val sh = host.rootView.height.takeIf { it > 0 } ?: dm.heightPixels
            val scale = max(sw / bmp.width.toFloat(), sh / bmp.height.toFloat())
            val ox = (sw - bmp.width * scale) / 2f - (loc[0] - host.translationX)
            val oy = (sh - bmp.height * scale) / 2f - (loc[1] - host.translationY)
            shaderM.setScale(scale, scale)
            shaderM.postTranslate(b.left + ox, b.top + oy)
            shader!!.setLocalMatrix(shaderM)
            p.shader = shader
            p.color = Color.WHITE
            canvas.drawRoundRect(rf, radius, radius, p)
            p.shader = null
        }
        p.color = if (bmp != null) tint else Color.argb(max(Color.alpha(tint), 0xE0), Color.red(tint), Color.green(tint), Color.blue(tint))
        canvas.drawRoundRect(rf, radius, radius, p)
        // specular sheen
        if (sheen > 0f) {
            hp.shader = sheenShader
            canvas.drawRoundRect(rf, radius, radius, hp)
        }
        if (stroke != 0) {
            // refraction rim
            sp.shader = rimShader
            sp.strokeWidth = strokeW
            val h = strokeW / 2
            rf.set(b.left + h, b.top + h, b.right - h, b.bottom - h)
            canvas.drawRoundRect(rf, radius - h, radius - h, sp)
            // inner rim
            ip.color = Color.argb(max(6, Color.alpha(stroke) / 3), 255, 255, 255)
            ip.strokeWidth = strokeW
            val i = strokeW * 2.2f
            rf.set(b.left + i, b.top + i, b.right - i, b.bottom - i)
            val ir = max(0f, radius - i)
            canvas.drawRoundRect(rf, ir, ir, ip)
        }
    }

    override fun getOutline(outline: Outline) {
        outline.setRoundRect(bounds, radius)
        outline.alpha = 1f
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun Number.r(): Int = toFloat().roundToInt()
