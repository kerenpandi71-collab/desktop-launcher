package com.kerenpandi.desktop

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.appwidget.AppWidgetHost
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProviderInfo
import android.accessibilityservice.AccessibilityService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Outline
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.speech.RecognizerIntent
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.animation.PathInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

data class SysApp(val id: String, val label: String, val res: Int) {
    val key: String get() = "sys:$id"
}

class MainActivity : Activity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val REQ_BIND = 41
    private val REQ_CONFIG = 42
    private val REQ_STORAGE = 43

    private val sysApps = listOf(
        SysApp("mirroring", "Mirroring", R.drawable.sys_mirroring),
        SysApp("audio", "Audio", R.drawable.sys_audio),
        SysApp("call", "Call", R.drawable.sys_call),
        SysApp("contacts", "Contacts", R.drawable.sys_contacts),
        SysApp("sms", "SMS", R.drawable.sys_sms),
        SysApp("settings", "Settings", R.drawable.sys_settings),
        SysApp("help", "Help", R.drawable.sys_help),
        SysApp("widgets", "Widgets", R.drawable.sys_widgets),
    )

    private lateinit var prefs: Prefs
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var apps: List<AppInfo> = emptyList()
    private var appMap: Map<String, AppInfo> = emptyMap()
    private val running = linkedSetOf<String>()

    private lateinit var awm: AppWidgetManager
    private lateinit var host: AppWidgetHost
    private var pendingWidgetId = -1

    /** design pixel (1920x1080 reference) -> real pixels */
    private var k = 1f
    private fun u(px: Number): Int = max(1, (px.toFloat() * k).roundToInt())
    /** dp-equivalent that follows phone DPI *and* the user's UI scale */
    private fun dq(v: Number): Int = max(1, (v.toFloat() * k / 0.75f).roundToInt())
    private val emphasized = PathInterpolator(0.2f, 0f, 0f, 1f)
    private val accelerate = PathInterpolator(0.3f, 0f, 1f, 1f)
    private fun TextView.px(design: Number) {
        val minPx = 9f * resources.displayMetrics.scaledDensity
        setTextSize(TypedValue.COMPLEX_UNIT_PX, max(design.toFloat() * k, minPx))
    }

    private lateinit var root: FrameLayout
    private var built = false
    private var landscape = true
    private lateinit var homeGrid: HomeGrid

    private lateinit var scrim: View
    private lateinit var drawer: FrameLayout
    private lateinit var drawerGrid: RecyclerView
    private lateinit var drawerAdapter: DrawerAdapter
    private lateinit var search: EditText

    private lateinit var notifPanel: LinearLayout
    private lateinit var notifDate: TextView
    private lateinit var notifList: LinearLayout
    private lateinit var qsPanel: LinearLayout
    private lateinit var qsBattery: TextView
    private lateinit var qsTime: TextView
    private lateinit var qsDate: TextView
    private val qsTiles = HashMap<String, LinearLayout>()
    private lateinit var calPanel: LinearLayout
    private lateinit var calTitle: TextView
    private lateinit var calGrid: LinearLayout
    private val calMonth: java.util.Calendar = java.util.Calendar.getInstance()
    private lateinit var brightness: SliderView
    private lateinit var volume: SliderView

    private lateinit var taskbar: FrameLayout
    private lateinit var handle: FrameLayout
    private lateinit var notifIcon: ImageView
    private lateinit var notifIcon2: ImageView
    private lateinit var badge: TextView
    private lateinit var trayBattery: TextView
    private lateinit var trayTime: TextView
    private lateinit var trayDate: TextView
    private lateinit var mediaArt: ImageView
    private lateinit var mediaTitle: TextView
    private lateinit var mediaArtist: TextView
    private lateinit var mediaPlay: ImageView

    private var navBottom = 0
    private var statusTop = 0
    private var insetL = 0
    private var insetR = 0
    private var imeBottom = 0
    private var lastSig = ""
    private var batteryLevel = -1
    private var charging = false
    private var torchOn = false
    private var torchId: String? = null
    private var resumed = false

    private var msm: MediaSessionManager? = null
    private var controller: MediaController? = null
    private var mediaListening = false
    private val mediaCb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = updateMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = updateMedia()
        override fun onSessionDestroyed() { controller = null; refreshSessions() }
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pickController(list ?: emptyList()) }

    private val ticker = object : Runnable {
        override fun run() {
            if (resumed) main.postDelayed(this, 1000)
        }
    }

    // ================= lifecycle =================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.dark = true
        if (Build.VERSION.SDK_INT >= 28) runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityOptions;") }
        prefs = Prefs(this)
        awm = AppWidgetManager.getInstance(this)
        host = AppWidgetHost(applicationContext, 0x5DE)
        msm = getSystemService(MediaSessionManager::class.java)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        root = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            navBottom = bars.bottom
            statusTop = bars.top
            insetL = bars.left
            insetR = bars.right
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (ime != imeBottom) { imeBottom = ime; if (built) layoutDrawer() }
            scheduleBuild()
            insets
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleBuild() }
        setupTorch()
        registerReceivers()
        NotifService.listener = { refreshNotifications(); if (!mediaListening) setupMedia() }
        loadApps()
        loadBlur()
        maybeAskStorage()
        handleExtra(intent)
    }

    override fun onStart() {
        super.onStart()
        runCatching { host.startListening() }
    }

    override fun onStop() {
        runCatching { host.stopListening() }
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        main.removeCallbacks(ticker)
        main.post(ticker)
        updateClock()
        refreshNotifications()
        setupMedia()
        if (WallBlur.bitmap == null && Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) loadBlur()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scheduleBuild()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeAll()
        handleExtra(intent)
    }

    private var pendingDrawer = false
    private fun handleExtra(i: Intent?) {
        if (i == null || !i.getBooleanExtra(NavService.EXTRA_DRAWER, false)) return
        i.removeExtra(NavService.EXTRA_DRAWER)
        if (built) root.postDelayed({ openDrawer(false) }, 120) else pendingDrawer = true
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeAll()
    }

    override fun onDestroy() {
        NotifService.listener = null
        runCatching { msm?.removeOnActiveSessionsChangedListener(sessionsListener) }
        runCatching { controller?.unregisterCallback(mediaCb) }
        runCatching { unregisterReceiver(timeReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(pkgReceiver) }
        runCatching { unregisterReceiver(wallReceiver) }
        io.shutdownNow()
        super.onDestroy()
    }

    // ================= helpers =================

    private fun text(size: Float, color: Int = Ui.TEXT, weight: Int = 0) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        typeface = when (weight) {
            1 -> Typeface.create("sans-serif-medium", Typeface.NORMAL)
            2 -> Typeface.DEFAULT_BOLD
            3 -> Typeface.create("sans-serif-light", Typeface.NORMAL)
            else -> Typeface.DEFAULT
        }
    }

    /** text sized in design pixels */
    private fun dtext(design: Number, color: Int, weight: Int = 0) = text(12f, color, weight).apply { px(design) }

    private fun iconView(res: Int, tint: Int) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
    }

    private fun plainIcon(res: Int) = ImageView(this).apply { setImageResource(res) }

    /** physics spring on a view property (Launcher3 / iOS feel), reuses one animation per property */
    private fun spring(v: View, prop: DynamicAnimation.ViewProperty, to: Float, stiffness: Float = 600f, damping: Float = 0.62f, end: (() -> Unit)? = null) {
        val key = when (prop) {
            DynamicAnimation.SCALE_X -> R.id.spring_sx
            DynamicAnimation.SCALE_Y -> R.id.spring_sy
            DynamicAnimation.TRANSLATION_Y -> R.id.spring_ty
            DynamicAnimation.TRANSLATION_X -> R.id.spring_tx
            else -> R.id.spring_a
        }
        val anim = (v.getTag(key) as? SpringAnimation) ?: SpringAnimation(v, prop).also { v.setTag(key, it) }
        anim.cancel()
        anim.setSpring(SpringForce(to).setStiffness(stiffness).setDampingRatio(damping))
        if (prop == DynamicAnimation.SCALE_X || prop == DynamicAnimation.SCALE_Y) anim.setMinimumVisibleChange(DynamicAnimation.MIN_VISIBLE_CHANGE_SCALE)
        if (end != null) {
            anim.addEndListener(object : DynamicAnimation.OnAnimationEndListener {
                override fun onAnimationEnd(a: DynamicAnimation<*>?, canceled: Boolean, value: Float, velocity: Float) {
                    a?.removeEndListener(this)
                    if (!canceled) end()
                }
            })
        }
        anim.start()
    }

    private fun springScale(v: View, to: Float, stiffness: Float = 600f, damping: Float = 0.62f) {
        spring(v, DynamicAnimation.SCALE_X, to, stiffness, damping)
        spring(v, DynamicAnimation.SCALE_Y, to, stiffness, damping)
    }

    /** squishy press: quick sink, bouncy release */
    private fun pressScale(v: View, to: Float = 0.92f, target: View = v) {
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> springScale(target, to, 1500f, 1f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> springScale(target, 1f, 420f, 0.42f)
            }
            false
        }
    }

    private fun oval(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    private fun flp(w: Int, h: Int, g: Int = Gravity.NO_GRAVITY) = FrameLayout.LayoutParams(w, h, g)

    private fun roundClip(v: View, radius: Float) {
        v.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(view: View, outline: Outline) { outline.setRoundRect(0, 0, view.width, view.height, radius) }
        }
        v.clipToOutline = true
    }

    private fun glass(v: View, tint: Int, radius: Number, stroke: Int = 0x24FFFFFF) {
        // glass clarity: 0 = frosted (more tint), 1 = balanced, 2 = clear liquid glass
        val m = when (prefs.glassStrength) { 0 -> 1.18f; 2 -> 0.62f; else -> 0.86f }
        val a = (Color.alpha(tint) * m).roundToInt().coerceIn(0x30, 0xF5)
        val t = Color.argb(a, Color.red(tint), Color.green(tint), Color.blue(tint))
        val sheen = if (prefs.glassStrength == 2) 1.25f else 1f
        v.background = GlassDrawable(v, t, radius.toFloat(), stroke, max(1f, k * 1.3f), true, sheen)
    }

    private fun tap(v: View, rippleRadius: Int = 0, action: () -> Unit) {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = rippleRadius.toFloat() }
        v.foreground = RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), null, mask)
        v.isClickable = true
        v.setOnClickListener { action() }
    }

    // ================= building =================

    private fun scheduleBuild() {
        root.removeCallbacks(buildRunnable)
        root.post(buildRunnable)
    }

    private val buildRunnable = Runnable {
        val w = root.width
        val h = root.height
        if (w <= 0 || h <= 0) return@Runnable
        val sig = "$w x $h $statusTop $navBottom $insetL $insetR ${resources.displayMetrics.densityDpi} ${prefs.uiScale}"
        if (sig == lastSig && built) return@Runnable
        lastSig = sig
        rebuild()
    }

    private fun rebuild() {
        val w = root.width
        val h = root.height
        landscape = w >= h
        // UI follows the phone DPI: 1 design px = 0.75dp (x user scale).
        // Only cap it when the screen is physically too small to fit the layout.
        val d = resources.displayMetrics.density
        k = d * 0.75f * prefs.uiScale
        val drawerOpen = built && drawer.visibility == View.VISIBLE
        root.removeAllViews()
        buildUi(w, h)
        built = true
        renderHome()
        filterDrawer()
        updateClock()
        updateBattery()
        refreshNotifications()
        updateMedia()
        if (prefs.taskbarHidden) { taskbar.visibility = View.GONE; handle.visibility = View.VISIBLE }
        if (drawerOpen) { drawer.visibility = View.VISIBLE; scrim.visibility = View.VISIBLE; scrim.alpha = 1f }
        if (pendingDrawer) { pendingDrawer = false; root.postDelayed({ openDrawer(false) }, 150) }
    }

    private fun buildUi(w: Int, h: Int) {
        val left = insetL
        val right = insetR
        val usableW = w - left - right

        // touch layer for home gestures
        val homeTouch = View(this)
        root.addView(homeTouch, flp(MATCH, MATCH))
        setupHomeGestures(homeTouch)

        val barH = u(50)
        val barBottom = navBottom + u(10)
        val barTop = h - barBottom - u(60)

        // ---- free desktop grid: icons + Android widgets, drag to move, widgets resizable ----
        val gTop = statusTop + dq(12)
        val gBottom = barTop - dq(8)
        val gW = usableW - dq(16)
        val gH = max(dq(120), gBottom - gTop)
        val cols = max(4, gW / dq(if (landscape) 92 else 84))
        val rows = max(4, gH / dq(if (landscape) 96 else 104))
        homeGrid = HomeGrid(this).apply {
            setGrid(cols, rows, gW / cols, gH / rows)
            onChanged = { saveHomePositions() }
        }
        root.addView(homeGrid, flp(WRAP, WRAP).apply { leftMargin = left + dq(8) + (gW - gW / cols * cols) / 2; topMargin = gTop })

        // scrim (no darkening, like the reference) closes panels on outside tap
        scrim = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            setOnClickListener { closeAll() }
        }
        root.addView(scrim, flp(MATCH, MATCH))

        buildDrawer(w, h, statusTop + dq(16), barTop)
        buildNotifPanel()
        buildQs()
        buildCalendarPanel()
        glass(notifPanel, 0xC8172230.toInt(), dq(24))
        glass(qsPanel, 0xD9141C28.toInt(), dq(24))
        glass(calPanel, 0xD9141C28.toInt(), dq(24))
        val panelBottom = h - barTop + u(14)
        (notifPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(370), usableW - dq(16)); it.height = max(dq(220), min(dq(540), barTop - statusTop - u(24)))
            it.bottomMargin = panelBottom; it.rightMargin = right + u(30)
        }
        (qsPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(360), usableW - dq(16)); it.bottomMargin = panelBottom; it.rightMargin = right + u(30)
        }
        (calPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(320), usableW - dq(16)); it.bottomMargin = panelBottom; it.rightMargin = right + u(30)
        }
        buildTaskbar(usableW, barH, barBottom)
        buildHandle()
    }

    // ---------- desktop ----------

    private fun iconCell(key: String): View? {
        val sys = sysApps.firstOrNull { it.key == key }
        val a = appMap[key]
        if (sys == null && a == null) return null
        val cw = homeGrid.cellW
        val isz = min(dq(54), (cw * 0.62f).toInt())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dq(4), dq(4), dq(4), dq(4))
            background = ripple(Color.TRANSPARENT, 16, rippleColor = 0x33FFFFFF)
        }
        val icon = ImageView(this)
        if (sys != null) icon.setImageResource(sys.res) else icon.setImageBitmap(a!!.icon)
        box.addView(icon, lp(isz, isz))
        box.addView(text(12f, Color.WHITE, 1).apply {
            text = sys?.label ?: a!!.label
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
            setShadowLayer(dq(3).toFloat(), 0f, dq(1).toFloat(), 0xB3000000.toInt())
        }, lp(MATCH, WRAP).apply { topMargin = dq(6) })
        box.contentDescription = sys?.label ?: a!!.label
        homeGrid.makeDraggable(box,
            onClick = { if (sys != null) runSys(sys) else launch(a!!, icon, false) },
            onMenu = { v ->
                val items = mutableListOf<Pair<String, () -> Unit>>()
                if (a != null) {
                    items += "Buka" to { launch(a, icon, false) }
                    items += "Buka di jendela" to { launch(a, icon, true) }
                }
                items += "Hapus dari desktop" to { prefs.desktop = prefs.desktop - key; renderHome() }
                if (a != null) items += "Info aplikasi" to {
                    openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
                }
                popup(v, items)
            })
        return box
    }

    private fun refreshDesktop() = renderHome()
    private fun renderWidgets() = renderHome()

    /** rebuild desktop grid from prefs (positions are stored separately for portrait / landscape) */
    private fun renderHome() {
        if (!built) return
        homeGrid.endEdit()
        homeGrid.removeAllViews()
        val pos = prefs.positions(landscape)
        val pending = mutableListOf<Pair<View, HomeGrid.LP>>()
        fun place(v: View, id: String, defSx: Int, defSy: Int) {
            val p = pos[id]
            val sx = (p?.get(2) ?: defSx).coerceIn(1, homeGrid.cols)
            val sy = (p?.get(3) ?: defSy).coerceIn(1, homeGrid.rows)
            if (p != null && homeGrid.isFree(p[0], p[1], sx, sy, null)) {
                homeGrid.addView(v, HomeGrid.LP(p[0], p[1], sx, sy, id))
            } else pending += v to HomeGrid.LP(p?.get(0) ?: 0, p?.get(1) ?: 0, sx, sy, id)
        }
        // widgets first (bigger), then icons
        prefs.widgets.mapNotNull { it.toIntOrNull() }.forEach { wid ->
            val info = awm.getAppWidgetInfo(wid) ?: return@forEach
            val hv = runCatching { host.createView(applicationContext, wid, info) }.getOrNull() ?: return@forEach
            val box = WidgetBox(this, homeGrid) { removeWidget(wid) }
            box.addView(hv, flp(MATCH, MATCH).apply { setMargins(dq(4), dq(4), dq(4), dq(4)) })
            val sx = kotlin.math.ceil((info.minWidth + dq(8)).toFloat() / homeGrid.cellW).toInt().coerceIn(1, homeGrid.cols)
            val sy = kotlin.math.ceil((info.minHeight + dq(8)).toFloat() / homeGrid.cellH).toInt().coerceIn(1, homeGrid.rows)
            place(box, "w:$wid", max(min(2, homeGrid.cols), sx), sy)
        }
        prefs.desktop.filter { it.startsWith("sys:") || appMap.containsKey(it) }.forEach { key ->
            iconCell(key)?.let { place(it, "a:$key", 1, 1) }
        }
        pending.forEach { (v, lp) ->
            var free = homeGrid.findFree(lp.sx, lp.sy, lp.cx, lp.cy)
            if (free == null) { free = homeGrid.findFree(1, 1, lp.cx, lp.cy); if (free != null) { lp.sx = 1; lp.sy = 1 } }
            if (free != null) { lp.cx = free[0]; lp.cy = free[1]; homeGrid.addView(v, lp) }
        }
        saveHomePositions()
    }

    private fun saveHomePositions() {
        if (!built) return
        val m = prefs.positions(landscape)
        for (i in 0 until homeGrid.childCount) {
            val lp = homeGrid.getChildAt(i).layoutParams as? HomeGrid.LP ?: continue
            m[lp.id] = intArrayOf(lp.cx, lp.cy, lp.sx, lp.sy)
        }
        prefs.savePositions(landscape, m)
        updateWidgetSizes()
    }

    /** tell each widget its real size in dp so it can adapt its layout */
    private fun updateWidgetSizes() {
        val dens = resources.displayMetrics.density
        for (i in 0 until homeGrid.childCount) {
            val box = homeGrid.getChildAt(i) as? WidgetBox ?: continue
            val lp = box.layoutParams as HomeGrid.LP
            val hv = box.getChildAt(0) as? android.appwidget.AppWidgetHostView ?: continue
            val wDp = ((lp.sx * homeGrid.cellW - dq(8)) / dens).toInt()
            val hDp = ((lp.sy * homeGrid.cellH - dq(8)) / dens).toInt()
            @Suppress("DEPRECATION")
            runCatching { hv.updateAppWidgetSize(null, wDp, hDp, wDp, hDp) }
        }
    }

    private fun removeWidget(wid: Int) {
        host.deleteAppWidgetId(wid)
        prefs.widgets = prefs.widgets - wid.toString()
        for (land in listOf(true, false)) { val m = prefs.positions(land); m.remove("w:$wid"); prefs.savePositions(land, m) }
        renderHome()
    }

    private fun setupHomeGestures(v: View) {
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { closeAll(); return true }
            override fun onLongPress(e: MotionEvent) { homeMenu(e.x.toInt(), e.y.toInt()) }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (abs(velocityY) > abs(velocityX)) {
                    if (velocityY < -1200) { openDrawer(false); return true }
                    if (velocityY > 1500) { expandNotifications(); return true }
                }
                return false
            }
        })
        v.setOnTouchListener { _, e -> gd.onTouchEvent(e) }
    }

    // ---------- app drawer (reference design) ----------

    sealed class Row {
        data class Header(val title: String, val first: Boolean) : Row()
        data class Sys(val app: SysApp) : Row()
        object Divider : Row()
        data class App(val app: AppInfo) : Row()
    }

    private inner class DrawerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        var rows: List<Row> = emptyList()
            set(v) { field = v; notifyDataSetChanged() }

        override fun getItemViewType(position: Int) = when (rows[position]) {
            is Row.Header -> 0
            is Row.Sys -> 1
            Row.Divider -> 2
            is Row.App -> 3
        }

        private fun cell(iconSize: Int): LinearLayout = LinearLayout(this@MainActivity).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            background = ripple(Color.TRANSPARENT, 18, rippleColor = 0x1FFFFFFF)
            val iv = ImageView(this@MainActivity).apply {
                tag = "i"; elevation = u(4).toFloat()
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        val r = if (prefs.iconShape == 1) view.width / 2f else view.width * 0.24f
                        outline.setRoundRect(0, 0, view.width, view.height, r)
                    }
                }
            }
            addView(iv, lp(iconSize, iconSize))
            pressScale(this, 0.86f, iv)
            addView(dtext(15, 0xFFF4F6F9.toInt()).apply {
                tag = "l"; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                setShadowLayer(u(3).toFloat(), 0f, u(1).toFloat(), 0x55000000)
            }, lp(MATCH, WRAP).apply { topMargin = u(12) })
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = when (viewType) {
                0 -> dtext(14, 0xFFD3DBE4.toInt(), 2).apply { letterSpacing = 0.08f }
                1 -> cell(u(65)).apply { setPadding(u(6), u(14), u(6), u(24)) }
                2 -> FrameLayout(this@MainActivity).apply {
                    setPadding(u(21), u(30), u(21), 0)
                    addView(View(this@MainActivity).apply { setBackgroundColor(0x2EFFFFFF) }, flp(MATCH, max(1, u(1.5f))))
                }
                else -> cell(u(65)).apply { setPadding(u(6), u(22), u(6), u(36)) }
            }
            v.layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            when (val r = rows[position]) {
                is Row.Header -> (h.itemView as TextView).apply {
                    text = r.title
                    setPadding(u(21), u(if (r.first) 26 else 26), u(21), u(if (r.first) 20 else 2))
                }
                is Row.Sys -> {
                    val sa = r.app
                    val c = h.itemView as LinearLayout
                    c.findViewWithTag<ImageView>("i").setImageResource(sa.res)
                    c.findViewWithTag<TextView>("l").text = sa.label
                    c.setOnClickListener { runSys(sa) }
                    c.setOnLongClickListener {
                        popup(c, listOf(
                            "Buka" to { runSys(sa) },
                            (if (sa.key in prefs.desktop) "Hapus dari desktop" else "Tambah ke desktop") to { toggleDesktop(sa.key) },
                        )); true
                    }
                }
                Row.Divider -> {}
                is Row.App -> {
                    val a = r.app
                    val c = h.itemView as LinearLayout
                    c.findViewWithTag<ImageView>("i").setImageBitmap(a.icon)
                    c.findViewWithTag<TextView>("l").text = a.label
                    c.contentDescription = a.label
                    c.setOnClickListener { launch(a, c.findViewWithTag("i"), false) }
                    c.setOnLongClickListener { appMenu(a, c); true }
                }
            }
        }

        override fun getItemCount() = rows.size
    }

    private fun buildDrawer(w: Int, h: Int, pill2Top: Int, barTop: Int) {
        val usableW = w - insetL - insetR
        drawer = FrameLayout(this).apply {
            visibility = View.GONE
            isClickable = true
            elevation = u(12).toFloat()
            clipChildren = true
        }
        glass(drawer, 0x8C24405A.toInt(), u(28), 0x2EFFFFFF)
        roundClip(drawer, u(28).toFloat())

        drawerAdapter = DrawerAdapter()
        drawerGrid = RecyclerView(this).apply {
            adapter = drawerAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            clipToPadding = false
            isVerticalScrollBarEnabled = false
            setPadding(u(15), 0, u(15), u(120))
            setHasFixedSize(true)
            setItemViewCacheSize(24)
            itemAnimator = null
        }
        drawer.addView(drawerGrid, flp(MATCH, MATCH))

        // floating search pill
        val sp = FrameLayout(this).apply { elevation = u(8).toFloat() }
        glass(sp, 0xC21E2C3A.toInt(), u(32), 0x33FFFFFF)
        sp.addView(iconView(R.drawable.ic_search, 0xFFE6EBF0.toInt()), flp(u(24), u(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = u(26) })
        search = EditText(this).apply {
            hint = "Search apps"
            setHintTextColor(0xFFC9D1DA.toInt())
            setTextColor(Color.WHITE)
            px(18)
            setSingleLine(true)
            background = null
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(66), 0, u(70), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                drawerAdapter.rows.firstNotNullOfOrNull { (it as? Row.App)?.app }?.let { launch(it, null, false) }
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filterDrawer() }
            })
        }
        sp.addView(search, flp(MATCH, MATCH))
        val more = iconView(R.drawable.ic_more, 0xFFE6EBF0.toInt()).apply { setPadding(u(8), u(8), u(8), u(8)) }
        tap(more, u(20)) { drawerMenu(more) }
        sp.addView(more, flp(u(40), u(40), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = u(24) })

        root.addView(drawer, flp(100, 100, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        drawer.addView(sp, flp(100, u(64), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = u(35) })
        drawerTop = if (h - statusTop < u(900)) statusTop + u(18) else pill2Top
        drawerBarTop = barTop
        layoutDrawer()
    }

    private var drawerTop = 0
    private var drawerBarTop = 0

    private fun layoutDrawer() {
        val w = root.width - insetL - insetR
        val h = root.height
        val dw = if (landscape) max((w * 0.6f).toInt(), min(u(1250), w - 2 * u(335))).coerceAtMost(w - u(40)) else w - u(40)
        val bottomMargin = max(h - drawerBarTop + u(23), imeBottom + u(12))
        val dh = max(u(260), h - drawerTop - bottomMargin)
        (drawer.layoutParams as FrameLayout.LayoutParams).let { it.width = dw; it.height = dh; it.bottomMargin = bottomMargin; drawer.layoutParams = it }
        val sp = drawer.getChildAt(1)
        (sp.layoutParams as FrameLayout.LayoutParams).let { it.width = min(u(524), dw - u(40)); sp.layoutParams = it }
        val cols = max(3, min(10, (dw - u(30)) / u(136)))
        val glm = GridLayoutManager(this, cols)
        glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int) = when (drawerAdapter.rows.getOrNull(position)) { is Row.App, is Row.Sys -> 1; else -> cols }
        }
        drawerGrid.layoutManager = glm
    }

    private fun filterDrawer() {
        if (!built) return
        val q = search.text.toString().trim().lowercase()
        val sorted = if (prefs.sortDesc) apps.sortedByDescending { it.label.lowercase() } else apps
        val rows = mutableListOf<Row>()
        if (q.isEmpty()) {
            rows += Row.Header("SYSTEM APPS", true)
            sysApps.forEach { rows += Row.Sys(it) }
            rows += Row.Divider
            rows += Row.Header("USER APPS", false)
            sorted.forEach { rows += Row.App(it) }
        } else {
            val s = sysApps.filter { it.label.lowercase().contains(q) }
            if (s.isNotEmpty()) { rows += Row.Header("SYSTEM APPS", true); s.forEach { rows += Row.Sys(it) } }
            rows += Row.Header("USER APPS", s.isEmpty())
            sorted.filter { it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) }.forEach { rows += Row.App(it) }
        }
        drawerAdapter.rows = rows
    }

    private fun drawerMenu(anchor: View) {
        popup(anchor, listOf(
            (if (prefs.sortDesc) "Urutkan A–Z" else "Urutkan Z–A") to { prefs.sortDesc = !prefs.sortDesc; filterDrawer() },
            "Tambah widget" to { closeAll(); pickWidget() },
            "Ganti wallpaper" to { pickWallpaper() },
            "Efek kaca (blur wallpaper)" to { enableGlass() },
            "Kejernihan kaca" to { closeAll(); pickGlass() },
            "Bentuk ikon" to { closeAll(); pickIconShape() },
            "Taskbar overlay di atas aplikasi" to { closeAll(); setupOverlay() },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
        ))
    }

    // ---------- system apps ----------

    private fun runSys(s: SysApp) {
        when (s.id) {
            "mirroring" -> if (runCatching { startActivity(Intent(Settings.ACTION_CAST_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
                openSettings(Settings.ACTION_WIRELESS_SETTINGS)
            "audio" -> openSettings(Settings.ACTION_SOUND_SETTINGS)
            "call" -> openIntent(Intent(Intent.ACTION_DIAL))
            "contacts" -> openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CONTACTS))
            "sms" -> openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))
            "settings" -> openSettings(Settings.ACTION_SETTINGS)
            "help" -> helpDialog()
            "widgets" -> { closeAll(); pickWidget() }
        }
        if (s.id != "widgets" && s.id != "help") closeAll()
    }

    private fun dialogTheme() = android.R.style.Theme_DeviceDefault_Dialog_Alert

    private fun helpDialog() {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Bantuan Desktop Launcher")
            .setMessage(
                "• Tombol grid di tengah taskbar membuka daftar aplikasi.\n" +
                "• Tahan ikon: buka di jendela, tambah ke desktop, info, hapus.\n" +
                "• Tombol ≡ ○ ‹ = Recent, Home, Kembali (aktifkan aksesibilitas Desktop Launcher).\n" +
                "• Ikon notifikasi, baterai, gear dan jam membuka panel notifikasi / kontrol.\n" +
                "• Tombol ⤡ di kanan menyembunyikan taskbar; ketuk garis bawah untuk menampilkan.\n" +
                "• Media player di taskbar butuh izin akses notifikasi.\n" +
                "• Tahan area kosong untuk widget & wallpaper."
            )
            .setPositiveButton("Oke", null)
            .show()
    }

    // ---------- widgets ----------

    private fun pickWidget() {
        val providers = runCatching { awm.installedProviders }.getOrDefault(emptyList())
            .sortedBy { it.loadLabel(packageManager).lowercase() }
        if (providers.isEmpty()) { toast("Tidak ada widget"); return }
        val labels = providers.map { p ->
            val appName = runCatching { packageManager.getApplicationLabel(packageManager.getApplicationInfo(p.provider.packageName, 0)).toString() }.getOrDefault("")
            "${p.loadLabel(packageManager)}  ·  $appName"
        }.toTypedArray()
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Pilih widget")
            .setItems(labels) { _, which -> bindWidget(providers[which]) }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun bindWidget(info: AppWidgetProviderInfo) {
        val id = host.allocateAppWidgetId()
        pendingWidgetId = id
        val ok = runCatching { awm.bindAppWidgetIdIfAllowed(id, info.provider) }.getOrDefault(false)
        if (ok) configureOrAdd(id, info)
        else {
            val i = Intent(AppWidgetManager.ACTION_APPWIDGET_BIND)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, id)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_PROVIDER, info.provider)
            runCatching { startActivityForResult(i, REQ_BIND) }
                .onFailure { host.deleteAppWidgetId(id); toast("Tidak bisa memasang widget") }
        }
    }

    private fun configureOrAdd(id: Int, info: AppWidgetProviderInfo?) {
        if (info?.configure != null) {
            runCatching { host.startAppWidgetConfigureActivityForResult(this, id, 0, REQ_CONFIG, null) }
                .onFailure { commitWidget(id) }
        } else commitWidget(id)
    }

    private fun commitWidget(id: Int) {
        prefs.widgets = prefs.widgets + id.toString()
        renderWidgets()
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureOrAdd(id, awm.getAppWidgetInfo(id)) else host.deleteAppWidgetId(id)
            REQ_CONFIG -> if (resultCode == RESULT_OK) commitWidget(id) else host.deleteAppWidgetId(id)
        }
    }

    // ---------- taskbar (reference: floating glass chips) ----------

    private fun chip(): FrameLayout = FrameLayout(this).apply {
        clipChildren = false
        glass(this, 0x9E26323E.toInt(), u(10), 0x1FFFFFFF)
    }

    private fun buildTaskbar(usableW: Int, barH: Int, barBottom: Int) {
        taskbar = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            clipChildren = false
            clipToPadding = false
        }

        // nav: ≡ ○ ‹
        val nav = chip()
        val navRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(R.drawable.ic_menu to AccessibilityService.GLOBAL_ACTION_RECENTS,
            R.drawable.ic_home_circle to AccessibilityService.GLOBAL_ACTION_HOME,
            R.drawable.ic_back to AccessibilityService.GLOBAL_ACTION_BACK).forEach { (res, act) ->
            val b = FrameLayout(this)
            b.addView(iconView(res, 0xFFE9EDF2.toInt()), flp(u(24), u(24), Gravity.CENTER))
            tap(b, u(8)) { navAction(act) }
            navRow.addView(b, lp(u(39), barH))
        }
        nav.addView(navRow, flp(MATCH, MATCH))

        val searchChip = chip().apply {
            addView(iconView(R.drawable.ic_search, 0xFFE9EDF2.toInt()), flp(u(24), u(24), Gravity.CENTER))
            tap(this, u(10)) { openDrawer(true) }
        }

        // media player
        val media = chip()
        val mrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(u(14), 0, u(12), 0) }
        mediaArt = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP; background = rounded(0xFF3A4654.toInt(), 6) }
        roundClip(mediaArt, u(6).toFloat())
        mrow.addView(mediaArt, lp(u(38), u(38)))
        val mcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mediaTitle = dtext(14, Color.WHITE, 2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        mediaArtist = dtext(11, 0xCCD5DCE4.toInt()).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        mcol.addView(mediaTitle)
        mcol.addView(mediaArtist, lp(WRAP, WRAP).apply { topMargin = u(4) })
        mrow.addView(mcol, lp(0, WRAP, 1f).apply { leftMargin = u(12); rightMargin = u(8) })
        fun ctl(res: Int, action: () -> Unit) = iconView(res, Color.WHITE).apply {
            setPadding(u(5), u(5), u(5), u(5))
            tap(this, u(14)) { action() }
        }
        mrow.addView(ctl(R.drawable.ic_prev) { controller?.transportControls?.skipToPrevious() }, lp(u(32), u(32)))
        mediaPlay = ctl(R.drawable.ic_pause) { togglePlay() }
        mrow.addView(mediaPlay, lp(u(32), u(32)).apply { leftMargin = u(2) })
        mrow.addView(ctl(R.drawable.ic_next) { controller?.transportControls?.skipToNext() }, lp(u(32), u(32)).apply { leftMargin = u(2) })
        media.addView(mrow, flp(MATCH, MATCH))
        tap(media, u(10)) { openMediaApp() }

        // center: apps button
        val apps = chip().apply {
            val inner = FrameLayout(this@MainActivity).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF7AA7F7.toInt(), 0xFF4F82E6.toInt())).apply { cornerRadius = u(9).toFloat() }
                addView(iconView(R.drawable.ic_grid, Color.WHITE), flp(u(24), u(24), Gravity.CENTER))
            }
            addView(inner, flp(u(44), u(42), Gravity.CENTER))
            tap(this, u(10)) { toggleDrawer() }
            contentDescription = "Aplikasi"
        }
        pressScale(apps, 0.92f)

        // notifications chip
        val notif = chip().apply {
            notifIcon2 = ImageView(this@MainActivity).apply { alpha = 0.85f }
            addView(notifIcon2, flp(u(28), u(28), Gravity.CENTER).apply { leftMargin = u(12) })
            notifIcon = ImageView(this@MainActivity)
            addView(notifIcon, flp(u(30), u(30), Gravity.CENTER).apply { rightMargin = u(4) })
            badge = dtext(11, Color.WHITE, 2).apply {
                gravity = Gravity.CENTER
                background = rounded(0xFFE5484D.toInt(), 9)
                (background as GradientDrawable).cornerRadius = u(10).toFloat()
                minWidth = u(19)
                setPadding(u(4), 0, u(4), 0)
                elevation = u(3).toFloat()
                visibility = View.GONE
            }
            addView(badge, flp(WRAP, u(19), Gravity.TOP or Gravity.END).apply { topMargin = -u(9); rightMargin = -u(4) })
            tap(this, u(10)) { toggleNotif() }
        }

        val battery = chip().apply {
            val r = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            r.addView(iconView(R.drawable.ic_battery_h, Color.WHITE), lp(u(26), u(26)))
            trayBattery = dtext(14, Color.WHITE, 2).apply { maxLines = 1 }
            r.addView(trayBattery, lp(WRAP, WRAP).apply { leftMargin = u(5) })
            addView(r, flp(MATCH, MATCH))
            tap(this, u(10)) { toggleQs() }
        }

        val gear = chip().apply {
            addView(iconView(R.drawable.ic_gear, Color.WHITE), flp(u(24), u(24), Gravity.CENTER))
            tap(this, u(10)) { toggleQs() }
            setOnLongClickListener { openSettings(Settings.ACTION_SETTINGS); true }
        }

        val time = chip()
        val trow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tcol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER
            setPadding(u(14), 0, u(6), 0)
        }
        trayTime = dtext(14, Color.WHITE, 2).apply { maxLines = 1 }
        trayDate = dtext(11, 0xD9DDE3EA.toInt()).apply { maxLines = 1 }
        tcol.addView(trayTime)
        tcol.addView(trayDate, lp(WRAP, WRAP).apply { topMargin = u(5) })
        tap(tcol, u(10)) { toggleCalendar() }
        tcol.setOnLongClickListener { closeAll(); openCalendar(); true }
        trow.addView(tcol, lp(WRAP, MATCH))
        val collapse = iconView(R.drawable.ic_collapse, 0xFF9EC1FF.toInt()).apply { setPadding(u(6), u(6), u(6), u(6)) }
        tap(collapse, u(10)) { setTaskbarHidden(true) }
        trow.addView(collapse, lp(u(36), u(36)).apply { rightMargin = u(6) })
        time.addView(trow, flp(WRAP, MATCH))

        // ---- fit (SmartDock / Taskbar style): left group | centered apps | right tray ----
        // widths are measured from real text so nothing overlaps at any DPI
        val timeSample = if (android.text.format.DateFormat.is24HourFormat(this)) "23:59" else "12:59 PM"
        val dateSample = SimpleDateFormat("EEE, M/d", Locale.getDefault()).format(Date())
        val timeTextW = max(trayTime.paint.measureText(timeSample), trayDate.paint.measureText(dateSample)).toInt() + u(4)
        val timeW = u(14) + timeTextW + u(6) + u(36) + u(6)
        val battW = u(12) + u(26) + u(5) + trayBattery.paint.measureText("100%").toInt() + u(14)
        val avail = usableW - u(60) - u(20)
        val gap = u(8)
        val leftItems = mutableListOf<Pair<View, Int>>(nav to u(127), searchChip to u(50), media to u(300))
        val rightItems = mutableListOf<Pair<View, Int>>(notif to u(50), battery to battW, gear to u(50), time to timeW)
        val appsW = u(64)
        fun groupW(l: List<Pair<View, Int>>) = if (l.isEmpty()) 0 else l.sumOf { it.second } + gap * (l.size - 1)
        fun centeredW() = 2 * max(groupW(leftItems), groupW(rightItems)) + appsW + 2 * gap
        fun plainW() = groupW(leftItems) + groupW(rightItems) + appsW + 2 * gap
        val drops = listOf<() -> Unit>(
            { leftItems.removeAll { it.first === media } },
            { leftItems.removeAll { it.first === searchChip } },
            { rightItems.removeAll { it.first === gear } },
            { rightItems.removeAll { it.first === battery } },
            { trayDate.visibility = View.GONE; rightItems.replaceAll { if (it.first === time) time to (timeW - timeTextW + trayTime.paint.measureText(timeSample).toInt() + u(4)) else it } },
        )
        var centered = true
        for (d in drops) { if (centeredW() <= avail) break; d() }
        if (centeredW() > avail) centered = false
        if (!centered && plainW() > avail) {
            // last resort: compact nav (home + back) so the bar never overlaps
            leftItems.replaceAll { if (it.first === nav) nav to u(80) else it }
            if (navRow.childCount == 3) navRow.removeViewAt(0)
        }
        val sideW = if (centered) max(groupW(leftItems), groupW(rightItems)) else 0

        val leftBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.START or Gravity.BOTTOM; clipChildren = false }
        leftItems.forEachIndexed { i, (v, wv) -> leftBox.addView(v, lp(wv, barH).apply { if (i > 0) leftMargin = gap }) }
        val rightBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.BOTTOM; clipChildren = false }
        rightItems.forEachIndexed { i, (v, wv) -> rightBox.addView(v, lp(wv, barH).apply { if (i > 0) leftMargin = gap }) }
        if (centered) {
            row.addView(leftBox, lp(sideW, MATCH))
            row.addView(View(this), lp(0, 1, 1f))
            row.addView(apps, lp(appsW, u(60)))
            row.addView(View(this), lp(0, 1, 1f))
            row.addView(rightBox, lp(sideW, MATCH))
        } else {
            row.addView(leftBox, lp(WRAP, MATCH))
            row.addView(apps, lp(appsW, u(60)).apply { leftMargin = gap })
            row.addView(View(this), lp(0, 1, 1f))
            row.addView(rightBox, lp(WRAP, MATCH))
        }
        taskbar.addView(row, flp(MATCH, u(60), Gravity.BOTTOM))

        var downY = 0f
        row.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (e.rawY - downY > u(30)) setTaskbarHidden(true)
            }
            true
        }
        root.addView(taskbar, flp(MATCH, u(60), Gravity.BOTTOM).apply {
            leftMargin = insetL + u(30); rightMargin = insetR + u(30); bottomMargin = barBottom
        })
        taskbar.elevation = u(10).toFloat()
    }

    private fun buildHandle() {
        handle = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Tampilkan taskbar"
            elevation = u(10).toFloat()
        }
        handle.addView(View(this).apply { background = rounded(0xE6FFFFFF.toInt(), 3) }, flp(u(110), max(dp(4), u(7)), Gravity.CENTER))
        handle.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) setTaskbarHidden(false)
            true
        }
        root.addView(handle, flp(u(260), max(dp(28), u(40)), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = navBottom })
    }

    private fun navAction(action: Int) {
        if (NavService.act(action)) return
        if (action == AccessibilityService.GLOBAL_ACTION_HOME) { closeAll(); return }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Aktifkan tombol navigasi")
            .setMessage("Tombol Recent / Home / Kembali di taskbar butuh layanan aksesibilitas \"Desktop Launcher\". Layanan ini hanya menekan tombol navigasi, tidak membaca isi layar.")
            .setPositiveButton("Buka Aksesibilitas") { _, _ -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
            .setNegativeButton("Nanti", null)
            .show()
    }

    // ---------- notifications chip ----------

    private fun updateNotifChip(items: List<StatusBarNotification>) {
        if (!built) return
        val count = items.size
        badge.text = if (count > 99) "99+" else count.toString()
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
        val pkgs = items.map { it.packageName }.distinct()
        fun setIcon(iv: ImageView, pkg: String?) {
            if (pkg == null) { iv.visibility = View.GONE; return }
            iv.visibility = View.VISIBLE
            iv.imageTintList = null
            val a = apps.firstOrNull { it.pkg == pkg }
            if (a != null) iv.setImageBitmap(a.icon)
            else runCatching { iv.setImageDrawable(packageManager.getApplicationIcon(pkg)) }
        }
        if (pkgs.isEmpty()) {
            notifIcon.visibility = View.VISIBLE
            notifIcon.setImageResource(R.drawable.ic_bell)
            notifIcon.imageTintList = ColorStateList.valueOf(Color.WHITE)
            notifIcon.setPadding(u(3), u(3), u(3), u(3))
            notifIcon2.visibility = View.GONE
        } else {
            notifIcon.setPadding(0, 0, 0, 0)
            setIcon(notifIcon, pkgs[0])
            setIcon(notifIcon2, pkgs.getOrNull(1))
        }
    }

    // ---------- media ----------

    private fun setupMedia() {
        if (!NotifService.enabled(this)) { updateMedia(); return }
        val cn = ComponentName(this, NotifService::class.java)
        runCatching {
            if (!mediaListening) {
                msm?.addOnActiveSessionsChangedListener(sessionsListener, cn, main)
                mediaListening = true
            }
            pickController(msm?.getActiveSessions(cn) ?: emptyList())
        }
    }

    private fun refreshSessions() {
        runCatching { pickController(msm?.getActiveSessions(ComponentName(this, NotifService::class.java)) ?: emptyList()) }
            .onFailure { updateMedia() }
    }

    private fun pickController(list: List<MediaController>) {
        val best = list.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING } ?: list.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) {
            runCatching { controller?.unregisterCallback(mediaCb) }
            controller = best
            runCatching { best?.registerCallback(mediaCb, main) }
        }
        updateMedia()
    }

    private fun updateMedia() {
        if (!built) return
        val c = controller
        val md = c?.metadata
        if (c == null || md == null) {
            mediaTitle.text = "Tidak ada media"
            mediaArtist.text = if (NotifService.enabled(this)) "Putar musik untuk kontrol" else "Ketuk untuk izinkan"
            mediaArt.setImageResource(R.drawable.ic_music)
            mediaArt.imageTintList = ColorStateList.valueOf(0xFFDDE3EA.toInt())
            mediaArt.scaleType = ImageView.ScaleType.CENTER_INSIDE
            mediaArt.setPadding(u(8), u(8), u(8), u(8))
            mediaPlay.setImageResource(R.drawable.ic_play)
            return
        }
        mediaTitle.text = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Unknown"
        mediaArtist.text = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST) ?: "Unknown Artist"
        val art: Bitmap? = md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        if (art != null) {
            mediaArt.imageTintList = null
            mediaArt.setPadding(0, 0, 0, 0)
            mediaArt.scaleType = ImageView.ScaleType.CENTER_CROP
            mediaArt.setImageBitmap(art)
        } else {
            val a = apps.firstOrNull { it.pkg == c.packageName }
            mediaArt.imageTintList = null
            mediaArt.setPadding(0, 0, 0, 0)
            mediaArt.scaleType = ImageView.ScaleType.CENTER_CROP
            if (a != null) mediaArt.setImageBitmap(a.icon) else mediaArt.setImageResource(R.drawable.ic_music)
        }
        val playing = c.playbackState?.state == PlaybackState.STATE_PLAYING
        mediaPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
    }

    private fun togglePlay() {
        val c = controller ?: run { openMediaApp(); return }
        if (c.playbackState?.state == PlaybackState.STATE_PLAYING) c.transportControls.pause() else c.transportControls.play()
    }

    private fun openMediaApp() {
        if (!NotifService.enabled(this)) {
            toast("Izinkan akses notifikasi untuk media player di taskbar")
            openIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return
        }
        val c = controller
        if (c != null) {
            val pi = c.sessionActivity
            if (pi != null && runCatching { pi.send() }.isSuccess) return
            packageManager.getLaunchIntentForPackage(c.packageName)?.let { openIntent(it); return }
        }
        openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))
    }

    // ---------- glass / wallpaper ----------

    private fun loadBlur() {
        io.execute {
            runCatching { WallBlur.load(applicationContext) }
            main.post { if (built && !isDestroyed && WallBlur.bitmap != null) { lastSig = ""; scheduleBuild() } }
        }
    }

    private fun maybeAskStorage() {
        if (Build.VERSION.SDK_INT in 23..32 &&
            checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED &&
            !getSharedPreferences("desktop", MODE_PRIVATE).getBoolean("asked_storage", false)) {
            getSharedPreferences("desktop", MODE_PRIVATE).edit().putBoolean("asked_storage", true).apply()
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
        }
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_STORAGE) loadBlur()
    }

    private fun enableGlass() {
        if (WallBlur.bitmap != null) { toast("Efek kaca sudah aktif"); return }
        if (Build.VERSION.SDK_INT >= 30 && !Environment.isExternalStorageManager()) {
            toast("Izinkan akses file agar launcher bisa membaca wallpaper untuk efek blur")
            if (runCatching {
                    startActivity(Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }.isFailure) openSettings(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
        } else if (Build.VERSION.SDK_INT in 23..32) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), REQ_STORAGE)
        } else loadBlur()
    }

    // ---------- notification panel (DeX position, iOS cards) ----------

    private fun buildNotifPanel() {
        notifPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
                        elevation = dq(12).toFloat()
            setPadding(dq(14), dq(16), dq(14), dq(14))
            visibility = View.GONE
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dq(6), 0, dq(2), 0) }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(text(22f, Ui.TEXT, 2).apply { text = "Notifikasi" })
        notifDate = text(13f, Ui.TEXT2, 1)
        titles.addView(notifDate, lp(WRAP, WRAP).apply { topMargin = dq(4) })
        head.addView(titles, lp(0, WRAP, 1f))
        head.addView(text(14f, Ui.BLUE, 1).apply {
            text = "Hapus semua"
            setPadding(dq(12), dq(8), dq(12), dq(8))
            background = ripple(Color.TRANSPARENT, 14)
            setOnClickListener { NotifService.dismissAll(); main.postDelayed({ refreshNotifications() }, 200) }
        })
        notifPanel.addView(head)
        notifList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(notifList, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        notifPanel.addView(scroll, lp(MATCH, 0, 1f).apply { topMargin = dq(12) })
        root.addView(notifPanel, FrameLayout.LayoutParams(dq(380), dq(480), Gravity.BOTTOM or Gravity.END))
    }

    private fun refreshNotifications() {
        if (!::notifList.isInitialized) return
        val items = NotifService.items()
        updateNotifChip(items)
        if (notifPanel.visibility != View.VISIBLE) return
        notifList.removeAllViews()
        if (!NotifService.enabled(this)) {
            notifList.addView(infoCard("Izinkan akses notifikasi", "Supaya notifikasi tampil di sini seperti Samsung DeX.", "Izinkan") {
                openIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            return
        }
        if (items.isEmpty()) {
            notifList.addView(text(14f, Ui.TEXT2, 1).apply {
                text = "Tidak ada notifikasi"
                gravity = Gravity.CENTER
                setPadding(0, dq(60), 0, dq(60))
            }, lp(MATCH, WRAP))
            return
        }
        items.take(40).forEach { notifList.addView(notifCard(it), lp(MATCH, WRAP).apply { bottomMargin = dq(8) }) }
    }

    private fun infoCard(title: String, body: String, action: String, onAction: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Ui.CARD, 18)
        setPadding(dq(16), dq(14), dq(16), dq(14))
        addView(text(15f, Ui.TEXT, 2).apply { text = title })
        addView(text(13f, Ui.TEXT2).apply { text = body; setLineSpacing(0f, 1.15f) }, lp(MATCH, WRAP).apply { topMargin = dq(6) })
        addView(text(14f, Ui.WHITE, 1).apply {
            text = action
            gravity = Gravity.CENTER
            background = ripple(Ui.BLUE, 12, rippleColor = 0x33FFFFFF)
            setPadding(dq(16), dq(10), dq(16), dq(10))
            setOnClickListener { onAction() }
        }, lp(WRAP, WRAP).apply { topMargin = dq(12) })
    }

    private fun notifCard(sbn: StatusBarNotification): View {
        val n = sbn.notification
        val title = n.extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val body = (n.extras.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: n.extras.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val app = apps.firstOrNull { it.pkg == sbn.packageName }
        val appName = app?.label ?: runCatching {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString()
        }.getOrDefault(sbn.packageName)

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            background = ripple(Ui.CARD, 18)
            setPadding(dq(12), dq(12), dq(12), dq(12))
        }
        val icon = ImageView(this)
        if (app != null) icon.setImageBitmap(app.icon) else runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(sbn.packageName)) }
        card.addView(icon, lp(dq(36), dq(36)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(12f, Ui.TEXT2, 1).apply { text = appName.uppercase(Locale.getDefault()); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP, 1f))
        top.addView(text(12f, Ui.TEXT2).apply {
            text = DateUtils.getRelativeTimeSpanString(sbn.postTime, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        })
        col.addView(top)
        if (title.isNotEmpty()) col.addView(text(14f, Ui.TEXT, 2).apply { text = title; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(MATCH, WRAP).apply { topMargin = dq(5) })
        if (body.isNotEmpty()) col.addView(text(13.5f, Ui.TEXT).apply { text = body; maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f) }, lp(MATCH, WRAP).apply { topMargin = dq(3) })
        card.addView(col, lp(0, WRAP, 1f).apply { leftMargin = dq(12) })

        card.setOnClickListener {
            val pi = n.contentIntent
            if (pi != null) {
                runCatching {
                    val opts = ActivityOptions.makeBasic()
                    if (Build.VERSION.SDK_INT >= 34) opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                    pi.send(this, 0, null, null, null, null, opts.toBundle())
                }
                if ((n.flags and Notification.FLAG_AUTO_CANCEL) != 0) NotifService.dismiss(sbn.key)
            } else {
                app?.let { launch(it, null, false) }
            }
            closeAll()
        }
        if (sbn.isClearable) {
            var downX = 0f
            card.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downX = e.rawX
                    MotionEvent.ACTION_MOVE -> { val dx = e.rawX - downX; if (abs(dx) > dq(8)) { v.translationX = dx; v.alpha = 1f - min(1f, abs(dx) / v.width) } }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val dx = e.rawX - downX
                        if (abs(dx) > v.width / 3) {
                            v.animate().translationX(if (dx > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(160)
                                .withEndAction { NotifService.dismiss(sbn.key) }.start()
                            return@setOnTouchListener true
                        } else if (abs(dx) > dq(8)) {
                            v.animate().translationX(0f).alpha(1f).setDuration(180).start()
                            return@setOnTouchListener true
                        }
                    }
                }
                false
            }
        }
        return card
    }

    // ---------- quick panel (Samsung DeX) ----------

    private fun qsTile(id: String, res: Int, label: String, onLong: (() -> Unit)? = null, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        contentDescription = label
        val circle = FrameLayout(context).apply { tag = "c"; background = oval(0x2EFFFFFF) }
        circle.addView(iconView(res, Ui.BAR_TEXT).apply { tag = "i" }, FrameLayout.LayoutParams(dq(22), dq(22), Gravity.CENTER))
        circle.foreground = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null, oval(Color.WHITE))
        addView(circle, lp(dq(50), dq(50)))
        addView(text(11.5f, 0xE6EEF2F7.toInt(), 1).apply {
            text = label; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
        }, lp(MATCH, WRAP).apply { topMargin = dq(7) })
        circle.setOnClickListener {
            circle.scaleX = 0.82f; circle.scaleY = 0.82f
            springScale(circle, 1f, 500f, 0.4f)
            action()
        }
        if (onLong != null) circle.setOnLongClickListener { onLong(); true }
        pressScale(circle, 0.9f)
        qsTiles[id] = this
    }

    private fun styleTile(id: String, on: Boolean) {
        val t = qsTiles[id] ?: return
        val c = t.findViewWithTag<FrameLayout>("c")
        c.background = oval(if (on) 0xFF3E8BFF.toInt() else 0x2EFFFFFF)
        c.findViewWithTag<ImageView>("i").imageTintList = ColorStateList.valueOf(if (on) Color.WHITE else Ui.BAR_TEXT)
    }

    private fun headBtn(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        background = oval(0x26FFFFFF)
        foreground = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null, oval(Color.WHITE))
        addView(iconView(res, Ui.BAR_TEXT), FrameLayout.LayoutParams(dq(18), dq(18), Gravity.CENTER))
        setOnClickListener { action() }
    }

    private fun buildQs() {
        qsTiles.clear()
        qsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dq(12).toFloat()
            setPadding(dq(18), dq(18), dq(18), dq(16))
            visibility = View.GONE
            isClickable = true
        }
        // header: time/date left, power + settings right (DeX)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val tcol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        qsTime = text(24f, Ui.BAR_TEXT, 3)
        qsDate = text(12.5f, Ui.BAR_TEXT2, 1)
        tcol.addView(qsTime)
        tcol.addView(qsDate, lp(WRAP, WRAP).apply { topMargin = dq(3) })
        head.addView(tcol, lp(0, WRAP, 1f))
        head.addView(headBtn(R.drawable.ic_power, "Daya") { powerMenu() }, lp(dq(36), dq(36)))
        head.addView(headBtn(R.drawable.ic_settings, "Pengaturan") { closeAll(); openSettings(Settings.ACTION_SETTINGS) }, lp(dq(36), dq(36)).apply { leftMargin = dq(10) })
        qsPanel.addView(head)

        // 4 x 2 round toggles
        val tiles = listOf(
            qsTile("wifi", R.drawable.ic_wifi, "Wi-Fi") { closeAll(); openPanel("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS) },
            qsTile("bt", R.drawable.ic_bluetooth, "Bluetooth") { closeAll(); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) },
            qsTile("data", R.drawable.ic_signal, "Data") { closeAll(); openPanel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIRELESS_SETTINGS) },
            qsTile("plane", R.drawable.ic_plane, "Pesawat") { closeAll(); openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS) },
            qsTile("torch", R.drawable.ic_flashlight, "Senter") { toggleTorch() },
            qsTile("rotate", R.drawable.ic_rotate, "Rotasi") { toggleRotation() },
            qsTile("dnd", R.drawable.ic_moon, "Jgn ganggu", { openIntent(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)) }) { toggleDnd() },
            qsTile("wall", R.drawable.ic_image, "Wallpaper") { pickWallpaper() },
        )
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until 4) row.addView(tiles[r * 4 + c], lp(0, WRAP, 1f))
            qsPanel.addView(row, lp(MATCH, WRAP).apply { topMargin = dq(if (r == 0) 18 else 14) })
        }

        brightness = SliderView(this, R.drawable.ic_sun).apply {
            fillColor = 0xFF3E8BFF.toInt(); trackColor = 0x2EFFFFFF; iconTint = Color.WHITE
            onChange = { v -> setBrightness(v) }
            onTapWhenLocked = { askWriteSettings() }
        }
        volume = SliderView(this, R.drawable.ic_volume).apply {
            fillColor = 0xFF3E8BFF.toInt(); trackColor = 0x2EFFFFFF; iconTint = Color.WHITE
            onChange = { v ->
                val am = getSystemService(AudioManager::class.java)
                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * maxV).toInt(), 0)
            }
        }
        qsPanel.addView(View(this).apply { setBackgroundColor(0x1FFFFFFF) }, lp(MATCH, max(1, dq(1))).apply { topMargin = dq(16) })
        qsPanel.addView(brightness, lp(MATCH, dq(38)).apply { topMargin = dq(14) })
        qsPanel.addView(volume, lp(MATCH, dq(38)).apply { topMargin = dq(10) })

        qsBattery = text(12f, Ui.BAR_TEXT2, 1)
        qsPanel.addView(qsBattery, lp(MATCH, WRAP).apply { topMargin = dq(14); leftMargin = dq(4) })
        root.addView(qsPanel, FrameLayout.LayoutParams(dq(360), WRAP, Gravity.BOTTOM or Gravity.END))
    }

    private fun refreshQs() {
        if (!built) return
        val now = Date(); val loc = Locale.getDefault()
        qsTime.text = SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a", loc).format(now)
        qsDate.text = SimpleDateFormat("EEEE, d MMMM", loc).format(now)
        styleTile("wifi", runCatching { applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(false))
        styleTile("bt", runCatching {
            android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        }.getOrDefault(false))
        styleTile("data", runCatching { Settings.Global.getInt(contentResolver, "mobile_data", 0) == 1 }.getOrDefault(false))
        styleTile("plane", runCatching { Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }.getOrDefault(false))
        styleTile("torch", torchOn)
        styleTile("rotate", runCatching { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 1 }.getOrDefault(false))
        val nm = getSystemService(NotificationManager::class.java)
        styleTile("dnd", nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL)
        styleTile("wall", false)

        brightness.locked = !Settings.System.canWrite(this)
        val b = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        brightness.value = b / 255f
        val am = getSystemService(AudioManager::class.java)
        volume.value = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        qsBattery.text = if (batteryLevel >= 0) "Baterai $batteryLevel%" + (if (charging) " · mengisi daya" else "") else ""
    }

    // ---------- calendar popup (tap on taskbar clock) ----------

    private fun buildCalendarPanel() {
        calPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dq(12).toFloat()
            setPadding(dq(16), dq(16), dq(16), dq(14))
            visibility = View.GONE
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dq(6), 0, 0, 0) }
        calTitle = text(17f, Ui.BAR_TEXT, 2)
        head.addView(calTitle, lp(0, WRAP, 1f))
        fun arrow(rot: Float, delta: Int) = iconView(R.drawable.ic_chevron_down, Ui.BAR_TEXT).apply {
            rotation = rot
            setPadding(dq(8), dq(8), dq(8), dq(8))
            background = RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), null, oval(Color.WHITE))
            setOnClickListener { calMonth.add(java.util.Calendar.MONTH, delta); renderCalendar() }
        }
        head.addView(arrow(90f, -1), lp(dq(36), dq(36)))
        head.addView(arrow(-90f, 1), lp(dq(36), dq(36)).apply { leftMargin = dq(4) })
        calPanel.addView(head)
        calGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        calPanel.addView(calGrid, lp(MATCH, WRAP).apply { topMargin = dq(10) })
        calPanel.addView(text(13.5f, 0xFF7FB0FF.toInt(), 1).apply {
            text = "Buka Kalender"
            gravity = Gravity.CENTER
            setPadding(dq(12), dq(10), dq(12), dq(10))
            background = ripple(0x1FFFFFFF, 18, rippleColor = 0x30FFFFFF)
            setOnClickListener { closeAll(); openCalendar() }
        }, lp(MATCH, WRAP).apply { topMargin = dq(12) })
        root.addView(calPanel, FrameLayout.LayoutParams(dq(320), WRAP, Gravity.BOTTOM or Gravity.END))
    }

    private fun renderCalendar() {
        val C = java.util.Calendar.getInstance()
        val loc = Locale.getDefault()
        calTitle.text = SimpleDateFormat("MMMM yyyy", loc).format(calMonth.time)
        calGrid.removeAllViews()
        val first = C.firstDayOfWeek
        val names = java.text.DateFormatSymbols(loc).shortWeekdays
        val hdr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        for (i in 0 until 7) {
            val dow = (first - 1 + i) % 7 + 1
            hdr.addView(text(11.5f, Ui.BAR_TEXT2, 1).apply { text = names[dow].take(3); gravity = Gravity.CENTER }, lp(0, dq(26), 1f))
        }
        calGrid.addView(hdr)
        val m = calMonth.clone() as java.util.Calendar
        m.set(java.util.Calendar.DAY_OF_MONTH, 1)
        val offset = (m.get(java.util.Calendar.DAY_OF_WEEK) - first + 7) % 7
        val days = m.getActualMaximum(java.util.Calendar.DAY_OF_MONTH)
        val isThisMonth = m.get(java.util.Calendar.YEAR) == C.get(java.util.Calendar.YEAR) && m.get(java.util.Calendar.MONTH) == C.get(java.util.Calendar.MONTH)
        val today = C.get(java.util.Calendar.DAY_OF_MONTH)
        var day = 1 - offset
        while (day <= days) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (i in 0 until 7) {
                val cell = FrameLayout(this)
                if (day in 1..days) {
                    val isToday = isThisMonth && day == today
                    val sunday = (first - 1 + i) % 7 + 1 == java.util.Calendar.SUNDAY
                    cell.addView(text(13.5f, if (isToday) Color.WHITE else if (sunday) 0xFFFF8A80.toInt() else Ui.BAR_TEXT, if (isToday) 2 else 0).apply {
                        text = day.toString(); gravity = Gravity.CENTER
                        if (isToday) background = oval(0xFF3E8BFF.toInt())
                    }, flp(dq(32), dq(32), Gravity.CENTER))
                }
                row.addView(cell, lp(0, dq(38), 1f))
                day++
            }
            calGrid.addView(row)
        }
    }

    private fun toggleCalendar() {
        if (!built) return
        if (calPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(notifPanel); hidePanel(qsPanel)
        calMonth.timeInMillis = System.currentTimeMillis()
        renderCalendar()
        showPanel(calPanel)
    }

    private fun askWriteSettings() {
        toast("Izinkan \"Ubah setelan sistem\" untuk mengatur kecerahan & rotasi")
        openIntent(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
    }

    private fun setBrightness(v: Float) {
        if (!Settings.System.canWrite(this)) return
        runCatching {
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * 255).toInt().coerceIn(5, 255))
        }
    }

    private fun toggleRotation() {
        if (!Settings.System.canWrite(this)) { askWriteSettings(); return }
        runCatching {
            val cur = Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0)
            Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (cur == 1) 0 else 1)
        }
        refreshQs()
    }

    private fun toggleDnd() {
        val nm = getSystemService(NotificationManager::class.java)
        if (!nm.isNotificationPolicyAccessGranted) {
            toast("Izinkan akses Jangan Ganggu untuk Desktop Launcher")
            openIntent(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
            return
        }
        val on = nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        nm.setInterruptionFilter(if (on) NotificationManager.INTERRUPTION_FILTER_ALL else NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        main.postDelayed({ refreshQs() }, 150)
    }

    private fun setupTorch() {
        val cm = getSystemService(CameraManager::class.java) ?: return
        torchId = runCatching {
            cm.cameraIdList.firstOrNull { cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true }
        }.getOrNull()
        runCatching {
            cm.registerTorchCallback(object : CameraManager.TorchCallback() {
                override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                    if (cameraId == torchId) { torchOn = enabled; if (built && ::qsPanel.isInitialized && qsPanel.visibility == View.VISIBLE) refreshQs() }
                }
            }, main)
        }
    }

    private fun toggleTorch() {
        val id = torchId ?: run { toast("Senter tidak tersedia"); return }
        runCatching { getSystemService(CameraManager::class.java).setTorchMode(id, !torchOn) }
            .onFailure { toast("Senter sedang dipakai aplikasi lain") }
    }

    // ================= data =================

    private fun loadApps() {
        io.execute {
            val list = runCatching { AppRepository(this).load() }.getOrDefault(emptyList())
            main.post {
                if (isDestroyed) return@post
                apps = list
                appMap = list.associateBy { it.key }
                seedDefaults()
                filterDrawer()
                refreshDesktop()
                refreshNotifications()
            }
        }
    }

    private fun seedDefaults() {
        if (prefs.getSeeded4() || apps.isEmpty()) return
        val wanted = listOf(
            "app.rvx.android.apps.youtube.music", "com.google.android.apps.youtube.music", "com.spotify.music",
            "com.instagram.android", "com.whatsapp", "com.android.chrome", "com.google.android.youtube"
        )
        val found = wanted.mapNotNull { p -> apps.firstOrNull { it.pkg == p }?.key }.distinct().take(2)
            .ifEmpty { apps.take(2).map { it.key } }
        prefs.desktop = found + listOf("sys:mirroring", "sys:audio", "sys:call", "sys:contacts")
        prefs.setSeeded4()
    }

    private fun toggleDesktop(key: String) {
        val list = prefs.desktop.toMutableList()
        if (!list.remove(key)) list.add(key)
        prefs.desktop = list
        refreshDesktop()
    }

    // ================= panels =================

    private fun showPanel(v: View) {
        v.animate().cancel()
        val fromTray = v !== drawer
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationY = dq(if (fromTray) 18 else 28).toFloat()
        v.scaleX = 0.94f; v.scaleY = 0.94f
        val lpw = (v.layoutParams as? FrameLayout.LayoutParams)?.width ?: 0
        val pw = if (v.width > 0) v.width.toFloat() else lpw.coerceAtLeast(0).toFloat()
        v.pivotX = if (fromTray) pw else pw / 2f
        v.pivotY = if (v.height > 0) v.height.toFloat() else dq(400).toFloat()
        // liquid morph: starts slightly squashed, springs into shape
        v.scaleX = 0.9f; v.scaleY = 0.82f
        v.animate().alpha(1f).setDuration(150).setInterpolator(DecelerateInterpolator()).start()
        spring(v, DynamicAnimation.TRANSLATION_Y, 0f, 520f, 0.78f)
        spring(v, DynamicAnimation.SCALE_X, 1f, 480f, 0.66f)
        spring(v, DynamicAnimation.SCALE_Y, 1f, 420f, 0.6f)
        scrim.visibility = View.VISIBLE
    }

    /** cascade the visible drawer icons in, like Launchpad */
    private fun staggerDrawer() {
        val lm = drawerGrid.layoutManager ?: return
        var n = 0
        for (i in 0 until lm.childCount) {
            val c = lm.getChildAt(i) ?: continue
            c.animate().cancel()
            c.alpha = 0f
            c.translationY = u(26).toFloat()
            c.scaleX = 0.9f; c.scaleY = 0.9f
            c.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                .setStartDelay((60 + min(n, 28) * 11).toLong()).setDuration(300)
                .setInterpolator(emphasized).start()
            n++
        }
    }

    private fun hidePanel(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        listOf(R.id.spring_sx, R.id.spring_sy, R.id.spring_ty).forEach { (v.getTag(it) as? SpringAnimation)?.cancel() }
        v.animate().alpha(0f).translationY(dq(14).toFloat()).scaleX(0.94f).scaleY(0.9f)
            .setDuration(140).setInterpolator(accelerate).withLayer()
            .withEndAction { v.visibility = View.GONE; v.scaleX = 1f; v.scaleY = 1f; v.translationY = 0f }.start()
    }

    private fun openDrawer(focusSearch: Boolean) {
        if (!built) return
        if (taskbar.visibility != View.VISIBLE) setTaskbarHidden(false)
        hidePanel(notifPanel); hidePanel(qsPanel); hidePanel(calPanel)
        if (drawer.visibility != View.VISIBLE) {
            filterDrawer()
            drawerGrid.scrollToPosition(0)
            showPanel(drawer)
            drawerGrid.post { staggerDrawer() }
        }
        if (focusSearch) {
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun toggleDrawer() { if (drawer.visibility == View.VISIBLE) closeAll() else openDrawer(false) }

    private fun toggleNotif() {
        if (notifPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(qsPanel); hidePanel(calPanel)
        updateClock()
        showPanel(notifPanel)
        refreshNotifications()
    }

    private fun toggleQs() {
        if (qsPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(notifPanel); hidePanel(calPanel)
        refreshQs()
        showPanel(qsPanel)
    }

    private fun closeAll() {
        if (!built) return
        hideKeyboard()
        homeGrid.endEdit()
        if (search.text.isNotEmpty()) search.setText("")
        hidePanel(drawer); hidePanel(notifPanel); hidePanel(qsPanel); hidePanel(calPanel)
        scrim.visibility = View.GONE
    }

    private fun hideKeyboard() {
        if (!built) return
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun setTaskbarHidden(hidden: Boolean) {
        prefs.taskbarHidden = hidden
        taskbar.animate().cancel()
        (taskbar.getTag(R.id.spring_ty) as? SpringAnimation)?.cancel()
        if (hidden) {
            closeAll()
            taskbar.animate().translationY((taskbar.height + u(20)).toFloat()).setDuration(180).setInterpolator(accelerate).withLayer()
                .withEndAction {
                    taskbar.visibility = View.GONE
                    handle.visibility = View.VISIBLE
                    handle.alpha = 0f
                    handle.animate().alpha(1f).setDuration(150).start()
                }.start()
        } else {
            handle.visibility = View.GONE
            taskbar.visibility = View.VISIBLE
            taskbar.translationY = u(90).toFloat()
            spring(taskbar, DynamicAnimation.TRANSLATION_Y, 0f, 380f, 0.72f)
        }
    }

    // ================= menus =================

    private fun appMenu(a: AppInfo, anchor: View) {
        val desk = prefs.desktop
        popup(anchor, listOf(
            "Buka" to { launch(a, anchor, false) },
            "Buka di jendela" to { launch(a, anchor, true) },
            (if (a.key in desk) "Hapus dari desktop" else "Tambah ke desktop") to { toggleDesktop(a.key) },
            "Info aplikasi" to {
                openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
            },
            "Hapus aplikasi" to {
                openIntent(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.pkg, null)))
            },
        ))
    }

    private fun homeMenu(x: Int, y: Int) {
        popupAt(x, y, 0, listOf(
            "Tambah widget" to { pickWidget() },
            "Ukuran UI (${(prefs.uiScale * 100).roundToInt()}%)" to { pickUiScale() },
            "Ganti wallpaper" to { pickWallpaper() },
            "Efek kaca (blur wallpaper)" to { enableGlass() },
            "Kejernihan kaca" to { closeAll(); pickGlass() },
            "Bentuk ikon" to { closeAll(); pickIconShape() },
            "Taskbar overlay di atas aplikasi" to { closeAll(); setupOverlay() },
            "Tombol navigasi (aksesibilitas)" to { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            "Akses notifikasi & media" to { openIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
        ))
    }

    private fun pickIconShape() {
        val labels = arrayOf("Squircle (iOS)", "Lingkaran (DeX / One UI)", "Kotak membulat", "Tetes air")
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Bentuk ikon")
            .setSingleChoiceItems(labels, prefs.iconShape) { d, i -> prefs.iconShape = i; d.dismiss(); loadApps() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun pickGlass() {
        val labels = arrayOf("Buram (frosted)", "Seimbang", "Jernih (liquid glass)")
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Kejernihan kaca")
            .setSingleChoiceItems(labels, prefs.glassStrength) { d, i -> prefs.glassStrength = i; d.dismiss(); lastSig = ""; scheduleBuild() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun setupOverlay() {
        val on = prefs.overlayTaskbar
        val ready = NavService.enabled(this)
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Taskbar overlay")
            .setMessage(
                (if (on) "Status: AKTIF. " else "Status: MATI. ") +
                    "Taskbar kaca melayang muncul di atas aplikasi lain (Kembali/Home/Recent, aplikasi terakhir, notifikasi, QS, jam). " +
                    "Geser ke bawah atau tekan panah untuk menyembunyikan, ketuk pegangan untuk memunculkan lagi.\n\n" +
                    (if (ready) "Layanan aksesibilitas sudah aktif." else "Butuh layanan aksesibilitas \"Desktop Launcher\" (tanpa izin overlay tambahan).")
            )
            .setPositiveButton(if (on) "Matikan" else "Aktifkan") { _, _ ->
                prefs.overlayTaskbar = !on
                if (!on && !ready) openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS)
                else toast(if (!on) "Taskbar overlay aktif" else "Taskbar overlay dimatikan")
            }
            .setNeutralButton("Aksesibilitas") { _, _ -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun pickUiScale() {
        val opts = floatArrayOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.3f)
        val labels = opts.map { "${(it * 100).roundToInt()}%" + if (it == 1.0f) " (ikut DPI)" else "" }.toTypedArray()
        val cur = opts.indexOfFirst { abs(it - prefs.uiScale) < 0.01f }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Ukuran UI")
            .setSingleChoiceItems(labels, cur) { d, i -> prefs.uiScale = opts[i]; d.dismiss(); lastSig = ""; scheduleBuild() }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun powerMenu() {
        closeAll()
        AlertDialog.Builder(this, if (Ui.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
            .setTitle("Daya")
            .setMessage("Android tidak mengizinkan launcher mematikan HP secara langsung. Tahan tombol daya untuk menu matikan/mulai ulang.")
            .setPositiveButton("Oke", null)
            .show()
    }

    private fun popup(anchor: View, items: List<Pair<String, () -> Unit>>) {
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        popupAt(loc[0], loc[1], anchor.height, items)
    }

    private fun popupAt(x: Int, y: Int, anchorH: Int, items: List<Pair<String, () -> Unit>>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(if (Ui.dark) 0xF22C2C2E.toInt() else 0xF7FFFFFF.toInt(), 14, Ui.HAIR)
        }
        val pw = PopupWindow(box, WRAP, WRAP, true).apply {
            elevation = dp(20).toFloat()
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            animationStyle = android.R.style.Animation_Dialog
        }
        items.forEachIndexed { i, (label, action) ->
            if (i > 0) box.addView(View(this).apply { setBackgroundColor(Ui.SEP) }, lp(MATCH, 1))
            val destructive = label.startsWith("Hapus aplikasi")
            box.addView(text(15f, if (destructive) Ui.RED else Ui.TEXT).apply {
                text = label
                minWidth = dp(220)
                setPadding(dp(16), dp(13), dp(24), dp(13))
                background = ripple(Color.TRANSPARENT, 0)
                setOnClickListener { pw.dismiss(); action() }
            })
        }
        val spec = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED)
        box.measure(spec, spec)
        val mw = box.measuredWidth
        val mh = box.measuredHeight
        var py = y - mh - dp(8)
        if (py < statusTop + dp(8)) py = y + anchorH + dp(8)
        val px = x.coerceIn(dp(8), max(dp(8), root.width - mw - dp(8)))
        pw.showAtLocation(root, Gravity.NO_GRAVITY, px, py)
    }

    // ================= launching =================

    @Suppress("DEPRECATION")
    private fun currentDisplayId(): Int =
        if (Build.VERSION.SDK_INT >= 30) display?.displayId ?: 0
        else windowManager.defaultDisplay.displayId

    private fun freeformEnabled(): Boolean {
        val g = { k: String -> runCatching { Settings.Global.getInt(contentResolver, k, 0) }.getOrDefault(0) }
        return g("enable_freeform_support") == 1 || g("force_resizable_activities") == 1 ||
            packageManager.hasSystemFeature("android.software.freeform_window_management")
    }

    private fun launch(a: AppInfo, v: View?, windowed: Boolean) {
        if (windowed && !freeformEnabled()) {
            AlertDialog.Builder(this, if (Ui.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Mode jendela belum aktif")
                .setMessage("Buka Opsi pengembang, aktifkan \"Aktifkan jendela bentuk bebas\" dan \"Paksa aktivitas dapat diubah ukurannya\", lalu restart HP.")
                .setPositiveButton("Opsi pengembang") { _, _ -> openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }
                .setNegativeButton("Buka biasa") { _, _ -> launch(a, v, false) }
                .show()
            return
        }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(a.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = if (v != null && v.width > 0 && !windowed) ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height)
        else ActivityOptions.makeBasic()
        opts.setLaunchDisplayId(currentDisplayId())
        if (windowed) {
            val w = max(root.width, dp(360))
            val h = max(root.height, dp(480))
            val ww = (w * 0.82f).toInt()
            val wh = min((h * 0.6f).toInt(), (ww * 1.5f).toInt())
            val left = (w - ww) / 2
            val top = statusTop + dp(40)
            opts.setLaunchBounds(Rect(left, top, left + ww, top + wh))
            runCatching {
                ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType).invoke(opts, 5)
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        try {
            startActivity(intent, opts.toBundle())
            prefs.addRecent(a.key)
            running.add(a.key)
            closeAll()
        } catch (e: Exception) {
            toast("Gagal membuka ${a.label}")
        }
    }

    private fun openIntent(i: Intent) {
        try {
            startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (e: Exception) {
            toast("Tidak tersedia di perangkat ini")
        }
    }

    private fun openSettings(action: String) = openIntent(Intent(action))

    private fun openPanel(panelAction: String, fallback: String) {
        if (Build.VERSION.SDK_INT >= 29) openIntent(Intent(panelAction)) else openSettings(fallback)
    }

    private fun openCalendar() {
        openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALENDAR))
    }

    private fun pickWallpaper() {
        closeAll()
        openIntent(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Pilih wallpaper"))
    }

    private fun expandNotifications() {
        val ok = runCatching {
            val sbm = getSystemService("statusbar")
            sbm!!.javaClass.getMethod("expandNotificationsPanel").invoke(sbm)
        }.isSuccess
        if (!ok) toast("Geser bawah tidak didukung ROM ini")
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ================= clock / battery =================

    private fun updateClock() {
        if (!built) return
        val now = Date()
        val loc = Locale.getDefault()
        val is24 = android.text.format.DateFormat.is24HourFormat(this)
        trayTime.text = SimpleDateFormat(if (is24) "HH:mm" else "h:mm a", loc).format(now)
        trayDate.text = SimpleDateFormat("EEE, M/d", loc).format(now)
        notifDate.text = SimpleDateFormat("EEEE, d MMMM", loc).format(now)
    }

    private fun updateBattery() {
        if (!built) return
        trayBattery.text = if (batteryLevel >= 0) "$batteryLevel%" else "--"
    }

    private val timeReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = updateClock()
    }

    private val batteryReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (level >= 0 && scale > 0) batteryLevel = level * 100 / scale
            val status = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
            updateBattery()
        }
    }

    private val pkgReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = loadApps()
    }

    @Suppress("DEPRECATION")
    private val wallReceiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) = loadBlur()
    }

    @Suppress("DEPRECATION")
    private fun registerReceivers() {
        val timeFilter = IntentFilter().apply {
            addAction(Intent.ACTION_TIME_TICK)
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        ContextCompat.registerReceiver(this, timeReceiver, timeFilter, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(this, batteryReceiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        val pkgFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(this, pkgReceiver, pkgFilter, ContextCompat.RECEIVER_EXPORTED)
        ContextCompat.registerReceiver(this, wallReceiver, IntentFilter(Intent.ACTION_WALLPAPER_CHANGED), ContextCompat.RECEIVER_EXPORTED)
    }
}
