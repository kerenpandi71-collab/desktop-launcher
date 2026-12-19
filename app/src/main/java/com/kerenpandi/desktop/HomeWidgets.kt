package com.kerenpandi.desktop

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.SweepGradient
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import android.text.format.DateFormat
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import java.text.DateFormatSymbols
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Horizontal container for the desktop pages. Each page is a [HomeGrid] placed side by side;
 * the owner moves the whole strip with translationX. A horizontal swipe that starts on an
 * icon or widget is intercepted here so paging works anywhere on the screen.
 */
class HomePager(ctx: Context) : FrameLayout(ctx) {
    var pages = 1
    var onDragStart: ((Float, Float) -> Unit)? = null
    var onTouch: ((MotionEvent) -> Boolean)? = null
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var sx = 0f
    private var sy = 0f

    init { clipChildren = false; clipToPadding = false }

    override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
        if (pages <= 1) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { sx = e.rawX; sy = e.rawY }
            MotionEvent.ACTION_MOVE -> {
                val dx = e.rawX - sx; val dy = e.rawY - sy
                if (abs(dx) > slop && abs(dx) > abs(dy) * 1.3f) { onDragStart?.invoke(sx, sy); return true }
            }
        }
        return false
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean = if (pages <= 1) false else onTouch?.invoke(e) ?: false
}

/** Built-in launcher widgets, drawn directly on a canvas (no nested layouts: cheap on Helio G85). */
object LauncherWidgets {
    const val CLOCK = "clock"
    const val ANALOG = "analog"
    const val CALENDAR = "calendar"
    const val BATTERY = "battery"
    const val DEVICE = "device"
    const val MUSIC = "music"
    const val GLANCE = "glance"
    const val SEARCH = "gsearch"

    val all = listOf(SEARCH, GLANCE, CLOCK, MUSIC, ANALOG, CALENDAR, BATTERY, DEVICE)

    fun label(type: String) = when (type) {
        CLOCK -> "Jam Digital"
        ANALOG -> "Jam Analog"
        CALENDAR -> "Kalender"
        BATTERY -> "Baterai"
        DEVICE -> "RAM & Penyimpanan"
        MUSIC -> "Musik"
        GLANCE -> "Sekilas"
        SEARCH -> "Bar Google"
        else -> "Widget"
    }

    /** default size in cells (columns x rows) */
    fun size(type: String): IntArray = when (type) {
        CLOCK, MUSIC -> intArrayOf(4, 2)
        GLANCE, SEARCH -> intArrayOf(4, 1)
        else -> intArrayOf(2, 2)
    }

    fun create(ctx: Context, type: String): LauncherWidget? = when (type) {
        CLOCK -> ClockWidget(ctx)
        ANALOG -> AnalogWidget(ctx)
        CALENDAR -> CalendarWidget(ctx)
        BATTERY -> BatteryWidget(ctx)
        DEVICE -> DeviceWidget(ctx)
        MUSIC -> MusicWidget(ctx)
        GLANCE -> GlanceWidget(ctx)
        SEARCH -> SearchBarWidget(ctx)
        else -> null
    }
}

abstract class LauncherWidget(ctx: Context) : View(ctx) {
    /** tap at (x, y) inside the widget */
    var onTap: ((Float, Float) -> Unit)? = null
    protected val dens = resources.displayMetrics.density
    private val slop = ViewConfiguration.get(ctx).scaledTouchSlop
    private var downX = 0f
    private var downY = 0f
    private var moved = false

    protected val thin: Typeface = Typeface.create("sans-serif-thin", Typeface.NORMAL)
    protected val light: Typeface = Typeface.create("sans-serif-light", Typeface.NORMAL)
    protected val medium: Typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    protected val bold: Typeface = Typeface.DEFAULT_BOLD

    protected fun tp(tf: Typeface, color: Int = Color.WHITE) = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
        typeface = tf; this.color = color
        setShadowLayer(3f * dens, 0f, 1f * dens, 0x66000000)
    }

    open fun tick() = invalidate()

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(e: MotionEvent): Boolean {
        if (onTap == null) return false
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                downX = e.x; downY = e.y; moved = false
                animate().scaleX(0.96f).scaleY(0.96f).setDuration(90).start()
            }
            MotionEvent.ACTION_MOVE -> if (abs(e.x - downX) > slop || abs(e.y - downY) > slop) moved = true
            MotionEvent.ACTION_UP -> {
                animate().scaleX(1f).scaleY(1f).setDuration(180).start()
                if (!moved) onTap?.invoke(e.x, e.y)
            }
            MotionEvent.ACTION_CANCEL -> animate().scaleX(1f).scaleY(1f).setDuration(180).start()
        }
        return true
    }

    protected fun greeting(hour: Int) = when (hour) {
        in 4..10 -> "Selamat pagi"
        in 11..14 -> "Selamat siang"
        in 15..17 -> "Selamat sore"
        else -> "Selamat malam"
    }

    protected fun fit(p: TextPaint, s: String, maxW: Float): String =
        TextUtils.ellipsize(s, p, max(1f, maxW), TextUtils.TruncateAt.END).toString()
}

/** Big thin digital clock with greeting and date. */
class ClockWidget(ctx: Context) : LauncherWidget(ctx) {
    private val big = tp(thin)
    private val small = tp(medium, 0xE6FFFFFF.toInt())
    private val date = tp(medium, 0xD9FFFFFF.toInt())
    private val dot = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = min(w, h) * 0.13f
        val cal = Calendar.getInstance()
        val is24 = DateFormat.is24HourFormat(context)
        val loc = Locale.getDefault()
        val time = SimpleDateFormat(if (is24) "HH:mm" else "h:mm", loc).format(cal.time)
        val ampm = if (is24) "" else SimpleDateFormat("a", loc).format(cal.time)
        val dateStr = SimpleDateFormat("EEEE, d MMMM", loc).format(cal.time)

        val gs = h * 0.095f
        small.textSize = gs
        date.textSize = h * 0.10f
        big.textSize = h * 0.46f
        val maxW = w - 2 * pad - (if (ampm.isEmpty()) 0f else h * 0.16f)
        while (big.measureText(time) > maxW && big.textSize > 8f) big.textSize *= 0.92f
        val bs = big.textSize

        val greetBase = gs
        val bigBase = greetBase + gs * 0.45f + bs * 0.74f
        val dateBase = bigBase + date.textSize * 1.55f
        val total = dateBase + date.textSize * 0.3f
        val oy = (h - total) / 2f
        val x = pad

        dot.shader = LinearGradient(x, 0f, x + gs, 0f, 0xFFFFB35C.toInt(), 0xFFFF6B8B.toInt(), Shader.TileMode.CLAMP)
        c.drawCircle(x + gs * 0.32f, oy + greetBase - gs * 0.34f, gs * 0.3f, dot)
        c.drawText(greeting(cal.get(Calendar.HOUR_OF_DAY)), x + gs * 0.9f, oy + greetBase, small)
        c.drawText(time, x - bs * 0.04f, oy + bigBase, big)
        if (ampm.isNotEmpty()) {
            small.textSize = h * 0.10f
            c.drawText(ampm, x + big.measureText(time) + h * 0.03f, oy + bigBase, small)
        }
        c.drawText(fit(date, dateStr, w - 2 * pad), x, oy + dateBase, date)
    }
}

/** Minimal premium analog clock: hour dots, rounded hands, accent centre and date. */
class AnalogWidget(ctx: Context) : LauncherWidget(ctx) {
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND }
    private val txt = tp(bold, 0xFFFF8A65.toInt()).apply { textAlign = Paint.Align.CENTER }

    override fun onDraw(c: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f; val cy = height / 2f
        val r = size / 2f * 0.84f
        p.style = Paint.Style.FILL; p.shader = null
        p.color = 0x24000000
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.STROKE; p.strokeWidth = max(1f, r * 0.012f); p.color = 0x40FFFFFF
        c.drawCircle(cx, cy, r, p)
        p.style = Paint.Style.FILL
        for (i in 0 until 12) {
            val a = Math.toRadians(i * 30.0 - 90)
            val quarter = i % 3 == 0
            val rr = r * 0.84f
            val px = cx + rr * cos(a).toFloat(); val py = cy + rr * sin(a).toFloat()
            if (quarter) {
                p.style = Paint.Style.STROKE; p.color = Color.WHITE; p.strokeWidth = r * 0.05f
                val i0 = r * 0.76f; val i1 = r * 0.9f
                c.drawLine(cx + i0 * cos(a).toFloat(), cy + i0 * sin(a).toFloat(), cx + i1 * cos(a).toFloat(), cy + i1 * sin(a).toFloat(), p)
                p.style = Paint.Style.FILL
            } else {
                p.color = 0xB3FFFFFF.toInt()
                c.drawCircle(px, py, r * 0.028f, p)
            }
        }
        val cal = Calendar.getInstance()
        val day = SimpleDateFormat("EEE d", Locale.getDefault()).format(cal.time).uppercase(Locale.getDefault())
        txt.textSize = r * 0.15f
        c.drawText(day, cx, cy + r * 0.48f, txt)

        val m = cal.get(Calendar.MINUTE)
        val h = cal.get(Calendar.HOUR) + m / 60f
        fun hand(deg: Float, len: Float, w: Float, color: Int) {
            val a = Math.toRadians(deg - 90.0)
            p.style = Paint.Style.STROKE; p.strokeWidth = w; p.color = color
            p.setShadowLayer(r * 0.04f, 0f, r * 0.02f, 0x59000000)
            c.drawLine(cx - len * 0.12f * cos(a).toFloat(), cy - len * 0.12f * sin(a).toFloat(),
                cx + len * cos(a).toFloat(), cy + len * sin(a).toFloat(), p)
            p.clearShadowLayer()
        }
        hand(h * 30f, r * 0.5f, r * 0.085f, Color.WHITE)
        hand(m * 6f, r * 0.76f, r * 0.055f, 0xFFF2F4F8.toInt())
        p.style = Paint.Style.FILL
        p.color = 0xFFFF8A65.toInt(); c.drawCircle(cx, cy, r * 0.075f, p)
        p.color = Color.WHITE; c.drawCircle(cx, cy, r * 0.03f, p)
    }
}

/** Month calendar, today highlighted. */
class CalendarWidget(ctx: Context) : LauncherWidget(ctx) {
    private val head = tp(bold, 0xFFFF7A6B.toInt())
    private val wk = tp(medium, 0x99FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
    private val num = tp(medium, 0xF2FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
    private val today = tp(bold, Color.WHITE).apply { textAlign = Paint.Align.CENTER; clearShadowLayer() }
    private val circle = Paint(Paint.ANTI_ALIAS_FLAG)

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = min(w, h) * 0.1f
        val cal = Calendar.getInstance()
        val todayNum = cal.get(Calendar.DAY_OF_MONTH)
        val loc = Locale.getDefault()
        head.textSize = min(h * 0.085f, w * 0.085f)
        c.drawText(SimpleDateFormat("MMMM", loc).format(cal.time).uppercase(loc), pad, pad + head.textSize * 0.85f, head)
        val first = cal.firstDayOfWeek
        val m = cal.clone() as Calendar
        m.set(Calendar.DAY_OF_MONTH, 1)
        val offset = (m.get(Calendar.DAY_OF_WEEK) - first + 7) % 7
        val days = cal.getActualMaximum(Calendar.DAY_OF_MONTH)
        val weeks = ceil((offset + days) / 7f).toInt()
        val top = pad + head.textSize * 1.45f
        val cw = (w - 2 * pad) / 7f
        val ch = (h - top - pad * 0.7f) / (weeks + 1)
        val ts = min(ch * 0.56f, cw * 0.52f)
        wk.textSize = ts * 0.85f; num.textSize = ts; today.textSize = ts
        val names = DateFormatSymbols.getInstance(loc).shortWeekdays
        for (i in 0 until 7) {
            val d = (first - 1 + i) % 7 + 1
            val n = names.getOrNull(d)?.take(1)?.uppercase(loc) ?: ""
            c.drawText(n, pad + cw * (i + 0.5f), top + ch * 0.5f + wk.textSize * 0.36f, wk)
        }
        circle.shader = null
        for (day in 1..days) {
            val idx = offset + day - 1
            val col = idx % 7; val row = idx / 7 + 1
            val x = pad + cw * (col + 0.5f)
            val y = top + ch * (row + 0.5f)
            if (day == todayNum) {
                val rr = min(cw, ch) * 0.46f
                circle.shader = LinearGradient(x - rr, y - rr, x + rr, y + rr, 0xFFFF8A65.toInt(), 0xFFFF5370.toInt(), Shader.TileMode.CLAMP)
                c.drawCircle(x, y, rr, circle)
                c.drawText(day.toString(), x, y + ts * 0.36f, today)
            } else {
                val dow = (first - 1 + col) % 7 + 1
                num.alpha = if (dow == Calendar.SUNDAY) 0x99 else 0xF2
                c.drawText(day.toString(), x, y + ts * 0.36f, num)
            }
        }
    }
}

/** Battery ring with gradient arc. */
class BatteryWidget(ctx: Context) : LauncherWidget(ctx) {
    var level = -1
        set(v) { if (field != v) { field = v; invalidate() } }
    var charging = false
        set(v) { if (field != v) { field = v; invalidate() } }
    private val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND }
    private val big = tp(light).apply { textAlign = Paint.Align.CENTER }
    private val sub = tp(medium, 0xB3FFFFFF.toInt()).apply { textAlign = Paint.Align.CENTER }
    private val rf = RectF()
    private val bolt = Path()

    override fun onDraw(c: Canvas) {
        val size = min(width, height).toFloat()
        if (size <= 0f) return
        val cx = width / 2f; val cy = height / 2f
        val sw = size * 0.085f
        val r = size / 2f * 0.80f - sw / 2f
        rf.set(cx - r, cy - r, cx + r, cy + r)
        p.shader = null; p.strokeWidth = sw; p.color = 0x2EFFFFFF
        c.drawArc(rf, 0f, 360f, false, p)
        if (level >= 0) {
            val low = level <= 20 && !charging
            val c0 = if (low) 0xFFFF6B6B.toInt() else 0xFF34C759.toInt()
            val c1 = if (low) 0xFFFFA36B.toInt() else 0xFF7CF0C0.toInt()
            val sg = SweepGradient(cx, cy, intArrayOf(c0, c1, c0), floatArrayOf(0f, 0.5f, 1f))
            val mtx = Matrix(); mtx.setRotate(-90f, cx, cy); sg.setLocalMatrix(mtx)
            p.shader = sg
            c.drawArc(rf, -90f, max(2f, 360f * level / 100f), false, p)
            p.shader = null
        }
        big.textSize = size * 0.22f
        val txt = if (level >= 0) "$level%" else "--"
        c.drawText(txt, cx, cy + big.textSize * 0.25f, big)
        sub.textSize = size * 0.08f
        val subY = cy + big.textSize * 0.25f + sub.textSize * 1.6f
        if (charging) {
            val s = sub.textSize
            val bx = cx - sub.measureText("Mengisi") / 2f - s * 0.55f
            bolt.reset()
            bolt.moveTo(bx + s * 0.15f, subY - s * 0.85f); bolt.lineTo(bx - s * 0.25f, subY - s * 0.2f)
            bolt.lineTo(bx + s * 0.02f, subY - s * 0.2f); bolt.lineTo(bx - s * 0.12f, subY + s * 0.2f)
            bolt.lineTo(bx + s * 0.3f, subY - s * 0.45f); bolt.lineTo(bx + s * 0.03f, subY - s * 0.45f); bolt.close()
            val f = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF7CF0C0.toInt() }
            c.drawPath(bolt, f)
            c.drawText("Mengisi", cx + s * 0.1f, subY, sub)
        } else c.drawText("Baterai", cx, subY, sub)
    }
}

/** RAM and storage usage bars. */
class DeviceWidget(ctx: Context) : LauncherWidget(ctx) {
    private var ramUsed = 0L; private var ramTotal = 0L
    private var stUsed = 0L; private var stTotal = 0L
    private val title = tp(bold)
    private val lab = tp(medium, 0xB3FFFFFF.toInt())
    private val valP = tp(medium).apply { textAlign = Paint.Align.RIGHT }
    private val pct = tp(light)
    private val bar = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rf = RectF()

    fun set(ru: Long, rt: Long, su: Long, st: Long) {
        ramUsed = ru; ramTotal = rt; stUsed = su; stTotal = st; invalidate()
    }

    private fun gb(b: Long): String {
        val g = b / 1_073_741_824.0
        return if (g >= 100) String.format(Locale.US, "%.0f", g) else String.format(Locale.US, "%.1f", g)
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = min(w, h) * 0.11f
        val s = min(h, w)
        title.textSize = s * 0.085f
        c.drawText("Perangkat", pad, pad + title.textSize * 0.85f, title)
        val blockH = (h - pad * 2 - title.textSize * 1.4f) / 2f
        fun block(i: Int, label: String, used: Long, total: Long, c0: Int, c1: Int) {
            val y0 = pad + title.textSize * 1.4f + blockH * i
            val frac = if (total > 0) (used.toFloat() / total).coerceIn(0f, 1f) else 0f
            pct.textSize = s * 0.15f
            lab.textSize = s * 0.072f; valP.textSize = s * 0.068f
            val base = y0 + blockH * 0.5f
            c.drawText("${(frac * 100).toInt()}%", pad, base, pct)
            c.drawText(label, pad + pct.measureText("100%") * 0.92f + s * 0.02f, base, lab)
            val bh = s * 0.05f
            val by = base + s * 0.07f
            rf.set(pad, by, w - pad, by + bh)
            bar.shader = null; bar.color = 0x2EFFFFFF
            c.drawRoundRect(rf, bh / 2, bh / 2, bar)
            if (frac > 0f) {
                rf.right = pad + max(bh, (w - 2 * pad) * frac)
                bar.shader = LinearGradient(rf.left, 0f, rf.right, 0f, c0, c1, Shader.TileMode.CLAMP)
                c.drawRoundRect(rf, bh / 2, bh / 2, bar)
            }
            if (total > 0 && w > s * 1.4f) c.drawText("${gb(used)} / ${gb(total)} GB", w - pad, base, valP)
        }
        block(0, "RAM", ramUsed, ramTotal, 0xFF6EA8FF.toInt(), 0xFFB07CFF.toInt())
        block(1, "Penyimpanan", stUsed, stTotal, 0xFF3ED6C5.toInt(), 0xFF7CF08A.toInt())
    }
}

/** Now playing: album art, title, artist, progress and transport controls. */
class MusicWidget(ctx: Context) : LauncherWidget(ctx) {
    var title = ""
    var artist = ""
    var art: Bitmap? = null
    var playing = false
    var hasMedia = false
    var progress = 0f
        set(v) { if (abs(field - v) > 0.002f) { field = v; invalidate() } }

    private val tP = tp(bold)
    private val aP = tp(medium, 0xB3FFFFFF.toInt())
    private val p = Paint(Paint.ANTI_ALIAS_FLAG)
    private val artP = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val rf = RectF()
    private val path = Path()
    private val note = ctx.getDrawable(R.drawable.ic_music)?.mutate()
    private val hitPrev = RectF(); private val hitPlay = RectF(); private val hitNext = RectF()
    private val m = Matrix()

    fun setMedia(t: String, a: String, bmp: Bitmap?, isPlaying: Boolean, active: Boolean) {
        title = t; artist = a; art = bmp; playing = isPlaying; hasMedia = active; invalidate()
    }

    /** 0 = previous, 1 = play/pause, 2 = next, 3 = open player */
    fun hit(x: Float, y: Float): Int = when {
        !hasMedia -> 3
        hitPrev.contains(x, y) -> 0
        hitPlay.contains(x, y) -> 1
        hitNext.contains(x, y) -> 2
        else -> 3
    }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        val pad = min(w, h) * 0.12f
        val showArt = w > h * 1.6f
        val asz = h - 2 * pad
        var x0 = pad
        if (showArt) {
            rf.set(pad, pad, pad + asz, pad + asz)
            val rad = asz * 0.18f
            val b = art?.takeIf { !it.isRecycled }
            if (b != null && hasMedia) {
                val sc = max(asz / b.width, asz / b.height)
                m.setScale(sc, sc)
                m.postTranslate(pad + (asz - b.width * sc) / 2f, pad + (asz - b.height * sc) / 2f)
                val sh = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP); sh.setLocalMatrix(m)
                artP.shader = sh
                c.drawRoundRect(rf, rad, rad, artP)
                artP.shader = null
            } else {
                p.shader = LinearGradient(rf.left, rf.top, rf.right, rf.bottom, 0xFFFF7AA8.toInt(), 0xFF7A8BFF.toInt(), Shader.TileMode.CLAMP)
                c.drawRoundRect(rf, rad, rad, p); p.shader = null
                note?.let { d ->
                    val s = (asz * 0.42f).toInt()
                    val l = (rf.centerX() - s / 2f).toInt(); val t = (rf.centerY() - s / 2f).toInt()
                    d.setBounds(l, t, l + s, t + s); d.setTint(Color.WHITE); d.draw(c)
                }
            }
            x0 = pad + asz + pad * 0.9f
        }
        val x1 = w - pad
        val tw = x1 - x0
        tP.textSize = h * 0.125f; aP.textSize = h * 0.10f
        val tt = if (hasMedia) title.ifEmpty { "Tanpa judul" } else "Tidak ada musik"
        val at = if (hasMedia) artist else "Ketuk untuk membuka pemutar"
        c.drawText(fit(tP, tt, tw), x0, pad + tP.textSize * 0.9f, tP)
        c.drawText(fit(aP, at, tw), x0, pad + tP.textSize * 0.9f + aP.textSize * 1.45f, aP)

        // progress
        val py = h * 0.56f
        val bh = max(2f, h * 0.025f)
        rf.set(x0, py, x1, py + bh)
        p.color = 0x33FFFFFF; c.drawRoundRect(rf, bh, bh, p)
        if (hasMedia && progress > 0f) {
            rf.right = x0 + tw * progress.coerceIn(0f, 1f)
            p.color = Color.WHITE; c.drawRoundRect(rf, bh, bh, p)
        }

        // controls
        val cr = min(h * 0.15f, tw * 0.12f)
        val cy = h - pad - cr
        val cx = x0 + tw / 2f
        val gap = min(tw * 0.3f, cr * 3.2f)
        p.color = Color.WHITE
        c.drawCircle(cx, cy, cr, p)
        val dark = 0xFF141B26.toInt()
        val s = cr * 0.9f
        p.color = dark
        if (playing) {
            rf.set(cx - s * 0.36f, cy - s * 0.4f, cx - s * 0.1f, cy + s * 0.4f); c.drawRoundRect(rf, s * 0.06f, s * 0.06f, p)
            rf.set(cx + s * 0.1f, cy - s * 0.4f, cx + s * 0.36f, cy + s * 0.4f); c.drawRoundRect(rf, s * 0.06f, s * 0.06f, p)
        } else {
            path.reset(); path.moveTo(cx - s * 0.28f, cy - s * 0.45f); path.lineTo(cx + s * 0.48f, cy); path.lineTo(cx - s * 0.28f, cy + s * 0.45f); path.close()
            c.drawPath(path, p)
        }
        p.color = if (hasMedia) Color.WHITE else 0x80FFFFFF.toInt()
        fun skip(x: Float, dir: Int) {
            val q = cr * 0.55f
            path.reset()
            for (k in 0..1) {
                val ox = x + dir * (k - 0.5f) * q * 1.0f
                path.moveTo(ox - dir * q * 0.5f, cy - q * 0.55f); path.lineTo(ox + dir * q * 0.5f, cy); path.lineTo(ox - dir * q * 0.5f, cy + q * 0.55f); path.close()
            }
            c.drawPath(path, p)
        }
        skip(cx - gap, -1)
        skip(cx + gap, 1)
        hitPlay.set(cx - cr * 1.4f, cy - cr * 1.4f, cx + cr * 1.4f, cy + cr * 1.4f)
        hitPrev.set(cx - gap - cr * 1.3f, cy - cr * 1.4f, cx - gap + cr * 1.3f, cy + cr * 1.4f)
        hitNext.set(cx + gap - cr * 1.3f, cy - cr * 1.4f, cx + gap + cr * 1.3f, cy + cr * 1.4f)
    }
}
