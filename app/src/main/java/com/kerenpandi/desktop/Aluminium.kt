package com.kerenpandi.desktop

import android.annotation.SuppressLint
import android.app.WallpaperManager
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.os.Build
import android.view.MotionEvent
import android.view.View
import androidx.core.content.ContextCompat
import androidx.core.graphics.ColorUtils
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * Aluminium OS (Android desktop) palette: flat Material 3 surfaces tinted by the wallpaper
 * (Material You). Follows the system light / dark mode.
 */
object Al {
    var dark = false
    private var hue = 210f
    private var sat = 0.30f

    var shelf = 0; var shelfIcon = 0; var shelfChip = 0
    var panel = 0; var drawer = 0; var tile = 0; var tileIcon = 0; var card = 0; var menu = 0
    var accent = 0; var onAccent = 0
    var text = 0; var text2 = 0; var divider = 0; var ripple = 0
    var pill = 0; var searchBar = 0; var searchIcon = 0
    var widget = 0

    private fun tone(l: Float, s: Float = sat, h: Float = hue) = ColorUtils.HSLToColor(floatArrayOf(h, s, l.coerceIn(0f, 1f)))
    private fun a(c: Int, alpha: Int) = (c and 0x00FFFFFF) or (alpha shl 24)

    fun update(ctx: Context) {
        dark = (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val seed: Int? = runCatching {
            if (Build.VERSION.SDK_INT >= 31) ContextCompat.getColor(ctx, android.R.color.system_accent1_500)
            else if (Build.VERSION.SDK_INT >= 27) WallpaperManager.getInstance(ctx).getWallpaperColors(WallpaperManager.FLAG_SYSTEM)?.primaryColor?.toArgb()
            else null
        }.getOrNull()
        if (seed != null) {
            val hsl = FloatArray(3); ColorUtils.colorToHSL(seed, hsl)
            hue = hsl[0]; sat = hsl[1].coerceIn(0.12f, 0.42f)
        } else { hue = 212f; sat = 0.30f }
        val ns = sat * 0.35f   // neutral (text, shelf)
        if (!dark) {
            shelf = tone(0.975f, ns); shelfIcon = tone(0.22f, ns); shelfChip = 0xFFFFFFFF.toInt()
            panel = tone(0.82f); drawer = tone(0.84f, min(0.5f, sat * 1.25f), hue + 18f)
            tile = tone(0.92f); tileIcon = tone(0.96f); card = tone(0.93f); menu = tone(0.96f, ns)
            accent = tone(0.34f, min(0.55f, sat + 0.15f)); onAccent = 0xFFFFFFFF.toInt()
            text = tone(0.11f, ns); text2 = tone(0.34f, ns); divider = a(tone(0.30f, ns), 0x40); ripple = 0x1F000000
            pill = tone(0.93f, sat, hue + 18f); searchBar = a(tone(0.94f, min(0.6f, sat + 0.2f)), 0xEE); searchIcon = tone(0.30f)
        } else {
            shelf = tone(0.10f, ns); shelfIcon = tone(0.88f, ns); shelfChip = tone(0.20f, ns)
            panel = tone(0.16f); drawer = tone(0.17f, sat, hue + 18f)
            tile = tone(0.24f); tileIcon = tone(0.30f); card = tone(0.22f); menu = tone(0.20f, ns)
            accent = tone(0.78f, min(0.6f, sat + 0.2f)); onAccent = tone(0.14f)
            text = tone(0.93f, ns); text2 = tone(0.74f, ns); divider = a(tone(0.80f, ns), 0x40); ripple = 0x29FFFFFF
            pill = tone(0.25f, sat, hue + 18f); searchBar = a(tone(0.22f), 0xEE); searchIcon = tone(0.82f)
        }
        widget = a(tone(0.15f, sat * 0.8f), 0xD9)
        Ui.dark = dark
    }

    fun fmtDate(d: Date = Date()): String = SimpleDateFormat("EEE, d MMM", Locale.getDefault()).format(d)
}

/** status bar battery: rounded pill with a green fill and the percentage inside (Aluminium) */
class BatteryPill(ctx: Context) : View(ctx) {
    private var level = -1
    private var charging = false
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val t = Paint(Paint.ANTI_ALIAS_FLAG).apply { textAlign = Paint.Align.CENTER; typeface = Typeface.DEFAULT_BOLD }
    private val r = RectF()
    private val bolt = Path()

    fun set(l: Int, c: Boolean) { if (l != level || c != charging) { level = l; charging = c; invalidate() } }

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val boltW = if (charging) 8f * d else 0f
        val w = width - boltW; val h = height.toFloat()
        val rad = h * 0.32f
        r.set(0f, 0f, w, h)
        p.color = 0x8C1F1F1F.toInt(); c.drawRoundRect(r, rad, rad, p)
        val lv = if (level < 0) 0 else level
        val inset = 1.6f * d
        r.set(inset, inset, inset + (w - 2 * inset) * lv / 100f, h - inset)
        p.color = if (lv <= 20 && !charging) 0xFFF2564B.toInt() else 0xFF35C25A.toInt()
        if (r.width() > 0) c.drawRoundRect(r, rad * 0.7f, rad * 0.7f, p)
        t.textSize = h * 0.72f
        t.color = 0xFF0E1A10.toInt()
        c.drawText(if (level >= 0) "$level" else "--", w / 2f, h / 2f - (t.descent() + t.ascent()) / 2f, t)
        if (charging) {
            val x = w + 1.5f * d; val bw = boltW - 2f * d
            bolt.reset()
            bolt.moveTo(x + bw * 0.6f, 0f); bolt.lineTo(x, h * 0.56f); bolt.lineTo(x + bw * 0.45f, h * 0.56f)
            bolt.lineTo(x + bw * 0.35f, h); bolt.lineTo(x + bw, h * 0.42f); bolt.lineTo(x + bw * 0.55f, h * 0.42f); bolt.close()
            p.color = Color.WHITE; c.drawPath(bolt, p)
        }
    }
}

/** Aluminium / Android 16 quick settings slider: filled pill, a gap, a bar thumb, then the track with the icon. */
class AlSlider(ctx: Context, iconRes: Int) : View(ctx) {
    var value = 0.5f
        set(v) { field = v.coerceIn(0f, 1f); invalidate() }
    var onChange: ((Float) -> Unit)? = null
    var onTapWhenLocked: (() -> Unit)? = null
    var locked = false
    var iconRes = iconRes
        set(v) { if (v != field) { field = v; icon = ContextCompat.getDrawable(context, v)?.mutate(); invalidate() } }
    private var icon = ContextCompat.getDrawable(ctx, iconRes)?.mutate()
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()

    override fun onDraw(c: Canvas) {
        val d = resources.displayMetrics.density
        val w = width.toFloat(); val h = height.toFloat()
        val rad = h * 0.30f
        val gap = 5f * d; val thumbW = 4f * d
        val x = (w * value).coerceIn(thumbW / 2, w - thumbW / 2)
        // track (right part)
        p.color = Al.tile
        r.set(min(w, x + gap), 0f, w, h); if (r.width() > 0) c.drawRoundRect(r, rad, rad, p)
        // fill (left part)
        p.color = Al.accent
        r.set(0f, 0f, max(0f, x - gap), h); if (r.width() > rad) c.drawRoundRect(r, rad, rad, p)
        // bar thumb
        r.set(x - thumbW / 2, -2f * d + 2f * d, x + thumbW / 2, h); c.drawRoundRect(r, thumbW, thumbW, p)
        icon?.let {
            val s = (h * 0.42f).toInt()
            val l = (w - h * 0.5f - s / 2f).toInt(); val t = ((h - s) / 2).toInt()
            it.setBounds(l, t, l + s, t + s)
            it.setTint(if (x - gap > l + s) Al.onAccent else Al.text)
            it.draw(c)
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (locked) { if (e.actionMasked == MotionEvent.ACTION_UP) onTapWhenLocked?.invoke(); return true }
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> parent?.requestDisallowInterceptTouchEvent(true)
            MotionEvent.ACTION_MOVE, MotionEvent.ACTION_UP -> { value = e.x / width; onChange?.invoke(value) }
        }
        return true
    }
}

/** "At a glance": date + battery line, drawn straight onto the wallpaper (top-left of the desktop). */
class GlanceWidget(ctx: Context) : LauncherWidget(ctx) {
    var level = -1
    var charging = false
    private val big = tp(Typeface.create("sans-serif", Typeface.NORMAL))
    private val small = tp(medium, 0xE6FFFFFF.toInt())

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = 8f * dens
        big.textSize = min(h * 0.30f, 24f * dens)
        small.textSize = big.textSize * 0.62f
        val date = Al.fmtDate()
        val sub = if (level >= 0) "Baterai $level%" + (if (charging) " · mengisi daya" else "") else ""
        val total = big.textSize + (if (sub.isNotEmpty()) small.textSize * 1.6f else 0f)
        val top = (h - total) / 2f
        c.drawText(fit(big, date, w - 2 * pad), pad, top + big.textSize * 0.9f, big)
        if (sub.isNotEmpty()) c.drawText(fit(small, sub, w - 2 * pad), pad, top + big.textSize + small.textSize * 1.3f, small)
    }
}

/** Google search bar widget: light pill with the G logo, mic and Lens. */
class SearchBarWidget(ctx: Context) : LauncherWidget(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val r = RectF()
    private val g = ContextCompat.getDrawable(ctx, R.drawable.ic_google_g)
    private val mic = ContextCompat.getDrawable(ctx, R.drawable.ic_mic)?.mutate()
    private val lens = ContextCompat.getDrawable(ctx, R.drawable.ic_lens)?.mutate()
    private fun ph() = min(height - 10f * dens, 50f * dens)

    /** 0 = mic, 1 = lens, -1 = search field */
    fun hit(x: Float): Int {
        val ph = ph()
        return when { x > width - ph * 1.05f -> 1; x > width - ph * 1.9f -> 0; else -> -1 }
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val ph = ph(); val top = (h - ph) / 2f
        r.set(2f * dens, top, w - 2f * dens, top + ph)
        p.color = Al.searchBar
        p.setShadowLayer(3f * dens, 0f, 1f * dens, 0x22000000)
        c.drawRoundRect(r, ph / 2, ph / 2, p)
        p.clearShadowLayer()
        val s = (ph * 0.46f).toInt()
        val cy = (top + ph / 2).toInt()
        g?.setBounds((r.left + ph * 0.34f).toInt(), cy - s / 2, (r.left + ph * 0.34f).toInt() + s, cy + s / 2); g?.draw(c)
        val si = (ph * 0.42f).toInt()
        mic?.let { it.setTint(Al.searchIcon); val l = (r.right - ph * 1.45f - si / 2).toInt(); it.setBounds(l, cy - si / 2, l + si, cy + si / 2); it.draw(c) }
        lens?.let { it.setTint(Al.searchIcon); val l = (r.right - ph * 0.6f - si / 2).toInt(); it.setBounds(l, cy - si / 2, l + si, cy + si / 2); it.draw(c) }
    }
}
