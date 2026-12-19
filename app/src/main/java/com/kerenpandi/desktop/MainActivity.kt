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
    private val isLandscape: Boolean get() = resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    private val accelerate = PathInterpolator(0.3f, 0f, 1f, 1f)
    private val emphasized = PathInterpolator(0.2f, 0f, 0f, 1f)
    private fun TextView.px(design: Number) {
        val minPx = 9f * resources.displayMetrics.scaledDensity
        setTextSize(TypedValue.COMPLEX_UNIT_PX, max(design.toFloat() * k, minPx))
    }

    private lateinit var root: FrameLayout
    private var built = false
    private lateinit var homeGrid: HomeGrid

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
        Ui.dark = true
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
        exitEditMode()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeAll()
    }

    override fun onDestroy() {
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

    private fun tap(v: View, rippleRadius: Int = 0, action: () -> Unit) {
        val mask = GradientDrawable().apply { setColor(Color.WHITE); cornerRadius = rippleRadius.toFloat() }
        v.foreground = RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), null, mask)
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
        val sig = "$w x $h $statusTop $navBottom $insetL $insetR ${resources.displayMetrics.densityDpi} ${prefs.uiScale}"
        if (sig == lastSig && built) return@Runnable
        lastSig = sig
        rebuild()
    }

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
    }

    private fun buildUi(w: Int, h: Int) {
        val left = insetL
        val right = insetR
        val usableW = w - left - right

        val homeTouch = View(this)
        root.addView(homeTouch, flp(MATCH, MATCH))
        setupHomeGestures(homeTouch)

        val barH = if (isLandscape) u(54) else u(50)
        val barBottom = navBottom + u(10)
        val barTop = h - barBottom - u(60)

        // ---- free desktop grid: icons + Android widgets, drag to move, widgets resizable ----
        val gTop = statusTop + dq(if (isLandscape) 18 else 12)
        val gBottom = barTop - dq(if (isLandscape) 18 else 8)
        val gW = usableW - dq(if (isLandscape) 32 else 16)
        val gH = max(dq(120), gBottom - gTop)
        val cols = max(4, gW / dq(if (isLandscape) 104 else 92))
        val rows = max(4, gH / dq(if (isLandscape) 104 else 96))
        homeGrid = HomeGrid(this).apply {
            setGrid(cols, rows, gW / cols, gH / rows)
            onChanged = { saveHomePositions() }
        }
        root.addView(homeGrid, flp(WRAP, WRAP).apply {
            leftMargin = left + dq(if (isLandscape) 16 else 8) + (gW - gW / cols * cols) / 2
            topMargin = gTop
        })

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
        buildMediaPanel()
        glass(notifPanel, 0x8C141B24.toInt(), dq(28), 0x33FFFFFF)
        glass(qsPanel, 0x99141B24.toInt(), dq(28), 0x33FFFFFF)
        glass(calPanel, 0x99141B24.toInt(), dq(28), 0x33FFFFFF)
        glass(mediaPanel, 0x8C141B24.toInt(), dq(28), 0x33FFFFFF)
        val panelBottom = h - barTop + u(14)
        panelBottomPx = panelBottom
        (notifPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(370), usableW - dq(16)); it.height = max(dq(220), min(dq(540), barTop - statusTop - u(24)))
            it.bottomMargin = panelBottom; it.rightMargin = right + u(30)
        }
        (qsPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(360), usableW - dq(16)); it.height = min(dq(640), max(dq(220), barTop - statusTop - u(24)))
            it.bottomMargin = panelBottom; it.rightMargin = right + u(30)
        }
        (calPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(320), usableW - dq(16)); it.bottomMargin = panelBottom; it.rightMargin = right + u(30)
        }
        (mediaPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dq(340), usableW - dq(16)); it.bottomMargin = panelBottom; it.leftMargin = left + u(30)
        }
        buildTaskbar(usableW, barH, barBottom)
        buildHandle()
    }

    // ---------- desktop ----------

    private fun iconCell(key: String): View? {
        if (key.startsWith("folder:")) return folderCell(key)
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
        homeGrid.makeDraggable(box,
            onClick = { if (sys != null) runSys(sys) else launch(a!!, icon, false) },
            onMenu = { v ->
                val items = mutableListOf<Pair<String, () -> Unit>>()
                if (a != null) {
                    items += "Buka" to { launch(a, icon, false) }
                    items += "Buka di jendela" to { launch(a, icon, true) }
                    items += "Pindah ke folder" to { folderPicker(a.key) }
                } else {
                    items += "Pindah ke folder" to { folderPicker(key) }
                }
                items += "Hapus dari desktop" to { prefs.setDesktop(prefs.desktop() - key); renderHome() }
                items += "Atur posisi (mode edit)" to { enterEditMode() }
                if (a != null) items += "Info aplikasi" to {
                    openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.pkg, null)))
                }
                popup(v, items)
            })
        return box
    }

    private fun refreshDesktop() = renderHome()
    private fun renderWidgets() = renderHome()

    /** rebuild desktop grid from prefs */
    private fun renderHome() {
        if (!built) return
        homeGrid.endEdit()
        homeGrid.removeAllViews()
        val pos = prefs.positions()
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
        prefs.widgets().mapNotNull { it.toIntOrNull() }.forEach { wid ->
            val info = awm.getAppWidgetInfo(wid) ?: return@forEach
            val hv = runCatching { host.createView(applicationContext, wid, info) }.getOrNull() ?: return@forEach
            val box = WidgetBox(this, homeGrid) { removeWidget(wid) }
            box.addView(hv, flp(MATCH, MATCH).apply { setMargins(dq(4), dq(4), dq(4), dq(4)) })
            val sx = kotlin.math.ceil((info.minWidth + dq(8)).toFloat() / homeGrid.cellW).toInt().coerceIn(1, homeGrid.cols)
            val sy = kotlin.math.ceil((info.minHeight + dq(8)).toFloat() / homeGrid.cellH).toInt().coerceIn(1, homeGrid.rows)
            place(box, "w:$wid", max(min(2, homeGrid.cols), sx), sy)
        }
        prefs.desktop().filter { it.startsWith("sys:") || it.startsWith("folder:") || appMap.containsKey(it) }.forEach { key ->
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
        val m = prefs.positions()
        for (i in 0 until homeGrid.childCount) {
            val lp = homeGrid.getChildAt(i).layoutParams as? HomeGrid.LP ?: continue
            m[lp.id] = intArrayOf(lp.cx, lp.cy, lp.sx, lp.sy)
        }
        prefs.savePositions(m)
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
        v.setOnTouchListener { _, e -> gd.onTouchEvent(e) }
    }

    // ---------- app drawer pages ----------

    private var drawerItems: List<Any> = emptyList()
    private var pageCols = 4
    private var pageRows = 4
    private val perPage get() = pageCols * pageRows
    private var curPage = 0
    private lateinit var pager: RecyclerView
    private lateinit var pageAdapter: PageAdapter
    private lateinit var dots: LinearLayout

    private fun appCell(iconSize: Int): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        background = ripple(Color.TRANSPARENT, 18, rippleColor = 0x1FFFFFFF)
        val iv = ImageView(this@MainActivity).apply { tag = "i" }
        addView(iv, lp(iconSize, iconSize))
        pressScale(this, 0.86f, iv)
        addView(dtext(14, 0xFFF4F6F9.toInt()).apply {
            tag = "l"; maxLines = 2; minLines = 1
            ellipsize = TextUtils.TruncateAt.END; gravity = Gravity.CENTER
            includeFontPadding = false
            setShadowLayer(u(3).toFloat(), 0f, u(1).toFloat(), 0x55000000)
        }, lp(MATCH, WRAP).apply { topMargin = u(8) })
    }

    private fun bindAppCell(cell: LinearLayout, item: Any?) {
        // cheap rebinding: only touch animation state when a stagger actually left residue
        if (cell.alpha != 1f || cell.translationY != 0f || cell.scaleX != 1f || cell.scaleY != 1f) {
            cell.animate().cancel(); cell.alpha = 1f; cell.translationY = 0f; cell.scaleX = 1f; cell.scaleY = 1f
        }
        if (item == null) { cell.visibility = View.INVISIBLE; cell.setOnClickListener(null); cell.setOnLongClickListener(null); return }
        cell.visibility = View.VISIBLE
        val iv = cell.findViewWithTag<ImageView>("i")
        val tv = cell.findViewWithTag<TextView>("l")
        when (item) {
            is AppFolder -> {
                iv.setImageResource(R.drawable.ic_folder)
                tv.text = item.name
                cell.contentDescription = item.name
                cell.setOnClickListener { openFolder(item) }
                cell.setOnLongClickListener {
                    popup(cell, listOf(
                        "Buka folder" to { openFolder(item) },
                        "Ganti nama folder" to { renameFolder(item) },
                        "Tambah aplikasi" to { addAppsToFolder(item) },
                        "Hapus folder" to { deleteFolder(item) }
                    ))
                    true
                }
            }
            is SysApp -> {
                iv.setImageResource(item.res); tv.text = item.label; cell.contentDescription = item.label
                cell.setOnClickListener { runSys(item) }
                cell.setOnLongClickListener {
                    popup(cell, listOf(
                        "Buka" to { runSys(item) },
                        "Pindah ke folder" to { folderPicker(item.key) },
                        (if (item.key in prefs.desktop()) "Hapus dari desktop" else "Tambah ke desktop") to { toggleDesktop(item.key) },
                    )); true
                }
            }
            is AppInfo -> {
                iv.setImageBitmap(item.icon); tv.text = item.label; cell.contentDescription = item.label
                cell.setOnClickListener { launch(item, iv, false) }
                cell.setOnLongClickListener { appMenu(item, cell); true }
            }
            else -> Unit
        }
    }

    private inner class PageAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount(): Int = max(1, (drawerItems.size + perPage - 1) / perPage)

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(u(12), u(18), u(12), 0)
                val isz = u(62)
                for (r in 0 until pageRows) {
                    val row = LinearLayout(this@MainActivity).apply { orientation = LinearLayout.HORIZONTAL }
                    for (c in 0 until pageCols) row.addView(appCell(isz).apply { setPadding(u(4), u(6), u(4), u(6)) }, lp(0, MATCH, 1f))
                    addView(row, lp(MATCH, 0, 1f))
                }
                layoutParams = RecyclerView.LayoutParams(MATCH, MATCH)
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(h: RecyclerView.ViewHolder, position: Int) {
            val page = h.itemView as LinearLayout
            var i = 0
            for (r in 0 until page.childCount) {
                val row = page.getChildAt(r) as LinearLayout
                for (c in 0 until row.childCount) {
                    val cell = row.getChildAt(c) as LinearLayout
                    bindAppCell(cell, drawerItems.getOrNull(position * perPage + i))
                    i++
                }
            }
        }
    }

    private fun buildDrawer(w: Int, h: Int, pill2Top: Int, barTop: Int) {
        // classic glass drawer panel, opened by swipe up / apps button
        drawer = FrameLayout(this).apply {
            clipChildren = true; clipToPadding = false
            visibility = View.GONE
            isClickable = true
            elevation = u(12).toFloat()
            glass(this, 0x6B18212C, u(32), 0x33FFFFFF)
            roundClip(this, u(32).toFloat())
        }

        pageAdapter = PageAdapter()
        pager = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = pageAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalScrollBarEnabled = false
            itemAnimator = null
            setItemViewCacheSize(4)
            setHasFixedSize(true)
            recycledViewPool.setMaxRecycledViews(0, 12)
            clipToPadding = false
        }
        PagerSnapHelper().attachToRecyclerView(pager)
        pager.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, state: Int) {
                if (state == RecyclerView.SCROLL_STATE_DRAGGING) {
                    // stop the stagger-in animations so they don't fight the swipe
                    for (i in 0 until rv.childCount) {
                        val page = rv.getChildAt(i) as? LinearLayout ?: continue
                        for (r in 0 until page.childCount) {
                            val row = page.getChildAt(r) as? LinearLayout ?: continue
                            for (c in 0 until row.childCount) {
                                val cell = row.getChildAt(c)
                                cell.animate().cancel()
                                cell.alpha = 1f; cell.translationY = 0f; cell.scaleX = 1f; cell.scaleY = 1f
                            }
                        }
                    }
                    return
                }
                if (state != RecyclerView.SCROLL_STATE_IDLE) return
                val lm = rv.layoutManager as LinearLayoutManager
                val p = lm.findFirstCompletelyVisibleItemPosition().takeIf { it >= 0 } ?: lm.findFirstVisibleItemPosition()
                if (p >= 0 && p != curPage) { curPage = p; updateDots() }
            }
        })
        drawer.addView(pager, flp(MATCH, MATCH).apply {
            if (isLandscape) topMargin = u(94) else bottomMargin = u(136)
        })

        dots = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        drawer.addView(dots, flp(MATCH, u(20), Gravity.BOTTOM).apply {
            bottomMargin = u(if (isLandscape) 48 else 112)
        })

        // floating search pill
        val sp = FrameLayout(this).apply { elevation = u(8).toFloat() }
        glass(sp, 0x8A1E2833.toInt(), u(32), 0x33FFFFFF)
        sp.addView(iconView(R.drawable.ic_search, 0xFFE6EBF0.toInt()), flp(u(24), u(24), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = u(26) })
        search = EditText(this).apply {
            hint = "Cari aplikasi"
            setHintTextColor(0xFFC9D1DA.toInt())
            setTextColor(Color.WHITE)
            px(18)
            setSingleLine(true)
            background = null
            gravity = Gravity.CENTER_VERTICAL
            setPadding(u(66), 0, u(70), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                drawerItems.firstNotNullOfOrNull { it as? AppInfo }?.let { launch(it, null, false) }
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
        drawer.addView(sp, flp(100, u(60), (if (isLandscape) Gravity.TOP else Gravity.BOTTOM) or Gravity.CENTER_HORIZONTAL).apply {
            if (isLandscape) topMargin = u(18) else bottomMargin = u(32)
        })
        drawerTop = if (isLandscape) statusTop + dq(12) else if (h - statusTop < u(900)) statusTop + u(18) else pill2Top
        drawerBarTop = barTop
        curPage = 0
        pager.scrollToPosition(0)
        layoutDrawer()
    }

    private var drawerTop = 0
    private var drawerBarTop = 0

    private fun layoutDrawer() {
        val w = root.width - insetL - insetR
        val h = root.height
        val sp = drawer.getChildAt(2)
        val bottomEdge = max(h - drawerBarTop + u(if (isLandscape) 18 else 23), imeBottom + u(12))
        val maxDw = max(1, w - u(32))
        val widthRatio = if (isLandscape) 0.78f else 0.6f
        val dw = (w * widthRatio).toInt()
            .coerceAtLeast(u(280))
            .coerceAtMost(maxDw)
        val dh = max(1, h - drawerTop - bottomEdge)
        (drawer.layoutParams as FrameLayout.LayoutParams).let {
            it.width = dw
            it.height = dh
            it.bottomMargin = bottomEdge
            drawer.layoutParams = it
        }
        (sp.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(u(524), max(1, dw - u(40)))
            it.topMargin = if (isLandscape) u(18) else 0
            it.bottomMargin = if (isLandscape) 0 else u(32)
            sp.layoutParams = it
        }
        (dots.layoutParams as FrameLayout.LayoutParams).let {
            it.bottomMargin = u(if (isLandscape) 48 else 112)
            dots.layoutParams = it
        }
        (pager.layoutParams as FrameLayout.LayoutParams).let {
            it.topMargin = if (isLandscape) u(94) else 0
            it.bottomMargin = u(if (isLandscape) 76 else 136)
            pager.layoutParams = it
        }
        val gridH = dh - u(if (isLandscape) 170 else 154)
        val cols = ((dw - u(24)) / u(136)).coerceIn((if (isLandscape) 3 else 4), 8)
        val rows = (gridH / u(150)).coerceIn(1, 6)
        if (cols != pageCols || rows != pageRows) {
            pageCols = cols
            pageRows = rows
            pager.recycledViewPool.clear()
            pageAdapter.notifyDataSetChanged()
            curPage = 0
            pager.scrollToPosition(0)
            updateDots()
        }
    }

    private fun updateDots() {
        if (!::dots.isInitialized) return
        val n = pageAdapter.itemCount
        curPage = curPage.coerceIn(0, n - 1)
        if (dots.childCount != n) {
            dots.removeAllViews()
            for (i in 0 until n) dots.addView(View(this), lp(u(8), u(8)).apply { leftMargin = u(5); rightMargin = u(5) })
        }
        for (i in 0 until n) {
            val d = dots.getChildAt(i)
            val on = i == curPage
            d.background = rounded(if (on) 0xF2FFFFFF.toInt() else 0x59FFFFFF, 6)
            (d.layoutParams as LinearLayout.LayoutParams).width = u(if (on) 22 else 8)
            d.requestLayout()
            d.setOnClickListener { pager.smoothScrollToPosition(i); curPage = i; updateDots() }
        }
        dots.visibility = if (n > 1) View.VISIBLE else View.INVISIBLE
    }

    private fun filterDrawer() {
        if (!built) return
        val q = search.text.toString().trim().lowercase()
        val sorted = if (prefs.sortDesc) apps.sortedByDescending { it.label.lowercase() } else apps
        val folders = prefs.folders()
        val items = mutableListOf<Any>()
        if (q.isEmpty()) {
            items.addAll(folders)
            items.addAll(sysApps)
            items.addAll(sorted)
        } else {
            items.addAll(folders.filter { it.name.lowercase().contains(q) })
            items.addAll(sysApps.filter { it.label.lowercase().contains(q) })
            items.addAll(sorted.filter { it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q) })
        }
        drawerItems = items
        pageAdapter.notifyDataSetChanged()
        curPage = 0
        pager.scrollToPosition(0)
        updateDots()
    }

    private fun drawerMenu(anchor: View) {
        popup(anchor, listOf(
            (if (prefs.sortDesc) "Urutkan A–Z" else "Urutkan Z–A") to { prefs.sortDesc = !prefs.sortDesc; filterDrawer() },
            "Buat folder" to { closeAll(); askFolderName { name -> createFolder(name, null) } },
            "Tambah widget" to { closeAll(); pickWidget() },
            "Ganti wallpaper" to { pickWallpaper() },
            "Efek kaca (blur wallpaper)" to { enableGlass() },
            "Kejernihan kaca" to { closeAll(); pickGlass() },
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

    private fun dialogTheme() = android.R.style.Theme_DeviceDefault_Dialog_Alert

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

    // ---------- taskbar (reference: floating glass chips) ----------

    /** taskbar segment: its own glass chip */
    private fun chip(): FrameLayout = FrameLayout(this).apply {
        clipChildren = false
        glass(this, 0x7A1C2530, u(16), 0x2EFFFFFF)
    }

    private fun buildTaskbar(usableW: Int, barH: Int, barBottom: Int) {
        taskbar = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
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
        mediaChip = media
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
        // thin progress line at the bottom of the chip
        val track = FrameLayout(this).apply { clipChildren = true }
        val line = View(this).apply { background = rounded(0xE6FFFFFF.toInt(), 2) }
        track.addView(line, flp(0, MATCH))
        media.addView(track, flp(MATCH, max(2, u(3)), Gravity.BOTTOM).apply { leftMargin = u(14); rightMargin = u(14); bottomMargin = u(4) })
        mediaViews += MediaViews(mediaArt, mediaTitle, mediaArtist, mediaPlay, null, null, null, line)
        tap(media, u(10)) { toggleMediaPanel() }

        // center: apps button
        val apps = chip().apply {
            val inner = FrameLayout(this@MainActivity).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFFB8C9DC.toInt(), 0xFF6F8FAE.toInt(), 0xFF3E5F7D.toInt())).apply { cornerRadius = u(9).toFloat() }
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

        // ---- compact centered dock (macOS / DeX style): the pill hugs its content ----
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
        fun plainW() = groupW(leftItems) + groupW(rightItems) + appsW + 2 * gap
        val drops = listOf<() -> Unit>(
            { leftItems.removeAll { it.first === media } },
            { leftItems.removeAll { it.first === searchChip } },
            { rightItems.removeAll { it.first === gear } },
            { rightItems.removeAll { it.first === battery } },
            { trayDate.visibility = View.GONE; rightItems.replaceAll { if (it.first === time) time to (timeW - timeTextW + trayTime.paint.measureText(timeSample).toInt() + u(4)) else it } },
        )
        var centered = false
        fun centeredW() = 2 * max(groupW(leftItems), groupW(rightItems)) + appsW + 2 * gap
        centered = true
        for (d in drops) { if (centeredW() <= avail) break; d() }
        if (centeredW() > avail) centered = false
        if (!centered && plainW() > avail) {
            // last resort: compact nav (home + back) so the bar never overlaps
            leftItems.replaceAll { if (it.first === nav) nav to u(80) else it }
            if (navRow.childCount == 3) navRow.removeViewAt(0)
        }
        val sideW = if (centered) max(groupW(leftItems), groupW(rightItems)) else 0

        val leftBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; clipChildren = false }
        leftItems.forEachIndexed { i, (v, wv) -> leftBox.addView(v, lp(wv, barH).apply { if (i > 0) leftMargin = gap }) }
        val rightBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.END or Gravity.CENTER_VERTICAL; clipChildren = false }
        rightItems.forEachIndexed { i, (v, wv) -> rightBox.addView(v, lp(wv, barH).apply { if (i > 0) leftMargin = gap }) }
        if (centered) {
            row.addView(leftBox, lp(sideW, MATCH))
            row.addView(View(this), lp(0, 1, 1f))
            row.addView(apps, lp(appsW, barH))
            row.addView(View(this), lp(0, 1, 1f))
            row.addView(rightBox, lp(sideW, MATCH))
        } else {
            row.addView(leftBox, lp(WRAP, MATCH))
            row.addView(apps, lp(appsW, barH).apply { leftMargin = gap })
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
            leftMargin = insetL + u(if (isLandscape) 20 else 30)
            rightMargin = insetR + u(if (isLandscape) 20 else 30)
            bottomMargin = barBottom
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
    }

    private fun updateMedia() {
        if (!built) return
        val c = controller
        val md = c?.metadata
        val playing = c?.playbackState?.state == PlaybackState.STATE_PLAYING
        // auto-hide the dock media chip while idle (no active session) so the taskbar stays clean
        mediaChip?.visibility = if (c == null || md == null) View.GONE else View.VISIBLE
        mediaViews.forEach { v ->
            if (c == null || md == null) {
                v.title.text = "Tidak ada media"
                v.artist.text = if (NotifService.enabled(this)) "Putar musik untuk kontrol" else "Ketuk untuk izinkan akses"
                v.art.setImageResource(R.drawable.ic_music)
                v.art.imageTintList = ColorStateList.valueOf(0xFFDDE3EA.toInt())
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
        if (filled) background = oval(0xF2FFFFFF.toInt())
        val iv = iconView(res, if (filled) 0xFF111827.toInt() else Color.WHITE)
        addView(iv, flp(size * 45 / 100, size * 45 / 100, Gravity.CENTER))
        foreground = RippleDrawable(ColorStateList.valueOf(0x40FFFFFF), null, oval(Color.WHITE))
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
        val art = ImageView(this).apply { background = rounded(0x33FFFFFF, 14) }
        roundClip(art, dq(14).toFloat())
        art.layoutParams = lp(artSize, artSize)
        top.addView(art)
        tap(art, dq(14)) { openMediaApp() }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val title = text(if (big) 17f else 15f, Color.WHITE, 2).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        val artist = text(13f, 0xCCE5E9F0.toInt(), 1).apply { maxLines = 1; ellipsize = TextUtils.TruncateAt.END }
        col.addView(title); col.addView(artist, lp(MATCH, WRAP).apply { topMargin = dq(4) })
        top.addView(col, lp(0, WRAP, 1f).apply { leftMargin = dq(14) })
        card.addView(top)
        val seek = SeekBar(this).apply {
            max = 1000
            progressTintList = ColorStateList.valueOf(Color.WHITE)
            progressBackgroundTintList = ColorStateList.valueOf(0x55FFFFFF)
            thumbTintList = ColorStateList.valueOf(Color.WHITE)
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
        val pos = text(11.5f, 0xB3E5E9F0.toInt(), 1); val dur = text(11.5f, 0xB3E5E9F0.toInt(), 1)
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
        root.addView(mediaPanel, FrameLayout.LayoutParams(dq(340), WRAP, Gravity.BOTTOM or Gravity.START))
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
            setOnClickListener { notifList.removeAllViews(); NotifService.dismissAll(); main.postDelayed({ refreshNotifications() }, 200) }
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
            val mc = mediaCard(false).apply { background = rounded(0x24FFFFFF, 22); setPadding(dq(14), dq(14), dq(14), dq(10)) }
            notifMedia = mediaViews.last()
            notifList.addView(mc, lp(MATCH, WRAP).apply { bottomMargin = dq(10) })
            updateMedia()
        }
        if (items.isEmpty()) {
            notifList.addView(text(14f, Ui.TEXT2, 1).apply {
                text = "Tidak ada notifikasi"
                gravity = Gravity.CENTER
                setPadding(0, dq(50), 0, dq(50))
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
                if (list.size > 2) head.addView(text(12.5f, 0xFF8AB4FF.toInt(), 1).apply {
                    text = if (pkg in expandedGroups) "Ciutkan" else "Lihat semua"
                    setPadding(dq(10), dq(4), dq(10), dq(4))
                    setOnClickListener { if (!expandedGroups.remove(pkg)) expandedGroups.add(pkg); refreshNotifications() }
                })
                head.addView(text(12.5f, 0xFF8AB4FF.toInt(), 1).apply {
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
        background = rounded(0x26FFFFFF, 20)
        setPadding(dq(16), dq(14), dq(16), dq(14))
        addView(text(15f, Ui.TEXT, 2).apply { text = title })
        addView(text(13f, Ui.TEXT2).apply { text = body; setLineSpacing(0f, 1.15f) }, lp(MATCH, WRAP).apply { topMargin = dq(6) })
        addView(text(14f, Ui.WHITE, 1).apply {
            text = action
            gravity = Gravity.CENTER
            background = ripple(Ui.BLUE, 14, rippleColor = 0x33FFFFFF)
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
            background = ripple(0x29FFFFFF, 20, 0x1AFFFFFF)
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
            background = RippleDrawable(ColorStateList.valueOf(0x30FFFFFF), null, oval(Color.WHITE))
            setOnClickListener { card.animate().alpha(0f).translationX(card.width.toFloat()).setDuration(160).withEndAction { (card.parent as? ViewGroup)?.removeView(card); NotifService.dismiss(sbn.key) }.start() }
        }, lp(dq(26), dq(26)))
        col.addView(top)
        if (title.isNotEmpty()) col.addView(text(14.5f, Ui.TEXT, 2).apply { text = title; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(MATCH, WRAP).apply { topMargin = dq(3) })
        if (body.isNotEmpty()) col.addView(text(13.5f, 0xE6F2F4F8.toInt()).apply { text = body; maxLines = 4; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f) }, lp(MATCH, WRAP).apply { topMargin = dq(3) })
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
                progressTintList = ColorStateList.valueOf(0xFF8AB4FF.toInt()); progressBackgroundTintList = ColorStateList.valueOf(0x33FFFFFF)
            }
            card.addView(pb, lp(MATCH, dq(6)).apply { topMargin = dq(10); leftMargin = dq(46) })
        }

        // actions (Reply, Mark as read, Pause, ...) + inline reply
        val actions = n.actions?.filter { it.title != null }?.take(3).orEmpty()
        if (actions.isNotEmpty()) {
            val ar = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; setPadding(dq(40), dq(6), 0, 0) }
            val replyBox = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; visibility = View.GONE
                background = rounded(0x33FFFFFF, 20); setPadding(dq(14), 0, dq(4), 0)
            }
            actions.forEach { a ->
                val inputs = a.remoteInputs?.filter { it.allowFreeFormInput }.orEmpty()
                ar.addView(text(13.5f, 0xFF8AB4FF.toInt(), 2).apply {
                    text = a.title.toString()
                    maxLines = 1; ellipsize = TextUtils.TruncateAt.END
                    setPadding(dq(10), dq(8), dq(10), dq(8))
                    background = ripple(Color.TRANSPARENT, 14, rippleColor = 0x30FFFFFF)
                    setOnClickListener {
                        if (inputs.isNotEmpty()) {
                            replyBox.removeAllViews()
                            val et = EditText(this@MainActivity).apply {
                                hint = inputs[0].label ?: "Balas…"
                                setHintTextColor(0x99FFFFFF.toInt()); setTextColor(Color.WHITE); textSize = 14f
                                background = null; setSingleLine(true); imeOptions = EditorInfo.IME_ACTION_SEND
                            }
                            val send = iconView(R.drawable.ic_next, Color.WHITE).apply {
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
        glass(wrap, 0xB3141B24.toInt(), dq(26), 0x40FFFFFF)
        val card = notifCard(sbn) { dismissHeadsUp() }
        card.background = ripple(Color.TRANSPARENT, 22, rippleColor = 0x1AFFFFFF)
        wrap.addView(card, flp(MATCH, WRAP))
        val w = min(dq(440), root.width - insetL - insetR - dq(24))
        root.addView(wrap, flp(w, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = statusTop + dq(10) })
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
        qsPanel = ScrollView(this).apply {
            elevation = dq(12).toFloat()
            clipToOutline = true
            isFillViewport = true
            visibility = View.GONE
            isClickable = true
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dq(18), dq(18), dq(18), dq(16))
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
        content.addView(head)

        // 4 x 2 round toggles
        // with Shizuku the connectivity tiles toggle directly; long-press always opens the settings page
        val tiles = listOf(
            qsTile("wifi", R.drawable.ic_wifi, "Wi-Fi", { closeAll(); openSettings(Settings.ACTION_WIFI_SETTINGS) }) {
                if (!shToggle("wifi", "svc wifi enable", "svc wifi disable")) { closeAll(); openPanel("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS) }
            },
            qsTile("bt", R.drawable.ic_bluetooth, "Bluetooth", { closeAll(); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }) {
                if (!shToggle("bt", "svc bluetooth enable || cmd bluetooth_manager enable", "svc bluetooth disable || cmd bluetooth_manager disable")) { closeAll(); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
            },
            qsTile("data", R.drawable.ic_signal, "Data", { closeAll(); openSettings(Settings.ACTION_DATA_ROAMING_SETTINGS) }) {
                if (!shToggle("data", "svc data enable", "svc data disable")) { closeAll(); openPanel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIRELESS_SETTINGS) }
            },
            qsTile("plane", R.drawable.ic_plane, "Pesawat", { closeAll(); openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }) {
                if (!shToggle("plane", "cmd connectivity airplane-mode enable", "cmd connectivity airplane-mode disable")) { closeAll(); openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS) }
            },
            qsTile("torch", R.drawable.ic_flashlight, "Senter") { toggleTorch() },
            qsTile("rotate", R.drawable.ic_rotate, "Rotasi") { toggleRotation() },
            qsTile("dnd", R.drawable.ic_moon, "Jgn ganggu", { openIntent(Intent(Settings.ACTION_ZEN_MODE_PRIORITY_SETTINGS)) }) { toggleDnd() },
            qsTile("wall", R.drawable.ic_image, "Wallpaper") { pickWallpaper() },
            qsTile("shot", R.drawable.ic_image, "Screenshot") { shizukuOr("Screenshot") { closeAll(); main.postDelayed({ Sh.key(120) }, 450) } },
            qsTile("lock", R.drawable.ic_power, "Kunci layar") { shizukuOr("Kunci layar") { closeAll(); Sh.key(223) } },
            qsTile("ff", R.drawable.ic_grid, "Jendela") { toggleFreeformSetting() },
            qsTile("sh", R.drawable.ic_settings, "Shizuku") { closeAll(); shizukuDialog() },
        )
        val cols = 4
        for (r in 0 until 12 / cols) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            for (c in 0 until cols) row.addView(tiles[r * cols + c], lp(0, WRAP, 1f))
            content.addView(row, lp(MATCH, WRAP).apply { topMargin = dq(if (r == 0) 18 else 14) })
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
        content.addView(View(this).apply { setBackgroundColor(0x1FFFFFFF) }, lp(MATCH, max(1, dq(1))).apply { topMargin = dq(16) })
        content.addView(brightness, lp(MATCH, dq(38)).apply { topMargin = dq(14) })
        content.addView(volume, lp(MATCH, dq(38)).apply { topMargin = dq(10) })

        qsBattery = text(12f, Ui.BAR_TEXT2, 1)
        content.addView(qsBattery, lp(MATCH, WRAP).apply { topMargin = dq(14); leftMargin = dq(4) })
        qsPanel.addView(content, ViewGroup.LayoutParams(MATCH, WRAP))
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
        styleTile("shot", false)
        styleTile("lock", false)
        styleTile("ff", freeformEnabledSetting())
        styleTile("sh", Sh.granted())

        brightness.locked = !Settings.System.canWrite(this) && !Sh.granted()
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
                seedDefaults()
                filterDrawer()
                refreshDesktop()
                refreshNotifications()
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
        // hardware layer while it springs in: the glass is rasterised once instead of every frame (G85)
        v.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        v.animate().alpha(1f).setDuration(150).setInterpolator(DecelerateInterpolator()).start()
        spring(v, DynamicAnimation.TRANSLATION_Y, 0f, 520f, 0.78f) { v.setLayerType(View.LAYER_TYPE_NONE, null) }
        spring(v, DynamicAnimation.SCALE_X, 1f, 480f, 0.66f)
        spring(v, DynamicAnimation.SCALE_Y, 1f, 420f, 0.6f)
        scrim.visibility = View.VISIBLE
    }

    /** cascade the icons of the current page in (only ~20-40 views, cheap on G85) */
    private fun staggerDrawer() {
        val page = pager.findViewHolderForAdapterPosition(curPage)?.itemView as? LinearLayout ?: return
        var n = 0
        for (r in 0 until page.childCount) {
            val row = page.getChildAt(r) as? LinearLayout ?: continue
            for (c in 0 until row.childCount) {
                val v = row.getChildAt(c)
                if (v.visibility != View.VISIBLE) continue
                v.animate().cancel()
                v.alpha = 0f; v.translationY = u(22).toFloat(); v.scaleX = 0.92f; v.scaleY = 0.92f
                v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setStartDelay((40 + min(n, 24) * 10).toLong()).setDuration(260)
                    .setInterpolator(emphasized).start()
                n++
            }
        }
    }

    private fun hidePanel(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        listOf(R.id.spring_sx, R.id.spring_sy, R.id.spring_ty).forEach { (v.getTag(it) as? SpringAnimation)?.cancel() }
        v.animate().alpha(0f).translationY(dq(14).toFloat()).scaleX(0.94f).scaleY(0.9f)
            .setDuration(140).setInterpolator(accelerate).withLayer()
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
        homeGrid.endEdit()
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
        val desk = prefs.desktop()
        popup(anchor, listOf(
            "Buka" to { launch(a, anchor, false) },
            "Buka di jendela" to { launch(a, anchor, true) },
            "Pindah ke folder" to { folderPicker(a.key) },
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
            "Atur posisi ikon & widget" to { enterEditMode() },
            "Buat folder" to { askFolderName { name -> createFolder(name, null) } },
            "Tambah widget" to { pickWidget() },
            "Ukuran UI (${(prefs.uiScale * 100).roundToInt()}%)" to { pickUiScale() },
            "Ganti wallpaper" to { pickWallpaper() },
            "Efek kaca (blur wallpaper)" to { enableGlass() },
            "Kejernihan kaca" to { closeAll(); pickGlass() },
            "Bentuk ikon" to { closeAll(); pickIconShape() },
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
        pager.smoothScrollToPosition(0)
        homeGrid.editMode = true
        editPill?.let { root.removeView(it) }
        val pill = text(14f, Color.WHITE, 2).apply {
            text = "Seret ikon & widget untuk memindah  ·  Selesai"
            gravity = Gravity.CENTER
            setPadding(dq(18), dq(10), dq(18), dq(10))
            elevation = dq(14).toFloat()
            setOnClickListener { exitEditMode() }
        }
        glass(pill, 0xCC2563EB.toInt(), dq(22), 0x40FFFFFF)
        root.addView(pill, flp(WRAP, WRAP, Gravity.TOP or Gravity.CENTER_HORIZONTAL).apply { topMargin = statusTop + dq(10) })
        editPill = pill
        for (i in 0 until homeGrid.childCount) homeGrid.getChildAt(i).animate().scaleX(0.94f).scaleY(0.94f).setDuration(160).start()
    }

    private fun exitEditMode() {
        if (!built || !homeGrid.editMode) return
        homeGrid.editMode = false
        homeGrid.endEdit()
        editPill?.let { root.removeView(it) }; editPill = null
        for (i in 0 until homeGrid.childCount) homeGrid.getChildAt(i).animate().scaleX(1f).scaleY(1f).setDuration(160).start()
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

    private fun folderKey(folder: AppFolder) = "folder:${folder.id}"

    private fun refreshFolderViews() {
        renderHome()
        if (built) filterDrawer()
    }

    private fun resolveFolderItem(key: String): Any? = appMap[key] ?: sysApps.firstOrNull { it.key == key }

    private fun folderCell(key: String): View? {
        val folder = prefs.folders().firstOrNull { folderKey(it) == key } ?: return null
        val cw = homeGrid.cellW
        val isz = min(dq(58), (cw * 0.68f).toInt())
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dq(3), dq(3), dq(3), dq(3))
            background = ripple(Color.TRANSPARENT, 16, rippleColor = 0x33FFFFFF)
        }
        val visual = FrameLayout(this).apply {
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xD9536B82.toInt(), 0xD9182534.toInt())).apply {
                cornerRadius = dq(14).toFloat()
                setStroke(max(1, dq(1)), 0x38FFFFFF)
            }
        }
        val grid = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dq(5), dq(5), dq(5), dq(5))
        }
        val shown = folder.items.mapNotNull { resolveFolderItem(it) }.take(4)
        for (r in 0 until 2) {
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
            for (c in 0 until 2) {
                val item = shown.getOrNull(r * 2 + c)
                val iv = ImageView(this)
                when (item) {
                    is SysApp -> iv.setImageResource(item.res)
                    is AppInfo -> iv.setImageBitmap(item.icon)
                    else -> {
                        iv.setImageResource(R.drawable.ic_folder)
                        iv.imageTintList = ColorStateList.valueOf(0x55FFFFFF)
                    }
                }
                row.addView(iv, lp(dq(22), dq(22)).apply { setMargins(dq(2), dq(2), dq(2), dq(2)) })
            }
            grid.addView(row)
        }
        visual.addView(grid, flp(MATCH, MATCH))
        box.addView(visual, lp(isz, isz))
        box.addView(text(11.5f, Color.WHITE, 1).apply {
            text = folder.name
            maxLines = 2
            minLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            includeFontPadding = false
            setShadowLayer(dq(3).toFloat(), 0f, dq(1).toFloat(), 0xB3000000.toInt())
        }, lp(MATCH, WRAP).apply { topMargin = dq(5) })
        box.contentDescription = folder.name
        homeGrid.makeDraggable(box,
            onClick = { openFolder(folder) },
            onMenu = { v -> popup(v, listOf(
                "Buka folder" to { openFolder(folder) },
                "Ganti nama folder" to { renameFolder(folder) },
                "Tambah aplikasi" to { addAppsToFolder(folder) },
                "Hapus folder" to { deleteFolder(folder) }
            )) })
        return box
    }

    private fun bindFolderCell(cell: LinearLayout, folder: AppFolder, item: Any, dismiss: () -> Unit) {
        val iv = cell.findViewWithTag<ImageView>("i")
        val tv = cell.findViewWithTag<TextView>("l")
        val key = when (item) {
            is AppInfo -> item.key
            is SysApp -> item.key
            else -> return
        }
        when (item) {
            is AppInfo -> {
                iv.setImageBitmap(item.icon)
                tv.text = item.label
                cell.contentDescription = item.label
            }
            is SysApp -> {
                iv.setImageResource(item.res)
                tv.text = item.label
                cell.contentDescription = item.label
            }
            else -> Unit
        }
        cell.setOnClickListener {
            dismiss()
            when (item) {
                is AppInfo -> launch(item, iv, false)
                is SysApp -> runSys(item)
                else -> Unit
            }
        }
        cell.setOnLongClickListener {
            val actions = mutableListOf<Pair<String, () -> Unit>>()
            if (item is AppInfo) actions += "Buka di jendela" to { dismiss(); launch(item, iv, true) }
            actions += "Keluarkan dari folder" to { dismiss(); removeFromFolder(folder, key) }
            popup(cell, actions)
            true
        }
    }

    private fun openFolder(folder: AppFolder) {
        val current = prefs.folders().firstOrNull { it.id == folder.id } ?: return
        var dialog: AlertDialog? = null
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dq(18), dq(8), dq(18), dq(8))
        }
        val items = current.items.mapNotNull { resolveFolderItem(it) }
        if (items.isEmpty()) {
            content.addView(dtext(16, Ui.TEXT2).apply {
                text = "Folder masih kosong. Tahan aplikasi lalu pilih Pindah ke folder."
                gravity = Gravity.CENTER
                setPadding(dq(12), dq(24), dq(12), dq(24))
            })
        } else {
            for (rowItems in items.chunked(4)) {
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
                rowItems.forEach { item ->
                    val cell = appCell(dq(52))
                    bindFolderCell(cell, current, item) { dialog?.dismiss() }
                    row.addView(cell, lp(0, WRAP, 1f))
                }
                repeat(4 - rowItems.size) { row.addView(View(this), lp(0, WRAP, 1f)) }
                content.addView(row)
            }
        }
        dialog = AlertDialog.Builder(this, dialogTheme())
            .setTitle(current.name)
            .setView(content)
            .setNegativeButton("Tutup", null)
            .show()
    }

    private fun askFolderName(onDone: (String) -> Unit) {
        val input = EditText(this).apply {
            hint = "Nama folder"
            setText("Folder baru")
            selectAll()
            setSingleLine(true)
            setPadding(dq(16), dq(12), dq(16), dq(12))
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Folder baru")
            .setView(input)
            .setPositiveButton("Buat") { d, _ ->
                val name = input.text.toString().trim().ifEmpty { "Folder baru" }
                d.dismiss()
                onDone(name)
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun createFolder(name: String, initialKey: String?) {
        val folder = AppFolder(
            "f${System.nanoTime()}",
            name,
            if (initialKey == null) emptyList() else listOf(initialKey)
        )
        prefs.saveFolders(prefs.folders() + folder)
        if (initialKey == null) {
            val desktop = prefs.desktop().toMutableList()
            if (folderKey(folder) !in desktop) desktop.add(folderKey(folder))
            prefs.setDesktop(desktop)
        } else moveDesktopItemToFolder(initialKey, folder)
        refreshFolderViews()
        toast("Folder $name dibuat")
    }

    private fun removeFromOtherFolders(key: String, exceptId: String) {
        val all = prefs.folders().toMutableList()
        var changed = false
        for (i in all.indices) {
            if (all[i].id != exceptId && key in all[i].items) {
                all[i] = all[i].copy(items = all[i].items - key)
                changed = true
            }
        }
        if (changed) prefs.saveFolders(all)
    }

    private fun moveDesktopItemToFolder(key: String, folder: AppFolder) {
        removeFromOtherFolders(key, folder.id)
        val desktop = prefs.desktop().toMutableList()
        val fk = folderKey(folder)
        val folderOnDesktop = fk in desktop
        if (folderOnDesktop) desktop.remove(key)
        else {
            val index = desktop.indexOf(key)
            if (index >= 0) desktop[index] = fk else if (fk !in desktop) desktop.add(fk)
        }
        val positions = prefs.positions()
        val oldPosition = positions.remove("a:$key")
        if (!folderOnDesktop && oldPosition != null) positions["a:$fk"] = oldPosition
        prefs.savePositions(positions)
        prefs.setDesktop(desktop)
    }

    private fun folderPicker(key: String) {
        val folders = prefs.folders()
        val labels = folders.map { it.name } + "Folder baru…"
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Pindah ke folder")
            .setItems(labels.toTypedArray()) { d, i ->
                d.dismiss()
                if (i == folders.size) askFolderName { name -> createFolder(name, key) }
                else {
                    val folder = folders[i].copy(items = (folders[i].items + key).distinct())
                    val all = prefs.folders().toMutableList()
                    val index = all.indexOfFirst { it.id == folder.id }
                    if (index >= 0) {
                        all[index] = folder
                        prefs.saveFolders(all)
                        moveDesktopItemToFolder(key, folder)
                        refreshFolderViews()
                        toast("Dipindah ke ${folder.name}")
                    }
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun addAppsToFolder(folder: AppFolder) {
        val current = prefs.folders().firstOrNull { it.id == folder.id } ?: return
        val candidates = apps.filter { it.key !in current.items }
        if (candidates.isEmpty()) {
            toast("Semua aplikasi sudah ada di folder ini")
            return
        }
        val checked = BooleanArray(candidates.size)
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Tambah ke ${current.name}")
            .setMultiChoiceItems(candidates.map { it.label }.toTypedArray(), checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Tambah") { d, _ ->
                val selected = candidates.filterIndexed { i, _ -> checked[i] }.map { it.key }
                if (selected.isNotEmpty()) {
                    val all = prefs.folders().toMutableList()
                    val index = all.indexOfFirst { it.id == current.id }
                    if (index >= 0) {
                        all[index] = current.copy(items = (current.items + selected).distinct())
                        prefs.saveFolders(all)
                        selected.forEach { moveDesktopItemToFolder(it, all[index]) }
                    }
                    refreshFolderViews()
                    toast("${selected.size} aplikasi ditambahkan")
                }
                d.dismiss()
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun renameFolder(folder: AppFolder) {
        val input = EditText(this).apply {
            setText(folder.name)
            selectAll()
            setSingleLine(true)
            setPadding(dq(16), dq(12), dq(16), dq(12))
        }
        AlertDialog.Builder(this, dialogTheme())
            .setTitle("Ganti nama folder")
            .setView(input)
            .setPositiveButton("Simpan") { d, _ ->
                val name = input.text.toString().trim().ifEmpty { folder.name }
                prefs.saveFolders(prefs.folders().map { if (it.id == folder.id) it.copy(name = name) else it })
                refreshFolderViews()
                d.dismiss()
                toast("Nama folder diubah")
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun deleteFolder(folder: AppFolder) {
        confirm("Hapus folder ${folder.name}? Aplikasi di dalamnya dikembalikan ke desktop.") {
            prefs.saveFolders(prefs.folders().filter { it.id != folder.id })
            val desktop = prefs.desktop().toMutableList()
            desktop.remove(folderKey(folder))
            folder.items.forEach { if (it !in desktop) desktop.add(it) }
            prefs.setDesktop(desktop)
            val positions = prefs.positions()
            positions.remove("a:${folderKey(folder)}")
            prefs.savePositions(positions)
            refreshFolderViews()
            toast("Folder dihapus")
        }
    }

    private fun removeFromFolder(folder: AppFolder, key: String) {
        val all = prefs.folders().toMutableList()
        val index = all.indexOfFirst { it.id == folder.id }
        if (index < 0) return
        all[index] = all[index].copy(items = all[index].items - key)
        prefs.saveFolders(all)
        val desktop = prefs.desktop().toMutableList()
        if (key !in desktop) desktop.add(key)
        prefs.setDesktop(desktop)
        refreshFolderViews()
        toast("Dikeluarkan dari folder")
    }

    // ================= launching =================

    @Suppress("DEPRECATION")
    private fun currentDisplayId(): Int =
        if (Build.VERSION.SDK_INT >= 30) display?.displayId ?: 0
        else windowManager.defaultDisplay.displayId

    private fun freeformEnabled(): Boolean = freeformEnabledSetting() ||
        packageManager.hasSystemFeature("android.software.freeform_window_management")

    private fun launch(a: AppInfo, v: View?, windowed: Boolean) {
        if (windowed && Sh.granted()) {
            val comp = a.component.flattenToShortString()
            val enable = if (freeformEnabledSetting()) "" else "settings put global enable_freeform_support 1; settings put global force_resizable_activities 1; "
            val started = Sh.run("${enable}am start -n $comp --windowingMode 5 --display ${currentDisplayId()} --user current -f 0x10800000") { out ->
                if (out == null || out.contains("Error", ignoreCase = true)) {
                    toast("Gagal membuka ${a.label} di jendela")
                    launch(a, v, false)
                }
            }
            if (started) {
                prefs.addRecent(a.key)
                running.add(a.key)
                closeAll()
                return
            }
        }
        if (windowed && !freeformEnabled()) {
            AlertDialog.Builder(this, if (Ui.dark) android.R.style.Theme_DeviceDefault_Dialog_Alert else android.R.style.Theme_DeviceDefault_Light_Dialog_Alert)
                .setTitle("Mode jendela belum aktif")
                .setMessage("Aktifkan \"Jendela bentuk bebas\" atau \"Freeform\" di Opsi pengembang, atau gunakan Shizuku agar launcher mengaturnya dan membuka aplikasi langsung di jendela.")
                .setPositiveButton("Opsi pengembang") { _, _ -> openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }
                .setNegativeButton("Buka biasa") { _, _ -> launch(a, v, false) }
                .show()
            return
        }
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(a.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (!windowed) intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = if (v != null && v.width > 0 && !windowed) ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height)
        else ActivityOptions.makeBasic()
        if (Build.VERSION.SDK_INT >= 29) runCatching { opts.setLaunchDisplayId(currentDisplayId()) }
        if (windowed) {
            if (Build.VERSION.SDK_INT >= 29) {
                val displayW = resources.displayMetrics.widthPixels
                val displayH = resources.displayMetrics.heightPixels
                val ww = (displayW * 0.82f).toInt().coerceAtLeast(dp(360)).coerceAtMost(displayW)
                val wh = (displayH * 0.65f).toInt().coerceAtLeast(dp(480)).coerceAtMost(displayH)
                val left = ((displayW - ww) / 2).coerceAtLeast(0)
                val top = ((displayH - wh) / 2).coerceAtLeast(0)
                runCatching { opts.setLaunchBounds(Rect(left, top, left + ww, top + wh)) }
            }
            intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        try {
            startActivity(intent, opts.toBundle())
            prefs.addRecent(a.key)
            running.add(a.key)
            closeAll()
        } catch (e: Exception) {
            if (windowed) launch(a, v, false) else toast("Gagal membuka ${a.label}")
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
