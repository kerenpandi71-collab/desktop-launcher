package com.kerenpandi.desktop

import android.app.WallpaperManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.view.View
import kotlin.math.max
import kotlin.math.roundToInt

/** Blurred copy of the home wallpaper, used for frosted glass panels. */
object WallBlur {
    var bitmap: Bitmap? = null
        private set

    fun load(ctx: Context) {
        val d: Drawable? = runCatching { WallpaperManager.getInstance(ctx).drawable }.getOrNull()
        val src: Bitmap = when (d) {
            is BitmapDrawable -> d.bitmap
            null -> { bitmap = null; return }
            else -> {
                val w = max(1, d.intrinsicWidth.takeIf { it > 0 } ?: 540)
                val h = max(1, d.intrinsicHeight.takeIf { it > 0 } ?: 960)
                val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, w, h); d.draw(Canvas(b)); b
            }
        }
        // multi-step downscale = cheap smooth blur (fast on Helio G85)
        var b = src
        var w = src.width
        var h = src.height
        while (w > 64 && h > 64) {
            w = max(1, w / 2); h = max(1, h / 2)
            val n = Bitmap.createScaledBitmap(b, w, h, true)
            if (b !== src) b.recycle()
            b = n
        }
        // grow back a little so the GPU bilinear filter gives a soft result
        val up = Bitmap.createScaledBitmap(b, w * 4, h * 4, true)
        if (b !== src) b.recycle()
        bitmap = up
    }
}

/** Frosted-glass rounded background: blurred wallpaper (if readable) + tint + hairline. */
class GlassDrawable(
    private val host: View,
    private val tint: Int,
    private val radius: Float,
    private val stroke: Int = 0x26FFFFFF,
    private val strokeW: Float = 1.5f,
    private val useBlur: Boolean = true
) : Drawable() {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val sp = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val rf = RectF()
    private val loc = IntArray(2)

    private val shaderM = Matrix()
    private var shaderBmp: Bitmap? = null
    private var shader: BitmapShader? = null

    override fun draw(canvas: Canvas) {
        val b = bounds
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
            // wallpaper is center-cropped to the screen; ignore our own translation animation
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
        // anti-aliased rounded fill, no clipPath (smoother edges, cheaper on Mali-G52)
        p.color = if (bmp != null) tint else Color.argb(max(Color.alpha(tint), 0xE0), Color.red(tint), Color.green(tint), Color.blue(tint))
        canvas.drawRoundRect(rf, radius, radius, p)
        if (stroke != 0) {
            sp.color = stroke; sp.strokeWidth = strokeW
            val h = strokeW / 2
            rf.set(b.left + h, b.top + h, b.right - h, b.bottom - h)
            canvas.drawRoundRect(rf, radius, radius, sp)
        }
    }

    override fun setAlpha(alpha: Int) {}
    override fun setColorFilter(colorFilter: ColorFilter?) {}
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

fun Number.r(): Int = toFloat().roundToInt()
