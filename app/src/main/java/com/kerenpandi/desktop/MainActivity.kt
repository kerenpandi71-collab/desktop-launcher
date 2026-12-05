package com.kerenpandi.desktop

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.text.format.DateUtils
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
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
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

class MainActivity : Activity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
    private val BAR_H = 54

    private lateinit var prefs: Prefs
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var apps: List<AppInfo> = emptyList()
    private var appMap: Map<String, AppInfo> = emptyMap()
    private val running = linkedSetOf<String>()

    private lateinit var root: FrameLayout
    private lateinit var homeLayer: LinearLayout
    private lateinit var widgetBox: LinearLayout
    private lateinit var clockFace: AnalogClockView
    private lateinit var calDay: TextView
    private lateinit var calNum: TextView
    private lateinit var calSub: TextView
    private lateinit var ring: RingView
    private lateinit var ringSub: TextView
    private lateinit var batteryWidget: View
    private lateinit var desktopList: RecyclerView
    private lateinit var desktopAdapter: AppAdapter

    private lateinit var scrim: View
    private lateinit var drawer: LinearLayout
    private lateinit var search: EditText
    private lateinit var suggestLabel: TextView
    private lateinit var suggestList: RecyclerView
    private lateinit var suggestAdapter: AppAdapter
    private lateinit var drawerGrid: RecyclerView
    private lateinit var drawerAdapter: AppAdapter

    private lateinit var notifPanel: LinearLayout
    private lateinit var notifDate: TextView
    private lateinit var notifList: LinearLayout
    private lateinit var qsPanel: LinearLayout
    private lateinit var qsBattery: TextView
    private lateinit var wifiBtn: FrameLayout
    private lateinit var torchTile: LinearLayout
    private lateinit var rotateTile: LinearLayout
    private lateinit var dndTile: FrameLayout
    private lateinit var brightness: SliderView
    private lateinit var volume: SliderView

    private lateinit var taskbar: LinearLayout
    private lateinit var taskList: RecyclerView
    private lateinit var taskAdapter: AppAdapter
    private lateinit var badge: TextView
    private lateinit var trayBattery: TextView
    private lateinit var trayTime: TextView
    private lateinit var trayDate: TextView
    private lateinit var handle: FrameLayout

    private var navBottom = 0
    private var statusTop = 0
    private var imeBottom = 0
    private var lastW = 0
    private var lastH = 0
    private var batteryLevel = -1
    private var charging = false
    private var torchOn = false
    private var torchId: String? = null
    private var resumed = false

    private val ticker = object : Runnable {
        override fun run() {
            if (::clockFace.isInitialized) clockFace.invalidate()
            if (resumed) main.postDelayed(this, 1000)
        }
    }

    // ================= lifecycle =================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Ui.dark = isNight(resources.configuration)
        if (Build.VERSION.SDK_INT >= 28) runCatching { HiddenApiBypass.addHiddenApiExemptions("Landroid/app/ActivityOptions;") }
        prefs = Prefs(this)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        buildUi()
        setContentView(root)

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
            navBottom = bars.bottom
            statusTop = bars.top
            imeBottom = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom
            v.setPadding(bars.left, 0, bars.right, 0)
            applySizes()
            insets
        }
        root.addOnLayoutChangeListener { _, l, t, r, b, _, _, _, _ ->
            if (r - l != lastW || b - t != lastH) {
                lastW = r - l; lastH = b - t
                root.post { applySizes() }
            }
        }
        if (prefs.taskbarHidden) {
            taskbar.visibility = View.GONE
            handle.visibility = View.VISIBLE
        }
        setupTorch()
        registerReceivers()
        NotifService.listener = { refreshNotifications() }
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        main.removeCallbacks(ticker)
        main.post(ticker)
        updateClock()
        refreshNotifications()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        if (isNight(newConfig) != Ui.dark) recreate()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        closeAll()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closeAll()
    }

    override fun onDestroy() {
        NotifService.listener = null
        runCatching { unregisterReceiver(timeReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(pkgReceiver) }
        io.shutdownNow()
        super.onDestroy()
    }

    private fun isNight(c: Configuration) = (c.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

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

    private fun iconView(res: Int, tint: Int) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
    }

    private fun pressScale(v: View, to: Float = 0.95f) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(to).scaleY(to).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(OvershootInterpolator(2.5f)).start()
            }
            false
        }
    }

    private fun oval(color: Int) = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }

    private fun lp(w: Int, h: Int, weight: Float = 0f) = LinearLayout.LayoutParams(w, h, weight)

    // ================= UI =================

    private fun buildUi() {
        root = FrameLayout(this)

        homeLayer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        widgetBox = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buildWidgets()
        desktopAdapter = AppAdapter(AppAdapter.DESK, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        desktopList = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 4)
            adapter = desktopAdapter
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        homeLayer.addView(widgetBox)
        homeLayer.addView(desktopList)
        root.addView(homeLayer, FrameLayout.LayoutParams(MATCH, MATCH))
        setupHomeGestures()

        scrim = View(this).apply {
            setBackgroundColor(0x40000000)
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closeAll() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        buildDrawer()
        buildNotifPanel()
        buildQs()
        buildTaskbar()
        buildHandle()
    }

    // ---------- widgets (iOS) ----------

    private fun widgetCard() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ripple(Ui.CARD, 24)
        elevation = dp(3).toFloat()
        setPadding(dp(16), dp(14), dp(16), dp(14))
        pressScale(this)
    }

    private fun buildWidgets() {
        val clock = widgetCard().apply {
            gravity = Gravity.CENTER
            setPadding(dp(12), dp(12), dp(12), dp(12))
            setOnClickListener { openIntent(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) }
        }
        clockFace = AnalogClockView(this)
        clock.addView(clockFace, lp(MATCH, MATCH))

        val cal = widgetCard().apply { setOnClickListener { openCalendar() } }
        calDay = text(12f, Ui.RED, 2).apply { letterSpacing = 0.06f }
        calNum = text(46f, Ui.TEXT, 3)
        calSub = text(12f, Ui.TEXT2, 1).apply { maxLines = 2 }
        cal.addView(calDay)
        cal.addView(calNum, lp(WRAP, WRAP).apply { topMargin = dp(2) })
        cal.addView(View(this), lp(1, 0, 1f))
        cal.addView(calSub)

        val bat = widgetCard().apply {
            gravity = Gravity.CENTER_HORIZONTAL
            setOnClickListener { openIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        }
        ring = RingView(this)
        bat.addView(ring, lp(MATCH, 0, 1f))
        ringSub = text(12f, Ui.TEXT2, 1).apply { gravity = Gravity.CENTER; text = "Baterai" }
        bat.addView(ringSub, lp(MATCH, WRAP).apply { topMargin = dp(8) })
        batteryWidget = bat

        widgetBox.addView(clock)
        widgetBox.addView(cal)
        widgetBox.addView(bat)
    }

    // ---------- app drawer (DeX layout, iOS material) ----------

    private fun buildDrawer() {
        drawer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.PANEL, 30, Ui.HAIR)
            elevation = dp(28).toFloat()
            setPadding(dp(18), dp(18), dp(18), dp(8))
            visibility = View.GONE
            isClickable = true
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        search = EditText(this).apply {
            hint = "Cari"
            setHintTextColor(Ui.TEXT2)
            setTextColor(Ui.TEXT)
            textSize = 16f
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Ui.FILL, 12)
            setPadding(dp(38), 0, dp(12), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                drawerAdapter.items.firstOrNull()?.let { launch(it, null, false) }
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filterDrawer() }
            })
        }
        val sbox = FrameLayout(this)
        sbox.addView(search, FrameLayout.LayoutParams(MATCH, dp(40)))
        sbox.addView(iconView(R.drawable.ic_search, Ui.TEXT2),
            FrameLayout.LayoutParams(dp(17), dp(17), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(12) })
        header.addView(sbox, lp(0, dp(40), 1f))
        header.addView(roundIcon(R.drawable.ic_settings, "Pengaturan") { openSettings(Settings.ACTION_SETTINGS) }, lp(dp(40), dp(40)).apply { leftMargin = dp(10) })
        header.addView(roundIcon(R.drawable.ic_power, "Daya") { powerMenu() }, lp(dp(40), dp(40)).apply { leftMargin = dp(8) })
        drawer.addView(header)

        suggestLabel = text(13f, Ui.TEXT2, 1).apply { text = "SARAN"; letterSpacing = 0.05f }
        drawer.addView(suggestLabel, lp(WRAP, WRAP).apply { topMargin = dp(16); leftMargin = dp(4) })
        suggestAdapter = AppAdapter(AppAdapter.DRAWER, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        suggestList = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 5)
            adapter = suggestAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            isNestedScrollingEnabled = false
        }
        drawer.addView(suggestList, lp(MATCH, WRAP).apply { topMargin = dp(4) })
        drawer.addView(View(this).apply { setBackgroundColor(Ui.SEP) }, lp(MATCH, 1).apply { topMargin = dp(4); bottomMargin = dp(6) })

        drawerAdapter = AppAdapter(AppAdapter.DRAWER, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        drawerGrid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 5)
            adapter = drawerAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(24))
            clipToPadding = false
        }
        drawer.addView(drawerGrid, lp(MATCH, 0, 1f))
        root.addView(drawer, FrameLayout.LayoutParams(dp(600), dp(520), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun roundIcon(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        background = ripple(Ui.FILL, 20)
        addView(iconView(res, Ui.TEXT), FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER))
        setOnClickListener { action() }
    }

    // ---------- notification panel (DeX position, iOS cards) ----------

    private fun buildNotifPanel() {
        notifPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.PANEL, 28, Ui.HAIR)
            elevation = dp(28).toFloat()
            setPadding(dp(14), dp(16), dp(14), dp(14))
            visibility = View.GONE
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), 0, dp(2), 0) }
        val titles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titles.addView(text(22f, Ui.TEXT, 2).apply { text = "Notifikasi" })
        notifDate = text(13f, Ui.TEXT2, 1)
        titles.addView(notifDate, lp(WRAP, WRAP).apply { topMargin = dp(4) })
        head.addView(titles, lp(0, WRAP, 1f))
        head.addView(text(14f, Ui.BLUE, 1).apply {
            text = "Hapus semua"
            setPadding(dp(12), dp(8), dp(12), dp(8))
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
        notifPanel.addView(scroll, lp(MATCH, 0, 1f).apply { topMargin = dp(12) })
        root.addView(notifPanel, FrameLayout.LayoutParams(dp(380), dp(480), Gravity.BOTTOM or Gravity.END))
    }

    private fun refreshNotifications() {
        if (!::notifList.isInitialized) return
        val items = NotifService.items()
        val count = items.size
        badge.text = if (count > 9) "9+" else count.toString()
        badge.visibility = if (count > 0) View.VISIBLE else View.GONE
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
                setPadding(0, dp(60), 0, dp(60))
            }, lp(MATCH, WRAP))
            return
        }
        items.take(40).forEach { notifList.addView(notifCard(it), lp(MATCH, WRAP).apply { bottomMargin = dp(8) }) }
    }

    private fun infoCard(title: String, body: String, action: String, onAction: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = rounded(Ui.CARD, 18)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        addView(text(15f, Ui.TEXT, 2).apply { text = title })
        addView(text(13f, Ui.TEXT2).apply { text = body; setLineSpacing(0f, 1.15f) }, lp(MATCH, WRAP).apply { topMargin = dp(6) })
        addView(text(14f, Ui.WHITE, 1).apply {
            text = action
            gravity = Gravity.CENTER
            background = ripple(Ui.BLUE, 12, rippleColor = 0x33FFFFFF)
            setPadding(dp(16), dp(10), dp(16), dp(10))
            setOnClickListener { onAction() }
        }, lp(WRAP, WRAP).apply { topMargin = dp(12) })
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
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        val icon = ImageView(this)
        if (app != null) icon.setImageBitmap(app.icon) else runCatching { icon.setImageDrawable(packageManager.getApplicationIcon(sbn.packageName)) }
        card.addView(icon, lp(dp(36), dp(36)))
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        top.addView(text(12f, Ui.TEXT2, 1).apply { text = appName.uppercase(Locale.getDefault()); maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(0, WRAP, 1f))
        top.addView(text(12f, Ui.TEXT2).apply {
            text = DateUtils.getRelativeTimeSpanString(sbn.postTime, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS, DateUtils.FORMAT_ABBREV_RELATIVE)
        })
        col.addView(top)
        if (title.isNotEmpty()) col.addView(text(14f, Ui.TEXT, 2).apply { text = title; maxLines = 1; ellipsize = TextUtils.TruncateAt.END }, lp(MATCH, WRAP).apply { topMargin = dp(5) })
        if (body.isNotEmpty()) col.addView(text(13.5f, Ui.TEXT).apply { text = body; maxLines = 3; ellipsize = TextUtils.TruncateAt.END; setLineSpacing(0f, 1.12f) }, lp(MATCH, WRAP).apply { topMargin = dp(3) })
        card.addView(col, lp(0, WRAP, 1f).apply { leftMargin = dp(12) })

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
                    MotionEvent.ACTION_MOVE -> { val dx = e.rawX - downX; if (abs(dx) > dp(8)) { v.translationX = dx; v.alpha = 1f - min(1f, abs(dx) / v.width) } }
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        val dx = e.rawX - downX
                        if (abs(dx) > v.width / 3) {
                            v.animate().translationX(if (dx > 0) v.width.toFloat() else -v.width.toFloat()).alpha(0f).setDuration(160)
                                .withEndAction { NotifService.dismiss(sbn.key) }.start()
                            return@setOnTouchListener true
                        } else if (abs(dx) > dp(8)) {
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

    // ---------- control center (iOS) ----------

    private fun circleBtn(res: Int, desc: String, color: Int, action: () -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        background = oval(color)
        foreground = ripple(Color.TRANSPARENT, 30, rippleColor = 0x40FFFFFF)
        addView(iconView(res, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        setOnClickListener { action() }
    }

    private fun toggleTile(res: Int, label: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(10), 0, dp(10), 0)
        val ic = FrameLayout(context).apply { tag = "ic" }
        ic.addView(iconView(res, Ui.TEXT).apply { tag = "icon" }, FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
        addView(ic, lp(dp(34), dp(34)))
        addView(text(13f, Ui.TEXT, 1).apply { text = label; maxLines = 1; tag = "label" }, lp(WRAP, WRAP).apply { leftMargin = dp(10) })
        setOnClickListener { action() }
        pressScale(this)
    }

    private fun styleToggle(tile: LinearLayout, on: Boolean, accent: Int) {
        tile.background = ripple(if (on) (if (Ui.dark) 0xFFEBEBF5.toInt() else Color.WHITE) else Ui.FILL, 20)
        val ic = tile.findViewWithTag<FrameLayout>("ic")
        ic.background = oval(if (on) accent else Ui.FILL)
        ic.findViewWithTag<ImageView>("icon").imageTintList = ColorStateList.valueOf(if (on) Color.WHITE else Ui.TEXT)
        tile.findViewWithTag<TextView>("label").setTextColor(if (on) 0xFF1C1C1E.toInt() else Ui.TEXT)
    }

    private fun squareTile(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        background = ripple(Ui.FILL, 20)
        addView(iconView(res, Ui.TEXT).apply { tag = "icon" }, FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        setOnClickListener { action() }
        pressScale(this)
    }

    private fun buildQs() {
        qsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.PANEL, 30, Ui.HAIR)
            elevation = dp(28).toFloat()
            setPadding(dp(14), dp(14), dp(14), dp(12))
            visibility = View.GONE
            isClickable = true
        }
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val conn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.FILL, 22)
            setPadding(dp(10), dp(10), dp(10), dp(10))
            gravity = Gravity.CENTER
        }
        wifiBtn = circleBtn(R.drawable.ic_wifi, "Wi-Fi", Ui.BLUE) { closeAll(); openPanel("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS) }
        fun pair(a: View, b: View) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(a, lp(dp(48), dp(48)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            addView(b, lp(dp(48), dp(48)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
        }
        conn.addView(pair(
            circleBtn(R.drawable.ic_plane, "Mode pesawat", Ui.ORANGE) { closeAll(); openSettings(Settings.ACTION_AIRPLANE_MODE_SETTINGS) },
            circleBtn(R.drawable.ic_signal, "Data seluler", Ui.GREEN) { closeAll(); openPanel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIRELESS_SETTINGS) }
        ))
        conn.addView(pair(
            wifiBtn,
            circleBtn(R.drawable.ic_bluetooth, "Bluetooth", Ui.BLUE) { closeAll(); openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
        ))
        row1.addView(conn, lp(WRAP, WRAP))
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        torchTile = toggleTile(R.drawable.ic_flashlight, "Senter") { toggleTorch() }
        rotateTile = toggleTile(R.drawable.ic_rotate, "Rotasi otomatis") { toggleRotation() }
        stack.addView(torchTile, lp(MATCH, 0, 1f).apply { bottomMargin = dp(5) })
        stack.addView(rotateTile, lp(MATCH, 0, 1f).apply { topMargin = dp(5) })
        row1.addView(stack, lp(0, MATCH, 1f).apply { leftMargin = dp(10) })
        qsPanel.addView(row1)

        brightness = SliderView(this, R.drawable.ic_sun).apply {
            onChange = { v -> setBrightness(v) }
            onTapWhenLocked = { askWriteSettings() }
        }
        volume = SliderView(this, R.drawable.ic_volume).apply {
            onChange = { v ->
                val am = getSystemService(AudioManager::class.java)
                val maxV = am.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                am.setStreamVolume(AudioManager.STREAM_MUSIC, (v * maxV).toInt(), 0)
            }
        }
        qsPanel.addView(brightness, lp(MATCH, dp(46)).apply { topMargin = dp(10) })
        qsPanel.addView(volume, lp(MATCH, dp(46)).apply { topMargin = dp(10) })

        val row3 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        dndTile = squareTile(R.drawable.ic_moon, "Jangan ganggu") { toggleDnd() }
        listOf(
            dndTile,
            squareTile(R.drawable.ic_image, "Wallpaper") { pickWallpaper() },
            squareTile(R.drawable.ic_bell, "Notifikasi") { toggleNotif() },
            squareTile(R.drawable.ic_settings, "Pengaturan") { closeAll(); openSettings(Settings.ACTION_SETTINGS) },
        ).forEachIndexed { i, v -> row3.addView(v, lp(0, dp(56), 1f).apply { if (i > 0) leftMargin = dp(10) }) }
        qsPanel.addView(row3, lp(MATCH, WRAP).apply { topMargin = dp(10) })

        qsBattery = text(12f, Ui.TEXT2, 1).apply { gravity = Gravity.CENTER }
        qsPanel.addView(qsBattery, lp(MATCH, WRAP).apply { topMargin = dp(12) })
        root.addView(qsPanel, FrameLayout.LayoutParams(dp(340), WRAP, Gravity.BOTTOM or Gravity.END))
    }

    private fun refreshQs() {
        val wifiOn = runCatching { applicationContext.getSystemService(WifiManager::class.java).isWifiEnabled }.getOrDefault(true)
        wifiBtn.background = oval(if (wifiOn) Ui.BLUE else 0xFF8E8E93.toInt())
        styleToggle(torchTile, torchOn, Ui.ORANGE)
        val rot = runCatching { Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION) == 1 }.getOrDefault(false)
        styleToggle(rotateTile, rot, Ui.BLUE)
        val nm = getSystemService(NotificationManager::class.java)
        val dnd = nm.currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
        dndTile.background = ripple(if (dnd) 0xFF5E5CE6.toInt() else Ui.FILL, 20)
        dndTile.findViewWithTag<ImageView>("icon").imageTintList = ColorStateList.valueOf(if (dnd) Color.WHITE else Ui.TEXT)

        brightness.locked = !Settings.System.canWrite(this)
        val b = runCatching { Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS) }.getOrDefault(128)
        brightness.value = b / 255f
        val am = getSystemService(AudioManager::class.java)
        volume.value = am.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / max(1, am.getStreamMaxVolume(AudioManager.STREAM_MUSIC))
        qsBattery.text = if (batteryLevel >= 0) "Baterai $batteryLevel%" + (if (charging) " · mengisi daya" else "") else ""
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
                    if (cameraId == torchId) { torchOn = enabled; if (qsPanel.visibility == View.VISIBLE) refreshQs() }
                }
            }, main)
        }
    }

    private fun toggleTorch() {
        val id = torchId ?: run { toast("Senter tidak tersedia"); return }
        runCatching { getSystemService(CameraManager::class.java).setTorchMode(id, !torchOn) }
            .onFailure { toast("Senter sedang dipakai aplikasi lain") }
    }

    // ---------- taskbar (Samsung DeX) ----------

    private fun buildTaskbar() {
        taskbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.TOP
            setBackgroundColor(Ui.BAR)
            setPadding(dp(8), 0, dp(6), 0)
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }

        val start = FrameLayout(this).apply {
            contentDescription = "Aplikasi"
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF5AC8FA.toInt(), 0xFF007AFF.toInt(), 0xFF5856D6.toInt())).apply { cornerRadius = dp(11).toFloat() }
            foreground = ripple(Color.TRANSPARENT, 11, rippleColor = 0x40FFFFFF)
            addView(iconView(R.drawable.ic_grid, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
            setOnClickListener { toggleDrawer() }
        }
        pressScale(start, 0.9f)
        row.addView(start, lp(dp(38), dp(38)).apply { rightMargin = dp(6) })

        taskAdapter = AppAdapter(AppAdapter.TASK, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        taskList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = taskAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            isHorizontalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(16))
        }
        row.addView(taskList, lp(0, dp(BAR_H), 1f))

        // tray
        val tray = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(Color.TRANSPARENT, 12, rippleColor = 0x33FFFFFF)
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { toggleQs() }
        }
        tray.addView(iconView(R.drawable.ic_wifi, Ui.BAR_TEXT), lp(dp(16), dp(16)))
        tray.addView(iconView(R.drawable.ic_battery, Ui.BAR_TEXT), lp(dp(18), dp(18)).apply { leftMargin = dp(10) })
        trayBattery = text(12f, Ui.BAR_TEXT, 1).apply { maxLines = 1 }
        tray.addView(trayBattery, lp(WRAP, WRAP).apply { leftMargin = dp(4) })
        row.addView(tray, lp(WRAP, dp(42)))

        val clock = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(Color.TRANSPARENT, 12, rippleColor = 0x33FFFFFF)
            setPadding(dp(8), 0, dp(8), 0)
            setOnClickListener { toggleNotif() }
        }
        val bell = FrameLayout(this)
        bell.addView(iconView(R.drawable.ic_bell, Ui.BAR_TEXT), FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
        badge = text(9f, Color.WHITE, 2).apply {
            gravity = Gravity.CENTER
            background = rounded(Ui.RED, 8)
            setPadding(dp(4), dp(1), dp(4), dp(1))
            minWidth = dp(15)
            visibility = View.GONE
        }
        bell.addView(badge, FrameLayout.LayoutParams(WRAP, dp(15), Gravity.TOP or Gravity.END))
        clock.addView(bell, lp(dp(26), dp(30)))
        val times = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.END }
        trayTime = text(13f, Ui.BAR_TEXT, 1).apply { maxLines = 1 }
        trayDate = text(10.5f, Ui.BAR_TEXT2).apply { maxLines = 1 }
        times.addView(trayTime)
        times.addView(trayDate, lp(WRAP, WRAP).apply { topMargin = dp(2) })
        clock.addView(times, lp(WRAP, WRAP).apply { leftMargin = dp(8) })
        row.addView(clock, lp(WRAP, dp(42)))

        taskbar.addView(row, lp(MATCH, dp(BAR_H)))

        var downY = 0f
        taskbar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (e.rawY - downY > dp(24)) setTaskbarHidden(true)
            }
            true
        }
        root.addView(taskbar, FrameLayout.LayoutParams(MATCH, dp(BAR_H), Gravity.BOTTOM))
    }

    private fun taskbarMenu() {
        val loc = IntArray(2)
        taskbar.getLocationInWindow(loc)
        popupAt(root.width / 2 - dp(100), loc[1], 0, listOf(
            "Sembunyikan taskbar" to { setTaskbarHidden(true) },
            "Ganti wallpaper" to { pickWallpaper() },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
        ))
    }

    private fun buildHandle() {
        handle = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Tampilkan taskbar"
        }
        handle.addView(View(this).apply { background = rounded(0xE6FFFFFF.toInt(), 3); elevation = dp(2).toFloat() },
            FrameLayout.LayoutParams(dp(64), dp(5), Gravity.CENTER))
        handle.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) setTaskbarHidden(false)
            true
        }
        root.addView(handle, FrameLayout.LayoutParams(dp(160), dp(30), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun setupHomeGestures() {
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (desktopList.findChildViewUnder(e.x, e.y) == null) closeAll()
                return false
            }
            override fun onLongPress(e: MotionEvent) {
                if (desktopList.findChildViewUnder(e.x, e.y) == null) {
                    val loc = IntArray(2)
                    desktopList.getLocationInWindow(loc)
                    homeMenu(loc[0] + e.x.toInt(), loc[1] + e.y.toInt())
                }
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (abs(velocityY) > abs(velocityX)) {
                    if (velocityY < -1200) { openDrawer(false); return true }
                    if (velocityY > 1500) { expandNotifications(); return true }
                }
                return false
            }
        })
        desktopList.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean { gd.onTouchEvent(e); return false }
        })
    }

    // ================= sizing =================

    private fun applySizes() {
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height
        if (w <= 0 || h <= 0) return
        val landscape = w > h

        // taskbar extends under the navigation bar like DeX
        (taskbar.layoutParams as FrameLayout.LayoutParams).let { it.height = dp(BAR_H) + navBottom; taskbar.layoutParams = it }
        taskbar.setPadding(dp(8), 0, dp(6), navBottom)
        (handle.layoutParams as FrameLayout.LayoutParams).let { it.bottomMargin = navBottom; handle.layoutParams = it }
        trayDate.visibility = if (w >= dp(420)) View.VISIBLE else View.GONE
        trayBattery.visibility = if (w >= dp(340)) View.VISIBLE else View.GONE
        val above = navBottom + dp(BAR_H) + dp(10)

        // home: portrait = widgets on top, landscape = widgets column on the right (DeX desktop icons on the left)
        val gap = dp(14)
        val showWidgets = prefs.showClock
        widgetBox.visibility = if (showWidgets) View.VISIBLE else View.GONE
        val wantHorizontal = landscape
        if ((homeLayer.orientation == LinearLayout.HORIZONTAL) != wantHorizontal || homeLayer.childCount != 2 || homeLayer.indexOfChild(widgetBox) != (if (landscape) 1 else 0)) {
            homeLayer.removeAllViews()
            homeLayer.orientation = if (landscape) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
            if (landscape) { homeLayer.addView(desktopList); homeLayer.addView(widgetBox) }
            else { homeLayer.addView(widgetBox); homeLayer.addView(desktopList) }
        }
        if (landscape) {
            widgetBox.orientation = LinearLayout.VERTICAL
            val size = min(dp(158), (h - statusTop - above - gap * 4) / 3)
            batteryWidget.visibility = View.VISIBLE
            for (i in 0 until widgetBox.childCount) widgetBox.getChildAt(i).layoutParams = lp(size, size).apply { if (i > 0) topMargin = gap }
            desktopList.layoutParams = lp(0, MATCH, 1f)
            widgetBox.layoutParams = lp(WRAP, WRAP).apply { setMargins(dp(8), statusTop + dp(16), dp(20), 0) }
            desktopList.setPadding(dp(12), statusTop + dp(10), dp(4), above)
            (desktopList.layoutManager as GridLayoutManager).spanCount = max(4, min(10, (w - size - dp(48)) / dp(88)))
        } else {
            widgetBox.orientation = LinearLayout.HORIZONTAL
            val count = if (w >= dp(520)) 3 else 2
            batteryWidget.visibility = if (count == 3) View.VISIBLE else View.GONE
            val size = min(dp(176), (w - dp(40) - gap * (count - 1)) / count)
            var idx = 0
            for (i in 0 until widgetBox.childCount) {
                val c = widgetBox.getChildAt(i)
                if (c.visibility == View.GONE) continue
                c.layoutParams = lp(size, size).apply { if (idx > 0) leftMargin = gap }
                idx++
            }
            widgetBox.layoutParams = lp(WRAP, WRAP).apply { setMargins(dp(20), statusTop + dp(18), dp(20), dp(6)) }
            desktopList.layoutParams = lp(MATCH, 0, 1f)
            desktopList.setPadding(dp(10), dp(6), dp(10), above)
            (desktopList.layoutManager as GridLayoutManager).spanCount = max(4, min(6, (w - dp(20)) / dp(86)))
        }

        // drawer
        val dw = min(dp(if (landscape) 760 else 620), w - dp(20))
        val dh = max(dp(260), min(dp(640), h - max(above, imeBottom + dp(10)) - statusTop - dp(12)))
        (drawer.layoutParams as FrameLayout.LayoutParams).let {
            it.width = dw; it.height = dh; it.bottomMargin = max(above, imeBottom + dp(10))
            drawer.layoutParams = it
        }
        val span = max(4, min(8, (dw - dp(36)) / dp(84)))
        (drawerGrid.layoutManager as GridLayoutManager).spanCount = span
        (suggestList.layoutManager as GridLayoutManager).spanCount = span

        (notifPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dp(380), w - dp(20)); it.height = max(dp(240), min(dp(560), h - above - statusTop - dp(12)))
            it.bottomMargin = above; it.rightMargin = dp(10)
            notifPanel.layoutParams = it
        }
        (qsPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dp(350), w - dp(20)); it.bottomMargin = above; it.rightMargin = dp(10)
            qsPanel.layoutParams = it
        }
        refreshTaskbar()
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
                refreshTaskbar()
            }
        }
    }

    private fun seedDefaults() {
        if (prefs.seeded || apps.isEmpty()) return
        val wanted = listOf(
            "com.android.chrome", "com.google.android.apps.messaging", "com.whatsapp",
            "com.google.android.youtube", "com.android.vending", "com.miui.gallery",
            "com.google.android.apps.photos", "com.mi.android.globalFileexplorer",
            "com.google.android.apps.nbu.files", "com.android.camera", "com.android.settings"
        )
        var found = wanted.mapNotNull { p -> apps.firstOrNull { it.pkg == p }?.key }.distinct()
        if (found.isEmpty()) found = apps.take(5).map { it.key }
        prefs.pinned = found.take(5)
        prefs.desktop = found.take(8)
        prefs.seeded = true
    }

    private fun byKeys(keys: List<String>) = keys.mapNotNull { appMap[it] }

    private fun refreshDesktop() {
        desktopAdapter.items = byKeys(prefs.desktop)
    }

    private fun refreshTaskbar() {
        if (!::taskAdapter.isInitialized) return
        val pinnedKeys = prefs.pinned
        val recent = byKeys(prefs.recents).filter { it.key !in pinnedKeys && it.key in running }.take(5)
        taskAdapter.running = running.toSet()
        taskAdapter.items = byKeys(pinnedKeys) + recent
    }

    private fun filterDrawer() {
        val q = search.text.toString().trim().lowercase()
        drawerAdapter.items = if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase().contains(q) || it.pkg.lowercase().contains(q)
        }
        val span = (suggestList.layoutManager as GridLayoutManager).spanCount
        val sugg = byKeys(prefs.recents).take(span)
        val show = q.isEmpty() && sugg.isNotEmpty()
        suggestAdapter.items = sugg
        suggestLabel.visibility = if (show) View.VISIBLE else View.GONE
        suggestList.visibility = if (show) View.VISIBLE else View.GONE
    }

    // ================= panels =================

    private fun setWallpaperBlur(on: Boolean) {
        if (Build.VERSION.SDK_INT < 31) return
        runCatching {
            if (!windowManager.isCrossWindowBlurEnabled) return
            if (on) {
                window.addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
                window.attributes = window.attributes.apply { blurBehindRadius = dp(28) }
            } else {
                window.clearFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            }
        }
    }

    private fun showPanel(v: View) {
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationY = dp(36).toFloat()
        v.scaleX = 0.92f; v.scaleY = 0.92f
        v.post { v.pivotX = v.width / 2f; v.pivotY = v.height.toFloat() }
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(320).setInterpolator(OvershootInterpolator(0.8f)).start()
        scrim.animate().cancel()
        scrim.visibility = View.VISIBLE
        scrim.animate().alpha(1f).setDuration(220).start()
    }

    private fun hidePanel(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        v.animate().alpha(0f).translationY(dp(24).toFloat()).scaleX(0.95f).scaleY(0.95f)
            .setDuration(170).setInterpolator(DecelerateInterpolator()).withEndAction { v.visibility = View.GONE }.start()
    }

    private fun anyOpen() = drawer.visibility == View.VISIBLE || notifPanel.visibility == View.VISIBLE || qsPanel.visibility == View.VISIBLE

    private fun openDrawer(focusSearch: Boolean) {
        if (taskbar.visibility != View.VISIBLE) setTaskbarHidden(false)
        hidePanel(notifPanel); hidePanel(qsPanel)
        if (drawer.visibility != View.VISIBLE) {
            filterDrawer()
            drawerGrid.scrollToPosition(0)
            showPanel(drawer)
            setWallpaperBlur(true)
        }
        if (focusSearch) {
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun toggleDrawer() { if (drawer.visibility == View.VISIBLE) closeAll() else openDrawer(false) }

    private fun toggleNotif() {
        if (notifPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(qsPanel); setWallpaperBlur(false)
        updateClock()
        showPanel(notifPanel)
        refreshNotifications()
    }

    private fun toggleQs() {
        if (qsPanel.visibility == View.VISIBLE) { closeAll(); return }
        hideKeyboard(); hidePanel(drawer); hidePanel(notifPanel); setWallpaperBlur(false)
        refreshQs()
        showPanel(qsPanel)
    }

    private fun closeAll() {
        hideKeyboard()
        if (search.text.isNotEmpty()) search.setText("")
        hidePanel(drawer); hidePanel(notifPanel); hidePanel(qsPanel)
        setWallpaperBlur(false)
        if (scrim.visibility == View.VISIBLE) {
            scrim.animate().cancel()
            scrim.animate().alpha(0f).setDuration(170).withEndAction { if (!anyOpenAfterClose()) scrim.visibility = View.GONE }.start()
        }
    }

    private fun anyOpenAfterClose() = false

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun setTaskbarHidden(hidden: Boolean) {
        prefs.taskbarHidden = hidden
        taskbar.animate().cancel()
        if (hidden) {
            closeAll()
            taskbar.animate().translationY(taskbar.height.toFloat()).setDuration(200)
                .withEndAction {
                    taskbar.visibility = View.GONE
                    handle.visibility = View.VISIBLE
                    handle.alpha = 0f
                    handle.animate().alpha(1f).setDuration(150).start()
                }.start()
        } else {
            handle.visibility = View.GONE
            taskbar.visibility = View.VISIBLE
            taskbar.translationY = dp(BAR_H + 40).toFloat()
            taskbar.animate().translationY(0f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    // ================= menus =================

    private fun appMenu(a: AppInfo, anchor: View) {
        val pinned = prefs.pinned
        val desk = prefs.desktop
        popup(anchor, listOf(
            "Buka" to { launch(a, anchor, false) },
            "Buka di jendela" to { launch(a, anchor, true) },
            (if (a.key in pinned) "Lepas dari taskbar" else "Sematkan ke taskbar") to { togglePin(a) },
            (if (a.key in desk) "Hapus dari layar utama" else "Tambah ke layar utama") to { toggleDesktop(a) },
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
            "Ganti wallpaper" to { pickWallpaper() },
            (if (prefs.showClock) "Sembunyikan widget" else "Tampilkan widget") to { prefs.showClock = !prefs.showClock; applySizes() },
            "Urutkan A–Z" to {
                prefs.desktop = byKeys(prefs.desktop).sortedBy { it.label.lowercase() }.map { it.key }
                refreshDesktop()
            },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
            "Pengaturan" to { openSettings(Settings.ACTION_SETTINGS) },
        ))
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

    private fun togglePin(a: AppInfo) {
        val list = prefs.pinned.toMutableList()
        if (!list.remove(a.key)) list.add(a.key)
        prefs.pinned = list
        refreshTaskbar()
    }

    private fun toggleDesktop(a: AppInfo) {
        val list = prefs.desktop.toMutableList()
        if (!list.remove(a.key)) list.add(a.key)
        prefs.desktop = list
        refreshDesktop()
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
            root.postDelayed({ refreshTaskbar() }, 450)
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
        if (!ok) toggleNotif()
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ================= clock / battery =================

    private fun updateClock() {
        if (!::trayTime.isInitialized) return
        val now = Date()
        val loc = Locale.getDefault()
        val is24 = android.text.format.DateFormat.is24HourFormat(this)
        trayTime.text = SimpleDateFormat(if (is24) "HH:mm" else "h:mm a", loc).format(now)
        trayDate.text = SimpleDateFormat("EEE, d MMM", loc).format(now)
        calDay.text = SimpleDateFormat("EEEE", loc).format(now).uppercase(loc)
        calNum.text = SimpleDateFormat("d", loc).format(now)
        calSub.text = SimpleDateFormat("MMMM yyyy", loc).format(now)
        notifDate.text = SimpleDateFormat("EEEE, d MMMM", loc).format(now)
        clockFace.invalidate()
    }

    private fun updateBattery() {
        if (!::ring.isInitialized) return
        ring.level = batteryLevel
        ring.charging = charging
        ringSub.text = if (charging) "Mengisi daya" else "Baterai"
        trayBattery.text = if (batteryLevel >= 0) "$batteryLevel%" else ""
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
        updateClock()
    }
}
