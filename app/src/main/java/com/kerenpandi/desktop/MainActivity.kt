package com.kerenpandi.desktop

import android.Manifest
import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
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
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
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
import android.view.VelocityTracker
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
import android.widget.SeekBar
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import android.view.WindowManager
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.PagerSnapHelper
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
    private val HOME_PAGES = 4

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
    private val accelerate = PathInterpolator(0.3f, 0f, 1f, 1f)
    private val emphasized = PathInterpolator(0.2f, 0f, 0f, 1f)
    private fun TextView.px(design: Number) {
        val minPx = 9f * resources.displayMetrics.scaledDensity
        setTextSize(TypedValue.COMPLEX_UNIT_PX, max(design.toFloat() * k, minPx))
    }

    private lateinit var root: FrameLayout
    private var built = false
    /** grid of the desktop page currently shown */
    private lateinit var homeGrid: HomeGrid
    /** all desktop pages (portrait: 4, landscape: 1) */
    private var homeGrids: List<HomeGrid> = emptyList()
    private lateinit var homePager: HomePager
    private var homeDots: LinearLayout? = null
    private var curHomePage = 0
    private var homeGd: GestureDetector? = null
    private var pageDrag = false
    private var pageDownX = 0f
    private var pageDownY = 0f
    private var pageStartTx = 0f
    private var pageVt: VelocityTracker? = null
    /** built-in widgets currently on the desktop (refreshed by clock / battery / media updates) */
    private val launcherWidgets = ArrayList<LauncherWidget>()
    private var widgetSheet: View? = null
    /** 3D: tilt parallax wallpaper (portrait) */
    private var wallView: ParallaxWallView? = null
    private var tilt: TiltSensor? = null
    private var tiltX = 0f
    private var tiltY = 0f
    /** 3D: desktop receded behind a launching app */
    private var receded = false
    private var poppedIcon: java.lang.ref.WeakReference<View>? = null
    /** sharp wallpaper copy already requested (live wallpapers never get one: don't loop) */
    private var sharpRequested = false

    private lateinit var scrim: View
    private lateinit var drawer: FrameLayout
    private lateinit var search: EditText

    private lateinit var notifPanel: LinearLayout
    private lateinit var notifDate: TextView
    private lateinit var notifList: LinearLayout
    private lateinit var qsPanel: ScrollView
    private lateinit var qsBattery: TextView
    private lateinit var qsTime: TextView
    private lateinit var qsDate: TextView
    private val qsTiles = HashMap<String, LinearLayout>()
    private lateinit var calPanel: LinearLayout
    private lateinit var calTitle: TextView
    private lateinit var calGrid: LinearLayout
    private val calMonth: java.util.Calendar = java.util.Calendar.getInstance()
    private lateinit var brightness: AlSlider
    private lateinit var volume: AlSlider

    private lateinit var taskbar: FrameLayout
    /** portrait taskbar: pinned + recently opened apps, Android desktop style */
    private var taskApps: LinearLayout? = null
    private var taskAppsMax = 0
    private var appsButton: View? = null
    private lateinit var handle: FrameLayout
    private lateinit var notifIcon: ImageView
    private lateinit var notifIcon2: ImageView
    private lateinit var badge: TextView
    private lateinit var trayBattery: TextView
    private lateinit var trayTime: TextView
    private lateinit var trayDate: TextView
    /** Aluminium OS chrome: top status bar + full-width bottom shelf */
    private var sbBattery: BatteryPill? = null
    private var taskRunning: LinearLayout? = null
    private var taskDivider: View? = null
    private var sbH = 0
    private var barTotalH = 0
    private lateinit var drawerSearch: View

    private var panelBottomPx = 0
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
    private var mediaChip: FrameLayout? = null
    private val sysIconCache = HashMap<String, android.graphics.Bitmap>()
    /** built-in icons rendered with the same mask/size as app icons, so the grid looks uniform */
    private fun sysIcon(s: SysApp): android.graphics.Bitmap = sysIconCache.getOrPut(s.key) {
        val size = dp(60).coerceIn(112, 192)
        val d = androidx.core.content.ContextCompat.getDrawable(this, s.res)!!
        IconShaper.shapeFlat(d, size, prefs.iconShape)
    }
    private var lastRebind = 0L
    private val mediaCb = object : MediaController.Callback() {
        override fun onMetadataChanged(metadata: MediaMetadata?) = updateMedia()
        override fun onPlaybackStateChanged(state: PlaybackState?) = updateMedia()
        override fun onSessionDestroyed() { controller = null; refreshSessions() }
    }
    private val sessionsListener = MediaSessionManager.OnActiveSessionsChangedListener { list -> pickController(list ?: emptyList()) }

    /** only ticks while music is playing and the launcher is visible: updates the media progress */
    private val ticker = object : Runnable {
        override fun run() {
            updateMediaProgress()
            if (resumed && controller?.playbackState?.state == PlaybackState.STATE_PLAYING) main.postDelayed(this, 1000)
        }
    }

    // ================= lifecycle =================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Al.update(this)
        if (Build.VERSION.SDK_INT >= 28) runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityOptions;") }
        prefs = Prefs(this)
        awm = AppWidgetManager.getInstance(this)
        host = AppWidgetHost(applicationContext, 0x5DE)
        msm = getSystemService(MediaSessionManager::class.java)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT >= 28) window.attributes = window.attributes.apply {
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        root = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        setContentView(root)
        applySystemBars()
        Sh.init()
        Sh.onChanged = { onShizukuChanged() }

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            navBottom = bars.bottom
            statusTop = bars.top
            insetL = bars.left
            insetR = bars.right
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            if (ime != imeBottom) {
                imeBottom = ime
                if (built) {
                    layoutDrawer()
                    notifPanel.translationY = if (notifPanel.visibility == View.VISIBLE) -max(0, ime - panelBottomPx + dq(8)).toFloat() else 0f
                }
            }
            scheduleBuild()
            insets
        }
        root.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> scheduleBuild() }
        setupTorch()
        registerReceivers()
        NotifService.listener = { refreshNotifications(); ensureNotifConnected(); if (!mediaListening || controller == null) setupMedia() }
        NotifService.onPosted = { showHeadsUp(it) }
        loadApps()
        loadBlur()
        maybeAskStorage()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applySystemBars()
    }

    /** some ROMs unbind the listener after an APK update / reboot — ask the system to re-bind */
    private fun ensureNotifConnected() {
        if (!NotifService.enabled(this) || NotifService.connected()) return
        val now = SystemClock.elapsedRealtime()
        if (now - lastRebind < 30_000) return
        lastRebind = now
        main.postDelayed({
            runCatching { NotificationListenerService.requestRebind(ComponentName(this, NotifService::class.java)) }
        }, 1500)
    }

    /** hide the status bar (swipe from the top shows it temporarily) */
    private fun applySystemBars() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        if (prefs.hideStatusBar) {
            c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            c.hide(WindowInsetsCompat.Type.statusBars())
        } else c.show(WindowInsetsCompat.Type.statusBars())
    }

    override fun onStart() {
        super.onStart()
        runCatching { host.startListening() }
    }

    override fun onStop() {
        runCatching { host.stopListening() }
        super.onStop()
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        // launcher went to background or the system is short on RAM: drop caches that are
        // cheap to rebuild (system-app icons, recycled drawer pages)
        if (level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) {
            sysIconCache.clear()
            if (built) pager.recycledViewPool.clear()
        }
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        main.removeCallbacks(ticker)
        main.post(ticker)
        updateClock()
        applySystemBars()
        refreshNotifications()
        ensureNotifConnected()
        setupMedia()
        if (Sh.granted() && !getSharedPreferences("desktop", MODE_PRIVATE).getBoolean("sh_auto", false)) shizukuAutoGrant(false)
        if (WallBlur.bitmap == null && Build.VERSION.SDK_INT >= 30 && Environment.isExternalStorageManager()) loadBlur()
        updateParallax()
        launchDepthIn(true)
    }

    override fun onPause() {
        resumed = false
        tilt?.stop()
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        scheduleBuild()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        // launcher already on top (home pressed on the desktop): the intent is not "brought to front"
        val wasHome = built && (intent.flags and Intent.FLAG_ACTIVITY_BROUGHT_TO_FRONT) == 0 &&
            drawer.visibility != View.VISIBLE && widgetSheet == null && !homeGrid.editMode
        closeAll()
        exitEditMode()
        if (wasHome && homeGrids.size > 1) goToPage(0)
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeAll()
    }

    override fun onDestroy() {
        tilt?.stop()
        Parallax.reset()
        NotifService.listener = null
        NotifService.onPosted = null
        Sh.onChanged = null
        Sh.release()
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

    /** squishy press: quick sink, bouncy overshoot release (no vibration) */
    private fun pressScale(v: View, to: Float = 0.92f, target: View = v) {
        v.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> springScale(target, to, 1500f, 1f)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> springScale(target, 1f, 360f, 0.32f)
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
        val m = when (prefs.glassStrength) { 0 -> 1.02f; 2 -> 0.46f; else -> 0.64f }
        val a = (Color.alpha(tint) * m).roundToInt().coerceIn(0x30, 0xF5)
        val t = Color.argb(a, Color.red(tint), Color.green(tint), Color.blue(tint))
        val sheen = if (prefs.glassStrength == 2) 1.25f else 1f
        v.background = GlassDrawable(v, t, radius.toFloat(), stroke, max(1f, k * 1.3f), true, sheen)
    }

    /** flat Material surface (Aluminium panels are solid, tinted by the wallpaper) */
    private fun surface(v: View, color: Int, radius: Number) {
        v.background = GradientDrawable().apply { setColor(color); cornerRadius = radius.toFloat() }
        v.outlineProvider = ViewOutlineProvider.BACKGROUND
        v.clipToOutline = true
    }

    private fun topRounded(color: Int, radius: Float) = GradientDrawable().apply {
        setColor(color); cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
    }

    private fun tap(v: View, rippleRadius: Int = 0, action: () -> Unit) {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = rippleRadius.toFloat() }
        v.foreground = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, mask)
        v.isClickable = true
        v.setOnClickListener {
            springScale(v, 0.95f, 2400f, 1f)
            v.postDelayed({ springScale(v, 1f, 340f, 0.42f) }, 45)
            action()
        }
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
        val sig = "$w x $h $statusTop $navBottom $insetL $insetR ${resources.displayMetrics.densityDpi} ${prefs.uiScale} ${resources.configuration.uiMode} $alSig"
        if (sig == lastSig && built) return@Runnable
        lastSig = sig
        rebuild()
    }

    /** bumped when the wallpaper (Material You seed) changes, forces a rebuild with new colours */
    private var alSig = 0

    private fun rebuild() {
        val w = root.width
        val h = root.height
        // UI follows the phone DPI: 1 design px = 0.75dp (x user scale).
        // Only cap it when the screen is physically too small to fit the layout.
        val d = resources.displayMetrics.density
        k = d * 0.75f * prefs.uiScale
        val drawerOpen = built && drawer.visibility == View.VISIBLE
        root.removeAllViews()
        mediaViews.clear()
        huView = null
        Al.update(this)
        buildUi(w, h)
        built = true
        seedAluminiumHome()
        renderHome()
        filterDrawer()
        updateClock()
        updateBattery()
        refreshNotifications()
        updateMedia()
        refreshTaskApps()
        if (prefs.taskbarHidden) { taskbar.visibility = View.GONE; handle.visibility = View.VISIBLE }
        if (drawerOpen) { drawer.visibility = View.VISIBLE; scrim.visibility = View.VISIBLE; scrim.alpha = 1f }
        receded = false
        updateParallax()
    }

    private fun buildUi(w: Int, h: Int) {
        val left = insetL
        val right = insetR
        val usableW = w - left - right
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

        wallView = null
        if (portrait && prefs.parallax) {
            wallView = ParallaxWallView(this).also { root.addView(it, flp(MATCH, MATCH)) }
        }

        val homeTouch = View(this)
        root.addView(homeTouch, flp(MATCH, MATCH))
        setupHomeGestures(homeTouch)

        // Aluminium OS: slim status bar on top, full-width shelf (taskbar) at the bottom
        sbH = dq(30)
        val barH = dq(if (portrait) 52 else 48)
        barTotalH = barH + navBottom
        val barTop = h - barTotalH

        // ---- free desktop grid: icons + widgets, drag to move, widgets resizable ----
        val gTop = statusTop + sbH + dq(4)
        val pageCount = if (portrait) HOME_PAGES else 1
        val gBottom = barTop - dq(if (portrait) 18 else 6)
        val gW = usableW - dq(if (portrait) 12 else 16)
        val gH = max(dq(96), gBottom - gTop)
        val cols = max(4, gW / dq(if (portrait) 84 else 96))
        val rows = max(if (portrait) 4 else 2, gH / dq(if (portrait) 96 else 88))
        homePager = HomePager(this).apply {
            pages = pageCount
            onDragStart = { x, y -> beginPageDrag(x, y) }
            onTouch = { e -> homeTouchEvent(e) }
        }
        root.addView(homePager, flp(w * pageCount, MATCH))
        homeGrids = (0 until pageCount).map { i ->
            HomeGrid(this).apply {
                setGrid(cols, rows, gW / cols, gH / rows)
                onChanged = { saveHomePositions() }
                if (pageCount > 1) onEdgeDrop = { v, dir -> edgeDrop(v, i, dir) }
                homePager.addView(this, flp(WRAP, WRAP).apply {
                    leftMargin = i * w + (if (portrait) left + dq(6) else left + dq(8)) + (gW - gW / cols * cols) / 2
                    topMargin = gTop
                })
            }
        }
        curHomePage = if (pageCount > 1) prefs.homePage.coerceIn(0, pageCount - 1) else 0
        homeGrid = homeGrids[curHomePage]
        homePager.translationX = -curHomePage * w.toFloat()
        homeGrids.forEachIndexed { i, g -> g.visibility = if (i == curHomePage) View.VISIBLE else View.INVISIBLE }
        homeDots = null
        if (pageCount > 1) {
            val dotsRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            root.addView(dotsRow, flp(MATCH, dq(16), Gravity.BOTTOM).apply { bottomMargin = h - barTop + dq(2) })
            homeDots = dotsRow
            updateHomeDots()
        }

        // transparent scrim closes panels on outside tap
        scrim = View(this).apply {
            setBackgroundColor(Color.TRANSPARENT)
            visibility = View.GONE
            setOnClickListener { closeAll() }
        }
        root.addView(scrim, flp(MATCH, MATCH))

        buildDrawer(w, h, statusTop + sbH + dq(8), barTop)
        buildNotifPanel()
        buildQs()
        buildCalendarPanel()
        buildMediaPanel()
        listOf<View>(notifPanel, qsPanel, calPanel, mediaPanel).forEach { surface(it, Al.panel, dq(28)) }
        // panels slide out under the status bar indicators (Aluminium: top right; calendar under the clock)
        val panelTop = statusTop + sbH + dq(2)
        val capBottom = h - barTop + dq(8)
        panelBottomPx = capBottom
        val pw = min(dq(360), usableW - dq(16))
        (notifPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = pw; it.height = WRAP; it.gravity = Gravity.TOP or Gravity.END
            it.topMargin = panelTop; it.bottomMargin = capBottom; it.rightMargin = right + dq(8)
        }
        (qsPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = pw; it.height = WRAP; it.gravity = Gravity.TOP or Gravity.END
            it.topMargin = panelTop; it.bottomMargin = capBottom; it.rightMargin = right + dq(8)
        }
        (mediaPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = pw; it.gravity = Gravity.TOP or Gravity.END
            it.topMargin = panelTop; it.rightMargin = right + dq(8)
        }
        (calPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(320), usableW - dq(16)); it.gravity = Gravity.TOP or Gravity.START
            it.topMargin = panelTop; it.leftMargin = left + dq(8)
        }
        buildStatusBar(w)
        buildTaskbar(usableW, barH, barTop)
        buildHandle()
    }

    /** first run of the Aluminium layout: glance (date) + Google bar at the top of the first page */
    private fun seedAluminiumHome() {
        if (prefs.alHomeSeeded() || homeGrids.isEmpty()) return
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val g = homeGrids[0]
        val ids = prefs.launcherWidgets()
        val m = prefs.positions()
        val add = mutableListOf<String>()
        val glanceW = min(g.cols, if (portrait) 4 else 3)
        if (ids.none { it.startsWith(LauncherWidgets.GLANCE + ":") }) {
            val id = LauncherWidgets.GLANCE + ":1"; add += id
            m["l:$id"] = intArrayOf(0, 0, glanceW, 1, 0)
        }
        if (ids.none { it.startsWith(LauncherWidgets.SEARCH + ":") }) {
            val id = LauncherWidgets.SEARCH + ":1"; add += id
            m["l:$id"] = if (portrait) intArrayOf(0, 1, g.cols, 1, 0)
            else intArrayOf(glanceW, 0, min(g.cols - glanceW, 4).coerceAtLeast(1), 1, 0)
        }
        // the new top rows take priority: built-in widgets placed later fall back to free cells
        prefs.setLauncherWidgets(add + ids)
        prefs.savePositions(m)
        prefs.setAlHomeSeeded()
    }

    // ---------- Aluminium status bar ----------

    private fun buildStatusBar(w: Int) {
        val bar = object : FrameLayout(this) {
            var sx = 0f; var sy = 0f
            override fun onInterceptTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y }
                    MotionEvent.ACTION_MOVE -> if (e.y - sy > dq(18) && abs(e.y - sy) > abs(e.x - sx)) return true
                }
                return false
            }
            @android.annotation.SuppressLint("ClickableViewAccessibility")
            override fun onTouchEvent(e: MotionEvent): Boolean {
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> { sx = e.x; sy = e.y }
                    MotionEvent.ACTION_UP -> if (e.y - sy > dq(18)) { if (sx < width / 2f) toggleNotif() else toggleQs() }
                }
                return true
            }
        }
        bar.background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0x40000000, 0x00000000))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setPadding(insetL + dq(14), 0, insetR + dq(10), 0)
        }
        fun sbText() = text(13.5f, Color.WHITE, 1).apply { setShadowLayer(dq(3).toFloat(), 0f, dq(1).toFloat(), 0x66000000) }
        val clock = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dq(6), 0, dq(6), 0) }
        trayTime = sbText()
        trayDate = sbText()
        clock.addView(trayTime)
        clock.addView(trayDate, lp(WRAP, WRAP).apply { leftMargin = dq(10) })
        tap(clock, dq(14)) { toggleCalendar() }
        clock.setOnLongClickListener { closeAll(); openCalendar(); true }
        row.addView(clock, lp(WRAP, MATCH))
        row.addView(View(this), lp(0, 1, 1f))
        fun sbIcon(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
            contentDescription = desc
            addView(iconView(res, Color.WHITE), flp(dq(17), dq(17), Gravity.CENTER))
            tap(this, dq(14)) { action() }
        }
        val media = sbIcon(R.drawable.ic_music, "Media") { toggleMediaPanel() }.apply { visibility = View.GONE }
        mediaChip = media
        row.addView(media, lp(dq(34), MATCH))
        row.addView(sbIcon(R.drawable.ic_sparkle, "Gemini") { openAssistant() }, lp(dq(34), MATCH))
        val bell = sbIcon(R.drawable.ic_bell, "Notifikasi") { toggleNotif() }
        notifIcon = bell.getChildAt(0) as ImageView
        notifIcon2 = ImageView(this)
        badge = TextView(this).apply { background = oval(0xFFFF6B5E.toInt()); visibility = View.GONE }
        bell.addView(badge, flp(dq(7), dq(7), Gravity.CENTER).apply { leftMargin = dq(7); bottomMargin = dq(8) })
        row.addView(bell, lp(dq(34), MATCH))
        val batt = FrameLayout(this).apply { contentDescription = "Setelan cepat"; setPadding(dq(8), 0, dq(8), 0) }
        val pill = BatteryPill(this)
        sbBattery = pill
        batt.addView(pill, flp(dq(36), dq(16), Gravity.CENTER))
        tap(batt, dq(14)) { toggleQs() }
        trayBattery = TextView(this)
        row.addView(batt, lp(WRAP, MATCH))
        bar.addView(row, flp(MATCH, sbH, Gravity.TOP).apply { topMargin = statusTop })
        root.addView(bar, flp(MATCH, statusTop + sbH, Gravity.TOP))
    }

    private fun startFirst(vararg intents: Intent): Boolean {
        for (i in intents) if (runCatching { startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isSuccess) return true
        return false
    }

    private fun openAssistant() {
        closeAll()
        val gemini = packageManager.getLaunchIntentForPackage("com.google.android.apps.bard")
        if (!startFirst(*listOfNotNull(gemini, Intent(Intent.ACTION_ASSIST), Intent(Intent.ACTION_VOICE_COMMAND)).toTypedArray()))
            toast("Asisten tidak tersedia")
    }

    private fun openWebSearch() {
        closeAll()
        val gsa = "com.google.android.googlequicksearchbox"
        if (!startFirst(Intent("android.search.action.GLOBAL_SEARCH").setPackage(gsa),
                Intent(Intent.ACTION_WEB_SEARCH), Intent("android.search.action.GLOBAL_SEARCH"))) openDrawer(true)
    }

    private fun openVoiceSearch() {
        closeAll()
        if (!startFirst(Intent("android.speech.action.VOICE_SEARCH_HANDS_FREE"), Intent(Intent.ACTION_VOICE_COMMAND),
                Intent(android.speech.RecognizerIntent.ACTION_WEB_SEARCH))) toast("Pencarian suara tidak tersedia")
    }

    private fun openLens() {
        closeAll()
        val lensApp = packageManager.getLaunchIntentForPackage("com.google.ar.lens")
        if (!startFirst(*listOfNotNull(Intent(Intent.ACTION_VIEW, Uri.parse("googleapp://lens")).setPackage("com.google.android.googlequicksearchbox"),
                lensApp, Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)).toTypedArray())) toast("Google Lens tidak tersedia")
    }

    // ---------- desktop ----------

    private fun iconCell(key: String, g: HomeGrid): View? {
        val sys = sysApps.firstOrNull { it.key == key }
        val a = appMap[key]
        if (sys == null && a == null) return null
        val cw = g.cellW
        val isz = min(dq(54), (cw * 0.62f).toInt())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dq(4), dq(4), dq(4), dq(4))
            background = ripple(Color.TRANSPARENT, 16, rippleColor = 0x33FFFFFF)
        }
        val icon = ImageView(this)
        if (sys != null) icon.setImageBitmap(sysIcon(sys)) else icon.setImageBitmap(a!!.icon)
        box.addView(icon, lp(isz, isz))
        if (!prefs.desktopLabelsHidden) {
            box.addView(text(11.5f, Color.WHITE, 1).apply {
                text = sys?.label ?: a!!.label
                maxLines = 2; minLines = 1
                ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
                includeFontPadding = false
                setShadowLayer(dq(3).toFloat(), 0f, dq(1).toFloat(), 0xB3000000.toInt())
            }, lp(MATCH, WRAP).apply { topMargin = dq(5) })
        }
        box.contentDescription = sys?.label ?: a!!.label
        g.makeDraggable(box,
            onClick = { if (sys != null) runSys(sys) else launch(a!!, icon, false) },
            onMenu = { v ->
                val items = mutableListOf<Pair<String, () -> Unit>>()
                if (a != null) {
                    items += "Buka" to { launch(a, icon, false) }
                    items += "Buka di jendela" to { launch(a, icon, true) }
                }
                items += "Hapus dari desktop" to { prefs.setDesktop(prefs.desktop() - key); renderHome() }
                items += "Atur posisi (mode edit)" to { enterEditMode() }
                if (homeGrids.size > 1) items += "Pindah ke halaman lain" to { pickPageFor("a:$key", v) }
                if (a != null) items += "Info aplikasi" to {
                    openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
                }
                popup(v, items)
            })
        return box
    }

    private fun refreshDesktop() = renderHome()
    private fun renderWidgets() = renderHome()

    /** rebuild the desktop pages from prefs */
    private fun renderHome() {
        if (!built) return
        homeGrids.forEach { it.endEdit(); it.removeAllViews() }
        launcherWidgets.clear()
        val n = homeGrids.size
        val pos = prefs.positions()
        val pending = mutableListOf<Pair<HomeGrid.LP, (HomeGrid) -> View?>>()
        fun place(id: String, defSx: Int, defSy: Int, make: (HomeGrid) -> View?) {
            val p = pos[id]
            val page = (p?.getOrNull(4) ?: curHomePage).coerceIn(0, n - 1)
            val g = homeGrids[page]
            val sx = (p?.get(2) ?: defSx).coerceIn(1, g.cols)
            val sy = (p?.get(3) ?: defSy).coerceIn(1, g.rows)
            if (p != null && g.isFree(p[0], p[1], sx, sy, null)) {
                make(g)?.let { g.addView(it, HomeGrid.LP(p[0], p[1], sx, sy, id)) }
            } else pending += HomeGrid.LP(p?.get(0) ?: 0, p?.get(1) ?: 0, sx, sy, id).also { it.dl = page } to make
        }
        // widgets first (bigger), then icons
        prefs.widgets().mapNotNull { it.toIntOrNull() }.forEach { wid ->
            val info = awm.getAppWidgetInfo(wid) ?: return@forEach
            val hv = runCatching { host.createView(applicationContext, wid, info) }.getOrNull() ?: return@forEach
            val sx = kotlin.math.ceil((info.minWidth + dq(8)).toFloat() / homeGrid.cellW).toInt().coerceIn(1, homeGrid.cols)
            val sy = kotlin.math.ceil((info.minHeight + dq(8)).toFloat() / homeGrid.cellH).toInt().coerceIn(1, homeGrid.rows)
            place("w:$wid", max(min(2, homeGrid.cols), sx), sy) { g ->
                (hv.parent as? ViewGroup)?.removeView(hv)
                WidgetBox(this, g) { removeWidget(wid) }.apply {
                    addView(hv, flp(MATCH, MATCH).apply { setMargins(dq(4), dq(4), dq(4), dq(4)) })
                }
            }
        }
        prefs.launcherWidgets().forEach { id ->
            val type = id.substringBefore(':')
            if (LauncherWidgets.create(this, type) == null) return@forEach
            val sz = LauncherWidgets.size(type)
            place("l:$id", sz[0], sz[1]) { g -> launcherWidgetBox(id, type, g) }
        }
        prefs.desktop().filter { it.startsWith("sys:") || appMap.containsKey(it) }.forEach { key ->
            place("a:$key", 1, 1) { g -> iconCell(key, g) }
        }
        pending.forEach { (lp, make) ->
            // preferred page first, then the others
            val want = lp.dl; lp.dl = 0
            val order = listOf(want) + (0 until n).filter { it != want }
            for (page in order) {
                val g = homeGrids[page]
                lp.sx = lp.sx.coerceAtMost(g.cols); lp.sy = lp.sy.coerceAtMost(g.rows)
                var free = g.findFree(lp.sx, lp.sy, lp.cx, lp.cy)
                if (free == null && page == order.last()) { free = g.findFree(1, 1, lp.cx, lp.cy); if (free != null) { lp.sx = 1; lp.sy = 1 } }
                if (free != null) {
                    lp.cx = free[0]; lp.cy = free[1]
                    make(g)?.let { g.addView(it, lp) }
                    break
                }
            }
        }
        if (homeGrid.editMode) homeGrids.forEach { g -> for (i in 0 until g.childCount) { g.getChildAt(i).scaleX = 0.94f; g.getChildAt(i).scaleY = 0.94f } }
        saveHomePositions()
        bindLauncherWidgets()
    }

    private fun saveHomePositions() {
        if (!built) return
        val m = prefs.positions()
        homeGrids.forEachIndexed { page, g ->
            for (i in 0 until g.childCount) {
                val lp = g.getChildAt(i).layoutParams as? HomeGrid.LP ?: continue
                m[lp.id] = intArrayOf(lp.cx, lp.cy, lp.sx, lp.sy, page)
            }
        }
        prefs.savePositions(m)
        updateWidgetSizes()
    }

    /** tell each widget its real size in dp so it can adapt its layout */
    private fun updateWidgetSizes() {
        val dens = resources.displayMetrics.density
        for (g in homeGrids) for (i in 0 until g.childCount) {
            val box = g.getChildAt(i) as? WidgetBox ?: continue
            val lp = box.layoutParams as HomeGrid.LP
            val hv = box.getChildAt(0) as? android.appwidget.AppWidgetHostView ?: continue
            val wDp = ((lp.sx * homeGrid.cellW - dq(8)) / dens).toInt()
            val hDp = ((lp.sy * homeGrid.cellH - dq(8)) / dens).toInt()
            @Suppress("DEPRECATION")
            runCatching { hv.updateAppWidgetSize(null, wDp, hDp, wDp, hDp) }
        }
    }

    private fun removeWidget(wid: Int) {
        prefs.setWidgets(prefs.widgets() - wid.toString())
        val m = prefs.positions(); m.remove("w:$wid"); prefs.savePositions(m)
        host.deleteAppWidgetId(wid)
        renderHome()
    }

    private fun setupHomeGestures(v: View) {
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { closeAll(); exitEditMode(); return true }
            override fun onLongPress(e: MotionEvent) { homeMenu(e.x.toInt(), e.y.toInt()) }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (abs(velocityY) > abs(velocityX)) {
                    if (velocityY < -1200) { openDrawer(false); return true }
                    if (velocityY > 1500) { expandNotifications(); return true }
                }
                return false
            }
        })
        homeGd = gd
        v.setOnTouchListener { _, e -> homeTouchEvent(e) }
    }

    // ---------- desktop pages ----------

    /** empty-area touches on the desktop: horizontal drag pages, everything else goes to the gestures */
    private fun homeTouchEvent(e: MotionEvent): Boolean {
        val gd = homeGd ?: return false
        if (e.actionMasked == MotionEvent.ACTION_DOWN) { pageDrag = false; pageDownX = e.rawX; pageDownY = e.rawY }
        if (!pageDrag && homeGrids.size > 1 && e.actionMasked == MotionEvent.ACTION_MOVE) {
            val dx = e.rawX - pageDownX; val dy = e.rawY - pageDownY
            val slop = ViewConfiguration.get(this).scaledTouchSlop
            if (abs(dx) > slop && abs(dx) > abs(dy) * 1.3f) {
                val cancel = MotionEvent.obtain(e); cancel.action = MotionEvent.ACTION_CANCEL
                gd.onTouchEvent(cancel); cancel.recycle()
                beginPageDrag(pageDownX, pageDownY)
            }
        }
        if (pageDrag) { pageDragEvent(e); return true }
        return gd.onTouchEvent(e)
    }

    private fun beginPageDrag(rawX: Float, rawY: Float) {
        if (!built || homeGrids.size <= 1) return
        pageDrag = true; pageDownX = rawX; pageDownY = rawY
        (homePager.getTag(R.id.spring_tx) as? SpringAnimation)?.cancel()
        pageStartTx = homePager.translationX
        homeGrids.forEachIndexed { i, g -> if (abs(i - curHomePage) <= 1) g.visibility = View.VISIBLE }
        pageVt?.recycle(); pageVt = VelocityTracker.obtain()
    }

    private fun pageDragEvent(e: MotionEvent) {
        val ev = MotionEvent.obtain(e); ev.setLocation(e.rawX, e.rawY); pageVt?.addMovement(ev); ev.recycle()
        val pw = root.width.toFloat()
        val n = homeGrids.size
        val dx = e.rawX - pageDownX
        when (e.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                var tx = pageStartTx + dx
                val minTx = -(n - 1) * pw
                if (tx > 0f) tx *= 0.3f
                if (tx < minTx) tx = minTx + (tx - minTx) * 0.3f
                homePager.translationX = tx
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                pageVt?.computeCurrentVelocity(1000)
                val vx = pageVt?.xVelocity ?: 0f
                pageVt?.recycle(); pageVt = null
                pageDrag = false
                val pos = -homePager.translationX / pw
                val target = if (abs(vx) > 500 * resources.displayMetrics.density) curHomePage + (if (vx < 0) 1 else -1)
                    else pos.roundToInt()
                goToPage(target)
            }
        }
    }

    private fun goToPage(page: Int, animate: Boolean = true) {
        if (!built || homeGrids.isEmpty()) return
        val t = page.coerceIn(0, homeGrids.size - 1)
        curHomePage = t
        homeGrid = homeGrids[t]
        if (homeGrids.size > 1) prefs.homePage = t
        val target = -t * root.width.toFloat()
        updateHomeDots()
        if (animate && homePager.translationX != target) {
            homeGrids.forEachIndexed { i, g -> if (abs(i - t) <= 1) g.visibility = View.VISIBLE }
            spring(homePager, DynamicAnimation.TRANSLATION_X, target, 520f, 0.9f) { settlePages() }
        } else {
            (homePager.getTag(R.id.spring_tx) as? SpringAnimation)?.cancel()
            homePager.translationX = target
            settlePages()
        }
    }

    /** only the visible page is drawn when idle (cheaper on G85); glass widgets re-sample the backdrop */
    private fun settlePages() {
        homeGrids.forEachIndexed { i, g -> g.visibility = if (i == curHomePage) View.VISIBLE else View.INVISIBLE }
        launcherWidgets.forEach { it.invalidate() }
    }

    private fun updateHomeDots() {
        val row = homeDots ?: return
        val n = homeGrids.size
        if (row.childCount != n) {
            row.removeAllViews()
            for (i in 0 until n) {
                val d = View(this)
                d.setOnClickListener { goToPage(i) }
                row.addView(d, lp(dq(6), dq(6)).apply { leftMargin = dq(4); rightMargin = dq(4) })
            }
        }
        for (i in 0 until n) {
            val d = row.getChildAt(i)
            val on = i == curHomePage
            d.background = rounded(if (on) 0xF2FFFFFF.toInt() else 0x66FFFFFF, 4)
            d.elevation = dq(1).toFloat()
            (d.layoutParams as LinearLayout.LayoutParams).width = dq(if (on) 16 else 6)
            d.requestLayout()
        }
    }

    /** an icon / widget dropped against the screen edge moves to the neighbouring page */
    private fun edgeDrop(v: View, page: Int, dir: Int): Boolean {
        val target = page + dir
        if (target !in homeGrids.indices) return false
        val lp = v.layoutParams as? HomeGrid.LP ?: return false
        val g = homeGrids[target]
        val free = g.findFree(lp.sx, lp.sy, if (dir > 0) 0 else g.cols - lp.sx, lp.cy)
            ?: g.findFree(1, 1, if (dir > 0) 0 else g.cols - 1, lp.cy)
            ?: run { toast("Halaman ${target + 1} penuh"); return false }
        val fits = g.isFree(free[0], free[1], lp.sx, lp.sy, null)
        v.animate().cancel(); v.alpha = 0f
        main.post {
            val m = prefs.positions()
            m[lp.id] = intArrayOf(free[0], free[1], if (fits) lp.sx else 1, if (fits) lp.sy else 1, target)
            prefs.savePositions(m)
            goToPage(target)
            renderHome()
        }
        return true
    }

    private fun pickPageFor(id: String, anchor: View) {
        val here = homeGrids.indexOfFirst { g -> (0 until g.childCount).any { (g.getChildAt(it).layoutParams as? HomeGrid.LP)?.id == id } }
        val items = homeGrids.indices.filter { it != here }.map { page ->
            "Halaman ${page + 1}" to { moveToPage(id, page) }
        }
        anchor.post { popup(anchor, items) }
    }

    private fun moveToPage(id: String, page: Int) {
        val g = homeGrids.getOrNull(page) ?: return
        val m = prefs.positions()
        val p = m[id] ?: return
        val sx = p[2].coerceAtMost(g.cols); val sy = p[3].coerceAtMost(g.rows)
        var free = g.findFree(sx, sy, p[0], p[1])
        var fsx = sx; var fsy = sy
        if (free == null) { free = g.findFree(1, 1, p[0], p[1]); fsx = 1; fsy = 1 }
        if (free == null) { toast("Halaman ${page + 1} penuh"); return }
        m[id] = intArrayOf(free[0], free[1], fsx, fsy, page)
        prefs.savePositions(m)
        goToPage(page)
        renderHome()
    }

    // ---------- 3D: tilt parallax ----------

    private fun parallaxOn() = built && prefs.parallax &&
        resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT

    /** start / stop the tilt sensor and the launcher-drawn wallpaper for the current state */
    private fun updateParallax() {
        val on = parallaxOn()
        val wall = wallView
        val sharpOk = on && wall != null && WallBlur.sharp != null
        if (on && wall != null && WallBlur.sharp == null && WallBlur.bitmap != null && !sharpRequested) {
            sharpRequested = true
            loadBlur() // need the sharp copy
        }
        if (sharpOk) {
            val maxPx = dq(14).toFloat()
            Parallax.zoom = 1f + 2f * maxPx / max(1, min(root.width, root.height)) + 0.02f
            Parallax.active = true
            wall!!.visibility = View.VISIBLE
        } else {
            Parallax.reset()
            wall?.visibility = View.GONE
        }
        if (on && resumed) {
            if (tilt == null) tilt = TiltSensor(this) { x, y -> onTilt(x, y) }
            tilt?.start()
        } else {
            tilt?.stop()
            if (tiltX != 0f || tiltY != 0f) onTilt(0f, 0f)
        }
    }

    private fun onTilt(x: Float, y: Float) {
        if (!built) return
        tiltX = x; tiltY = y
        // wallpaper sits "deep" behind the screen, icons / widgets float slightly above it
        if (Parallax.active) {
            val maxPx = dq(14).toFloat()
            Parallax.dx = x * maxPx
            Parallax.dy = -y * maxPx
            wallView?.invalidate()
        }
        val fg = dq(5).toFloat()
        val editing = homeGrids.any { it.editMode }
        val fx = if (editing) 0f else -x * fg
        val fy = if (editing) 0f else y * fg
        homeGrids.forEach { it.translationX = fx; it.translationY = fy }
        Parallax.refreshGlass()
    }

    /** 3D options (portrait only: landscape stays as it was) */
    private fun threeDMenu(): List<Pair<String, () -> Unit>> =
        if (resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) emptyList() else listOf<Pair<String, () -> Unit>>(
            (if (prefs.parallax) "Matikan wallpaper 3D" else "Nyalakan wallpaper 3D") to { toggleParallax() },
            (if (prefs.launch3d) "Matikan animasi buka 3D" else "Nyalakan animasi buka 3D") to { prefs.launch3d = !prefs.launch3d },
        )

    private fun toggleParallax() {
        prefs.parallax = !prefs.parallax
        if (!prefs.parallax) WallBlur.dropSharp()
        toast(if (prefs.parallax) "Wallpaper 3D aktif, miringkan HP" else "Wallpaper 3D dimatikan")
        if (prefs.parallax) {
            if (WallBlur.bitmap == null) { enableGlass(); return }
            sharpRequested = true
            loadBlur() // reloads with the sharp copy, then rebuilds
        } else { lastSig = ""; scheduleBuild() }
    }

    // ---------- 3D: app launch ----------

    /** desktop tilts back into the screen while the app zooms out of its icon */
    private fun launchDepthOut(v: View?) {
        if (!built || !prefs.launch3d || resources.configuration.orientation != Configuration.ORIENTATION_PORTRAIT) return
        val d = resources.displayMetrics.density
        val pg = homePager
        pg.animate().cancel()
        pg.cameraDistance = 9000 * d
        pg.pivotX = (curHomePage + 0.5f) * root.width
        pg.pivotY = root.height * 0.6f
        pg.animate().scaleX(0.84f).scaleY(0.84f).rotationX(12f).alpha(0.3f)
            .setDuration(300).setInterpolator(DecelerateInterpolator(1.8f)).start()
        homeDots?.animate()?.alpha(0f)?.setDuration(150)?.start()
        if (v != null && v.isShown) {
            v.animate().cancel()
            v.animate().scaleX(1.2f).scaleY(1.2f).translationZ(dq(14).toFloat()).setDuration(180)
                .setInterpolator(DecelerateInterpolator()).start()
            poppedIcon = java.lang.ref.WeakReference(v)
        }
        receded = true
        // the app didn't cover us (e.g. it closed instantly): come back on our own
        main.postDelayed({ if (receded && resumed) launchDepthIn(true) }, 1500)
    }

    /** back home: the desktop flies forward out of the depth with a soft overshoot */
    private fun launchDepthIn(animate: Boolean) {
        if (!receded || !built) return
        receded = false
        poppedIcon?.get()?.let { it.animate().cancel(); it.scaleX = 1f; it.scaleY = 1f; it.translationZ = 0f }
        poppedIcon = null
        val pg = homePager
        pg.animate().cancel()
        if (animate) {
            pg.scaleX = 0.84f; pg.scaleY = 0.84f; pg.rotationX = 12f; pg.alpha = 0.3f
            pg.animate().scaleX(1f).scaleY(1f).rotationX(0f).alpha(1f)
                .setDuration(480).setInterpolator(OvershootInterpolator(1.1f)).start()
            homeDots?.animate()?.alpha(1f)?.setDuration(300)?.start()
        } else {
            pg.scaleX = 1f; pg.scaleY = 1f; pg.rotationX = 0f; pg.alpha = 1f
            homeDots?.alpha = 1f
        }
    }

    // ---------- built-in widgets ----------

    private fun launcherWidgetBox(id: String, type: String, g: HomeGrid): View? {
        val wv = LauncherWidgets.create(this, type) ?: return null
        // Aluminium: glance + Google bar sit straight on the wallpaper, other widgets are tonal cards
        if (type != LauncherWidgets.GLANCE && type != LauncherWidgets.SEARCH) surface(wv, Al.widget, dq(24))
        wv.onTap = { x, y -> launcherWidgetTap(wv, type, x, y) }
        launcherWidgets += wv
        return WidgetBox(this, g) { removeLauncherWidget(id) }.apply {
            addView(wv, flp(MATCH, MATCH).apply { setMargins(dq(5), dq(5), dq(5), dq(5)) })
        }
    }

    private fun launcherWidgetTap(wv: LauncherWidget, type: String, x: Float, y: Float) {
        when (type) {
            LauncherWidgets.CLOCK, LauncherWidgets.ANALOG ->
                openIntent(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS))
            LauncherWidgets.CALENDAR -> openIntent(Intent(Intent.ACTION_VIEW,
                android.provider.CalendarContract.CONTENT_URI.buildUpon().appendPath("time")
                    .appendPath(System.currentTimeMillis().toString()).build()))
            LauncherWidgets.BATTERY -> openIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY))
            LauncherWidgets.GLANCE -> openCalendar()
            LauncherWidgets.SEARCH -> when ((wv as SearchBarWidget).hit(x)) {
                0 -> openVoiceSearch()
                1 -> openLens()
                else -> openWebSearch()
            }
            LauncherWidgets.DEVICE -> openSettings(Settings.ACTION_INTERNAL_STORAGE_SETTINGS)
            LauncherWidgets.MUSIC -> {
                val c = controller
                when ((wv as MusicWidget).hit(x, y)) {
                    0 -> c?.transportControls?.skipToPrevious()
                    1 -> togglePlay()
                    2 -> c?.transportControls?.skipToNext()
                    else -> openMediaApp()
                }
            }
        }
    }

    private fun removeLauncherWidget(id: String) {
        prefs.setLauncherWidgets(prefs.launcherWidgets() - id)
        val m = prefs.positions(); m.remove("l:$id"); prefs.savePositions(m)
        renderHome()
    }

    private fun addLauncherWidget(type: String) {
        val id = "$type:${System.currentTimeMillis() % 100_000_000}"
        val sz = LauncherWidgets.size(type)
        val order = listOf(curHomePage) + homeGrids.indices.filter { it != curHomePage }
        for (page in order) {
            val g = homeGrids[page]
            val sx = sz[0].coerceAtMost(g.cols); val sy = sz[1].coerceAtMost(g.rows)
            val free = g.findFree(sx, sy, 0, 0) ?: continue
            prefs.setLauncherWidgets(prefs.launcherWidgets() + id)
            val m = prefs.positions(); m["l:$id"] = intArrayOf(free[0], free[1], sx, sy, page); prefs.savePositions(m)
            if (page != curHomePage) goToPage(page)
            renderHome()
            toast("${LauncherWidgets.label(type)} ditambahkan")
            return
        }
        toast("Desktop penuh, kosongkan ruang dulu")
    }

    /** push the latest clock / battery / media / memory data into the built-in widgets */
    private fun bindLauncherWidgets(list: List<LauncherWidget> = launcherWidgets) {
        if (list.isEmpty()) return
        var mem: LongArray? = null
        for (wv in list) when (wv) {
            is BatteryWidget -> { wv.level = batteryLevel; wv.charging = charging }
            is GlanceWidget -> { wv.level = batteryLevel; wv.charging = charging; wv.tick() }
            is MusicWidget -> bindMusicWidget(wv)
            is DeviceWidget -> {
                val d = mem ?: deviceStats().also { mem = it }
                wv.set(d[0], d[1], d[2], d[3])
            }
            else -> wv.tick()
        }
    }

    private fun deviceStats(): LongArray {
        val mi = android.app.ActivityManager.MemoryInfo()
        runCatching { getSystemService(android.app.ActivityManager::class.java)?.getMemoryInfo(mi) }
        val st = runCatching { android.os.StatFs(Environment.getDataDirectory().path) }.getOrNull()
        val total = st?.totalBytes ?: 0L
        val free = st?.availableBytes ?: 0L
        return longArrayOf(mi.totalMem - mi.availMem, mi.totalMem, total - free, total)
    }

    private fun bindMusicWidget(wv: MusicWidget) {
        val c = controller
        val md = c?.metadata
        if (c == null || md == null) { wv.setMedia("", "", null, false, false); wv.progress = 0f; return }
        val title = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        val artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: appLabel(c.packageName)
        val art: Bitmap? = md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON) ?: apps.firstOrNull { it.pkg == c.packageName }?.icon
        wv.setMedia(title, artist, art, c.playbackState?.state == PlaybackState.STATE_PLAYING, true)
        val dur = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        wv.progress = if (dur > 0) currentPosition(c).toFloat() / dur else 0f
    }

    /** portrait: a glass sheet with live previews of the built-in widgets */
    private fun openWidgetGallery() {
        if (!built) return
        widgetSheet?.let { root.removeView(it) }
        val usableW = root.width - insetL - insetR
        val overlay = FrameLayout(this).apply {
            setBackgroundColor(0x40000000)
            elevation = dq(30).toFloat()
            isClickable = true
            setOnClickListener { closeWidgetGallery() }
        }
        val sheet = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            isClickable = true
            setPadding(dq(16), dq(18), dq(16), dq(14))
        }
        surface(sheet, Al.panel, dq(28))
        val sheetW = min(usableW - dq(16), dq(520))
        val inner = sheetW - dq(32)
        sheet.addView(text(20f, Al.text, 1).apply { text = "Widget" })
        sheet.addView(text(13f, Al.text2).apply { text = "Ketuk untuk menambahkan ke halaman ${curHomePage + 1}" },
            lp(WRAP, WRAP).apply { topMargin = dq(6); bottomMargin = dq(12) })
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val previews = ArrayList<LauncherWidget>()
        val gap = dq(10)
        fun card(type: String, w: Int, h: Int): View {
            val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
            val frame = FrameLayout(this)
            val wv = LauncherWidgets.create(this, type)!!
            surface(wv, Al.widget, dq(24))
            previews += wv
            frame.addView(wv, flp(MATCH, MATCH))
            val hit = View(this)
            tap(hit, dq(24)) { closeWidgetGallery(); addLauncherWidget(type) }
            frame.addView(hit, flp(MATCH, MATCH))
            col.addView(frame, lp(w, h))
            val sz = LauncherWidgets.size(type)
            col.addView(text(13f, Al.text, 1).apply { text = "${LauncherWidgets.label(type)}  ·  ${sz[0]}×${sz[1]}" },
                lp(WRAP, WRAP).apply { topMargin = dq(7) })
            return col
        }
        val half = (inner - gap) / 2
        val wideH = (inner * 0.44f).toInt()
        list.addView(card(LauncherWidgets.SEARCH, inner, dq(64)))
        list.addView(card(LauncherWidgets.GLANCE, inner, dq(64)), lp(WRAP, WRAP).apply { topMargin = dq(14) })
        list.addView(card(LauncherWidgets.CLOCK, inner, wideH), lp(WRAP, WRAP).apply { topMargin = dq(14) })
        list.addView(card(LauncherWidgets.MUSIC, inner, wideH), lp(WRAP, WRAP).apply { topMargin = dq(14) })
        listOf(LauncherWidgets.ANALOG to LauncherWidgets.CALENDAR, LauncherWidgets.BATTERY to LauncherWidgets.DEVICE).forEach { (a, b) ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(card(a, half, half))
            row.addView(card(b, half, half), lp(WRAP, WRAP).apply { leftMargin = gap })
            list.addView(row, lp(WRAP, WRAP).apply { topMargin = dq(14) })
        }
        val more = text(14f, Al.text, 1).apply {
            text = "Widget dari aplikasi lain"
            gravity = Gravity.CENTER
        }
        surface(more, Al.tile, dq(22))
        tap(more, dq(22)) { closeWidgetGallery(); pickAppWidget() }
        list.addView(more, lp(MATCH, dq(46)).apply { topMargin = dq(18) })
        val scroll = ScrollView(this).apply { isVerticalScrollBarEnabled = false; overScrollMode = View.OVER_SCROLL_NEVER }
        scroll.addView(list)
        sheet.addView(scroll, lp(MATCH, WRAP))
        overlay.addView(sheet, flp(sheetW, WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            bottomMargin = navBottom + dq(10)
        })
        sheet.post {
            val maxH = (root.height - statusTop - navBottom - dq(40))
            if (sheet.height > maxH) { sheet.layoutParams = (sheet.layoutParams as FrameLayout.LayoutParams).apply { height = maxH } }
        }
        root.addView(overlay, flp(MATCH, MATCH))
        widgetSheet = overlay
        bindLauncherWidgets(previews)
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(160).start()
        sheet.translationY = dq(60).toFloat()
        spring(sheet, DynamicAnimation.TRANSLATION_Y, 0f, 520f, 0.82f)
    }

    private fun closeWidgetGallery() {
        val v = widgetSheet ?: return
        widgetSheet = null
        v.animate().alpha(0f).setDuration(140).withEndAction { root.removeView(v) }.start()
    }

    // ---------- app drawer (Aluminium launcher sheet) ----------

    private var drawerItems: List<Any> = emptyList()   // search results (SysApp or AppInfo)
    /** adapter rows: suggestions, the "Semua aplikasi" label, then every app */
    private var drawerRows: List<Any> = emptyList()
    private val LABEL_ALL = "Semua aplikasi"
    private var pageCols = 5
    private var curPage = 0
    private lateinit var pager: RecyclerView
    private lateinit var pageAdapter: DrawerAdapter
    private lateinit var dots: LinearLayout

    private fun appCell(iconSize: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        setPadding(dq(2), dq(8), dq(2), dq(4))
        background = ripple(Color.TRANSPARENT, 16, rippleColor = Al.ripple)
        val iv = ImageView(this@MainActivity).apply { tag = "i"; scaleType = ImageView.ScaleType.FIT_CENTER }
        addView(iv, lp(iconSize, iconSize))
        pressScale(this, 0.9f, iv)
        addView(text(11.5f, Al.text, 0).apply {
            tag = "l"; maxLines = 2; minLines = 1
            ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER_HORIZONTAL
            includeFontPadding = false
        }, lp(MATCH, WRAP).apply { topMargin = dq(6) })
    }

    private fun bindAppCell(cell: LinearLayout, item: Any?) {
        if (cell.alpha != 1f || cell.translationY != 0f) { cell.animate().cancel(); cell.alpha = 1f; cell.translationY = 0f }
        if (item == null) { cell.visibility = View.INVISIBLE; cell.setOnClickListener(null); cell.setOnLongClickListener(null); return }
        cell.visibility = View.VISIBLE
        val iv = cell.findViewWithTag<ImageView>("i")
        val tv = cell.findViewWithTag<TextView>("l")
        when (item) {
            is SysApp -> {
                iv.setImageBitmap(sysIcon(item)); tv.text = item.label; cell.contentDescription = item.label
                cell.setOnClickListener { runSys(item) }
                cell.setOnLongClickListener {
                    popup(cell, listOf(
                        "Buka" to { runSys(item) },
                        (if (item.key in prefs.desktop()) "Hapus dari desktop" else "Tambah ke desktop") to { toggleDesktop(item.key) },
                    )); true
                }
            }
            is AppInfo -> {
                iv.setImageBitmap(item.icon); tv.text = item.label; cell.contentDescription = item.label
                cell.setOnClickListener { launch(item, iv, false) }
                cell.setOnLongClickListener { appMenu(item, cell); true }
            }
        }
    }

    private inner class DrawerAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = drawerRows.size
        override fun getItemViewType(position: Int): Int = if (drawerRows[position] is String) 1 else 0

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 1) text(13f, Al.text, 1).apply {
                gravity = Gravity.CENTER
                setPadding(0, dq(14), 0, dq(8))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            } else appCell(dq(46)).apply { layoutParams = RecyclerView.LayoutParams(MATCH, dq(96)) }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val item = drawerRows[position]
            if (item is String) (h.itemView as TextView).text = item
            else bindAppCell(h.itemView as LinearLayout, item)
        }
    }

    private fun buildDrawer(w: Int, h: Int, pill2Top: Int, barTop: Int) {
        // Aluminium launcher: tinted sheet that rises from the shelf, handle, Google-style search,
        // suggestions, "Semua aplikasi" and a vertically scrolling grid
        drawer = FrameLayout(this).apply {
            clipChildren = true; clipToPadding = false
            visibility = View.GONE
            isClickable = true
            elevation = dq(10).toFloat()
            background = topRounded(Al.drawer, dq(28).toFloat())
            outlineProvider = ViewOutlineProvider.BACKGROUND
            clipToOutline = true
        }

        pageAdapter = DrawerAdapter()
        val glm = GridLayoutManager(this, pageCols)
        glm.spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
            override fun getSpanSize(position: Int): Int = if (drawerRows.getOrNull(position) is String) glm.spanCount else 1
        }
        pager = RecyclerView(this).apply {
            layoutManager = glm
            adapter = pageAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = true
            itemAnimator = null
            setItemViewCacheSize(12)
            recycledViewPool.setMaxRecycledViews(0, 40)
            clipToPadding = false
            setPadding(dq(10), 0, dq(10), dq(16))
        }
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) hideKeyboard()
            }
        })
        drawer.addView(pager, flp(MATCH, MATCH).apply { topMargin = dq(86) })

        dots = LinearLayout(this).apply { visibility = View.GONE }
        drawer.addView(View(this).apply { background = rounded(Al.text2, 3); alpha = 0.6f },
            flp(dq(32), dq(4), Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = dq(10) })

        // search pill: G logo, field, mic, more
        val sp = FrameLayout(this)
        sp.background = rounded(Al.pill, 24)
        sp.addView(plainIcon(R.drawable.ic_google_g), flp(dq(22), dq(22), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dq(16) })
        search = EditText(this).apply {
            hint = "Cari aplikasi, web, dan lainnya"
            setHintTextColor(Al.text2)
            setTextColor(Al.text)
            textSize = 15f
            setSingleLine(true)
            background = null
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dq(50), 0, dq(84), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                val first = drawerItems.firstNotNullOfOrNull { it as? AppInfo }
                if (first != null) launch(first, null, false)
                else if (text.isNotBlank()) startFirst(Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, text.toString()))
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filterDrawer() }
            })
        }
        sp.addView(search, flp(MATCH, MATCH))
        val mic = iconView(R.drawable.ic_mic, Al.text).apply { setPadding(dq(8), dq(8), dq(8), dq(8)) }
        tap(mic, dq(20)) { openVoiceSearch() }
        sp.addView(mic, flp(dq(38), dq(38), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dq(42) })
        val more = iconView(R.drawable.ic_more, Al.text).apply { setPadding(dq(8), dq(8), dq(8), dq(8)) }
        tap(more, dq(20)) { drawerMenu(more) }
        sp.addView(more, flp(dq(38), dq(38), Gravity.END or Gravity.CENTER_VERTICAL).apply { rightMargin = dq(6) })
        drawerSearch = sp

        root.addView(drawer, flp(100, 100, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
        drawer.addView(sp, flp(MATCH, dq(48), Gravity.TOP).apply { topMargin = dq(26); leftMargin = dq(16); rightMargin = dq(16) })
        drawerTop = pill2Top
        drawerBarTop = barTop
        curPage = 0
        layoutDrawer()
    }

    private var drawerTop = 0
    private var drawerBarTop = 0

    private fun layoutDrawer() {
        val w = root.width - insetL - insetR
        val h = root.height
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val shelf = if (::taskbar.isInitialized && taskbar.visibility != View.VISIBLE) navBottom else barTotalH
        val bottomEdge = max(shelf, imeBottom)
        val maxH = h - drawerTop - bottomEdge
        val dw = if (portrait) w - dq(12) else min(dq(500), max(dq(380), (w * 0.4f).toInt())).coerceAtMost(w - dq(24))
        val keyboard = imeBottom > shelf
        val dh = if (keyboard) maxH else min(maxH, if (portrait) (h * 0.74f).toInt() else (maxH * 0.94f).toInt())
        (drawer.layoutParams as FrameLayout.LayoutParams).let {
            it.width = dw; it.height = max(dq(160), dh); it.bottomMargin = bottomEdge
            it.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            it.leftMargin = 0; it.rightMargin = 0
            drawer.layoutParams = it
        }
        val cols = ((dw - dq(20)) / dq(70)).coerceIn(4, 6)
        applyDrawerGrid(cols, 0)
    }

    private fun applyDrawerGrid(cols: Int, rows: Int) {
        if (cols != pageCols) {
            pageCols = cols
            (pager.layoutManager as? GridLayoutManager)?.spanCount = cols
            pager.recycledViewPool.clear()
            filterDrawer()
        }
    }

    private fun updateDots() { /* Aluminium launcher scrolls vertically: no page dots */ }

    private fun filterDrawer() {
        if (!built) return
        val q = search.text.toString().trim().lowercase()
        val sorted = if (prefs.sortDesc) apps.sortedByDescending { it.label.lowercase() } else apps
        val allItems: List<Any> = sorted + sysApps
        drawerItems = if (q.isEmpty()) {
            allItems
        } else {
            // Rust ranks matching labels and package names natively; retain the Kotlin
            // filter as a safe fallback when the optional ARM64 library is unavailable.
            val candidates = allItems.map { item ->
                when (item) {
                    is SysApp -> "${item.label}\n${item.id}"
                    is AppInfo -> "${item.label}\n${item.pkg}"
                    else -> ""
                }
            }.toTypedArray()
            val nativeMatches = RustEngine.filterIndices(q, candidates)
            nativeMatches?.toList()?.mapNotNull { index -> allItems.getOrNull(index) }
                ?: (sorted.filter { it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) } +
                    sysApps.filter { it.label.lowercase().contains(q) })
        }
        drawerRows = if (q.isEmpty()) {
            val sugg = prefs.recents.mapNotNull { appMap[it] }.take(pageCols)
            (if (sugg.isNotEmpty()) sugg + LABEL_ALL else emptyList<Any>()) + drawerItems
        } else drawerItems
        pageAdapter.notifyDataSetChanged()
        curPage = 0
        pager.scrollToPosition(0)
    }

    private fun drawerMenu(anchor: View) {
        popup(anchor, listOf(
            (if (prefs.sortDesc) "Urutkan A–Z" else "Urutkan Z–A") to { prefs.sortDesc = !prefs.sortDesc; filterDrawer() },
            "Tambah widget" to { closeAll(); pickWidget() },
            "Ganti wallpaper" to { pickWallpaper() },
            "Bentuk ikon" to { closeAll(); pickIconShape() },
            "Shizuku" to { closeAll(); shizukuDialog() },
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

    private fun dialogTheme() = if (Ui.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert

    private fun helpDialog() {
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Bantuan Desktop Launcher")
            .setMessage(
                "• Tombol grid di tengah taskbar membuka drawer aplikasi (geser kiri/kanan untuk pindah halaman).\n" +
                "• Tahan lalu seret ikon untuk memindah, atau tahan area kosong → Atur posisi.\n" +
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
        openWidgetGallery()
    }

    private fun pickAppWidget() {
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
        prefs.setWidgets(prefs.widgets() + id.toString())
        renderWidgets()
        toast("Widget ditambahkan ke desktop")
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val id = data?.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, pendingWidgetId) ?: pendingWidgetId
        when (requestCode) {
            REQ_BIND -> if (resultCode == RESULT_OK) configureOrAdd(id, awm.getAppWidgetInfo(id)) else host.deleteAppWidgetId(id)
            REQ_CONFIG -> if (resultCode == RESULT_OK) commitWidget(id) else host.deleteAppWidgetId(id)
        }
    }

    // ---------- taskbar: Aluminium OS shelf ----------

    /** full-width solid shelf: launcher + Gemini, pinned apps, divider, open apps — centred */
    private fun buildTaskbar(usableW: Int, barH: Int, barTop: Int) {
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        taskbar = FrameLayout(this).apply {
            setBackgroundColor(Al.shelf)
            elevation = dq(8).toFloat()
            isClickable = true
        }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            setPadding(insetL + dq(8), 0, insetR + dq(8), 0)
        }
        val cell = dq(if (portrait) 46 else 44)
        val chip = dq(if (portrait) 36 else 34)
        val launcher = FrameLayout(this).apply {
            contentDescription = "Peluncur"
            addView(iconView(R.drawable.ic_al_launcher, Al.shelfIcon), flp(dq(22), dq(22), Gravity.CENTER))
            tap(this, chip / 2) { toggleDrawer() }
            setOnLongClickListener { openDrawer(true); true }
        }
        appsButton = launcher
        row.addView(launcher, lp(cell, MATCH))
        val gemini = FrameLayout(this).apply {
            contentDescription = "Gemini"
            val c = FrameLayout(this@MainActivity).apply { background = oval(Al.shelfChip); elevation = dq(1).toFloat() }
            c.addView(iconView(R.drawable.ic_sparkle, 0xFF4C8DF6.toInt()), flp(dq(18), dq(18), Gravity.CENTER))
            addView(c, flp(chip, chip, Gravity.CENTER))
            tap(this, chip / 2) { openAssistant() }
        }
        row.addView(gemini, lp(cell, MATCH))
        val ta = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        taskApps = ta
        row.addView(ta, lp(WRAP, MATCH))
        val div = View(this).apply { background = rounded(Al.text2, 1); visibility = View.GONE }
        taskDivider = div
        row.addView(div, lp(max(2, dq(1.5f)), dq(18)).apply { leftMargin = dq(8); rightMargin = dq(8) })
        val tr = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        taskRunning = tr
        row.addView(tr, lp(WRAP, MATCH))
        taskAppsMax = ((usableW - dq(32)) / cell - 3).coerceIn(0, 14)

        var downY = 0f
        row.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (e.rawY - downY > dq(24)) setTaskbarHidden(true)
            }
            true
        }
        taskbar.setOnLongClickListener {
            popup(taskbar, listOf(
                "Sembunyikan taskbar" to { setTaskbarHidden(true) },
                "Pengaturan Home" to { homeMenu(root.width / 2, taskbar.top) },
            )); true
        }
        taskbar.addView(row, flp(MATCH, barH, Gravity.TOP))
        root.addView(taskbar, flp(MATCH, barH + navBottom, Gravity.BOTTOM))
    }

    private fun buildHandle() {
        handle = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Tampilkan taskbar"
            elevation = dq(10).toFloat()
        }
        handle.addView(View(this).apply { background = rounded(0xE6FFFFFF.toInt(), 3) },
            flp(dq(72), max(dp(4), dq(4)), Gravity.CENTER))
        handle.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) setTaskbarHidden(false)
            true
        }
        root.addView(handle, flp(dq(200), dq(28), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = navBottom })
    }

    private fun navAction(action: Int) {
        if (action == AccessibilityService.GLOBAL_ACTION_HOME) { closeAll(); exitEditMode(); if (!Sh.granted()) NavService.act(action); return }
        if (prefs.useShizuku && Sh.granted()) {
            Sh.key(if (action == AccessibilityService.GLOBAL_ACTION_BACK) 4 else 187); return
        }
        if (NavService.act(action)) return
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Aktifkan tombol navigasi")
            .setMessage("Tombol Recent / Kembali di taskbar butuh Shizuku atau layanan aksesibilitas \"Desktop Launcher\". Aksesibilitas hanya menekan tombol navigasi, tidak membaca isi layar.")
            .setPositiveButton("Buka Aksesibilitas") { _, _ -> openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) }
            .setNeutralButton("Shizuku") { _, _ -> shizukuDialog() }
            .setNegativeButton("Nanti", null)
            .show()
    }

    // ---------- notifications chip ----------

    private fun updateNotifChip(items: List<StatusBarNotification>) {
        if (!built) return
        badge.visibility = if (items.isNotEmpty()) View.VISIBLE else View.GONE
    }

    // ---------- media ----------

    /** one set of player views (taskbar chip, media popup, card inside notifications) */
    private class MediaViews(val art: ImageView, val title: TextView, val artist: TextView, val play: ImageView,
                             val seek: SeekBar?, val pos: TextView?, val dur: TextView?, val line: View?)
    private val mediaViews = ArrayList<MediaViews>()
    private lateinit var mediaPanel: LinearLayout
    private var seeking = false

    private fun setupMedia() {
        if (!NotifService.enabled(this)) { updateMedia(); return }
        val cn = ComponentName(this, NotifService::class.java)
        val ok = runCatching {
            if (!mediaListening) {
                msm?.addOnActiveSessionsChangedListener(sessionsListener, cn, main)
                mediaListening = true
            }
            pickController(msm?.getActiveSessions(cn) ?: emptyList())
        }.isSuccess
        if (!ok) pickController(emptyList())
    }

    private fun refreshSessions() {
        runCatching { pickController(msm?.getActiveSessions(ComponentName(this, NotifService::class.java)) ?: emptyList()) }
            .onFailure { pickController(emptyList()) }
    }

    private fun pickController(list: List<MediaController>) {
        // fallback for ROMs (MIUI/HyperOS) where getActiveSessions is empty: use MediaStyle notification tokens
        val all = list.ifEmpty { NotifService.mediaTokens().mapNotNull { t -> runCatching { MediaController(this, t) }.getOrNull() } }
        val usable = all.filter { it.metadata != null }
        val best = usable.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
            ?: usable.firstOrNull { it.sessionToken == controller?.sessionToken }
            ?: usable.firstOrNull() ?: all.firstOrNull()
        if (best?.sessionToken != controller?.sessionToken) {
            runCatching { controller?.unregisterCallback(mediaCb) }
            controller = best
            runCatching { best?.registerCallback(mediaCb, main) }
        }
        updateMedia()
    }

    private fun fmt(ms: Long): String {
        val t = (ms / 1000).coerceAtLeast(0)
        return if (t >= 3600) String.format(Locale.US, "%d:%02d:%02d", t / 3600, t / 60 % 60, t % 60) else String.format(Locale.US, "%d:%02d", t / 60, t % 60)
    }

    private fun currentPosition(c: MediaController): Long {
        val st = c.playbackState ?: return 0
        var p = st.position
        if (st.state == PlaybackState.STATE_PLAYING && st.lastPositionUpdateTime > 0)
            p += ((SystemClock.elapsedRealtime() - st.lastPositionUpdateTime) * st.playbackSpeed).toLong()
        return p.coerceAtLeast(0)
    }

    private fun updateMediaProgress() {
        if (!built) return
        val c = controller
        val dur = c?.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
        val pos = if (c != null) currentPosition(c).coerceAtMost(if (dur > 0) dur else Long.MAX_VALUE) else 0L
        mediaViews.forEach { v ->
            v.line?.let { line ->
                val parentW = (line.parent as? View)?.width ?: 0
                line.layoutParams.width = if (dur > 0 && parentW > 0) (parentW * pos / dur).toInt().coerceAtLeast(1) else 0
                line.requestLayout()
            }
            if (!seeking) v.seek?.let { it.max = 1000; it.progress = if (dur > 0) (pos * 1000 / dur).toInt() else 0; it.isEnabled = dur > 0 }
            v.pos?.text = fmt(pos)
            v.dur?.text = if (dur > 0) fmt(dur) else "--:--"
        }
        launcherWidgets.forEach { if (it is MusicWidget) it.progress = if (dur > 0) pos.toFloat() / dur else 0f }
    }

    private fun updateMedia() {
        if (!built) return
        val c = controller
        val md = c?.metadata
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        // auto-hide the dock media chip while idle (no active session) so the taskbar stays clean
        mediaChip?.visibility = if (c == null || md == null || !playing) View.GONE else View.VISIBLE
        mediaViews.forEach { v ->
            if (c == null || md == null) {
                v.title.text = "Tidak ada media"
                v.artist.text = if (NotifService.enabled(this)) "Putar musik untuk kontrol" else "Ketuk untuk izinkan akses"
                v.art.setImageResource(R.drawable.ic_music)
                v.art.imageTintList = ColorStateList.valueOf(Al.text2)
                v.art.scaleType = ImageView.ScaleType.CENTER_INSIDE
                val pad = v.art.layoutParams?.width?.let { it / 4 } ?: u(8)
                v.art.setPadding(pad, pad, pad, pad)
                v.play.setImageResource(R.drawable.ic_play)
            } else {
                v.title.text = md.getString(MediaMetadata.METADATA_KEY_TITLE) ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: "Tanpa judul"
                v.artist.text = md.getString(MediaMetadata.METADATA_KEY_ARTIST) ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
                    ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: appLabel(c.packageName)
                val art: Bitmap? = md.getBitmap(MediaMetadata.METADATA_KEY_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART) ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
                v.art.imageTintList = null
                v.art.setPadding(0, 0, 0, 0)
                v.art.scaleType = ImageView.ScaleType.CENTER_CROP
                if (art != null) v.art.setImageBitmap(art)
                else apps.firstOrNull { it.pkg == c.packageName }?.let { v.art.setImageBitmap(it.icon) } ?: v.art.setImageResource(R.drawable.ic_music)
                v.play.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
            }
        }
        updateMediaProgress()
        launcherWidgets.forEach { if (it is MusicWidget) bindMusicWidget(it) }
        main.removeCallbacks(ticker)
        if (playing && resumed) main.postDelayed(ticker, 1000)
    }

    private fun appLabel(pkg: String): String = apps.firstOrNull { it.pkg == pkg }?.label ?: runCatching {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault(pkg)

    private fun togglePlay() {
        val c = controller ?: run { openMediaApp(); return }
        val st = c.playbackState?.state
        if (st == PlaybackState.STATE_PLAYING || st == PlaybackState.STATE_BUFFERING) c.transportControls.pause() else c.transportControls.play()
        main.postDelayed({ updateMedia() }, 250)
    }

    private fun openMediaApp() {
        if (!NotifService.enabled(this)) {
            toast("Izinkan akses notifikasi untuk media player")
            openIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)); return
        }
        val c = controller
        if (c != null) {
            closeAll()
            val pi = c.sessionActivity
            if (pi != null && sendPI(pi)) return
            packageManager.getLaunchIntentForPackage(c.packageName)?.let { openIntent(it); return }
        }
        openIntent(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MUSIC))
    }

    private fun mediaButton(res: Int, size: Int, filled: Boolean, action: () -> Unit) = FrameLayout(this).apply {
        if (filled) background = oval(Al.accent)
        val iv = iconView(res, if (filled) Al.onAccent else Al.text)
        addView(iv, flp(size * 45 / 100, size * 45 / 100, Gravity.CENTER))
        foreground = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, oval(Color.WHITE))
        isClickable = true
        setOnClickListener { action() }
        pressScale(this, 0.88f)
        tag = iv
    }

    /** big player card (popup from the taskbar chip, and on top of the notification list) */
    private fun mediaCard(big: Boolean): LinearLayout {
        val card = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val artSize = dq(if (big) 84 else 56)
        val art = ImageView(this).apply { background = rounded(Al.tile, 14) }
        roundClip(art, dq(14).toFloat())
        art.layoutParams = lp(artSize, artSize)
        top.addView(art)
        tap(art, dq(14)) { openMediaApp() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = text(if (big) 17f else 15f, Al.text, 2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val artist = text(13f, Al.text2, 1).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        col.addView(title); col.addView(artist, lp(MATCH, WRAP).apply { topMargin = dq(4) })
        top.addView(col, lp(0, WRAP, 1f).apply { leftMargin = dq(14) })
        card.addView(top)
        val seek = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(Al.accent)
            progressBackgroundTintList = ColorStateList.valueOf(Al.tileIcon)
            thumbTintList = ColorStateList.valueOf(Al.accent)
            splitTrack = false
            setPadding(dq(6), 0, dq(6), 0)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
                override fun onStartTrackingTouch(sb: SeekBar?) { seeking = true }
                override fun onStopTrackingTouch(sb: SeekBar?) {
                    seeking = false
                    val c = controller ?: return
                    val dur = c.metadata?.getLong(MediaMetadata.METADATA_KEY_DURATION) ?: 0L
                    if (dur > 0) c.transportControls.seekTo(dur * (sb?.progress ?: 0) / 1000)
                    main.postDelayed({ updateMediaProgress() }, 300)
                }
            })
        }
        card.addView(seek, lp(MATCH, dq(28)).apply { topMargin = dq(12) })
        val times = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dq(4), 0, dq(4), 0) }
        val pos = text(11.5f, Al.text2, 1); val dur = text(11.5f, Al.text2, 1)
        times.addView(pos, lp(0, WRAP, 1f)); times.addView(dur)
        card.addView(times)
        val ctl = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        val bs = dq(if (big) 54 else 46)
        ctl.addView(mediaButton(R.drawable.ic_prev, dq(44), false) { controller?.transportControls?.skipToPrevious() }, lp(dq(44), dq(44)))
        val play = mediaButton(R.drawable.ic_play, bs, true) { togglePlay() }
        ctl.addView(play, lp(bs, bs).apply { leftMargin = dq(22); rightMargin = dq(22) })
        ctl.addView(mediaButton(R.drawable.ic_next, dq(44), false) { controller?.transportControls?.skipToNext() }, lp(dq(44), dq(44)))
        card.addView(ctl, lp(MATCH, WRAP).apply { topMargin = dq(6) })
        mediaViews += MediaViews(art, title, artist, play.tag as ImageView, seek, pos, dur, null)
        return card
    }

    private fun buildMediaPanel() {
        mediaPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            elevation = dq(12).toFloat()
            setPadding(dq(18), dq(18), dq(18), dq(14))
            visibility = View.GONE
            isClickable = true
        }
        mediaPanel.addView(mediaCard(true))
        root.addView(mediaPanel, FrameLayout.LayoutParams(dq(340), WRAP, Gravity.TOP or Gravity.END))
    }

    private fun toggleMediaPanel() {
        if (!NotifService.enabled(this)) { openMediaApp(); return }
        if (mediaPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(notifPanel); hidePanel(qsPanel); hidePanel(calPanel)
        refreshSessions()
        showPanel(mediaPanel)
    }

    // ---------- glass / wallpaper ----------

    private fun loadBlur() {
        io.execute {
            runCatching { WallBlur.load(applicationContext, prefs.parallax) }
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
            elevation = dq(10).toFloat()
            setPadding(dq(10), dq(10), dq(10), dq(10))
            visibility = View.GONE
            isClickable = true
        }
        notifDate = TextView(this)
        notifList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val scroll = ScrollView(this).apply {
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            addView(notifList, FrameLayout.LayoutParams(MATCH, WRAP))
        }
        notifPanel.addView(scroll, lp(MATCH, 0, 1f))
        // footer (Aluminium): history on the left, clear all on the right
        val foot = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        val hist = FrameLayout(this).apply {
            background = oval(Al.tile); contentDescription = "Riwayat notifikasi"
            addView(iconView(R.drawable.ic_history, Al.text), flp(dq(18), dq(18), Gravity.CENTER))
            tap(this, dq(20)) {
                closeAll()
                if (Build.VERSION.SDK_INT >= 30) openIntent(Intent("android.settings.NOTIFICATION_HISTORY"))
                else openSettings(Settings.ACTION_SETTINGS)
            }
        }
        foot.addView(hist, lp(dq(40), dq(40)))
        foot.addView(View(this), lp(0, 1, 1f))
        foot.addView(text(13.5f, Al.text, 1).apply {
            text = "Hapus semua"
            gravity = Gravity.CENTER
            setPadding(dq(16), 0, dq(16), 0)
            background = ripple(Al.tile, 20, rippleColor = Al.ripple)
            setOnClickListener { notifList.removeAllViews(); NotifService.dismissAll(); main.postDelayed({ refreshNotifications() }, 200) }
        }, lp(WRAP, dq(40)))
        notifPanel.addView(foot, lp(MATCH, WRAP).apply { topMargin = dq(10) })
        root.addView(notifPanel, FrameLayout.LayoutParams(dq(360), WRAP, Gravity.TOP or Gravity.END))
    }

    private val expandedGroups = HashSet<String>()
    private var notifMedia: MediaViews? = null

    private fun refreshNotifications() {
        if (!::notifList.isInitialized) return
        val items = NotifService.items()
        updateNotifChip(items)
        if (notifPanel.visibility != View.VISIBLE) return
        notifList.removeAllViews()
        notifMedia?.let { mediaViews.remove(it) }; notifMedia = null
        if (!NotifService.enabled(this)) {
            notifList.addView(infoCard("Izinkan akses notifikasi", "Supaya notifikasi, balasan cepat dan media player berfungsi seperti notifikasi sistem.", "Izinkan") {
                if (Sh.granted()) shizukuAutoGrant(true) else openIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
            })
            return
        }
        if (!NotifService.connected()) {
            notifList.addView(infoCard("Sambungkan ulang notifikasi", "Layanan notifikasi launcher terputus (biasanya setelah update aplikasi atau HP di-restart). Ketuk untuk menyambungkan ulang.", "Sambungkan ulang") {
                runCatching { NotificationListenerService.requestRebind(ComponentName(this@MainActivity, NotifService::class.java)) }
                toast("Menyambungkan ulang notifikasi...")
                main.postDelayed({ refreshNotifications() }, 2500)
            })
            return
        }
        if (controller?.metadata != null) {
            val mc = mediaCard(false).apply { background = rounded(Al.card, 22); setPadding(dq(14), dq(14), dq(14), dq(10)) }
            notifMedia = mediaViews.last()
            notifList.addView(mc, lp(MATCH, WRAP).apply { bottomMargin = dq(10) })
            updateMedia()
        }
        if (items.isEmpty()) {
            notifList.addView(text(14f, Ui.TEXT2, 1).apply {
                text = "Tidak ada notifikasi"
                gravity = Gravity.CENTER
                setPadding(0, dq(36), 0, dq(30))
            }, lp(MATCH, WRAP))
            return
        }
        // group per app, newest app first (like Android / One UI)
        val groups = LinkedHashMap<String, MutableList<StatusBarNotification>>()
        items.take(60).forEach { groups.getOrPut(it.packageName) { mutableListOf() }.add(it) }
        groups.forEach { (pkg, list) ->
            if (list.size > 1) {
                val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dq(6), dq(4), dq(2), dq(6)) }
                head.addView(text(12.5f, Ui.TEXT2, 2).apply { text = "${appLabel(pkg)} · ${list.size}"; maxLines = 1 }, lp(0, WRAP, 1f))
                if (list.size > 2) head.addView(text(12.5f, Ui.BLUE, 1).apply {
                    text = if (pkg in expandedGroups) "Ciutkan" else "Lihat semua"
                    setPadding(dq(10), dq(4), dq(10), dq(4))
                    setOnClickListener { if (!expandedGroups.remove(pkg)) expandedGroups.add(pkg); refreshNotifications() }
                })
                head.addView(text(12.5f, Ui.BLUE, 1).apply {
                    text = "Hapus"
                    setPadding(dq(10), dq(4), dq(10), dq(4))
                    setOnClickListener { list.filter { it.isClearable }.forEach { NotifService.dismiss(it.key) } }
                })
                notifList.addView(head, lp(MATCH, WRAP))
            }
            val show = if (list.size > 2 && pkg !in expandedGroups) list.take(2) else list
            show.forEach { notifList.addView(notifCard(it) { closeAll() }, lp(MATCH, WRAP).apply { bottomMargin = dq(8) }) }
            if (show.size < list.size) notifList.addView(text(12.5f, Ui.TEXT2, 1).apply {
                text = "+${list.size - show.size} notifikasi lainnya"; gravity = Gravity.CENTER; setPadding(0, 0, 0, dq(10))
                setOnClickListener { expandedGroups.add(pkg); refreshNotifications() }
            }, lp(MATCH, WRAP))
        }
    }

    private fun infoCard(title: String, body: String, action: String, onAction: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Al.card, 20)
        setPadding(dq(16), dq(14), dq(16), dq(14))
        addView(text(15f, Ui.TEXT, 2).apply { text = title })
        addView(text(13f, Ui.TEXT2).apply { text = body; setLineSpacing(0f, 1.15f) }, lp(MATCH, WRAP).apply { topMargin = dq(6) })
        addView(text(14f, Al.onAccent, 1).apply {
            text = action
            gravity = Gravity.CENTER
            background = ripple(Ui.BLUE, 14, rippleColor = Al.ripple)
            setPadding(dq(16), dq(10), dq(16), dq(10))
            setOnClickListener { onAction() }
        }, lp(WRAP, WRAP).apply { topMargin = dq(12) })
    }

    private fun sendPI(pi: PendingIntent, fill: Intent? = null): Boolean = runCatching {
        val opts = ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 34) opts.setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
        pi.send(this, 0, fill, null, null, null, opts.toBundle())
    }.isSuccess

    @Suppress("DEPRECATION")
    private fun largeIcon(n: Notification): android.graphics.drawable.Drawable? = runCatching {
        n.getLargeIcon()?.loadDrawable(this) ?: (n.extras.getParcelable<Bitmap>(Notification.EXTRA_LARGE_ICON))?.let { android.graphics.drawable.BitmapDrawable(resources, it) }
    }.getOrNull()

    /** full notification card: app/time, title, text, large icon, progress, action buttons, inline reply, swipe/× to dismiss */
    private fun notifCard(sbn: StatusBarNotification, onDone: () -> Unit): View {
        val n = sbn.notification
        val ex = n.extras
        val title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val lines = ex.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
        val body = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: lines?.lastOrNull() ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString() ?: ""
        val app = apps.firstOrNull { it.pkg == sbn.packageName }

        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ripple(Al.card, 22, rippleColor = Al.ripple)
            setPadding(dq(12), dq(12), dq(12), dq(10))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val icon = ImageView(this)
        if (app != null) icon.setImageBitmap(app.icon) else runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(sbn.packageName)) }
        row.addView(icon, lp(dq(34), dq(34)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        top.addView(text(12f, Ui.TEXT2, 1).apply {
            text = appLabel(sbn.packageName) + " · " + DateUtils.getRelativeTimeSpanString(sbn.postTime, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
            maxLines = 1; ellipsize = TextUtils.TruncateAt.END
        }, lp(0, WRAP, 1f))
        if (sbn.isClearable) top.addView(text(15f, Ui.TEXT2, 1).apply {
            text = "✕"; gravity = Gravity.CENTER
            background = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, oval(Color.WHITE))
            setOnClickListener { card.animate().alpha(0f).translationX(card.width.toFloat()).setDuration(160).withEndAction { (card.parent as? ViewGroup)?.removeView(card); NotifService.dismiss(sbn.key) }.start() }
        }, lp(dq(26), dq(26)))
        col.addView(top)
        if (title.isNotEmpty()) col.addView(text(14.5f, Ui.TEXT, 2).apply { text = title; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(MATCH, WRAP).apply { topMargin = dq(3) })
        if (body.isNotEmpty()) col.addView(text(13.5f, Ui.TEXT).apply { text = body; maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f) }, lp(MATCH, WRAP).apply { topMargin = dq(3) })
        row.addView(col, lp(0, WRAP, 1f).apply { leftMargin = dq(12) })
        largeIcon(n)?.let { d ->
            val li = ImageView(this).apply { setImageDrawable(d); scaleType = ImageView.ScaleType.CENTER_CROP }
            roundClip(li, dq(10).toFloat())
            row.addView(li, lp(dq(42), dq(42)).apply { leftMargin = dq(10); topMargin = dq(16) })
        }
        card.addView(row)

        val pMax = ex.getInt(Notification.EXTRA_PROGRESS_MAX, 0)
        val indet = ex.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false)
        if (pMax > 0 || indet) {
            val pb = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                isIndeterminate = indet; max = max(1, pMax); progress = ex.getInt(Notification.EXTRA_PROGRESS, 0)
                progressTintList = ColorStateList.valueOf(Ui.BLUE); progressBackgroundTintList = ColorStateList.valueOf(Al.tile)
            }
            card.addView(pb, lp(MATCH, dq(6)).apply { topMargin = dq(10); leftMargin = dq(46) })
        }

        // actions (Reply, Mark as read, Pause, ...) + inline reply
        val actions = n.actions?.filter { it.title != null }?.take(3).orEmpty()
        if (actions.isNotEmpty()) {
            val ar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dq(40), dq(6), 0, 0) }
            val replyBox = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
                background = rounded(Al.tile, 20); setPadding(dq(14), 0, dq(4), 0)
            }
            actions.forEach { a ->
                val inputs = a.remoteInputs?.filter { it.allowFreeFormInput }.orEmpty()
                ar.addView(text(13.5f, Ui.BLUE, 2).apply {
                    text = a.title.toString()
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setPadding(dq(10), dq(8), dq(10), dq(8))
                    background = ripple(Color.TRANSPARENT, 14, rippleColor = Al.ripple)
                    setOnClickListener {
                        if (inputs.isNotEmpty()) {
                            replyBox.removeAllViews()
                            val et = EditText(this@MainActivity).apply {
                                hint = inputs[0].label ?: "Balas…"
                                setHintTextColor(Al.text2); setTextColor(Al.text); textSize = 14f
                                background = null; setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_SEND
                            }
                            val send = iconView(R.drawable.ic_next, Al.accent).apply {
                                setPadding(dq(8), dq(8), dq(8), dq(8)); background = oval(Ui.BLUE)
                            }
                            val doSend = {
                                val msg = et.text.toString().trim()
                                if (msg.isNotEmpty()) {
                                    val all = a.remoteInputs
                                    val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                                    RemoteInput.addResultsToIntent(all, fill, Bundle().apply { putCharSequence(inputs[0].resultKey, msg) })
                                    if (Build.VERSION.SDK_INT >= 28) RemoteInput.setResultsSource(fill, RemoteInput.SOURCE_FREE_FORM_INPUT)
                                    if (sendPI(a.actionIntent, fill)) toast("Balasan terkirim") else toast("Gagal mengirim balasan")
                                    hideKeyboardOf(et)
                                    replyBox.visibility = View.GONE
                                }
                            }
                            et.setOnEditorActionListener { _, _, _ -> doSend(); true }
                            send.setOnClickListener { doSend() }
                            replyBox.addView(et, lp(0, dq(44), 1f))
                            replyBox.addView(send, lp(dq(36), dq(36)))
                            replyBox.visibility = View.VISIBLE
                            et.requestFocus()
                            et.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(et, InputMethodManager.SHOW_IMPLICIT) }
                        } else {
                            a.actionIntent?.let { sendPI(it) }
                        }
                    }
                }, lp(WRAP, WRAP))
            }
            card.addView(ar)
            card.addView(replyBox, lp(MATCH, WRAP).apply { topMargin = dq(6) })
        }

        card.setOnClickListener {
            val pi = n.contentIntent
            if (pi != null) {
                sendPI(pi)
                if ((n.flags and Notification.FLAG_AUTO_CANCEL) != 0) NotifService.dismiss(sbn.key)
            } else app?.let { launch(it, null, false) }
            onDone()
        }
        if (sbn.isClearable) {
            var downX = 0f
            card.setOnTouchListener { v, e ->
                when (e.actionMasked) {
                    MotionEvent.ACTION_DOWN -> downX = e.rawX
                    MotionEvent.ACTION_MOVE -> { val dx = e.rawX - downX; if (abs(dx) > dq(10)) { v.parent?.requestDisallowInterceptTouchEvent(true); v.translationX = dx; v.alpha = 1f - min(1f, abs(dx) / v.width) } }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val dx = e.rawX - downX
                        if (abs(dx) > v.width / 3) {
                            v.animate().translationX(if (dx > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(160)
                                .withEndAction {
                                    // free the slot immediately so the notification below slides up
                                    // without waiting for the system removal callback
                                    (v.parent as? ViewGroup)?.removeView(v)
                                    NotifService.dismiss(sbn.key)
                                }.start()
                            return@setOnTouchListener true
                        } else if (abs(dx) > dq(10)) {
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

    private fun hideKeyboardOf(v: View) {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(v.windowToken, 0)
        v.clearFocus()
    }

    // ---------- heads-up banner (new notifications pop in at the top, like the system) ----------

    private var huView: View? = null
    private val huHide = Runnable { dismissHeadsUp() }

    private fun showHeadsUp(sbn: StatusBarNotification) {
        if (!built || !resumed || !prefs.headsUp) return
        if (notifPanel.visibility == View.VISIBLE) return
        huView?.let { root.removeView(it) }
        main.removeCallbacks(huHide)
        val wrap = FrameLayout(this).apply { elevation = dq(18).toFloat(); setPadding(dq(4), dq(4), dq(4), dq(4)) }
        surface(wrap, Al.panel, dq(26))
        val card = notifCard(sbn) { dismissHeadsUp() }
        card.background = ripple(Color.TRANSPARENT, 22, rippleColor = Al.ripple)
        wrap.addView(card, flp(MATCH, WRAP))
        val w = min(dq(440), root.width - insetL - insetR - dq(24))
        root.addView(wrap, flp(w, WRAP, Gravity.TOP or Gravity.END).apply { topMargin = statusTop + sbH + dq(4); rightMargin = insetR + dq(8) })
        huView = wrap
        // swipe up to hide
        var downY = 0f
        wrap.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> { downY = e.rawY; main.removeCallbacks(huHide) }
                MotionEvent.ACTION_MOVE -> v.translationY = min(0f, e.rawY - downY)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (e.rawY - downY < -dq(30)) dismissHeadsUp() else { v.animate().translationY(0f).setDuration(160).start(); main.postDelayed(huHide, 5000) }
                }
            }
            true
        }
        wrap.translationY = -dq(140).toFloat(); wrap.alpha = 0f
        wrap.animate().alpha(1f).setDuration(140).start()
        spring(wrap, DynamicAnimation.TRANSLATION_Y, 0f, 520f, 0.75f)
        main.postDelayed(huHide, 5500)
    }

    private fun dismissHeadsUp() {
        main.removeCallbacks(huHide)
        val v = huView ?: return
        huView = null
        v.animate().translationY(-v.height.toFloat() - dq(30)).alpha(0f).setDuration(180).setInterpolator(accelerate)
            .withEndAction { root.removeView(v) }.start()
    }

    // ---------- quick panel (Samsung DeX) ----------

    /** Android 16 / Aluminium large tile: pill with an icon circle, title and state line */
    private fun qsTile(id: String, res: Int, label: String, onLong: (() -> Unit)? = null, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        contentDescription = label
        tag = "bg"
        background = rounded(Al.tile, 28)
        setPadding(dq(6), 0, dq(10), 0)
        val circle = FrameLayout(context).apply { tag = "c"; background = oval(Al.tileIcon) }
        circle.addView(iconView(res, Al.text).apply { tag = "i" }, FrameLayout.LayoutParams(dq(20), dq(20), Gravity.CENTER))
        addView(circle, lp(dq(44), dq(44)))
        val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
        col.addView(text(13.5f, Al.text, 1).apply { tag = "t"; text = label; maxLines = 1; ellipsize = TextUtils.TruncateAt.END })
        col.addView(text(11.5f, Al.text2).apply { tag = "s"; maxLines = 1; ellipsize = TextUtils.TruncateAt.END; visibility = View.GONE },
            lp(MATCH, WRAP).apply { topMargin = dq(2) })
        addView(col, lp(0, WRAP, 1f).apply { leftMargin = dq(8) })
        foreground = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, rounded(Color.WHITE, 28))
        setOnClickListener { springScale(this, 0.96f, 2400f, 1f); postDelayed({ springScale(this, 1f, 420f, 0.6f) }, 50); action() }
        if (onLong != null) setOnLongClickListener { onLong(); true }
        qsTiles[id] = this
    }

    /** small icon-only tile (bottom rows of the Aluminium quick settings) */
    private fun qsSmall(id: String, res: Int, label: String, action: () -> Unit) = LinearLayout(this).apply {
        gravity = Gravity.CENTER
        contentDescription = label
        tag = "bg"
        background = rounded(Al.tile, 28)
        addView(iconView(res, Al.text).apply { tag = "i" }, lp(dq(20), dq(20)))
        foreground = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, rounded(Color.WHITE, 28))
        setOnClickListener { action() }
        setOnLongClickListener { toast(label); true }
        qsTiles[id] = this
    }

    private fun styleTile(id: String, on: Boolean, state: String? = null) {
        val t = qsTiles[id] ?: return
        t.background = rounded(if (on) Al.accent else Al.tile, 28)
        t.findViewWithTag<FrameLayout>("c")?.background = oval(if (on) (Al.onAccent and 0x00FFFFFF or 0x2E000000) else Al.tileIcon)
        t.findViewWithTag<ImageView>("i")?.imageTintList = ColorStateList.valueOf(if (on) Al.onAccent else Al.text)
        t.findViewWithTag<TextView>("t")?.setTextColor(if (on) Al.onAccent else Al.text)
        t.findViewWithTag<TextView>("s")?.let { sv ->
            val st = state ?: if (on) "Aktif" else "Nonaktif"
            sv.text = st; sv.visibility = View.VISIBLE
            sv.setTextColor(if (on) (Al.onAccent and 0x00FFFFFF or 0xCC000000.toInt()) else Al.text2)
        }
    }

    private fun headBtn(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        foreground = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, oval(Color.WHITE))
        addView(iconView(res, Al.text), FrameLayout.LayoutParams(dq(20), dq(20), Gravity.CENTER))
        setOnClickListener { action() }
    }

    private fun buildQs() {
        qsTiles.clear()
        qsPanel = ScrollView(this).apply {
            elevation = dq(10).toFloat()
            clipToOutline = true
            isVerticalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
            visibility = View.GONE
            isClickable = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dq(14), dq(10), dq(14), dq(14))
        }
        // header: edit + settings left, power + chevron right (Aluminium)
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        head.addView(headBtn(R.drawable.ic_pencil, "Edit") { closeAll(); homeMenu(root.width / 2, statusTop + sbH + dq(40)) }, lp(dq(40), dq(40)))
        head.addView(headBtn(R.drawable.ic_settings, "Setelan") { closeAll(); openSettings(Settings.ACTION_SETTINGS) }, lp(dq(40), dq(40)))
        head.addView(View(this), lp(0, 1, 1f))
        val pwr = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            contentDescription = "Daya"
            setPadding(dq(8), 0, dq(4), 0)
            addView(iconView(R.drawable.ic_power, Al.text), lp(dq(22), dq(22)))
            addView(iconView(R.drawable.ic_chevron_small, Al.text), lp(dq(18), dq(18)).apply { leftMargin = dq(4) })
            background = ripple(Color.TRANSPARENT, 20, rippleColor = Al.ripple)
            setOnClickListener { powerMenu() }
        }
        head.addView(pwr, lp(WRAP, dq(40)))
        content.addView(head)
        qsTime = TextView(this); qsDate = TextView(this)

        brightness = AlSlider(this, R.drawable.ic_sun).apply {
            onChange = { v -> setBrightness(v) }
            onTapWhenLocked = { askWriteSettings() }
        }
        content.addView(brightness, lp(MATCH, dq(46)).apply { topMargin = dq(8) })
        val vrow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        volume = AlSlider(this, R.drawable.ic_volume).apply {
            onChange = { v ->
                val am = getSystemService(AudioManager::class.java)
                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * maxV).toInt(), 0)
                iconRes = if (v < 0.02f) R.drawable.ic_volume_off else R.drawable.ic_volume
            }
        }
        vrow.addView(volume, lp(0, dq(46), 1f))
        val vmore = FrameLayout(this).apply {
            background = oval(Al.accent); contentDescription = "Setelan suara"
            addView(iconView(R.drawable.ic_more, Al.onAccent), flp(dq(20), dq(20), Gravity.CENTER))
            foreground = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, oval(Color.WHITE))
            setOnClickListener { closeAll(); openPanel("android.settings.panel.action.VOLUME", Settings.ACTION_SOUND_SETTINGS) }
        }
        vrow.addView(vmore, lp(dq(42), dq(42)).apply { leftMargin = dq(10) })
        content.addView(vrow, lp(MATCH, WRAP).apply { topMargin = dq(10) })

        // with Shizuku the connectivity tiles toggle directly; long-press always opens the settings page
        val big = listOf(
            qsTile("wifi", R.drawable.ic_wifi, "Wi-Fi", { closeAll(); openSettings(Settings.ACTION_WIFI_SETTINGS) }) {
                if (!shToggle("wifi", "svc wifi enable", "svc wifi disable")) { closeAll(); openPanel("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS) }
            },
            qsTile("bt", R.drawable.ic_bluetooth, "Bluetooth", { closeAll(); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }) {
                if (!shToggle("bt", "svc bluetooth enable || cmd bluetooth_manager enable", "svc bluetooth disable || cmd bluetooth_manager disable")) { closeAll(); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
            },
            qsTile("data", R.drawable.ic_signal, "Data seluler", { closeAll(); openSettings(Settings.ACTION_DATA_ROAMING_SETTINGS) }) {
                if (!shToggle("data", "svc data enable", "svc data disable")) { closeAll(); openPanel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIRELESS_SETTINGS) }
            },
            qsTile("plane", R.drawable.ic_plane, "Mode pesawat", { closeAll(); openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }) {
                if (!shToggle("plane", "cmd connectivity airplane-mode enable", "cmd connectivity airplane-mode disable")) { closeAll(); openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
            },
            qsTile("dnd", R.drawable.ic_moon, "Mode", { openIntent(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)) }) { toggleDnd() },
            qsTile("torch", R.drawable.ic_flashlight, "Senter") { toggleTorch() },
            qsTile("rotate", R.drawable.ic_rotate, "Putar otomatis") { toggleRotation() },
            qsTile("ff", R.drawable.ic_grid, "Mode jendela") { toggleFreeformSetting() },
        )
        for (r in 0 until big.size / 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(big[r * 2], lp(0, dq(56), 1f))
            row.addView(big[r * 2 + 1], lp(0, dq(56), 1f).apply { leftMargin = dq(8) })
            content.addView(row, lp(MATCH, WRAP).apply { topMargin = dq(if (r == 0) 14 else 8) })
        }
        val small = listOf(
            qsSmall("shot", R.drawable.ic_image, "Screenshot") { shizukuOr("Screenshot") { closeAll(); main.postDelayed({ Sh.key(120) }, 450) } },
            qsSmall("lock", R.drawable.ic_power, "Kunci layar") { shizukuOr("Kunci layar") { closeAll(); Sh.key(223) } },
            qsSmall("wall", R.drawable.ic_image, "Wallpaper") { pickWallpaper() },
            qsSmall("sh", R.drawable.ic_settings, "Shizuku") { closeAll(); shizukuDialog() },
        )
        val srow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        small.forEachIndexed { i, t -> srow.addView(t, lp(0, dq(52), 1f).apply { if (i > 0) leftMargin = dq(8) }) }
        content.addView(srow, lp(MATCH, WRAP).apply { topMargin = dq(8) })

        qsBattery = text(12f, Al.text2, 1)
        content.addView(qsBattery, lp(MATCH, WRAP).apply { topMargin = dq(12); leftMargin = dq(6) })
        qsPanel.addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
        root.addView(qsPanel, FrameLayout.LayoutParams(dq(360), WRAP, Gravity.TOP or Gravity.END))
    }

    private fun refreshQs() {
        if (!built) return
        val now = Date(); val loc = Locale.getDefault()
        qsTime.text = SimpleDateFormat(if (android.text.format.DateFormat.is24HourFormat(this)) "HH:mm" else "h:mm a", loc).format(now)
        qsDate.text = SimpleDateFormat("EEEE, d MMMM", loc).format(now)
        val wifiOn = runCatching { applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(false)
        styleTile("wifi", wifiOn, if (wifiOn) "Aktif" else "Nonaktif")
        styleTile("bt", runCatching {
            android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
        }.getOrDefault(false))
        styleTile("data", runCatching { Settings.Global.getInt(contentResolver, "mobile_data", 0) == 1 }.getOrDefault(false))
        styleTile("plane", runCatching { Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1 }.getOrDefault(false))
        styleTile("torch", torchOn)
        styleTile("rotate", runCatching { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 1 }.getOrDefault(false))
        val nm = getSystemService(NotificationManager::class.java)
        val dndOn = nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        styleTile("dnd", dndOn, if (dndOn) "Jangan Ganggu" else "Nonaktif")
        styleTile("wall", false)
        styleTile("shot", false)
        styleTile("lock", false)
        styleTile("ff", freeformEnabledSetting())
        styleTile("sh", Sh.granted())

        brightness.locked = !Settings.System.canWrite(this) && !Sh.granted()
        val b = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        brightness.value = b / 255f
        val am = getSystemService(AudioManager::class.java)
        volume.value = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        volume.iconRes = if (volume.value < 0.02f) R.drawable.ic_volume_off else R.drawable.ic_volume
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
            background = RippleDrawable(ColorStateList.valueOf(Al.ripple), null, oval(Color.WHITE))
            setOnClickListener { calMonth.add(java.util.Calendar.MONTH, delta); renderCalendar() }
        }
        head.addView(arrow(90f, -1), lp(dq(36), dq(36)))
        head.addView(arrow(-90f, 1), lp(dq(36), dq(36)).apply { leftMargin = dq(4) })
        calPanel.addView(head)
        calGrid = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        calPanel.addView(calGrid, lp(MATCH, WRAP).apply { topMargin = dq(10) })
        calPanel.addView(text(13.5f, Al.text, 1).apply {
            text = "Buka Kalender"
            gravity = Gravity.CENTER
            setPadding(dq(12), dq(10), dq(12), dq(10))
            background = ripple(Al.tile, 18, rippleColor = Al.ripple)
            setOnClickListener { closeAll(); openCalendar() }
        }, lp(MATCH, WRAP).apply { topMargin = dq(12) })
        root.addView(calPanel, FrameLayout.LayoutParams(dq(320), WRAP, Gravity.TOP or Gravity.START))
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
                    cell.addView(text(13.5f, if (isToday) Al.onAccent else if (sunday) 0xFFE5484D.toInt() else Ui.BAR_TEXT, if (isToday) 2 else 0).apply {
                        text = day.toString(); gravity = Gravity.CENTER
                        if (isToday) background = oval(Al.accent)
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
        hideKeyboard(); hidePanel(drawer); hidePanel(notifPanel); hidePanel(qsPanel); hidePanel(mediaPanel)
        calMonth.timeInMillis = System.currentTimeMillis()
        renderCalendar()
        showPanel(calPanel)
    }

    private fun askWriteSettings() {
        toast("Izinkan \"Ubah setelan sistem\" untuk mengatur kecerahan & rotasi")
        openIntent(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")))
    }

    private var lastShBright = 0L
    private fun setBrightness(v: Float) {
        if (!Settings.System.canWrite(this)) {
            val now = SystemClock.uptimeMillis()
            if (now - lastShBright > 120) { lastShBright = now; Sh.run("settings put system screen_brightness_mode 0; settings put system screen_brightness ${(v * 255).toInt().coerceIn(5, 255)}") }
            return
        }
        runCatching {
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * 255).toInt().coerceIn(5, 255))
        }
    }

    private fun toggleRotation() {
        if (!Settings.System.canWrite(this)) {
            val cur = runCatching { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION) }.getOrDefault(0)
            val started = Sh.run("settings put system accelerometer_rotation ${if (cur == 1) 0 else 1}", done = { refreshQs() })
            if (started) return
            askWriteSettings(); return
        }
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
                sysIconCache.clear()
                seedDefaults()
                seedPins()
                filterDrawer()
                refreshDesktop()
                refreshNotifications()
                running.retainAll(appMap.keys)
                refreshTaskApps()
            }
        }
    }

    private fun seedDefaults() {
        if (prefs.getSeeded5() || apps.isEmpty()) return
        val wanted = listOf(
            "app.rvx.android.apps.youtube.music", "com.google.android.apps.youtube.music", "com.spotify.music",
            "com.instagram.android", "com.whatsapp", "com.android.chrome", "com.google.android.youtube"
        )
        val found = wanted.mapNotNull { p -> apps.firstOrNull { it.pkg == p }?.key }.distinct().take(2)
            .ifEmpty { apps.take(2).map { it.key } }
        val seed = found + listOf("sys:mirroring", "sys:audio", "sys:call", "sys:contacts")
        if (prefs.desktop().isEmpty()) prefs.setDesktop(seed)
        prefs.setSeeded5()
    }

    private fun toggleDesktop(key: String) {
        val list = prefs.desktop().toMutableList()
        val added = !list.remove(key)
        if (added) list.add(key)
        prefs.setDesktop(list)
        refreshDesktop()
        toast(if (added) "Ditambahkan ke desktop" else "Dihapus dari desktop")
    }

    // ================= panels =================

    private fun showPanel(v: View) {
        v.animate().cancel()
        listOf(R.id.spring_sx, R.id.spring_sy, R.id.spring_ty).forEach { (v.getTag(it) as? SpringAnimation)?.cancel() }
        val g = (v.layoutParams as? FrameLayout.LayoutParams)?.gravity ?: Gravity.BOTTOM
        val fromTop = (g and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.TOP
        v.visibility = View.VISIBLE
        v.alpha = 0f
        val lpw = (v.layoutParams as? FrameLayout.LayoutParams)?.width ?: 0
        val pw = if (v.width > 0) v.width.toFloat() else lpw.coerceAtLeast(0).toFloat()
        v.pivotX = when (g and Gravity.HORIZONTAL_GRAVITY_MASK) { Gravity.END, Gravity.RIGHT -> pw; Gravity.START, Gravity.LEFT -> 0f; else -> pw / 2f }
        if (v === drawer) appsButton?.let { b ->
            val bl = IntArray(2); b.getLocationInWindow(bl)
            val dl = IntArray(2); v.getLocationInWindow(dl)
            val left = if (v.width > 0) dl[0] else (root.width - pw.toInt()) / 2
            v.pivotX = (bl[0] + b.width / 2 - left).toFloat().coerceIn(0f, pw)
        }
        v.pivotY = if (fromTop) 0f else if (v.height > 0) v.height.toFloat() else dq(400).toFloat()
        v.translationY = dq(if (fromTop) -10 else 36).toFloat()
        v.scaleX = 0.96f; v.scaleY = if (fromTop) 0.94f else 0.97f
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        v.animate().alpha(1f).setDuration(140).setInterpolator(DecelerateInterpolator()).start()
        spring(v, DynamicAnimation.TRANSLATION_Y, 0f, 700f, 0.86f) { v.setLayerType(View.LAYER_TYPE_NONE, null) }
        spring(v, DynamicAnimation.SCALE_X, 1f, 700f, 0.82f)
        spring(v, DynamicAnimation.SCALE_Y, 1f, 650f, 0.82f)
        scrim.visibility = View.VISIBLE
    }

    /** cascade the icons of the current page in (only ~20-40 views, cheap on G85) */
    private fun staggerDrawer() {
        var n = 0
        for (i in 0 until pager.childCount) {
            val v = pager.getChildAt(i)
            if (v.visibility != View.VISIBLE) continue
            v.animate().cancel()
            v.alpha = 0f; v.translationY = dq(16).toFloat()
            v.animate().alpha(1f).translationY(0f)
                .setStartDelay((30 + min(n, 30) * 7).toLong()).setDuration(220)
                .setInterpolator(emphasized).start()
            n++
        }
    }

    private fun hidePanel(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        listOf(R.id.spring_sx, R.id.spring_sy, R.id.spring_ty).forEach { (v.getTag(it) as? SpringAnimation)?.cancel() }
        val fromTop = (((v.layoutParams as? FrameLayout.LayoutParams)?.gravity ?: 0) and Gravity.VERTICAL_GRAVITY_MASK) == Gravity.TOP
        v.animate().alpha(0f).translationY(dq(if (fromTop) -8 else 24).toFloat()).scaleX(0.97f).scaleY(0.96f)
            .setDuration(130).setInterpolator(accelerate).withLayer()
            .withEndAction { v.visibility = View.GONE; v.scaleX = 1f; v.scaleY = 1f; v.translationY = 0f; v.setLayerType(View.LAYER_TYPE_NONE, null) }.start()
    }

    private fun openDrawer(focusSearch: Boolean) {
        if (!built) return
        if (taskbar.visibility != View.VISIBLE) setTaskbarHidden(false)
        hidePanel(notifPanel); hidePanel(qsPanel); hidePanel(calPanel); hidePanel(mediaPanel)
        if (drawer.visibility != View.VISIBLE) {
            filterDrawer()
            showPanel(drawer)
            pager.post { staggerDrawer() }
        }
        if (focusSearch) {
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun toggleDrawer() {
        if (!built) return
        if (drawer.visibility == View.VISIBLE) closeAll() else openDrawer(false)
    }

    private fun toggleNotif() {
        if (notifPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(qsPanel); hidePanel(calPanel); hidePanel(mediaPanel)
        updateClock()
        showPanel(notifPanel)
        refreshNotifications()
    }

    private fun toggleQs() {
        if (qsPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(notifPanel); hidePanel(calPanel); hidePanel(mediaPanel)
        refreshQs()
        showPanel(qsPanel)
    }

    private fun closeAll() {
        if (!built) return
        hideKeyboard()
        homeGrids.forEach { it.endEdit() }
        closeWidgetGallery()
        if (search.text.isNotEmpty()) search.setText("")
        hidePanel(drawer)
        hidePanel(notifPanel); hidePanel(qsPanel); hidePanel(calPanel); hidePanel(mediaPanel)
        notifPanel.translationY = 0f
        scrim.visibility = View.GONE
    }

    private fun hideKeyboard() {
        if (!built) return
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun setTaskbarHidden(hidden: Boolean) {
        prefs.taskbarHidden = hidden
        val portrait = false // taskbar sits at the bottom in both orientations
        taskbar.animate().cancel()
        (taskbar.getTag(if (portrait) R.id.spring_tx else R.id.spring_ty) as? SpringAnimation)?.cancel()
        if (hidden) {
            closeAll()
            val distance = if (portrait) taskbar.width + u(20) else taskbar.height + u(20)
            val anim = taskbar.animate().setDuration(180).setInterpolator(accelerate).withLayer()
            if (portrait) anim.translationX(-distance.toFloat()) else anim.translationY(distance.toFloat())
            anim.withEndAction {
                taskbar.visibility = View.GONE
                handle.visibility = View.VISIBLE
                handle.alpha = 0f
                handle.animate().alpha(1f).setDuration(150).start()
            }.start()
        } else {
            handle.visibility = View.GONE
            taskbar.visibility = View.VISIBLE
            if (portrait) {
                taskbar.translationX = -u(90).toFloat()
                spring(taskbar, DynamicAnimation.TRANSLATION_X, 0f, 380f, 0.72f)
            } else {
                taskbar.translationY = u(90).toFloat()
                spring(taskbar, DynamicAnimation.TRANSLATION_Y, 0f, 380f, 0.72f)
            }
        }
    }

    // ================= menus =================

    private fun togglePinned(key: String) {
        val p = prefs.pinned
        prefs.pinned = if (key in p) p - key else p + key
        refreshTaskApps()
    }

    /** Fill the portrait taskbar with pinned apps first, then apps opened this session. */
    private fun refreshTaskApps() {
        val box = taskApps ?: return
        val run = taskRunning
        box.removeAllViews(); run?.removeAllViews()
        if (taskAppsMax <= 0 || appMap.isEmpty()) { taskDivider?.visibility = View.GONE; return }
        val pinned = prefs.pinned.filter { it in appMap }.take(taskAppsMax)
        val recent = running.toList().asReversed().filter { it in appMap && it !in pinned }.take(max(0, taskAppsMax - pinned.size))
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        val cellW = dq(if (portrait) 46 else 44)
        val isz = dq(if (portrait) 32 else 30)
        fun cell(key: String): View? {
            val a = appMap[key] ?: return null
            val c = FrameLayout(this).apply { clipChildren = false; contentDescription = a.label }
            val iv = ImageView(this).apply { setImageBitmap(a.icon); scaleType = ImageView.ScaleType.FIT_CENTER }
            c.addView(iv, flp(isz, isz, Gravity.CENTER))
            if (key in running) c.addView(View(this).apply { background = rounded(Al.text2, 2) },
                flp(dq(8), max(2, dq(2.5f)), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dq(3) })
            tap(c, cellW / 2) { launch(a, iv, false) }
            c.setOnLongClickListener {
                popup(c, listOf(
                    "Buka" to { launch(a, iv, false) },
                    "Buka di jendela" to { launch(a, iv, true) },
                    (if (key in prefs.pinned) "Lepas sematan" else "Sematkan") to { togglePinned(key) },
                    "Info aplikasi" to {
                        openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
                    },
                )); true
            }
            return c
        }
        pinned.forEach { k -> cell(k)?.let { box.addView(it, lp(cellW, MATCH)) } }
        recent.forEach { k -> cell(k)?.let { run?.addView(it, lp(cellW, MATCH)) } }
        taskDivider?.visibility = if (recent.isNotEmpty()) View.VISIBLE else View.GONE
    }

    /** first Aluminium run: pin the usual Google apps like the Android desktop shelf */
    private fun seedPins() {
        if (prefs.alPinsSeeded() || apps.isEmpty()) return
        prefs.setAlPinsSeeded()
        if (prefs.pinned.any { it in appMap }) return
        val wanted = listOf("com.android.chrome", "com.google.android.gm", "com.google.android.calendar",
            "com.google.android.apps.nbu.files", "com.google.android.documentsui", "com.google.android.youtube",
            "com.google.android.apps.photos", "com.android.vending", "com.whatsapp", "com.instagram.android")
        val keys = wanted.mapNotNull { p -> apps.firstOrNull { it.pkg == p }?.key }.distinct().take(7)
        prefs.pinned = keys.ifEmpty { apps.take(4).map { it.key } }
    }

    private fun appMenu(a: AppInfo, anchor: View) {
        val desk = prefs.desktop()
        val portrait = resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT
        popup(anchor, listOfNotNull<Pair<String, () -> Unit>>(
            "Buka" to { launch(a, anchor, false) },
            "Buka di jendela" to { launch(a, anchor, true) },
            (if (a.key in desk) "Hapus dari desktop" else "Tambah ke desktop") to { toggleDesktop(a.key) },
            ((if (a.key in prefs.pinned) "Lepas dari taskbar" else "Sematkan ke taskbar") to { togglePinned(a.key) }),
            "Info aplikasi" to {
                openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
            },
            "Hapus aplikasi" to {
                openIntent(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.pkg, null)))
            },
        ))
    }

    private fun homeMenu(x: Int, y: Int) {
        popupAt(x, y, 0, listOf<Pair<String, () -> Unit>>(
            "Wallpaper & gaya" to { pickWallpaper() },
            "Widget" to { pickWidget() },
            "Atur posisi ikon & widget" to { enterEditMode() },
            "Ukuran UI (${(prefs.uiScale * 100).roundToInt()}%)" to { pickUiScale() },
            "Bentuk ikon" to { closeAll(); pickIconShape() },
            "Izin wallpaper (efek 3D)" to { enableGlass() },
        ) + threeDMenu() + listOf<Pair<String, () -> Unit>>(
            (if (prefs.desktopLabelsHidden) "Tampilkan label ikon" else "Sembunyikan label ikon") to { closeAll(); prefs.desktopLabelsHidden = !prefs.desktopLabelsHidden; renderHome() },
            (if (prefs.hideStatusBar) "Tampilkan status bar" else "Sembunyikan status bar") to { prefs.hideStatusBar = !prefs.hideStatusBar; applySystemBars() },
            (if (prefs.headsUp) "Matikan pop-up notifikasi" else "Nyalakan pop-up notifikasi") to { prefs.headsUp = !prefs.headsUp },
            "Shizuku${if (Sh.granted()) " ✓" else ""}" to { shizukuDialog() },
            "Tombol navigasi (aksesibilitas)" to { openSettings(Settings.ACTION_ACCESSIBILITY_SETTINGS) },
            "Akses notifikasi & media" to { openIntent(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
        ))
    }

    private fun pickIconShape() {
        val labels = arrayOf("Squircle (iOS)", "Lingkaran (DeX / One UI)", "Kotak membulat", "Tetes air", "Sistem (adaptif HP)")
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

    private fun pickUiScale() {
        val opts = floatArrayOf(0.8f, 0.9f, 1.0f, 1.1f, 1.2f, 1.3f)
        val labels = opts.map { "${(it * 100).roundToInt()}%" + if (it == 1.0f) " (ikut DPI)" else "" }.toTypedArray()
        val cur = opts.indexOfFirst { abs(it - prefs.uiScale) < 0.01f }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Ukuran UI")
            .setSingleChoiceItems(labels, cur) { d, i ->
                prefs.uiScale = opts[i]
                d.dismiss(); lastSig = ""; scheduleBuild()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun powerMenu() {
        closeAll()
        if (!Sh.granted()) {
            if (NavService.act(AccessibilityService.GLOBAL_ACTION_POWER_DIALOG)) return
            AlertDialog.Builder(this, dialogTheme())
                .setTitle("Daya")
                .setMessage("Aktifkan Shizuku agar launcher bisa mengunci layar, mulai ulang dan mematikan HP langsung dari sini.")
                .setPositiveButton("Shizuku") { _, _ -> shizukuDialog() }
                .setNegativeButton("Tutup", null)
                .show()
            return
        }
        val items = arrayOf("Kunci layar", "Mulai ulang", "Matikan", "Menu daya sistem")
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Daya")
            .setItems(items) { _, i ->
                when (i) {
                    0 -> Sh.key(223)
                    1 -> confirm("Mulai ulang HP?") { Sh.run("svc power reboot || reboot") }
                    2 -> confirm("Matikan HP?") { Sh.run("svc power shutdown || reboot -p") }
                    3 -> Sh.run("input keyevent --longpress 26")
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun confirm(msg: String, yes: () -> Unit) {
        AlertDialog.Builder(this, dialogTheme()).setMessage(msg)
            .setPositiveButton("Ya") { _, _ -> yes() }.setNegativeButton("Batal", null).show()
    }

    // ================= Shizuku =================

    private fun shizukuOr(feature: String, action: () -> Unit) {
        if (Sh.granted()) action()
        else { toast("$feature butuh Shizuku"); closeAll(); shizukuDialog() }
    }

    /** toggle a connectivity tile through Shizuku; false when Shizuku is not available */
    private fun shToggle(id: String, on: String, off: String): Boolean {
        if (!Sh.granted() || !prefs.useShizuku) return false
        val isOn = runCatching {
            when (id) {
                "wifi" -> applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled
                "bt" -> android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
                "data" -> Settings.Global.getInt(contentResolver, "mobile_data", 0) == 1
                "plane" -> Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
                else -> false
            }
        }.getOrDefault(false)
        styleTile(id, !isOn)
        Sh.run(if (isOn) off else on) { main.postDelayed({ if (qsPanel.visibility == View.VISIBLE) refreshQs() }, 700) }
        return true
    }

    private fun onShizukuChanged() {
        if (Sh.granted() && !getSharedPreferences("desktop", MODE_PRIVATE).getBoolean("sh_auto", false)) shizukuAutoGrant(false)
        if (built && qsPanel.visibility == View.VISIBLE) refreshQs()
    }

    /** grant everything the launcher needs in one go (notification access, write settings, file access for blur, DND, widgets, freeform) */
    private fun shizukuAutoGrant(verbose: Boolean) {
        val p = packageName
        val cmd = listOf(
            "cmd notification allow_listener $p/$p.NotifService",
            "cmd notification allow_dnd $p",
            "appops set $p WRITE_SETTINGS allow",
            "appops set $p MANAGE_EXTERNAL_STORAGE allow",
            "pm grant $p android.permission.READ_EXTERNAL_STORAGE",
            "appwidget grantbind --package $p --user current",
            "settings put global enable_freeform_support 1",
            "settings put global force_resizable_activities 1",
        ).joinToString("; ") { "$it 2>/dev/null" }
        val started = Sh.run(cmd) {
            getSharedPreferences("desktop", MODE_PRIVATE).edit().putBoolean("sh_auto", true).apply()
            loadBlur()
            main.postDelayed({ setupMedia(); refreshNotifications() }, 800)
            toast("Shizuku: izin notifikasi, setelan sistem, blur wallpaper, widget & jendela aktif")
        }
        if (!started && verbose) shizukuDialog()
    }

    private fun shizukuDialog() {
        val installed = runCatching { packageManager.getPackageInfo("moe.shizuku.privileged.api", 0) }.isSuccess
        val state = when {
            Sh.granted() -> "AKTIF ✓"
            Sh.running() -> "berjalan, tapi Desktop Launcher belum diizinkan"
            installed -> "terpasang, tapi belum dijalankan (buka Shizuku → Start)"
            else -> "belum terpasang"
        }
        val b = AlertDialog.Builder(this, dialogTheme())
            .setTitle("Shizuku")
            .setMessage("Status: $state\n\n" +
                "Dengan Shizuku launcher bisa:\n" +
                "• Tombol Kembali / Home / Recent tanpa aksesibilitas\n" +
                "• Wi-Fi, Bluetooth, Data, Mode pesawat langsung dari panel\n" +
                "• Kecerahan & rotasi, screenshot, kunci layar, restart, matikan\n" +
                "• Buka aplikasi di jendela (freeform)\n" +
                "• Otomatis memberi izin notifikasi, blur wallpaper & widget")
            .setNegativeButton("Tutup", null)
        when {
            Sh.granted() -> b.setPositiveButton("Atur izin otomatis") { _, _ -> shizukuAutoGrant(true) }
            Sh.running() -> b.setPositiveButton("Izinkan") { _, _ -> if (!Sh.request()) toast("Izinkan Desktop Launcher dari aplikasi Shizuku") }
            installed -> b.setPositiveButton("Buka Shizuku") { _, _ -> packageManager.getLaunchIntentForPackage("moe.shizuku.privileged.api")?.let { openIntent(it) } }
            else -> b.setPositiveButton("Unduh Shizuku") { _, _ ->
                if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=moe.shizuku.privileged.api")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.isFailure)
                    openIntent(Intent(Intent.ACTION_VIEW, Uri.parse("https://shizuku.rikka.app/download/")))
            }
        }
        b.show()
    }

    private fun freeformEnabledSetting(): Boolean {
        val g = { k: String -> runCatching { Settings.Global.getInt(contentResolver, k, 0) }.getOrDefault(0) }
        return g("enable_freeform_support") == 1 || g("force_resizable_activities") == 1
    }

    private fun toggleFreeformSetting() {
        if (!Sh.granted()) { closeAll(); openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS); toast("Aktifkan \"jendela bentuk bebas\" atau pakai Shizuku"); return }
        val on = freeformEnabledSetting()
        val v = if (on) 0 else 1
        Sh.run("settings put global enable_freeform_support $v; settings put global force_resizable_activities $v") {
            refreshQs(); toast(if (on) "Mode jendela dimatikan" else "Mode jendela aktif (beberapa ROM perlu restart)")
        }
    }

    // ================= desktop edit mode =================

    private var editPill: View? = null

    private fun enterEditMode() {
        if (!built) return
        closeAll()
        homeGrids.forEach { it.editMode = true }
        editPill?.let { root.removeView(it) }
        val pill = text(14f, Al.onAccent, 1).apply {
            text = "Seret ikon & widget untuk memindah  ·  Selesai"
            gravity = Gravity.CENTER
            setPadding(dq(18), dq(10), dq(18), dq(10))
            elevation = dq(14).toFloat()
            setOnClickListener { exitEditMode() }
        }
        surface(pill, Al.accent, dq(22))
        root.addView(pill, flp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = statusTop + sbH + dq(6) })
        editPill = pill
        for (g in homeGrids) for (i in 0 until g.childCount) g.getChildAt(i).animate().scaleX(0.94f).scaleY(0.94f).setDuration(160).start()
    }

    private fun exitEditMode() {
        if (!built || !homeGrid.editMode) return
        homeGrids.forEach { it.editMode = false; it.endEdit() }
        editPill?.let { root.removeView(it) }; editPill = null
        for (g in homeGrids) for (i in 0 until g.childCount) g.getChildAt(i).animate().scaleX(1f).scaleY(1f).setDuration(160).start()
        saveHomePositions()
    }

    private fun popup(anchor: View, items: List<Pair<String, () -> Unit>>) {
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        popupAt(loc[0], loc[1], anchor.height, items)
    }

    private fun popupAt(x: Int, y: Int, anchorH: Int, items: List<Pair<String, () -> Unit>>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Al.menu, 16)
            setPadding(0, dp(6), 0, dp(6))
        }
        val pw = PopupWindow(box, WRAP, WRAP, true).apply {
            elevation = dp(8).toFloat()
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            animationStyle = android.R.style.Animation_Dialog
        }
        items.forEachIndexed { i, (label, action) ->
            val destructive = label.startsWith("Hapus aplikasi")
            box.addView(text(14.5f, if (destructive) Ui.RED else Al.text).apply {
                text = label
                minWidth = dp(200)
                setPadding(dp(16), dp(12), dp(24), dp(12))
                background = ripple(Color.TRANSPARENT, 0, rippleColor = Al.ripple)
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
        if (windowed && Sh.granted()) {
            val comp = a.component.flattenToShortString()
            val enable = if (freeformEnabledSetting()) "" else "settings put global enable_freeform_support 1; settings put global force_resizable_activities 1; "
            Sh.run("${enable}am start -n $comp --windowingMode 5 --display ${currentDisplayId()} -f 0x10000000") { out ->
                if (out == null || out.contains("Error")) launch(a, v, false)
            }
            prefs.addRecent(a.key); running.remove(a.key); running.add(a.key); closeAll(); refreshTaskApps()
            return
        }
        if (windowed && !freeformEnabled()) {
            AlertDialog.Builder(this, if (Ui.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Mode jendela belum aktif")
                .setMessage("Buka Opsi pengembang, aktifkan \"Aktifkan jendela bentuk bebas\" dan \"Paksa aktivitas dapat diubah ukurannya\", lalu restart HP. Atau aktifkan Shizuku agar launcher mengaturnya sendiri.")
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
            if (!windowed) launchDepthOut(v)
            startActivity(intent, opts.toBundle())
            prefs.addRecent(a.key)
            running.remove(a.key); running.add(a.key)
            closeAll()
            refreshTaskApps()
        } catch (e: Exception) {
            launchDepthIn(false)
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
        trayDate.text = Al.fmtDate(now)
        notifDate.text = SimpleDateFormat("EEEE, d MMMM", loc).format(now)
        bindLauncherWidgets()
    }

    private fun updateBattery() {
        if (!built) return
        trayBattery.text = if (batteryLevel >= 0) "$batteryLevel%" else "--"
        sbBattery?.set(batteryLevel, charging)
        launcherWidgets.forEach { if (it is GlanceWidget) { it.level = batteryLevel; it.charging = charging; it.tick() } }
        launcherWidgets.forEach { if (it is BatteryWidget) { it.level = batteryLevel; it.charging = charging } }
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
        override fun onReceive(c: Context, i: Intent) { loadBlur(); alSig++; if (built) scheduleBuild() }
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
