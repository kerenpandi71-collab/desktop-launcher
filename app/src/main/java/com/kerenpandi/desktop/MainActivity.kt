package com.kerenpandi.desktop

import android.app.Activity
import android.app.ActivityOptions
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Rect
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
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
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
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

    private lateinit var prefs: Prefs
    private val io = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private var apps: List<AppInfo> = emptyList()
    private var appMap: Map<String, AppInfo> = emptyMap()
    private val running = linkedSetOf<String>()

    private lateinit var root: FrameLayout
    private lateinit var clockCard: LinearLayout
    private lateinit var bigClock: TextView
    private lateinit var bigDate: TextView
    private lateinit var desktopList: RecyclerView
    private lateinit var desktopHint: TextView
    private lateinit var scrim: View
    private lateinit var startMenu: LinearLayout
    private lateinit var search: EditText
    private lateinit var menuGrid: RecyclerView
    private lateinit var qsPanel: LinearLayout
    private lateinit var qsTime: TextView
    private lateinit var qsDate: TextView
    private lateinit var qsBattery: TextView
    private lateinit var taskbar: LinearLayout
    private lateinit var dockList: RecyclerView
    private lateinit var trayClock: TextView
    private lateinit var trayBattery: TextView
    private lateinit var handle: FrameLayout

    private lateinit var desktopAdapter: AppAdapter
    private lateinit var dockAdapter: AppAdapter
    private lateinit var menuAdapter: AppAdapter

    private var navBottom = 0
    private var statusTop = 0
    private var imeBottom = 0
    private var lastW = 0
    private var lastH = 0
    private var batteryLevel = -1
    private var charging = false

    // ---------- lifecycle ----------

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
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
        applyClockVisibility()
        if (prefs.taskbarHidden) {
            taskbar.visibility = View.GONE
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
        closePanels()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        closePanels()
    }

    override fun onDestroy() {
        runCatching { unregisterReceiver(timeReceiver) }
        runCatching { unregisterReceiver(batteryReceiver) }
        runCatching { unregisterReceiver(pkgReceiver) }
        io.shutdownNow()
        super.onDestroy()
    }

    // ---------- UI building ----------

    private fun text(size: Float, color: Int) = TextView(this).apply {
        textSize = size
        setTextColor(color)
        includeFontPadding = false
    }

    private fun iconView(res: Int, tint: Int = Ui.TEXT) = ImageView(this).apply {
        setImageResource(res)
        imageTintList = ColorStateList.valueOf(tint)
    }

    private fun iconButton(res: Int, desc: String, size: Int = 44, onClick: (View) -> Unit) = FrameLayout(this).apply {
        contentDescription = desc
        background = ripple(Color.TRANSPARENT, 14)
        addView(iconView(res), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
        setOnClickListener { onClick(it) }
        layoutParams = LinearLayout.LayoutParams(dp(size), dp(size))
    }

    private fun divider() = View(this).apply {
        setBackgroundColor(0x26FFFFFF)
        layoutParams = LinearLayout.LayoutParams(dp(1), dp(28)).apply { leftMargin = dp(6); rightMargin = dp(6) }
    }

    private fun buildUi() {
        root = FrameLayout(this)

        val column = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        clockCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = ripple(0x59000000, 26, 0x1FFFFFFF)
            setPadding(dp(22), dp(16), dp(28), dp(18))
            setOnClickListener { openCalendar() }
        }
        bigClock = text(46f, Ui.TEXT).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        bigDate = text(14f, Ui.TEXT2)
        clockCard.addView(bigClock)
        clockCard.addView(bigDate, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
        column.addView(clockCard, LinearLayout.LayoutParams(WRAP, WRAP).apply { setMargins(dp(20), dp(24), dp(20), dp(8)) })

        desktopAdapter = AppAdapter(AppAdapter.DESK, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        desktopList = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 4)
            adapter = desktopAdapter
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        column.addView(desktopList, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(column, FrameLayout.LayoutParams(MATCH, MATCH))

        desktopHint = text(13f, Ui.TEXT).apply {
            text = "Tahan ikon di menu Start lalu pilih \"Tambah ke desktop\""
            gravity = Gravity.CENTER
            background = rounded(0x66000000, 18, 0x1FFFFFFF)
            setPadding(dp(18), dp(12), dp(18), dp(12))
            visibility = View.GONE
        }
        root.addView(desktopHint, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
        setupDesktopGestures()

        scrim = View(this).apply {
            setBackgroundColor(0x40000000)
            alpha = 0f
            visibility = View.GONE
            setOnClickListener { closePanels() }
        }
        root.addView(scrim, FrameLayout.LayoutParams(MATCH, MATCH))

        buildStartMenu()
        buildQs()
        buildTaskbar()
        buildHandle()
    }

    private fun buildStartMenu() {
        startMenu = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.SURFACE, 28)
            setPadding(dp(18), dp(16), dp(18), dp(10))
            elevation = dp(24).toFloat()
            visibility = View.GONE
            isClickable = true
        }
        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(text(20f, Ui.TEXT).apply { text = "Aplikasi"; typeface = Typeface.DEFAULT_BOLD }, LinearLayout.LayoutParams(0, WRAP, 1f))
        header.addView(iconButton(R.drawable.ic_image, "Wallpaper") { pickWallpaper() })
        header.addView(iconButton(R.drawable.ic_settings, "Pengaturan") { openSettings(Settings.ACTION_SETTINGS) })
        startMenu.addView(header)

        search = EditText(this).apply {
            hint = "Cari aplikasi"
            setHintTextColor(Ui.TEXT2)
            setTextColor(Ui.TEXT)
            textSize = 15f
            setSingleLine(true)
            background = rounded(Ui.SURFACE2, 18)
            setPadding(dp(46), 0, dp(16), 0)
            imeOptions = EditorInfo.IME_ACTION_GO
            setOnEditorActionListener { _, _, _ ->
                menuAdapter.items.firstOrNull()?.let { launch(it, null, false) }
                true
            }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) {}
                override fun afterTextChanged(s: Editable?) { filterMenu() }
            })
        }
        val searchBox = FrameLayout(this)
        searchBox.addView(search, FrameLayout.LayoutParams(MATCH, dp(48)))
        searchBox.addView(iconView(R.drawable.ic_search, Ui.TEXT2), FrameLayout.LayoutParams(dp(19), dp(19), Gravity.START or Gravity.CENTER_VERTICAL).apply { leftMargin = dp(16) })
        startMenu.addView(searchBox, LinearLayout.LayoutParams(MATCH, dp(48)).apply { topMargin = dp(12); bottomMargin = dp(8) })

        menuAdapter = AppAdapter(AppAdapter.GRID, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        menuGrid = RecyclerView(this).apply {
            layoutManager = GridLayoutManager(this@MainActivity, 5)
            adapter = menuAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalFadingEdgeEnabled = true
            setFadingEdgeLength(dp(24))
        }
        startMenu.addView(menuGrid, LinearLayout.LayoutParams(MATCH, 0, 1f))
        root.addView(startMenu, FrameLayout.LayoutParams(dp(560), dp(520), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private class Tile(val icon: Int, val label: String, val action: () -> Unit)

    private fun buildQs() {
        qsPanel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(Ui.SURFACE, 28)
            setPadding(dp(16), dp(18), dp(16), dp(14))
            elevation = dp(24).toFloat()
            visibility = View.GONE
            isClickable = true
        }
        val head = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(6), 0, dp(6), dp(12)) }
        val times = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        qsTime = text(30f, Ui.TEXT).apply { typeface = Typeface.create("sans-serif-light", Typeface.NORMAL) }
        qsDate = text(13f, Ui.TEXT2)
        times.addView(qsTime)
        times.addView(qsDate, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6) })
        head.addView(times, LinearLayout.LayoutParams(0, WRAP, 1f))
        qsBattery = text(13f, Ui.TEXT).apply {
            background = rounded(Ui.SURFACE2, 14)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        head.addView(qsBattery)
        qsPanel.addView(head)

        val tiles = listOf(
            Tile(R.drawable.ic_wifi, "Internet") { openPanel("android.settings.panel.action.INTERNET_CONNECTIVITY", Settings.ACTION_WIFI_SETTINGS) },
            Tile(R.drawable.ic_bluetooth, "Bluetooth") { openSettings(Settings.ACTION_BLUETOOTH_SETTINGS) },
            Tile(R.drawable.ic_volume, "Volume") { openPanel("android.settings.panel.action.VOLUME", Settings.ACTION_SOUND_SETTINGS) },
            Tile(R.drawable.ic_sun, "Tampilan") { openSettings(Settings.ACTION_DISPLAY_SETTINGS) },
            Tile(R.drawable.ic_bell, "Notifikasi") { expandNotifications() },
            Tile(R.drawable.ic_image, "Wallpaper") { pickWallpaper() },
            Tile(R.drawable.ic_battery, "Baterai") { openSettings(Intent.ACTION_POWER_USAGE_SUMMARY) },
            Tile(R.drawable.ic_settings, "Pengaturan") { openSettings(Settings.ACTION_SETTINGS) },
            Tile(R.drawable.ic_grid, "Launcher") { openSettings(Settings.ACTION_HOME_SETTINGS) },
        )
        tiles.chunked(3).forEach { rowTiles ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            rowTiles.forEach { t ->
                val tile = LinearLayout(this).apply {
                    orientation = LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    background = ripple(Ui.SURFACE2, 20)
                    setPadding(dp(6), dp(14), dp(6), dp(12))
                    setOnClickListener { closePanels(); t.action() }
                }
                tile.addView(iconView(t.icon), LinearLayout.LayoutParams(dp(22), dp(22)))
                tile.addView(text(12f, Ui.TEXT).apply { text = t.label; gravity = Gravity.CENTER; maxLines = 1 },
                    LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8) })
                row.addView(tile, LinearLayout.LayoutParams(0, WRAP, 1f).apply { setMargins(dp(4), dp(4), dp(4), dp(4)) })
            }
            qsPanel.addView(row)
        }
        root.addView(qsPanel, FrameLayout.LayoutParams(dp(340), WRAP, Gravity.BOTTOM or Gravity.END))
    }

    private fun buildTaskbar() {
        taskbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(Ui.SURFACE, 22)
            setPadding(dp(8), 0, dp(6), 0)
            elevation = dp(16).toFloat()
        }
        val start = FrameLayout(this).apply {
            contentDescription = "Start"
            background = ripple(Ui.ACCENT, 14)
            addView(iconView(R.drawable.ic_grid, Color.WHITE), FrameLayout.LayoutParams(dp(21), dp(21), Gravity.CENTER))
            setOnClickListener { toggleStart() }
        }
        taskbar.addView(start, LinearLayout.LayoutParams(dp(44), dp(44)))
        taskbar.addView(iconButton(R.drawable.ic_search, "Cari") { openStart(true) }.apply {
            (layoutParams as LinearLayout.LayoutParams).leftMargin = dp(4)
        })
        taskbar.addView(divider())

        dockAdapter = AppAdapter(AppAdapter.DOCK, { a, v -> launch(a, v, false) }, { a, v -> appMenu(a, v) })
        dockList = RecyclerView(this).apply {
            layoutManager = LinearLayoutManager(this@MainActivity, LinearLayoutManager.HORIZONTAL, false)
            adapter = dockAdapter
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        taskbar.addView(dockList, LinearLayout.LayoutParams(WRAP, dp(52)))
        taskbar.addView(divider())

        val tray = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = ripple(Color.TRANSPARENT, 14)
            setPadding(dp(10), 0, dp(10), 0)
            setOnClickListener { toggleQs() }
        }
        tray.addView(iconView(R.drawable.ic_wifi, Ui.TEXT2), LinearLayout.LayoutParams(dp(16), dp(16)))
        trayBattery = text(12f, Ui.TEXT2)
        tray.addView(trayBattery, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(8) })
        trayClock = text(13f, Ui.TEXT).apply { typeface = Typeface.DEFAULT_BOLD }
        tray.addView(trayClock, LinearLayout.LayoutParams(WRAP, WRAP).apply { leftMargin = dp(10) })
        taskbar.addView(tray, LinearLayout.LayoutParams(WRAP, dp(44)))
        taskbar.addView(iconButton(R.drawable.ic_chevron_down, "Sembunyikan taskbar", 34) { setTaskbarHidden(true) })

        var downY = 0f
        taskbar.setOnTouchListener { _, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (e.rawY - downY > dp(24)) setTaskbarHidden(true)
            }
            true
        }
        root.addView(taskbar, FrameLayout.LayoutParams(WRAP, dp(60), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun buildHandle() {
        handle = FrameLayout(this).apply {
            visibility = View.GONE
            contentDescription = "Tampilkan taskbar"
        }
        handle.addView(View(this).apply { background = rounded(0xD9FFFFFF.toInt(), 3, Color.TRANSPARENT); elevation = dp(4).toFloat() },
            FrameLayout.LayoutParams(dp(72), dp(6), Gravity.CENTER))
        handle.setOnClickListener { setTaskbarHidden(false) }
        var downY = 0f
        handle.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> downY = e.rawY
                MotionEvent.ACTION_UP -> if (downY - e.rawY > dp(8)) setTaskbarHidden(false) else v.performClick()
            }
            true
        }
        root.addView(handle, FrameLayout.LayoutParams(dp(160), dp(30), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL))
    }

    private fun setupDesktopGestures() {
        val gd = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean {
                if (desktopList.findChildViewUnder(e.x, e.y) == null) closePanels()
                return false
            }
            override fun onLongPress(e: MotionEvent) {
                if (desktopList.findChildViewUnder(e.x, e.y) == null) {
                    val loc = IntArray(2)
                    desktopList.getLocationInWindow(loc)
                    desktopMenu(loc[0] + e.x.toInt(), loc[1] + e.y.toInt())
                }
            }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, velocityX: Float, velocityY: Float): Boolean {
                if (velocityY < -1200 && abs(velocityY) > abs(velocityX)) { openStart(false); return true }
                return false
            }
        })
        desktopList.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {
            override fun onInterceptTouchEvent(rv: RecyclerView, e: MotionEvent): Boolean {
                gd.onTouchEvent(e)
                return false
            }
        })
    }

    // ---------- sizing ----------

    private fun applySizes() {
        val w = root.width - root.paddingLeft - root.paddingRight
        val h = root.height
        if (w <= 0 || h <= 0) return

        val tbBottom = navBottom + dp(10)
        (taskbar.layoutParams as FrameLayout.LayoutParams).let { it.bottomMargin = tbBottom; taskbar.layoutParams = it }
        (handle.layoutParams as FrameLayout.LayoutParams).let { it.bottomMargin = navBottom; handle.layoutParams = it }

        val above = tbBottom + dp(60) + dp(12)
        val menuBottom = max(above, imeBottom + dp(12))
        val menuW = min(dp(640), w - dp(24))
        val menuH = max(dp(240), min(dp(600), h - menuBottom - statusTop - dp(12)))
        (startMenu.layoutParams as FrameLayout.LayoutParams).let {
            it.width = menuW; it.height = menuH; it.bottomMargin = menuBottom
            startMenu.layoutParams = it
        }
        (menuGrid.layoutManager as GridLayoutManager).spanCount = max(3, (menuW - dp(36)) / dp(86))

        (qsPanel.layoutParams as FrameLayout.LayoutParams).let {
            it.width = min(dp(360), w - dp(24)); it.bottomMargin = above; it.rightMargin = dp(12)
            qsPanel.layoutParams = it
        }

        (clockCard.layoutParams as LinearLayout.LayoutParams).let { it.topMargin = statusTop + dp(16); clockCard.layoutParams = it }
        desktopList.setPadding(dp(12), 0, dp(12), above)
        (desktopList.layoutManager as GridLayoutManager).spanCount = max(4, (w - dp(24)) / dp(92))
        refreshDock()
    }

    // ---------- data ----------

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
        filterMenu()
        refreshDesktop()
        refreshDock()
    }

    private fun byKeys(keys: List<String>) = keys.mapNotNull { appMap[it] }

    private fun refreshDesktop() {
        val list = byKeys(prefs.desktop)
        desktopAdapter.items = list
        desktopHint.visibility = if (list.isEmpty() && apps.isNotEmpty()) View.VISIBLE else View.GONE
    }

    private fun refreshDock() {
        if (!::dockAdapter.isInitialized) return
        val pinnedKeys = prefs.pinned
        val pinned = byKeys(pinnedKeys)
        val recent = byKeys(prefs.recents).filter { it.key !in pinnedKeys }.take(4)
        val width = if (root.width > 0) root.width else resources.displayMetrics.widthPixels
        val maxItems = max(2, (width - dp(270)) / dp(50))
        dockAdapter.running = running.toSet()
        dockAdapter.items = (pinned + recent).take(maxItems)
    }

    private fun filterMenu() {
        val q = search.text.toString().trim().lowercase()
        menuAdapter.items = if (q.isEmpty()) apps else apps.filter {
            it.label.lowercase().contains(q) || it.component.packageName.lowercase().contains(q)
        }
    }

    // ---------- panels ----------

    private fun showPanel(v: View) {
        v.animate().cancel()
        v.visibility = View.VISIBLE
        v.alpha = 0f
        v.translationY = dp(24).toFloat()
        v.scaleX = 0.97f; v.scaleY = 0.97f
        v.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
            .setDuration(240).setInterpolator(DecelerateInterpolator(2f)).start()
        showScrim(true)
    }

    private fun hidePanel(v: View) {
        if (v.visibility != View.VISIBLE) return
        v.animate().cancel()
        v.animate().alpha(0f).translationY(dp(16).toFloat()).scaleX(0.98f).scaleY(0.98f)
            .setDuration(160).setInterpolator(DecelerateInterpolator()).withEndAction { v.visibility = View.GONE }.start()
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

    private fun openStart(focusSearch: Boolean) {
        if (taskbar.visibility != View.VISIBLE) setTaskbarHidden(false)
        hidePanel(qsPanel)
        if (startMenu.visibility != View.VISIBLE) {
            menuGrid.scrollToPosition(0)
            showPanel(startMenu)
        }
        if (focusSearch) {
            search.requestFocus()
            search.post { getSystemService(InputMethodManager::class.java)?.showSoftInput(search, InputMethodManager.SHOW_IMPLICIT) }
        }
    }

    private fun toggleStart() {
        if (startMenu.visibility == View.VISIBLE) closePanels() else openStart(false)
    }

    private fun toggleQs() {
        if (qsPanel.visibility == View.VISIBLE) { closePanels(); return }
        hideKeyboard()
        hidePanel(startMenu)
        updateClock()
        showPanel(qsPanel)
    }

    private fun closePanels() {
        hideKeyboard()
        if (search.text.isNotEmpty()) search.setText("")
        hidePanel(startMenu)
        hidePanel(qsPanel)
        showScrim(false)
    }

    private fun hideKeyboard() {
        getSystemService(InputMethodManager::class.java)?.hideSoftInputFromWindow(search.windowToken, 0)
        search.clearFocus()
    }

    private fun setTaskbarHidden(hidden: Boolean) {
        prefs.taskbarHidden = hidden
        taskbar.animate().cancel()
        if (hidden) {
            closePanels()
            taskbar.animate().translationY(dp(90).toFloat()).alpha(0f).setDuration(200)
                .withEndAction { taskbar.visibility = View.GONE; handle.visibility = View.VISIBLE; handle.alpha = 0f; handle.animate().alpha(1f).setDuration(150).start() }
                .start()
        } else {
            handle.visibility = View.GONE
            taskbar.visibility = View.VISIBLE
            taskbar.translationY = dp(90).toFloat()
            taskbar.alpha = 0f
            taskbar.animate().translationY(0f).alpha(1f).setDuration(260).setInterpolator(DecelerateInterpolator(2f)).start()
        }
    }

    // ---------- menus ----------

    private fun appMenu(a: AppInfo, anchor: View) {
        val pinned = prefs.pinned
        val desk = prefs.desktop
        popup(anchor, listOf(
            "Buka" to { launch(a, anchor, false) },
            "Buka di jendela" to { launch(a, anchor, true) },
            (if (a.key in pinned) "Lepas dari taskbar" else "Sematkan ke taskbar") to { togglePin(a) },
            (if (a.key in desk) "Hapus dari desktop" else "Tambah ke desktop") to { toggleDesktop(a) },
            "Info aplikasi" to {
                openIntent(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", a.component.packageName, null)))
            },
            "Uninstall" to {
                openIntent(Intent(Intent.ACTION_DELETE, Uri.fromParts("package", a.component.packageName, null)))
            },
        ))
    }

    private fun desktopMenu(x: Int, y: Int) {
        popupAt(x, y, 0, listOf(
            "Ganti wallpaper" to { pickWallpaper() },
            (if (prefs.showClock) "Sembunyikan jam" else "Tampilkan jam") to {
                prefs.showClock = !prefs.showClock; applyClockVisibility()
            },
            "Urutkan desktop A–Z" to {
                prefs.desktop = byKeys(prefs.desktop).sortedBy { it.label.lowercase() }.map { it.key }
                refreshDesktop()
            },
            "Jadikan launcher default" to { openSettings(Settings.ACTION_HOME_SETTINGS) },
            "Pengaturan HP" to { openSettings(Settings.ACTION_SETTINGS) },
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
            background = rounded(Ui.SURFACE2, 18)
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }
        val pw = PopupWindow(box, WRAP, WRAP, true).apply {
            elevation = dp(16).toFloat()
            setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
            isOutsideTouchable = true
            animationStyle = android.R.style.Animation_Dialog
        }
        items.forEach { (label, action) ->
            box.addView(text(14f, Ui.TEXT).apply {
                text = label
                minWidth = dp(190)
                setPadding(dp(14), dp(12), dp(20), dp(12))
                background = ripple(Color.TRANSPARENT, 12)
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

    // ---------- launching ----------

    @Suppress("DEPRECATION")
    private fun currentDisplayId(): Int =
        if (Build.VERSION.SDK_INT >= 30) display?.displayId ?: 0
        else windowManager.defaultDisplay.displayId

    private fun launch(a: AppInfo, v: View?, windowed: Boolean) {
        val intent = Intent(Intent.ACTION_MAIN)
            .addCategory(Intent.CATEGORY_LAUNCHER)
            .setComponent(a.component)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        val opts = if (v != null && v.width > 0) ActivityOptions.makeScaleUpAnimation(v, 0, 0, v.width, v.height)
        else ActivityOptions.makeBasic()
        opts.setLaunchDisplayId(currentDisplayId())
        if (windowed) {
            val w = max(root.width, dp(360))
            val h = max(root.height, dp(480))
            opts.setLaunchBounds(Rect(w / 10, h / 10, w * 9 / 10, h * 3 / 4))
            runCatching {
                ActivityOptions::class.java.getMethod("setLaunchWindowingMode", Int::class.javaPrimitiveType).invoke(opts, 5)
            }
            val ff = runCatching { Settings.Global.getInt(contentResolver, "enable_freeform_support", 0) }.getOrDefault(0)
            if (ff == 0 && !prefs.freeformHint) {
                prefs.freeformHint = true
                toast("Aktifkan \"Aktifkan jendela bentuk bebas\" di Opsi pengembang agar mode jendela berfungsi")
            }
        }
        try {
            startActivity(intent, opts.toBundle())
            prefs.addRecent(a.key)
            running.add(a.key)
            closePanels()
            root.postDelayed({ refreshDock() }, 350)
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
        closePanels()
        openIntent(Intent.createChooser(Intent(Intent.ACTION_SET_WALLPAPER), "Pilih wallpaper"))
    }

    private fun expandNotifications() {
        val ok = runCatching {
            val sbm = getSystemService("statusbar")
            sbm!!.javaClass.getMethod("expandNotificationsPanel").invoke(sbm)
        }.isSuccess
        if (!ok) toast("Tarik status bar ke bawah untuk melihat notifikasi")
    }

    private fun toast(msg: String) = Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()

    // ---------- clock / battery ----------

    private fun applyClockVisibility() {
        clockCard.visibility = if (prefs.showClock) View.VISIBLE else View.GONE
    }

    private fun updateClock() {
        if (!::trayClock.isInitialized) return
        val now = Date()
        val is24 = android.text.format.DateFormat.is24HourFormat(this)
        val time = SimpleDateFormat(if (is24) "HH:mm" else "h:mm", Locale.getDefault()).format(now)
        val date = SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now)
        bigClock.text = time
        bigDate.text = date
        trayClock.text = time
        qsTime.text = time
        qsDate.text = date
    }

    private fun updateBattery() {
        if (batteryLevel < 0) return
        val txt = "$batteryLevel%" + if (charging) " ⚡" else ""
        trayBattery.text = txt
        qsBattery.text = "Baterai $txt"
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
