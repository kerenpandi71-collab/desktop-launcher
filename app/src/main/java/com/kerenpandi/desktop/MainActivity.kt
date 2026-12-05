package com.kerenpandi.desktop

import android.app.Activity
import android.app.ActivityOptions
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.RenderEffect
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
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

class MainActivity : Activity() {

    private val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
    private val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

    private val GLASS = 0x8C26262E.toInt()
    private val GLASS_STROKE = 0x33FFFFFF
    private val WIDGET = 0x73202028
    private val BLUE = 0xFF0A84FF.toInt()

    private lateinit var prefs: Prefs
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var apps: List<AppInfo> = emptyList()
    private var appMap: Map<String, AppInfo> = emptyMap()
    private val running = linkedSetOf<String>()

    private lateinit var root: FrameLayout
    private lateinit var homeLayer: LinearLayout
    private lateinit var widgetRow: LinearLayout
    private lateinit var clockWidget: LinearLayout
    private lateinit var wClock: TextView
    private lateinit var wClockDate: TextView
    private lateinit var calDay: TextView
    private lateinit var calNum: TextView
    private lateinit var calMonth: TextView
    private lateinit var ring: RingView
    private lateinit var ringLabel: TextView
    private lateinit var desktopList: RecyclerView
    private lateinit var desktopHint: TextView

    private lateinit var launchpad: FrameLayout
    private lateinit var search: EditText
    private lateinit var padGrid: RecyclerView

    private lateinit var scrim: View
    private lateinit var cc: LinearLayout
    private lateinit var ccBattery: TextView

    private lateinit var dockWrap: FrameLayout
    private lateinit var dock: DockView
    private lateinit var handle: FrameLayout

    private lateinit var desktopAdapter: AppAdapter
    private lateinit var padAdapter: AppAdapter

    private var navBottom = 0
    private var statusTop = 0
    private var imeBottom = 0
    private var lastW = 0
    private var lastH = 0
    private var batteryLevel = -1
    private var charging = false

    // ---------------- lifecycle ----------------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
            dockWrap.visibility = View.GONE
            handle.visibility = View.VISIBLE
        }
        registerReceivers()
        loadApps()
    }

    override fun onResume() {
        super.onResume()
        updateClock()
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
        runCatching { unregisterReceiver(timeReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(pkgReceiver) }
        io.shutdownNow()
        super.onDestroy()
    }

    // ---------------- helpers ----------------

    private fun text(size: Float, color: Int = Ui.TEXT, bold: Boolean = false) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        includeFontPadding = false
        if (bold) typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
    }

    private fun iconView(res: Int, tint: Int = Ui.TEXT) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
    }

    private fun glass(radius: Number, color: Int = GLASS) = rounded(color, radius, GLASS_STROKE)

    private fun pressScale(v: View) {
        v.setOnTouchListener { view, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> view.animate().scaleX(0.94f).scaleY(0.94f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL ->
                    view.animate().scaleX(1f).scaleY(1f).setDuration(200).setInterpolator(OvershootInterpolator(2f)).start()
            }
            false
        }
    }

    // ---------------- UI ----------------

    private fun buildUi() {
        root = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }

        homeLayer = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        widgetRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        buildWidgets()
        homeLayer.addView(widgetRow, LinearLayout.LayoutParams(MATCH, WRAP).apply { setMargins(dp(18), dp(20), dp(18), dp(6)) })

        desktopAdapter = AppAdapter(AppAdapter.DESK, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        desktopList = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 4)
            adapter = desktopAdapter
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        homeLayer.addView(desktopList, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(homeLayer, FrameLayout.LayoutParams(MATCH, MATCH))

        desktopHint = text(13f).apply {
            text = "Buka Launchpad, tahan ikon, lalu pilih \"Tambah ke Layar Utama\""
            gravity = Gravity.CENTER
            background = glass(18, WIDGET)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            visibility = View.GONE
        }
        root.addView(desktopHint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        setupHomeGestures()

        buildLaunchpad()

        scrim = View(this).apply {
            setBackgroundColor(0x33000000)
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closeAll() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))
        buildControlCenter()
        buildDock()
        buildHandle()
    }

    private fun widgetBox() = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = ripple(WIDGET, 26, GLASS_STROKE)
        setPadding(dp(16), dp(14), dp(16), dp(14))
        pressScale(this)
    }

    private fun buildWidgets() {
        // Calendar
        val cal = widgetBox().apply { setOnClickListener { openCalendar() } }
        calDay = text(12f, 0xFFFF453A.toInt(), true).apply { letterSpacing = 0.08f }
        calNum = text(44f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        calMonth = text(13f, Ui.TEXT2)
        cal.addView(calDay)
        cal.addView(calNum, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        cal.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        cal.addView(calMonth)

        // Battery
        val bat = widgetBox().apply {
            gravity = Gravity.CENTER
            setOnClickListener { openIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) }
        }
        ring = RingView(this)
        bat.addView(ring, LinearLayout.LayoutParams(MATCH, 0, 1f))
        ringLabel = text(12f, Ui.TEXT2).apply { text = "Baterai"; gravity = Gravity.CENTER }
        bat.addView(ringLabel, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(8) })

        // Clock (shown when there is room)
        clockWidget = widgetBox().apply { setOnClickListener { openIntent(Intent(android.provider.AlarmClock.ACTION_SHOW_ALARMS)) } }
        wClock = text(40f).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        wClockDate = text(13f, Ui.TEXT2)
        clockWidget.addView(text(12f, BLUE, true).apply { text = "JAM"; letterSpacing = 0.08f })
        clockWidget.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        clockWidget.addView(wClock)
        clockWidget.addView(wClockDate, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })

        widgetRow.addView(cal)
        widgetRow.addView(bat)
        widgetRow.addView(clockWidget)
    }

    private fun buildLaunchpad() {
        launchpad = FrameLayout(this).apply {
            setBackgroundColor(0x99101016.toInt())
            visibility = View.GONE
            isClickable = true
        }
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; gravity = Gravity.CENTER_HORIZONTAL }
        search = EditText(this).apply {
            hint = "Cari"
            setHintTextColor(0xB3FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 15f
            setSingleLine(true)
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(0x33FFFFFF, 20, 0x26FFFFFF)
            setPadding(dp(40), 0, dp(14), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                padAdapter.items.firstOrNull()?.let { launch(it, null, false) }
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filterPad() }
            })
        }
        val searchBox = FrameLayout(this)
        searchBox.addView(search, FrameLayout.LayoutParams(MATCH, dp(40)))
        searchBox.addView(iconView(R.drawable.ic_search, 0xB3FFFFFF.toInt()),
            FrameLayout.LayoutParams(dp(17), dp(17), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(14) })
        col.addView(searchBox, LinearLayout.LayoutParams(dp(300), dp(40)).apply { topMargin = dp(40); bottomMargin = dp(18) })

        padAdapter = AppAdapter(AppAdapter.DESK, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        padGrid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 5)
            adapter = padAdapter
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(28))
        }
        col.addView(padGrid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        launchpad.addView(col, FrameLayout.LayoutParams(MATCH, MATCH))

        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (padGrid.findChildViewUnder(e.x, e.y) == null) closeAll()
                return false
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (velocityY > 1800 && abs(velocityY) > abs(velocityX) && !padGrid.canScrollVertically(-1)) { closeAll(); return true }
                return false
            }
        })
        padGrid.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean { gd.onTouchEvent(e); return false }
        })
        root.addView(launchpad, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun circleButton(res: Int, color: Int, desc: String, action: () -> Unit): FrameLayout = FrameLayout(this).apply {
        contentDescription = desc
        background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(color) }
        foreground = ripple(Color.TRANSPARENT, 30)
        addView(iconView(res, Color.WHITE), FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER))
        setOnClickListener { closeAll(); action() }
    }

    private fun ccTile(res: Int, label: String, action: () -> Unit) = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        background = ripple(0x1FFFFFFF, 20)
        setPadding(dp(12), 0, dp(10), 0)
        addView(FrameLayout(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0x26FFFFFF) }
            addView(iconView(res), FrameLayout.LayoutParams(dp(17), dp(17), Gravity.CENTER))
        }, LinearLayout.LayoutParams(dp(34), dp(34)))
        addView(text(13f, Ui.TEXT, true).apply { text = label; maxLines = 1 }, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10) })
        setOnClickListener { closeAll(); action() }
        pressScale(this)
    }

    private fun squareTile(res: Int, desc: String, action: () -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        background = ripple(0x1FFFFFFF, 20)
        addView(iconView(res), FrameLayout.LayoutParams(dp(22), dp(22), Gravity.CENTER))
        setOnClickListener { closeAll(); action() }
        pressScale(this)
    }

    private fun buildControlCenter() {
        cc = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xE61C1C22.toInt(), 30, GLASS_STROKE)
            setPadding(dp(14), dp(14), dp(14), dp(14))
            elevation = dp(24).toFloat()
            visibility = View.GONE
            isClickable = true
        }
        // Row 1: connectivity block + two stacked tiles
        val row1 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val conn = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0x1FFFFFFF, 22, Color.TRANSPARENT)
            setPadding(dp(12), dp(12), dp(12), dp(12))
        }
        fun pair(a: View, b: View) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            addView(a, LinearLayout.LayoutParams(dp(50), dp(50)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
            addView(b, LinearLayout.LayoutParams(dp(50), dp(50)).apply { setMargins(dp(5), dp(5), dp(5), dp(5)) })
        }
        conn.addView(pair(
            circleButton(R.drawable.ic_wifi, BLUE, "Wi-Fi") { openPanel("android.settings.panel.action.WIFI", Settings.ACTION_WIFI_SETTINGS) },
            circleButton(R.drawable.ic_bluetooth, BLUE, "Bluetooth") { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) }
        ))
        conn.addView(pair(
            circleButton(R.drawable.ic_grid, 0xFF30D158.toInt(), "Internet") { openPanel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIRELESS_SETTINGS) },
            circleButton(R.drawable.ic_bell, 0xFFFF9F0A.toInt(), "Notifikasi") { expandNotifications() }
        ))
        row1.addView(conn, LinearLayout.LayoutParams(0, WRAP, 1f))
        val stack = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        stack.addView(ccTile(R.drawable.ic_volume, "Volume") { openPanel("android.settings.panel.action.VOLUME", Settings.ACTION_SOUND_SETTINGS) },
            LinearLayout.LayoutParams(MATCH, 0, 1f).apply { bottomMargin = dp(5) })
        stack.addView(ccTile(R.drawable.ic_sun, "Tampilan") { openSettings(Settings.ACTION_DISPLAY_SETTINGS) },
            LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(5) })
        row1.addView(stack, LinearLayout.LayoutParams(0, MATCH, 1f).apply { leftMargin = dp(10) })
        cc.addView(row1)

        // Row 2: four square tiles
        val row2 = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf(
            squareTile(R.drawable.ic_image, "Wallpaper") { pickWallpaper() },
            squareTile(R.drawable.ic_battery, "Baterai") { openIntent(Intent(Intent.ACTION_POWER_USAGE_SUMMARY)) },
            squareTile(R.drawable.ic_grid, "Launcher default") { openSettings(Settings.ACTION_HOME_SETTINGS) },
            squareTile(R.drawable.ic_settings, "Pengaturan") { openSettings(Settings.ACTION_SETTINGS) },
        ).forEachIndexed { i, v ->
            row2.addView(v, LinearLayout.LayoutParams(0, dp(58), 1f).apply { if (i > 0) leftMargin = dp(10) })
        }
        cc.addView(row2, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(10) })

        ccBattery = text(12f, Ui.TEXT2).apply { gravity = Gravity.CENTER }
        cc.addView(ccBattery, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(12) })
        root.addView(cc, FrameLayout.LayoutParams(dp(340), WRAP, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun buildDock() {
        dockWrap = FrameLayout(this).apply { clipChildren = false; clipToPadding = false }
        val bg = View(this).apply { background = glass(26) }
        dockWrap.addView(bg, FrameLayout.LayoutParams(MATCH, dp(70), Gravity.BOTTOM))
        dock = DockView(this).apply {
            setPadding(dp(8), 0, dp(8), 0)
            onItemClick = { v -> onDockClick(v) }
            onItemLongClick = { v -> (v.tag as? AppInfo)?.let { appMenu(it, v) } }
            onSwipeDown = { setDockHidden(true) }
        }
        dockWrap.addView(dock, FrameLayout.LayoutParams(WRAP, dp(70), Gravity.BOTTOM))

        var downY = 0f
        dockWrap.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (e.rawY - downY > dp(24)) setDockHidden(true)
            }
            true
        }
        root.addView(dockWrap, FrameLayout.LayoutParams(WRAP, dp(70), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun dockItem(tag: Any, content: View, dot: Boolean): LinearLayout = LinearLayout(this).apply {
        this.tag = tag
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER_HORIZONTAL
        addView(content, LinearLayout.LayoutParams(dp(50), dp(50)).apply { topMargin = dp(8) })
        addView(View(context).apply {
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(0xE6FFFFFF.toInt()) }
            visibility = if (dot) View.VISIBLE else View.INVISIBLE
        }, LinearLayout.LayoutParams(dp(4), dp(4)).apply { topMargin = dp(4) })
        layoutParams = LinearLayout.LayoutParams(dp(58), MATCH)
    }

    private fun specialIcon(res: Int, c1: Int, c2: Int) = FrameLayout(this).apply {
        background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(c1, c2)).apply { cornerRadius = dp(13).toFloat() }
        addView(iconView(res, Color.WHITE), FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER))
    }

    private fun dockSeparator() = View(this).apply {
        setBackgroundColor(0x40FFFFFF)
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(40)).apply { leftMargin = dp(6); rightMargin = dp(6) }
    }

    private fun refreshDock() {
        if (!::dock.isInitialized) return
        dock.removeAllViews()
        val width = (if (root.width > 0) root.width else resources.displayMetrics.widthPixels) - dp(40)
        val slots = max(2, (width - dp(16) - dp(58) * 2 - dp(26)) / dp(58))
        val pinnedKeys = prefs.pinned
        val pinned = byKeys(pinnedKeys)
        val recent = byKeys(prefs.recents).filter { it.key !in pinnedKeys && it.key in running }.take(3)

        dock.addView(dockItem("launchpad", specialIcon(R.drawable.ic_grid, 0xFF5E5CE6.toInt(), 0xFF0A84FF.toInt()), false))
        val pinShown = pinned.take(slots)
        pinShown.forEach { a ->
            dock.addView(dockItem(a, ImageView(this).apply { setImageBitmap(a.icon) }, a.key in running))
        }
        val recShown = recent.take(max(0, slots - pinShown.size))
        if (recShown.isNotEmpty()) {
            dock.addView(dockSeparator())
            recShown.forEach { a -> dock.addView(dockItem(a, ImageView(this).apply { setImageBitmap(a.icon) }, true)) }
        }
        dock.addView(dockSeparator())
        dock.addView(dockItem("cc", specialIcon(R.drawable.ic_settings, 0xFF48484A.toInt(), 0xFF2C2C2E.toInt()), false))
    }

    private fun onDockClick(v: View) {
        when (val t = v.tag) {
            "launchpad" -> toggleLaunchpad()
            "cc" -> toggleCc()
            is AppInfo -> { bounce(v); launch(t, v, false) }
        }
    }

    private fun bounce(v: View) {
        v.animate().cancel()
        v.animate().translationY(-dp(18).toFloat()).setDuration(160).setInterpolator(DecelerateInterpolator())
            .withEndAction {
                v.animate().translationY(0f).setDuration(260).setInterpolator(OvershootInterpolator(1.2f)).start()
            }.start()
    }

    private fun buildHandle() {
        handle = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Tampilkan dock"
        }
        handle.addView(View(this).apply { background = rounded(0xD9FFFFFF.toInt(), 3, Color.TRANSPARENT) },
            FrameLayout.LayoutParams(dp(64), dp(5), Gravity.CENTER))
        handle.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_UP) setDockHidden(false)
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
                    if (velocityY < -1200) { openLaunchpad(false); return true }
                    if (velocityY > 1500) { expandNotifications(); return true }
                }
                return false
            }
        })
        desktopList.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean { gd.onTouchEvent(e); return false }
        })
    }

    // ---------------- sizing ----------------

    private fun applySizes() {
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height
        if (w <= 0 || h <= 0) return
        val landscape = w > h

        val dockBottom = navBottom + dp(8)
        (dockWrap.layoutParams as FrameLayout.LayoutParams).let { it.bottomMargin = dockBottom; dockWrap.layoutParams = it }
        (handle.layoutParams as FrameLayout.LayoutParams).let { it.bottomMargin = navBottom; handle.layoutParams = it }
        val above = dockBottom + dp(70) + dp(14)

        // widgets
        val showClock = landscape || w >= dp(560)
        clockWidget.visibility = if (showClock && prefs.showClock) View.VISIBLE else View.GONE
        widgetRow.visibility = if (prefs.showClock) View.VISIBLE else View.GONE
        val count = if (clockWidget.visibility == View.VISIBLE) 3 else 2
        val gap = dp(14)
        val size = min(dp(if (landscape) 150 else 168), (w - dp(36) - gap * (count - 1)) / count)
        for (i in 0 until widgetRow.childCount) {
            val c = widgetRow.getChildAt(i)
            c.layoutParams = LinearLayout.LayoutParams(size, size).apply { if (i > 0) leftMargin = gap }
        }
        (widgetRow.layoutParams as LinearLayout.LayoutParams).let { it.topMargin = statusTop + dp(14); widgetRow.layoutParams = it }

        desktopList.setPadding(dp(10), dp(6), dp(10), above)
        (desktopList.layoutManager as GridLayoutManager).spanCount = max(4, min(8, (w - dp(20)) / dp(86)))

        // launchpad
        val col = launchpad.getChildAt(0)
        col.setPadding(0, statusTop, 0, 0)
        (search.parent as View).layoutParams = (search.parent as View).layoutParams.apply { width = min(dp(320), w - dp(48)) }
        padGrid.setPadding(dp(18), dp(4), dp(18), max(above, imeBottom + dp(12)))
        (padGrid.layoutManager as GridLayoutManager).spanCount = max(4, min(8, (w - dp(36)) / dp(90)))

        (cc.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dp(340), w - dp(24)); it.bottomMargin = above
            it.gravity = if (landscape) Gravity.BOTTOM or Gravity.END else Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            it.rightMargin = if (landscape) dp(16) else 0
            cc.layoutParams = it
        }
        refreshDock()
    }

    // ---------------- data ----------------

    private fun loadApps() {
        io.execute {
            val list = runCatching { AppRepository(this).load() }.getOrDefault(emptyList())
            main.post {
                if (isDestroyed) return@post
                apps = list
                appMap = list.associateBy { it.key }
                seedDefaults()
                refreshAll()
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
        var found = wanted.mapNotNull { p -> apps.firstOrNull { it.component.packageName == p }?.key }.distinct()
        if (found.isEmpty()) found = apps.take(5).map { it.key }
        prefs.pinned = found.take(5)
        prefs.desktop = found.take(8)
        prefs.seeded = true
    }

    private fun refreshAll() {
        filterPad()
        refreshDesktop()
        refreshDock()
    }

    private fun byKeys(keys: List<String>) = keys.mapNotNull { appMap[it] }

    private fun refreshDesktop() {
        val list = byKeys(prefs.desktop)
        desktopAdapter.items = list
        desktopHint.visibility = if (list.isEmpty() && apps.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun filterPad() {
        val q = search.text.toString().trim().lowercase()
        padAdapter.items = if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase().contains(q) || it.component.packageName.lowercase().contains(q)
        }
    }

    // ---------------- panels ----------------

    private fun setHomeBlur(on: Boolean) {
        if (Build.VERSION.SDK_INT >= 31) {
            homeLayer.setRenderEffect(if (on) RenderEffect.createBlurEffect(dp(18).toFloat(), dp(18).toFloat(), Shader.TileMode.CLAMP) else null)
        }
        homeLayer.animate().scaleX(if (on) 0.94f else 1f).scaleY(if (on) 0.94f else 1f).alpha(if (on) 0.6f else 1f)
            .setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
    }

    private fun openLaunchpad(focusSearch: Boolean) {
        if (dockWrap.visibility != View.VISIBLE) setDockHidden(false)
        hidePanel(cc); showScrim(false)
        if (launchpad.visibility != View.VISIBLE) {
            padGrid.scrollToPosition(0)
            launchpad.animate().cancel()
            launchpad.visibility = View.VISIBLE
            launchpad.alpha = 0f
            launchpad.scaleX = 1.08f; launchpad.scaleY = 1.08f
            launchpad.animate().alpha(1f).scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(DecelerateInterpolator(2.2f)).start()
            setHomeBlur(true)
        }
        if (focusSearch) {
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun closeLaunchpad() {
        if (launchpad.visibility != View.VISIBLE) return
        hideKeyboard()
        launchpad.animate().cancel()
        launchpad.animate().alpha(0f).scaleX(1.06f).scaleY(1.06f).setDuration(200)
            .withEndAction { launchpad.visibility = View.GONE; if (search.text.isNotEmpty()) search.setText("") }.start()
        setHomeBlur(false)
    }

    private fun toggleLaunchpad() {
        if (launchpad.visibility == View.VISIBLE) closeLaunchpad() else openLaunchpad(false)
    }

    private fun showPanel(v: View) {
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationY = dp(30).toFloat()
        v.scaleX = 0.9f; v.scaleY = 0.9f
        v.pivotY = v.height.toFloat()
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(300).setInterpolator(OvershootInterpolator(0.9f)).start()
        showScrim(true)
    }

    private fun hidePanel(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        v.animate().alpha(0f).translationY(dp(20).toFloat()).scaleX(0.94f).scaleY(0.94f)
            .setDuration(170).setInterpolator(DecelerateInterpolator()).withEndAction { v.visibility = View.GONE }.start()
    }

    private fun showScrim(on: Boolean) {
        scrim.animate().cancel()
        if (on) {
            scrim.visibility = View.VISIBLE
            scrim.animate().alpha(1f).setDuration(200).start()
        } else if (scrim.visibility == View.VISIBLE) {
            scrim.animate().alpha(0f).setDuration(160).withEndAction { scrim.visibility = View.GONE }.start()
        }
    }

    private fun toggleCc() {
        if (cc.visibility == View.VISIBLE) { closeAll(); return }
        closeLaunchpad()
        updateClock(); updateBattery()
        showPanel(cc)
    }

    private fun closeAll() {
        closeLaunchpad()
        hidePanel(cc)
        showScrim(false)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun setDockHidden(hidden: Boolean) {
        prefs.taskbarHidden = hidden
        dockWrap.animate().cancel()
        if (hidden) {
            closeAll()
            dockWrap.animate().translationY(dp(100).toFloat()).alpha(0f).setDuration(200)
                .withEndAction {
                    dockWrap.visibility = View.GONE
                    handle.visibility = View.VISIBLE
                    handle.alpha = 0f
                    handle.animate().alpha(1f).setDuration(150).start()
                }.start()
        } else {
            handle.visibility = View.GONE
            dockWrap.visibility = View.VISIBLE
            dockWrap.translationY = dp(100).toFloat()
            dockWrap.alpha = 0f
            dockWrap.animate().translationY(0f).alpha(1f).setDuration(320).setInterpolator(OvershootInterpolator(1f)).start()
        }
    }

    // ---------------- menus ----------------

    private fun appMenu(a: AppInfo, anchor: View) {
        val pinned = prefs.pinned
        val desk = prefs.desktop
        popup(anchor, listOf(
            "Buka" to { launch(a, anchor, false) },
            "Buka di jendela" to { launch(a, anchor, true) },
            (if (a.key in pinned) "Hapus dari Dock" else "Simpan di Dock") to { togglePin(a) },
            (if (a.key in desk) "Hapus dari Layar Utama" else "Tambah ke Layar Utama") to { toggleDesktop(a) },
            "Info aplikasi" to {
                openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.component.packageName, null)))
            },
            "Uninstall" to {
                openIntent(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.component.packageName, null)))
            },
        ))
    }

    private fun homeMenu(x: Int, y: Int) {
        popupAt(x, y, 0, listOf(
            "Ganti wallpaper" to { pickWallpaper() },
            (if (prefs.showClock) "Sembunyikan widget" else "Tampilkan widget") to {
                prefs.showClock = !prefs.showClock; applySizes()
            },
            "Urutkan Layar Utama A–Z" to {
                prefs.desktop = byKeys(prefs.desktop).sortedBy { it.label.lowercase() }.map { it.key }
                refreshDesktop()
            },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
            "Pengaturan" to { openSettings(Settings.ACTION_SETTINGS) },
        ))
    }

    private fun popup(anchor: View, items: List<Pair<String, () -> Unit>>) {
        val loc = IntArray(2)
        anchor.getLocationInWindow(loc)
        popupAt(loc[0], loc[1], anchor.height, items)
    }

    private fun popupAt(x: Int, y: Int, anchorH: Int, items: List<Pair<String, () -> Unit>>) {
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xF22C2C32.toInt(), 16, GLASS_STROKE)
            setPadding(dp(5), dp(5), dp(5), dp(5))
        }
        val pw = PopupWindow(box, WRAP, WRAP, true).apply {
            elevation = dp(18).toFloat()
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            animationStyle = android.R.style.Animation_Dialog
        }
        items.forEachIndexed { i, (label, action) ->
            if (i == 2 || i == items.size - 2 && items.size > 4) {
                box.addView(View(this).apply { setBackgroundColor(0x1FFFFFFF) },
                    LinearLayout.LayoutParams(MATCH, dp(1)).apply { setMargins(dp(10), dp(4), dp(10), dp(4)) })
            }
            box.addView(text(14f, if (label == "Uninstall") 0xFFFF6961.toInt() else Ui.TEXT).apply {
                text = label
                minWidth = dp(200)
                setPadding(dp(14), dp(11), dp(20), dp(11))
                background = ripple(Color.TRANSPARENT, 10)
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
        refreshDock()
    }

    private fun toggleDesktop(a: AppInfo) {
        val list = prefs.desktop.toMutableList()
        if (!list.remove(a.key)) list.add(a.key)
        prefs.desktop = list
        refreshDesktop()
    }

    // ---------------- launching ----------------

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
            AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
                .setTitle("Mode jendela belum aktif")
                .setMessage("Buka Opsi pengembang, aktifkan \"Aktifkan jendela bentuk bebas\" dan \"Paksa aktivitas dapat diubah ukurannya\", lalu restart HP.")
                .setPositiveButton("Buka Opsi pengembang") { _, _ -> openSettings(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS) }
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
            val ok = runCatching {
                ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType).invoke(opts, 5)
            }.isSuccess
            if (!ok) toast("ROM menolak mode jendela paksa, mencoba dengan ukuran jendela")
            // Restart the task so an already-running fullscreen task can be re-created as a window
            intent.addFlags(Intent.FLAG_ACTIVITY_MULTIPLE_TASK)
        }
        try {
            startActivity(intent, opts.toBundle())
            prefs.addRecent(a.key)
            running.add(a.key)
            closeAll()
            root.postDelayed({ refreshDock() }, 450)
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
        if (!ok) toast("Tarik status bar ke bawah untuk notifikasi")
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---------------- clock / battery ----------------

    private fun updateClock() {
        if (!::wClock.isInitialized) return
        val now = Date()
        val loc = Locale.getDefault()
        val is24 = android.text.format.DateFormat.is24HourFormat(this)
        wClock.text = SimpleDateFormat(if (is24) "HH:mm" else "h:mm", loc).format(now)
        wClockDate.text = SimpleDateFormat("EEE, d MMM", loc).format(now)
        calDay.text = SimpleDateFormat("EEEE", loc).format(now).uppercase(loc)
        calNum.text = SimpleDateFormat("d", loc).format(now)
        calMonth.text = SimpleDateFormat("MMMM yyyy", loc).format(now)
    }

    private fun updateBattery() {
        if (!::ring.isInitialized) return
        ring.level = batteryLevel
        ring.charging = charging
        ringLabel.text = if (charging) "Mengisi daya" else "Baterai"
        ccBattery.text = if (batteryLevel >= 0) "Baterai $batteryLevel%" + (if (charging) " · mengisi daya" else "") else ""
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
