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
 * Downscale to ~280px, 3-pass box blur (≈ gaussian) and a vibrancy boost.
 * Cheap enough for Helio G85: runs once per wallpaper change on a worker thread.
 */
object WallBlur {
    @Volatile var bitmap: Bitmap? = null
        private set
    /** sharp copy for the 3D parallax wallpaper layer (portrait), null when unused */
    @Volatile var sharp: Bitmap? = null
        private set

    fun dropSharp() { sharp = null }

    fun load(ctx: Context, withSharp: Boolean = false) {
        val wm = WallpaperManager.getInstance(ctx)
        val d: Drawable? = runCatching { wm.drawable }.getOrNull()
        if (d == null) { bitmap = null; sharp = null; return }
        try {
            render(d)
            // live wallpapers can't be redrawn by us: keep the system one there
            sharp = if (withSharp && wm.wallpaperInfo == null) runCatching { renderSharp(ctx, d) }.getOrNull() else null
        } finally {
            // WallpaperManager keeps the full-resolution wallpaper (~10 MB on a 1080p phone)
            // cached in our process; we only needed it to build the small blurred copy.
            runCatching { wm.forgetLoadedWallpaper() }
        }
    }

    private fun render(d: Drawable) {
        val iw = (d.intrinsicWidth.takeIf { it > 0 } ?: 540)
        val ih = (d.intrinsicHeight.takeIf { it > 0 } ?: 960)
        val target = 280f
        val s = target / max(iw, ih)
        val w = max(8, (iw * s).roundToInt())
        val h = max(8, (ih * s).roundToInt())
        val small = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(small)
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        // vibrancy: +45% saturation, minimal brightness lift so the wallpaper stays visible
        val cm = ColorMatrix().apply { setSaturation(1.5f) }
        cm.postConcat(ColorMatrix(floatArrayOf(
            1.03f, 0f, 0f, 0f, 2f,
            0f, 1.03f, 0f, 0f, 2f,
            0f, 0f, 1.03f, 0f, 2f,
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
        val r = max(2, w / 12)
        repeat(3) { boxBlur(px, w, h, r) }
        small.setPixels(px, 0, w, 0, 0, w, h)
        // upscale x2 with bilinear: the image is already blurred, so x3 only cost RAM
        val up = Bitmap.createScaledBitmap(small, w * 2, h * 2, true)
        small.recycle()
        bitmap = up
    }

    /** screen-sized (+15% parallax margin) copy, never larger than the source */
    private fun renderSharp(ctx: Context, d: Drawable): Bitmap {
        val dm = ctx.resources.displayMetrics
        val sw = min(dm.widthPixels, dm.heightPixels)
        val sh = max(dm.widthPixels, dm.heightPixels) + (48 * dm.density).toInt()
        val iw = (d.intrinsicWidth.takeIf { it > 0 } ?: sw)
        val ih = (d.intrinsicHeight.takeIf { it > 0 } ?: sh)
        val s = min(1f, max(sw * 1.15f / iw, sh * 1.15f / ih))
        val w = max(8, (iw * s).roundToInt())
        val h = max(8, (ih * s).roundToInt())
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        if (d is BitmapDrawable && d.bitmap != null) {
            c.drawBitmap(d.bitmap, null, Rect(0, 0, w, h), Paint(Paint.FILTER_BITMAP_FLAG))
        } else {
            d.setBounds(0, 0, w, h); d.draw(c)
        }
        return out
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
 * Liquid-glass rounded material (v5, closer to iOS 26 / One UI 8 glass):
 *  1. blurred, saturated wallpaper sampled exactly behind the view
 *  2. light neutral tint (not a muddy navy)
 *  3. lens edge: the backdrop is re-sampled slightly magnified inside a thin ring,
 *     so the border "bends" the wallpaper like real thick glass
 *  4. specular highlight from the top-left, soft inner shade at the bottom
 *  5. hairline rim
 * Everything is pre-computed in onBoundsChange; draw() is only a few drawRoundRect calls (G85 friendly).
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
    private val lp = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val hp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shp = Paint(Paint.ANTI_ALIAS_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rf = RectF()
    private val loc = IntArray(2)
    private val ring = android.graphics.Path().apply { fillType = android.graphics.Path.FillType.EVEN_ODD }

    private val shaderM = Matrix()
    private val lensM = Matrix()
    private var shaderBmp: Bitmap? = null
    private var shader: BitmapShader? = null
    private var lensShader: BitmapShader? = null
    private var sheenShader: Shader? = null
    private var shadeShader: Shader? = null
    private var rimShader: Shader? = null
    private var lensW = 0f

    init { Parallax.register(this) }

    fun invalidateIfShown() { if (host.isShown) invalidateSelf() }

    override fun onBoundsChange(b: Rect) {
        super.onBoundsChange(b)
        if (b.isEmpty) return
        val d = host.resources.displayMetrics.density
        lensW = min(min(b.width(), b.height()) * 0.18f, max(6f * d, radius * 0.5f))
        ring.reset()
        rf.set(b); ring.addRoundRect(rf, radius, radius, android.graphics.Path.Direction.CW)
        rf.inset(lensW, lensW)
        val ir = max(0f, radius - lensW)
        ring.addRoundRect(rf, ir, ir, android.graphics.Path.Direction.CW)

        val a = (0x2A * sheen).toInt().coerceIn(0, 255)
        sheenShader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.left + b.width() * 0.6f, b.top + min(b.height() * 0.7f, radius * 3f + 1f),
            intArrayOf(Color.argb(a, 255, 255, 255), Color.argb(a / 5, 255, 255, 255), Color.TRANSPARENT),
            floatArrayOf(0f, 0.5f, 1f), Shader.TileMode.CLAMP)
        val shadeH = min(b.height() * 0.4f, radius * 2f + 1f)
        shadeShader = LinearGradient(0f, b.bottom - shadeH, 0f, b.bottom.toFloat(),
            intArrayOf(Color.TRANSPARENT, 0x1F000000), null, Shader.TileMode.CLAMP)
        val sa = Color.alpha(stroke)
        val bright = Color.argb(min(255, (sa * 2.2f).toInt() + 30), 255, 255, 255)
        val mid = Color.argb(max(6, sa / 4), 255, 255, 255)
        val low = Color.argb(min(255, (sa * 1.4f).toInt()), 255, 255, 255)
        rimShader = LinearGradient(b.left.toFloat(), b.top.toFloat(), b.right.toFloat(), b.bottom.toFloat(),
            intArrayOf(bright, mid, mid, low), floatArrayOf(0f, 0.3f, 0.7f, 1f), Shader.TileMode.CLAMP)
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
                lensShader = BitmapShader(bmp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
            }
            host.getLocationOnScreen(loc)
            val dm = host.resources.displayMetrics
            val sw = host.rootView.width.takeIf { it > 0 } ?: dm.widthPixels
            val sh = host.rootView.height.takeIf { it > 0 } ?: dm.heightPixels
            val scale = max(sw / bmp.width.toFloat(), sh / bmp.height.toFloat())
            shaderM.setScale(scale, scale)
            shaderM.postTranslate((sw - bmp.width * scale) / 2f, (sh - bmp.height * scale) / 2f)
            Parallax.apply(shaderM, sw, sh)
            shaderM.postTranslate(b.left - (loc[0] - host.translationX), b.top - (loc[1] - host.translationY))
            shader!!.setLocalMatrix(shaderM)
            p.shader = shader
            p.color = Color.WHITE
            canvas.drawRoundRect(rf, radius, radius, p)
            p.shader = null
            // lens edge: magnified backdrop inside the rim ring
            lensM.set(shaderM)
            lensM.postScale(1.12f, 1.12f, b.exactCenterX(), b.exactCenterY())
            lensShader!!.setLocalMatrix(lensM)
            lp.shader = lensShader
            lp.alpha = 175
            canvas.drawPath(ring, lp)
        }
        p.color = if (bmp != null) tint else Color.argb(max(Color.alpha(tint), 0xE6), Color.red(tint), Color.green(tint), Color.blue(tint))
        canvas.drawRoundRect(rf, radius, radius, p)
        if (bmp != null) {
            // lens catches extra light
            p.color = 0x0AFFFFFF
            canvas.drawPath(ring, p)
        }
        if (sheen > 0f) {
            hp.shader = sheenShader
            canvas.drawRoundRect(rf, radius, radius, hp)
        }
        shp.shader = shadeShader
        canvas.drawRoundRect(rf, radius, radius, shp)
        if (stroke != 0) {
            sp.shader = rimShader
            sp.strokeWidth = strokeW
            val h = strokeW / 2
            rf.set(b.left + h, b.top + h, b.right - h, b.bottom - h)
            canvas.drawRoundRect(rf, radius - h, radius - h, sp)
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
