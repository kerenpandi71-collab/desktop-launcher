package com.kerenpandi.desktop

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.ActivityOptions
import android.app.KeyguardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min

/**
 * 1. Real Back / Home / Recents for the launcher taskbar.
 * 2. Overlay taskbar: a floating liquid-glass dock drawn above every app
 *    (TYPE_ACCESSIBILITY_OVERLAY, so no "draw over apps" permission and no foreground notification).
 */
class NavService : AccessibilityService() {
    companion object {
        const val EXTRA_DRAWER = "open_drawer"
        var instance: NavService? = null
        fun enabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return s.contains(ctx.packageName + "/") && instance != null
        }
        fun act(action: Int): Boolean = instance?.performGlobalAction(action) ?: false
    }

    private val main = Handler(Looper.getMainLooper())
    private lateinit var prefs: Prefs
    private var wm: WindowManager? = null
    private var win: FrameLayout? = null
    private var bar: LinearLayout? = null
    private var handleView: FrameLayout? = null
    private var appsRow: LinearLayout? = null
    private var timeText: TextView? = null
    private var dateText: TextView? = null
    private var attached = false
    private var fgPkg: String? = null
    private var homes: Set<String>? = null
    private val running = LinkedHashSet<String>()
    private val iconCache = HashMap<String, Bitmap>()
    private var iconCacheShape = -1
    private val launchable = HashMap<String, Boolean>()
    private val emphasized = PathInterpolator(0.2f, 0f, 0f, 1f)

    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        when (key) {
            "overlay_tb" -> updateVisibility()
            "icon_shape", "pinned" -> { iconCache.clear(); refreshApps() }
        }
    }

    private val clockTick = object : Runnable {
        override fun run() {
            updateClock()
            if (attached) main.postDelayed(this, 15_000)
        }
    }

    override fun onServiceConnected() {
        instance = this
        prefs = Prefs(this)
        wm = getSystemService(WindowManager::class.java)
        getSharedPreferences("desktop", MODE_PRIVATE).registerOnSharedPreferenceChangeListener(prefListener)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null || event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == "com.android.systemui" || isIme(pkg)) { updateVisibility(); return }
        if (pkg == packageName) {
            fgPkg = pkg
        } else if (isLaunchable(pkg)) {
            fgPkg = pkg
            running.remove(pkg); running.add(pkg)
            while (running.size > 8) running.remove(running.first())
            packageManager.getLaunchIntentForPackage(pkg)?.component?.let { prefs.addRecent(it.flattenToString()) }
        } else if (isHome(pkg)) {
            fgPkg = pkg
        }
        updateVisibility()
        if (attached) refreshApps()
    }

    override fun onInterrupt() {}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (attached) { detach(); updateVisibility() }
    }

    override fun onDestroy() {
        runCatching { getSharedPreferences("desktop", MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(prefListener) }
        detach()
        instance = null
        super.onDestroy()
    }

    // ---------------- visibility ----------------

    private fun isIme(pkg: String): Boolean {
        val ime = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD) ?: return false
        return ime.startsWith("$pkg/")
    }

    private fun isLaunchable(pkg: String): Boolean =
        launchable.getOrPut(pkg) { packageManager.getLaunchIntentForPackage(pkg) != null }

    private fun isHome(pkg: String): Boolean {
        val set = homes ?: packageManager.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), 0)
            .map { it.activityInfo.packageName }.toSet().also { homes = it }
        return pkg in set
    }

    private fun updateVisibility() {
        if (!::prefs.isInitialized) return
        val locked = runCatching { getSystemService(KeyguardManager::class.java).isKeyguardLocked }.getOrDefault(false)
        val fg = fgPkg
        // our own launcher already shows its taskbar, so the overlay stays out of the way there
        val show = prefs.overlayTaskbar && !locked && fg != null && fg != packageName
        if (show && !attached) attach() else if (!show && attached) detach()
    }

    // ---------------- overlay ----------------

    private fun ripple(radius: Float): RippleDrawable {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = radius }
        return RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), null, mask)
    }

    private fun icon(res: Int, sizeDp: Int = 22): FrameLayout = FrameLayout(this).apply {
        addView(ImageView(this@NavService).apply {
            setImageResource(res)
            imageTintList = ColorStateList.valueOf(0xFFEFF3F8.toInt())
        }, FrameLayout.LayoutParams(dp(sizeDp), dp(sizeDp), Gravity.CENTER))
        foreground = ripple(dp(12).toFloat())
        isClickable = true
    }

    private fun spring(v: View, prop: DynamicAnimation.ViewProperty, to: Float, stiffness: Float, damping: Float) {
        SpringAnimation(v, prop).setSpring(SpringForce(to).setStiffness(stiffness).setDampingRatio(damping)).start()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun press(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { spring(view, DynamicAnimation.SCALE_X, 0.86f, 1500f, 1f); spring(view, DynamicAnimation.SCALE_Y, 0.86f, 1500f, 1f) }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { spring(view, DynamicAnimation.SCALE_X, 1f, 420f, 0.42f); spring(view, DynamicAnimation.SCALE_Y, 1f, 420f, 0.42f) }
            }
            false
        }
    }

    private fun divider() = View(this).apply { setBackgroundColor(0x33FFFFFF) }

    @SuppressLint("ClickableViewAccessibility")
    private fun attach() {
        val w = wm ?: return
        val container = FrameLayout(this).apply { clipChildren = false; setPadding(dp(10), dp(10), dp(10), dp(6)) }
        val barH = dp(54)
        val r = dp(20).toFloat()
        val b = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), 0, dp(7), 0)
            elevation = dp(10).toFloat()
            clipChildren = false
        }
        b.background = GlassDrawable(b, 0xE0121A27.toInt(), r, 0x38FFFFFF, max(1f, dp(1).toFloat()), false, 1.1f)

        // apps (opens launcher drawer)
        val apps = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7AA7F7.toInt(), 0xFF4F82E6.toInt())).apply { cornerRadius = dp(13).toFloat() }
            addView(ImageView(this@NavService).apply {
                setImageResource(R.drawable.ic_grid); imageTintList = ColorStateList.valueOf(Color.WHITE)
            }, FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            foreground = ripple(dp(13).toFloat())
            contentDescription = "Aplikasi"
            setOnClickListener { openLauncher(true) }
        }
        press(apps)
        b.addView(apps, LinearLayout.LayoutParams(dp(40), dp(40)))

        val navs = listOf(
            Triple(R.drawable.ic_menu, "Recent", GLOBAL_ACTION_RECENTS),
            Triple(R.drawable.ic_home_circle, "Home", GLOBAL_ACTION_HOME),
            Triple(R.drawable.ic_back, "Kembali", GLOBAL_ACTION_BACK),
        )
        navs.forEachIndexed { i, (res, desc, act) ->
            val v = icon(res).apply { contentDescription = desc; setOnClickListener { performGlobalAction(act) } }
            press(v)
            b.addView(v, LinearLayout.LayoutParams(dp(40), dp(44)).apply { leftMargin = if (i == 0) dp(6) else 0 })
        }

        b.addView(divider(), LinearLayout.LayoutParams(max(1, dp(1)), dp(26)).apply { leftMargin = dp(6); rightMargin = dp(6) })
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        appsRow = row
        b.addView(row, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, barH))
        b.addView(divider(), LinearLayout.LayoutParams(max(1, dp(1)), dp(26)).apply { leftMargin = dp(6); rightMargin = dp(4) })

        val bell = icon(R.drawable.ic_bell, 21).apply { contentDescription = "Notifikasi"; setOnClickListener { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) } }
        press(bell)
        b.addView(bell, LinearLayout.LayoutParams(dp(38), dp(44)))
        val qs = icon(R.drawable.ic_gear, 21).apply { contentDescription = "Panel cepat"; setOnClickListener { performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS) } }
        press(qs)
        b.addView(qs, LinearLayout.LayoutParams(dp(38), dp(44)))

        val clock = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(dp(8), 0, dp(4), 0)
            foreground = ripple(dp(12).toFloat()); isClickable = true
            setOnClickListener { performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) }
        }
        timeText = TextView(this).apply { setTextColor(0xFFF4F6FA.toInt()); textSize = 13f; typeface = Typeface.DEFAULT_BOLD; includeFontPadding = false }
        dateText = TextView(this).apply { setTextColor(0xB3DDE3EE.toInt()); textSize = 10f; includeFontPadding = false }
        clock.addView(timeText)
        clock.addView(dateText, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = dp(3) })
        b.addView(clock, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)))

        val collapse = icon(R.drawable.ic_collapse, 18).apply { contentDescription = "Sembunyikan"; setOnClickListener { setHidden(true) } }
        b.addView(collapse, LinearLayout.LayoutParams(dp(32), dp(44)))

        // swipe down on the bar to hide
        var downY = 0f
        b.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (e.rawY - downY > dp(24)) setHidden(true)
            }
            true
        }
        container.addView(b, FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, barH, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        // handle shown while hidden
        val h = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Tampilkan taskbar"
            addView(View(this@NavService).apply {
                background = GradientDrawable().apply { setColor(0xD9FFFFFF.toInt()); cornerRadius = dp(3).toFloat() }
                elevation = dp(2).toFloat()
            }, FrameLayout.LayoutParams(dp(72), dp(5), Gravity.CENTER))
        }
        h.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) setHidden(false)
            true
        }
        container.addView(h, FrameLayout.LayoutParams(dp(140), dp(26), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))

        bar = b; handleView = h; win = container
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            y = navBarHeight()
            windowAnimations = 0
        }
        if (runCatching { w.addView(container, lp) }.isFailure) { bar = null; win = null; return }
        attached = true
        refreshApps()
        main.removeCallbacks(clockTick); main.post(clockTick)
        if (prefs.overlayHidden) {
            b.visibility = View.GONE; h.visibility = View.VISIBLE
        } else {
            b.alpha = 0f; b.translationY = dp(60).toFloat(); b.scaleX = 0.92f
            b.animate().alpha(1f).setDuration(160).start()
            spring(b, DynamicAnimation.TRANSLATION_Y, 0f, 420f, 0.74f)
            spring(b, DynamicAnimation.SCALE_X, 1f, 420f, 0.6f)
        }
    }

    private fun detach() {
        main.removeCallbacks(clockTick)
        val v = win
        if (v != null) runCatching { wm?.removeViewImmediate(v) }
        win = null; bar = null; handleView = null; appsRow = null; timeText = null; dateText = null
        attached = false
    }

    private fun setHidden(hidden: Boolean) {
        prefs.overlayHidden = hidden
        val b = bar ?: return
        val h = handleView ?: return
        if (hidden) {
            b.animate().translationY(dp(70).toFloat()).alpha(0f).setDuration(170).setInterpolator(emphasized).withEndAction {
                b.visibility = View.GONE
                h.visibility = View.VISIBLE; h.alpha = 0f
                h.animate().alpha(1f).setDuration(150).start()
            }.start()
        } else {
            h.visibility = View.GONE
            b.visibility = View.VISIBLE
            b.alpha = 0f; b.translationY = dp(60).toFloat(); b.scaleX = 0.9f
            b.animate().alpha(1f).setDuration(150).start()
            spring(b, DynamicAnimation.TRANSLATION_Y, 0f, 420f, 0.72f)
            spring(b, DynamicAnimation.SCALE_X, 1f, 400f, 0.58f)
        }
    }

    private fun navBarHeight(): Int {
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        val gestural = runCatching { Settings.Secure.getInt(contentResolver, "navigation_mode", 0) }.getOrDefault(0) == 2
        val h = if (id > 0) resources.getDimensionPixelSize(id) else 0
        return if (gestural) min(h, dp(16)) else h
    }

    private fun appIcon(pkg: String): Bitmap? {
        val shape = prefs.iconShape
        if (shape != iconCacheShape) { iconCache.clear(); iconCacheShape = shape }
        iconCache[pkg]?.let { return it }
        val bmp = runCatching { IconShaper.shape(packageManager.getApplicationIcon(pkg), dp(40).coerceIn(80, 160), shape) }.getOrNull() ?: return null
        iconCache[pkg] = bmp
        return bmp
    }

    private fun refreshApps() {
        val row = appsRow ?: return
        val pkgs = LinkedHashSet<String>()
        prefs.pinned.mapNotNullTo(pkgs) { ComponentName.unflattenFromString(it)?.packageName }
        running.reversed().forEach { pkgs.add(it) }
        prefs.recents.mapNotNullTo(pkgs) { ComponentName.unflattenFromString(it)?.packageName }
        pkgs.remove(packageName)
        val screenW = resources.displayMetrics.widthPixels
        val fixed = dp(10 * 2 + 14 + 40 + 6 + 120 + 24 + 76 + 70 + 32)
        val maxIcons = ((screenW - fixed) / dp(44)).coerceIn(0, 7)
        val list = pkgs.filter { isLaunchable(it) }.take(maxIcons)
        row.removeAllViews()
        row.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
        list.forEach { pkg ->
            val cell = FrameLayout(this).apply {
                foreground = ripple(dp(12).toFloat())
                isClickable = true
                clipChildren = false
            }
            cell.addView(ImageView(this).apply { appIcon(pkg)?.let { setImageBitmap(it) } },
                FrameLayout.LayoutParams(dp(32), dp(32), Gravity.CENTER).apply { bottomMargin = dp(3) })
            val active = pkg == fgPkg
            if (active || pkg in running) {
                cell.addView(View(this).apply {
                    background = GradientDrawable().apply { setColor(if (active) 0xFF7AA7F7.toInt() else 0x99FFFFFF.toInt()); cornerRadius = dp(2).toFloat() }
                }, FrameLayout.LayoutParams(if (active) dp(14) else dp(4), dp(3), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(4) })
            }
            cell.contentDescription = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            cell.setOnClickListener { launch(pkg, false) }
            cell.setOnLongClickListener { launch(pkg, true); true }
            press(cell)
            row.addView(cell, LinearLayout.LayoutParams(dp(44), dp(50)))
        }
    }

    private fun launch(pkg: String, windowed: Boolean) {
        val i = packageManager.getLaunchIntentForPackage(pkg) ?: return
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = ActivityOptions.makeBasic()
        if (windowed) {
            val dm = resources.displayMetrics
            val ww = (dm.widthPixels * 0.72f).toInt()
            val wh = (dm.heightPixels * 0.62f).toInt()
            val l = (dm.widthPixels - ww) / 2
            val t = dp(60)
            opts.setLaunchBounds(Rect(l, t, l + ww, t + wh))
            runCatching { ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType).invoke(opts, 5) }
            i.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
            Toast.makeText(this, "Membuka di jendela", Toast.LENGTH_SHORT).show()
        }
        runCatching { startActivity(i, opts.toBundle()) }
            .onFailure { Toast.makeText(this, "Gagal membuka aplikasi", Toast.LENGTH_SHORT).show() }
    }

    private fun openLauncher(drawer: Boolean) {
        val i = Intent(this, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            .putExtra(EXTRA_DRAWER, drawer)
        runCatching { startActivity(i) }.onFailure { performGlobalAction(GLOBAL_ACTION_HOME) }
    }

    private fun updateClock() {
        val now = Date(); val loc = Locale.getDefault()
        val is24 = android.text.format.DateFormat.is24HourFormat(this)
        timeText?.text = SimpleDateFormat(if (is24) "HH:mm" else "h:mm a", loc).format(now)
        val bat = runCatching { getSystemService(BatteryManager::class.java).getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY) }.getOrDefault(-1)
        val date = SimpleDateFormat("EEE d/M", loc).format(now)
        dateText?.text = if (bat in 0..100) "$date · $bat%" else date
    }
}
