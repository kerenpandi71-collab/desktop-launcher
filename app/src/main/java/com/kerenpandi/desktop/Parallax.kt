package com.kerenpandi.desktop

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.View
import java.util.Collections
import java.util.WeakHashMap
import kotlin.math.abs
import kotlin.math.max

/**
 * 3D wallpaper parallax (portrait): the launcher draws its own copy of the wallpaper slightly
 * zoomed in and shifts it with the phone tilt, while the icons / widgets shift the other way.
 * Glass panels sample the same transform so the blur stays exactly behind them.
 */
object Parallax {
    /** true while the launcher's own wallpaper layer is shown (glass must follow it) */
    @Volatile var active = false
    var dx = 0f
    var dy = 0f
    var zoom = 1f

    private val glass: MutableSet<GlassDrawable> = Collections.newSetFromMap(WeakHashMap())

    fun register(g: GlassDrawable) { glass.add(g) }

    /** map a wallpaper-space screen transform onto [m] (already bitmap -> screen) */
    fun apply(m: Matrix, sw: Int, sh: Int) {
        if (!active) return
        m.postScale(zoom, zoom, sw / 2f, sh / 2f)
        m.postTranslate(dx, dy)
    }

    /** re-sample every visible glass panel (only a handful of views) */
    fun refreshGlass() {
        for (g in glass.toList()) g.invalidateIfShown()
    }

    fun reset() { active = false; dx = 0f; dy = 0f; zoom = 1f }
}

/** the wallpaper, drawn by the launcher so it can move with the tilt */
class ParallaxWallView(ctx: Context) : View(ctx) {
    private val p = Paint(Paint.FILTER_BITMAP_FLAG)
    private val m = Matrix()
    private val loc = IntArray(2)

    override fun onDraw(c: Canvas) {
        val bmp = WallBlur.sharp?.takeIf { !it.isRecycled } ?: return
        getLocationOnScreen(loc)
        val sw = rootView.width.takeIf { it > 0 } ?: width
        val sh = rootView.height.takeIf { it > 0 } ?: height
        val scale = max(sw / bmp.width.toFloat(), sh / bmp.height.toFloat())
        m.setScale(scale, scale)
        m.postTranslate((sw - bmp.width * scale) / 2f, (sh - bmp.height * scale) / 2f)
        Parallax.apply(m, sw, sh)
        m.postTranslate(-loc[0].toFloat(), -loc[1].toFloat())
        c.drawBitmap(bmp, m, p)
    }
}

/**
 * Smoothed phone tilt in -1..1 (x: left/right, y: forward/back). The rest angle re-centres
 * slowly like iOS, so holding the phone at any angle keeps the picture centred.
 * Gravity sensor at game rate: a few µs per event, fine for Helio G85.
 */
class TiltSensor(ctx: Context, private val onTilt: (Float, Float) -> Unit) : SensorEventListener {
    private val sm = ctx.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val sensor: Sensor? = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY) ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private var running = false
    private var bx = 0f; private var by = 0f
    private var sx = 0f; private var sy = 0f
    private var ex = 0f; private var ey = 0f
    private var first = true

    val available get() = sensor != null

    fun start() {
        if (running || sensor == null) return
        running = true; first = true
        sm?.registerListener(this, sensor, SensorManager.SENSOR_DELAY_GAME)
    }

    fun stop() {
        if (!running) return
        running = false
        sm?.unregisterListener(this)
    }

    override fun onSensorChanged(e: SensorEvent) {
        val gx = e.values[0]; val gy = e.values[1]
        if (first) { bx = gx; by = gy; first = false }
        // slow re-centre (~3 s), fast smoothing of the actual motion
        bx += (gx - bx) * 0.008f
        by += (gy - by) * 0.008f
        val tx = ((gx - bx) / 3.2f).coerceIn(-1f, 1f)
        val ty = ((gy - by) / 3.2f).coerceIn(-1f, 1f)
        sx += (tx - sx) * 0.16f
        sy += (ty - sy) * 0.16f
        if (abs(sx - ex) > 0.004f || abs(sy - ey) > 0.004f) {
            ex = sx; ey = sy
            onTilt(sx, sy)
        }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}
}
