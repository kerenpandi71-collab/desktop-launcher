package com.kerenpandi.desktop.ios

import com.example.liquidglass.*
import com.kerenpandi.desktop.R

import android.app.ActivityOptions
import android.app.NotificationManager
import android.app.WallpaperManager
import android.app.role.RoleManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Rect
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.UserHandle
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.InputMethodManager
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import android.content.ContextWrapper
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.recyclerview.widget.RecyclerView
import androidx.viewpager2.widget.ViewPager2
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

/**
 * Portrait mode of Desktop Launcher — iPhone-style Home ("Springboard").
 * Hosted inside [com.kerenpandi.desktop.MainActivity]; the landscape desktop stays untouched.
 *
 * Today View · Home Screen pages · App Library, Liquid Glass dock + search pill,
 * Haptic Touch menus, jiggle mode with drag & drop, Spotlight and Control Center.
 */
class IosLauncher(val activity: ComponentActivity) : ContextWrapper(activity), AppIconView.Listener {

    internal val worker = Executors.newSingleThreadExecutor()
    internal val main = Handler(Looper.getMainLooper())
    private lateinit var store: SpringboardStore
    internal var lite = false

    internal var allApps: List<SpringboardApp> = emptyList()
    private var appsByKey: Map<String, SpringboardApp> = emptyMap()
    private val homeOrder = mutableListOf<String>()
    private val dockKeys = mutableListOf<String>()
    private val hidden = mutableSetOf<String>()

    internal var statusInset = 0
    internal var navInset = 0
    internal var imeInset = 0
    internal var blurredWallpaper: Bitmap? = null
    internal var torchOn = false

    private var columns = 4
    private var rows = 6
    private val pageSize get() = columns * rows
    private var iconPx = 0

    private lateinit var root: SpringboardRoot
    private lateinit var wallpaperView: ImageView
    private lateinit var blurView: ImageView
    private lateinit var backdrop: FrameLayout
    private lateinit var pager: ViewPager2
    private lateinit var indicator: FrameLayout
    private lateinit var searchPill: LiquidGlassView
    private lateinit var dots: LinearLayout
    private lateinit var dockGlass: LiquidGlassView
    private lateinit var dockRow: LinearLayout
    private lateinit var doneButton: TextView
    private lateinit var overlayLayer: FrameLayout
    private lateinit var adapter: PagesAdapter
    private lateinit var library: AppLibraryView
    private lateinit var today: TodayView
    private lateinit var iconFactory: SpringboardIconFactory

    private val jiggle = JiggleController()
    internal var editMode = false
    private var overlay: SbOverlayBase? = null
    private var resumed = false
    private var firstLayoutDone = false
    private var lastHomePageCount = -1
    private var maxRootHeight = 0

    // Drag & drop state
    private var dragKey: String? = null
    private var dragFloat: ImageView? = null
    private var dragOffsetX = 0f
    private var dragOffsetY = 0f
    private var edgeDir = 0
    private var edgeRunnable: Runnable? = null
    private val tmpLoc = IntArray(2)

    private val reloadRunnable = Runnable { loadApps() }
    private val dotsHideRunnable = Runnable { showDots(false) }

    private val packageCallback = object : LauncherApps.Callback() {
        override fun onPackageRemoved(packageName: String?, user: UserHandle?) = scheduleReload()
        override fun onPackageAdded(packageName: String?, user: UserHandle?) = scheduleReload()
        override fun onPackageChanged(packageName: String?, user: UserHandle?) = scheduleReload()
        override fun onPackagesAvailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = scheduleReload()
        override fun onPackagesUnavailable(packageNames: Array<out String>?, user: UserHandle?, replacing: Boolean) = scheduleReload()
    }

    private val torchCallback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchOn = enabled
            (overlay as? ControlCenterOverlay)?.refreshStates()
        }
    }

    private val wallpaperPicker = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            runCatching { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) }
            store.wallpaperUri = uri.toString()
            loadWallpaper()
        }
    }

    private val homeRoleRequest = activity.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { }

    // ───────────────────────────── lifecycle ─────────────────────────────

    private var started = false
    private var active = false
    private var wallpaperReady = false
    private var savedStatusContrast = true
    private var savedNavContrast = true

    val isStarted get() = started

    /** Builds the Springboard the first time portrait is shown and returns its root view. */
    fun start(): View {
        if (started) return root
        started = true
        store = SpringboardStore(this)
        lite = store.reduceGlass ?: SpringboardPerf.isLowEnd(this)
        iconPx = dp(60f)
        iconFactory = SpringboardIconFactory(iconPx)

        buildScreen()
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = if (Build.VERSION.SDK_INT >= 30) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
            val changed = bars.top != statusInset || bars.bottom != navInset
            statusInset = bars.top
            navInset = bars.bottom
            if (ime != imeInset) {
                imeInset = ime
                overlay?.onImeInset(ime)
                library.onImeChanged()
            }
            if (changed) applyInsets()
            insets
        }


        runCatching { getSystemService(LauncherApps::class.java)?.registerCallback(packageCallback, main) }
        runCatching { (getSystemService(Context.CAMERA_SERVICE) as CameraManager).registerTorchCallback(torchCallback, main) }
        loadWallpaper()
        loadApps()
        return root
    }

    /** Portrait became visible: take over the window styling the Springboard needs. */
    fun onEnter(isResumed: Boolean) {
        if (!started) return
        active = true
        val window = activity.window
        if (Build.VERSION.SDK_INT >= 29) {
            savedStatusContrast = window.isStatusBarContrastEnforced
            savedNavContrast = window.isNavigationBarContrastEnforced
            window.isStatusBarContrastEnforced = false
            window.isNavigationBarContrastEnforced = false
        }
        WindowInsetsControllerCompat(window, window.decorView).apply {
            isAppearanceLightStatusBars = false
            isAppearanceLightNavigationBars = false
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        if (wallpaperReady) window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
        ViewCompat.requestApplyInsets(root)
        if (isResumed) onResume()
    }

    /** Back to landscape desktop: restore the window exactly as the desktop expects it. */
    fun onExit() {
        if (!started) return
        active = false
        resumed = false
        runCatching { overlay?.dismiss(true) }
        if (editMode) exitEditMode()
        val window = activity.window
        if (Build.VERSION.SDK_INT >= 29) {
            window.isStatusBarContrastEnforced = savedStatusContrast
            window.isNavigationBarContrastEnforced = savedNavContrast
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
    }

    fun onResume() {
        if (!started || !active) return
        resumed = true
        if (::today.isInitialized) today.refresh()
    }

    fun onPause() {
        resumed = false
    }

    /** Back never finishes a Home screen. */
    fun handleBack() {
        if (!started) return
        when {
            overlay != null -> overlay?.onBack()
            library.handleBack() -> Unit
            editMode -> exitEditMode()
            pager.currentItem != 1 -> pager.setCurrentItem(1, true)
        }
    }

    fun onNewIntent(intent: Intent) {
        if (!started) return
        if (intent.action == Intent.ACTION_MAIN && intent.hasCategory(Intent.CATEGORY_HOME)) {
            val visible = resumed
            when {
                overlay != null -> overlay?.dismiss(!visible)
                editMode -> exitEditMode()
                library.handleBack() -> Unit
                visible && pager.currentItem != 1 -> pager.setCurrentItem(1, true)
            }
        }
    }

    fun destroy() {
        if (!started) { worker.shutdownNow(); return }
        runCatching { getSystemService(LauncherApps::class.java)?.unregisterCallback(packageCallback) }
        runCatching { (getSystemService(Context.CAMERA_SERVICE) as CameraManager).unregisterTorchCallback(torchCallback) }
        jiggle.stop()
        worker.shutdownNow()
    }

    // ───────────────────────────── layout ─────────────────────────────

    private fun buildScreen() {
        root = SpringboardRoot(this)

        backdrop = FrameLayout(this)
        wallpaperView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            setBackgroundColor(Color.BLACK)
        }
        blurView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            alpha = 0f
        }
        backdrop.addView(wallpaperView, FrameLayout.LayoutParams(MATCH, MATCH))
        backdrop.addView(blurView, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))

        today = TodayView(this)
        library = AppLibraryView(this)

        pager = ViewPager2(this).apply {
            orientation = ViewPager2.ORIENTATION_HORIZONTAL
            offscreenPageLimit = 1
            (getChildAt(0) as? RecyclerView)?.apply {
                overScrollMode = View.OVER_SCROLL_NEVER
                setItemViewCacheSize(2)
            }
        }
        adapter = PagesAdapter()
        pager.adapter = adapter
        pager.registerOnPageChangeCallback(object : ViewPager2.OnPageChangeCallback() {
            override fun onPageScrolled(position: Int, positionOffset: Float, positionOffsetPixels: Int) =
                onPagerScrolled(position + positionOffset)

            override fun onPageSelected(position: Int) {
                updateDots(position)
                if (position == 0) today.refresh()
                if (position != adapter.itemCount - 1) library.reset()
                if (editMode) main.post { refreshJiggle() }
            }

            override fun onPageScrollStateChanged(state: Int) {
                if (state == ViewPager2.SCROLL_STATE_IDLE) {
                    main.removeCallbacks(dotsHideRunnable)
                    main.postDelayed(dotsHideRunnable, 900)
                    dockGlass.setLayerType(View.LAYER_TYPE_NONE, null)
                } else {
                    showDots(true)
                    dockGlass.setLayerType(View.LAYER_TYPE_HARDWARE, null)
                }
            }
        })
        root.addView(pager, FrameLayout.LayoutParams(MATCH, MATCH))

        // Search pill / page dots (iOS 26 swaps between them while paging)
        indicator = FrameLayout(this)
        searchPill = LiquidGlassView(this).apply {
            applySpringboardGlass(dpf(17f), lite)
            backdropSource = backdrop
            isClickable = true
            contentDescription = "Search"
            setOnClickListener { openSpotlight() }
            addView(LinearLayout(this@IosLauncher).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER
                addView(ImageView(this@IosLauncher).apply {
                    setImageResource(R.drawable.ic_launcher_search)
                    setColorFilter(Color.WHITE)
                }, LinearLayout.LayoutParams(dp(15f), dp(15f)).apply { rightMargin = dp(5f) })
                addView(TextView(this@IosLauncher).apply {
                    text = "Search"
                    textSize = 13.5f
                    typeface = Sb.font(600)
                    setTextColor(Color.WHITE)
                })
            }, FrameLayout.LayoutParams(MATCH, MATCH))
        }
        indicator.addView(searchPill, FrameLayout.LayoutParams(dp(92f), dp(32f), Gravity.CENTER))
        dots = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            alpha = 0f
            background = Sb.round(0x26FFFFFF, dpf(14f))
            setPadding(dp(8f), 0, dp(8f), 0)
        }
        indicator.addView(dots, FrameLayout.LayoutParams(WRAP, dp(26f), Gravity.CENTER))
        root.addView(indicator, FrameLayout.LayoutParams(MATCH, dp(36f), Gravity.BOTTOM))

        dockGlass = LiquidGlassView(this).apply {
            applySpringboardGlass(dpf(34f), lite)
            backdropSource = backdrop
            contentDescription = "Dock"
            clipChildren = false
        }
        dockRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            clipChildren = false
            setPadding(dp(10f), 0, dp(10f), 0)
        }
        dockGlass.addView(dockRow, FrameLayout.LayoutParams(MATCH, MATCH))
        root.addView(dockGlass, FrameLayout.LayoutParams(MATCH, dp(DOCK_H), Gravity.BOTTOM).apply {
            leftMargin = dp(10f); rightMargin = dp(10f)
        })

        doneButton = TextView(this).apply {
            text = "Done"
            textSize = 15f
            typeface = Sb.font(600)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            background = Sb.frosted(this@IosLauncher, 16f, 0x4DFFFFFF, 0x33FFFFFF)
            setPadding(dp(16f), 0, dp(16f), 0)
            visibility = View.GONE
            setOnClickListener { exitEditMode() }
        }
        root.addView(doneButton, FrameLayout.LayoutParams(WRAP, dp(32f), Gravity.TOP or Gravity.END).apply { rightMargin = dp(18f) })

        overlayLayer = FrameLayout(this).apply { clipChildren = false }
        root.addView(overlayLayer, FrameLayout.LayoutParams(MATCH, MATCH))

        root.addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
            if ((bottom - top > maxRootHeight) || !firstLayoutDone) {
                firstLayoutDone = true
                applyInsets()
            }
        }
    }

    private fun bottomReserved() = navInset + dp(14f) + dp(DOCK_H) + dp(52f)

    private fun applyInsets() {
        if (!::root.isInitialized) return
        (indicator.layoutParams as FrameLayout.LayoutParams).let {
            it.bottomMargin = navInset + dp(14f) + dp(DOCK_H) + dp(10f)
            indicator.layoutParams = it
        }
        (dockGlass.layoutParams as FrameLayout.LayoutParams).let {
            it.bottomMargin = navInset + dp(12f)
            dockGlass.layoutParams = it
        }
        (doneButton.layoutParams as FrameLayout.LayoutParams).let {
            it.topMargin = statusInset + dp(6f)
            doneButton.layoutParams = it
        }
        if (root.height > maxRootHeight) maxRootHeight = root.height
        val h = maxRootHeight.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels
        val avail = h - statusInset - dp(16f) - bottomReserved()
        val newRows = (avail / dp(92f)).coerceIn(4, 6)
        val rowsChanged = newRows != rows
        rows = newRows
        library.applyInsets()
        today.applyInsets()
        if (rowsChanged) adapter.notifyDataSetChanged() else refreshVisiblePages(false)
    }

    // ───────────────────────────── pages ─────────────────────────────

    private val homePageCount: Int get() = max(1, ceil(homeOrder.size / pageSize.toDouble()).toInt())

    private inner class PagesAdapter : RecyclerView.Adapter<PagesAdapter.Holder>() {
        inner class Holder(val frame: FrameLayout, val type: Int) : RecyclerView.ViewHolder(frame)

        override fun getItemCount() = homePageCount + 2
        override fun getItemViewType(position: Int) = when (position) {
            0 -> T_TODAY
            itemCount - 1 -> T_LIBRARY
            else -> T_HOME
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val frame = FrameLayout(parent.context).apply {
                layoutParams = RecyclerView.LayoutParams(MATCH, MATCH)
                clipChildren = false
            }
            if (viewType == T_HOME) {
                val page = HomePageView(this@IosLauncher).apply {
                    onEmptyLongPress = { x, y -> onHomeLongPress(this, x, y) }
                    onEmptyTap = { if (editMode) exitEditMode() }
                }
                frame.addView(page, FrameLayout.LayoutParams(MATCH, MATCH))
            }
            return Holder(frame, viewType)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            when (holder.type) {
                T_TODAY -> attachSingleton(holder.frame, today)
                T_LIBRARY -> attachSingleton(holder.frame, library)
                else -> bindHomePage(holder.frame.getChildAt(0) as HomePageView, position - 1, false)
            }
        }
    }

    private fun attachSingleton(frame: FrameLayout, view: View) {
        val parent = view.parent as? ViewGroup
        if (parent === frame) return
        parent?.removeView(view)
        frame.removeAllViews()
        frame.addView(view, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    private fun bindHomePage(page: HomePageView, index: Int, animate: Boolean) {
        page.tag = index
        page.columns = columns
        page.rows = rows
        page.padH = dp(12f)
        page.padTop = statusInset + dp(16f)
        page.padBottom = bottomReserved()
        page.animateNextLayout = animate
        val keys = homeOrder.drop(index * pageSize).take(pageSize)
        while (page.childCount > keys.size) page.removeViewAt(page.childCount - 1)
        while (page.childCount < keys.size) page.addView(newIcon(showLabel = true, inDock = false))
        keys.forEachIndexed { i, key ->
            val v = page.getChildAt(i) as AppIconView
            appsByKey[key]?.let { v.bind(it) }
            v.alpha = if (key == dragKey) 0f else 1f
            v.setEditing(editMode)
        }
        page.requestLayout()
    }

    private fun newIcon(showLabel: Boolean, inDock: Boolean) = AppIconView(this, iconPx, showLabel).apply {
        listener = this@IosLauncher
        fromDock = inDock
    }

    private fun homePageViews(): List<HomePageView> {
        val rv = pager.getChildAt(0) as? RecyclerView ?: return emptyList()
        val out = ArrayList<HomePageView>()
        for (i in 0 until rv.childCount) {
            val frame = rv.getChildAt(i) as? FrameLayout ?: continue
            (frame.getChildAt(0) as? HomePageView)?.let { out.add(it) }
        }
        return out
    }

    private fun currentHomePage(): HomePageView? = homePageViews().firstOrNull { it.tag == pager.currentItem - 1 }

    private fun refreshVisiblePages(animate: Boolean) {
        if (homePageCount != lastHomePageCount) {
            lastHomePageCount = homePageCount
            adapter.notifyDataSetChanged()
            updateDots(pager.currentItem)
        } else {
            homePageViews().forEach { page -> (page.tag as? Int)?.let { bindHomePage(page, it, animate) } }
        }
        if (editMode) main.post { refreshJiggle() }
    }

    private fun onPagerScrolled(f: Float) {
        val lastHome = homePageCount.toFloat()
        val t = when {
            f < 1f -> 1f - f
            f > lastHome -> (f - lastHome).coerceAtMost(1f)
            else -> 0f
        }
        blurView.alpha = t
        val chrome = 1f - t
        dockGlass.alpha = chrome
        dockGlass.translationY = t * dp(36f)
        indicator.alpha = chrome
        dockGlass.visibility = if (chrome < 0.02f) View.INVISIBLE else View.VISIBLE
        indicator.visibility = dockGlass.visibility
    }

    private fun showDots(show: Boolean) {
        if (homePageCount <= 1 && show) return
        dots.animate().alpha(if (show) 1f else 0f).setDuration(160).start()
        searchPill.animate().alpha(if (show) 0f else 1f).setDuration(160).start()
    }

    private fun updateDots(current: Int) {
        val pages = homePageCount
        if (dots.childCount != pages) {
            dots.removeAllViews()
            repeat(pages) {
                dots.addView(View(this), LinearLayout.LayoutParams(dp(7f), dp(7f)).apply {
                    leftMargin = dp(4f); rightMargin = dp(4f)
                })
            }
        }
        for (i in 0 until dots.childCount) {
            dots.getChildAt(i).background = Sb.circle(if (i == current - 1) Color.WHITE else 0x66FFFFFF)
        }
    }

    // ───────────────────────────── dock ─────────────────────────────

    private fun bindDock() {
        while (dockRow.childCount > dockKeys.size) dockRow.removeViewAt(dockRow.childCount - 1)
        while (dockRow.childCount < dockKeys.size) {
            dockRow.addView(newIcon(showLabel = false, inDock = true), LinearLayout.LayoutParams(0, MATCH, 1f))
        }
        dockKeys.forEachIndexed { i, key ->
            val v = dockRow.getChildAt(i) as AppIconView
            appsByKey[key]?.let { v.bind(it) }
            v.alpha = if (key == dragKey) 0f else 1f
            v.setEditing(editMode)
        }
    }

    private fun defaultDock(): List<String> {
        val preferred = listOf(
            "com.google.android.dialer", "com.android.dialer", "com.samsung.android.dialer",
            "com.google.android.apps.messaging", "com.android.mms", "com.whatsapp",
            "com.android.chrome", "com.sec.android.app.sbrowser",
            "com.google.android.apps.photos", "com.android.camera", "com.android.camera2", "com.miui.gallery"
        )
        val picks = preferred.mapNotNull { pkg -> allApps.firstOrNull { it.packageName == pkg } }
        return (picks + allApps).distinctBy { it.packageName }.take(4).map { it.key }
    }

    // ───────────────────────────── data ─────────────────────────────

    private fun scheduleReload() {
        main.removeCallbacks(reloadRunnable)
        main.postDelayed(reloadRunnable, 350)
    }

    private fun loadApps() {
        if (worker.isShutdown) return
        val previous = appsByKey
        worker.execute {
            val loaded = runCatching { SpringboardLoader.load(this, iconFactory, previous) }.getOrDefault(emptyList())
            main.post {
                if (activity.isDestroyed) return@post
                allApps = loaded
                appsByKey = loaded.associateBy { it.key }
                reconcile()
                lastHomePageCount = homePageCount
                adapter.notifyDataSetChanged()
                if (pager.currentItem == 0 && previous.isEmpty()) pager.setCurrentItem(1, false)
                bindDock()
                updateDots(pager.currentItem)
                library.refresh()
                today.refresh()
            }
        }
    }

    private fun reconcile() {
        val keys = appsByKey.keys
        hidden.clear()
        hidden.addAll(store.hidden.filter { it in keys })
        dockKeys.clear()
        if (store.hasDock) dockKeys.addAll(store.dock.filter { it in keys }.distinct().take(4))
        else dockKeys.addAll(defaultDock())
        val saved = store.homeOrder.filter { it in keys && it !in dockKeys && it !in hidden }.distinct()
        homeOrder.clear()
        homeOrder.addAll(saved)
        allApps.forEach { if (it.key !in homeOrder && it.key !in dockKeys && it.key !in hidden) homeOrder.add(it.key) }
        persist()
    }

    private fun persist() {
        store.homeOrder = homeOrder.toList()
        store.dock = dockKeys.toList()
        store.hidden = hidden.toSet()
    }

    internal fun suggestions(n: Int): List<SpringboardApp> {
        val counts = store.launchCounts()
        val used = counts.entries.sortedByDescending { it.value }.mapNotNull { appsByKey[it.key] }
        val recent = allApps.sortedByDescending { it.installTime }
        return (used + recent).distinctBy { it.key }.take(n)
    }

    internal fun searchApps(q: String): List<SpringboardApp> {
        if (q.isBlank()) return emptyList()
        val query = q.trim().lowercase()
        return allApps.filter { matchesQuery(it, query) }
            .sortedWith(compareBy<SpringboardApp> { if (it.label.lowercase().startsWith(query)) 0 else 1 }.thenBy { it.label.lowercase() })
    }

    internal fun libraryCategories(): List<Pair<String, List<SpringboardApp>>> {
        val out = ArrayList<Pair<String, List<SpringboardApp>>>()
        val counts = store.launchCounts()
        val sugg = suggestions(4)
        if (sugg.isNotEmpty()) out += SpringboardCategories.SUGGESTIONS to sugg
        val recent = allApps.filter { it.installTime > 0 }.sortedByDescending { it.installTime }.take(7)
        if (recent.isNotEmpty()) out += SpringboardCategories.RECENT to recent
        val groups = allApps.groupBy { it.category }
        SpringboardCategories.ORDER.forEach { cat ->
            val apps = groups[cat]
            if (!apps.isNullOrEmpty()) out += cat to apps.sortedByDescending { counts[it.key] ?: 0 }
        }
        return out
    }

    // ───────────────────────────── launching ─────────────────────────────

    internal fun launch(app: SpringboardApp, from: View?) {
        val intent = Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_LAUNCHER)
            component = ComponentName(app.packageName, app.className)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        val options = from?.takeIf { it.width > 0 }?.let {
            ActivityOptions.makeScaleUpAnimation(it, 0, 0, it.width, it.height).toBundle()
        }
        runCatching { startActivity(intent, options) }
            .onSuccess { store.recordLaunch(app.key) }
            .onFailure {
                Toast.makeText(this, "Couldn't open ${app.label}", Toast.LENGTH_SHORT).show()
                scheduleReload()
            }
    }

    private fun openAppInfo(app: SpringboardApp) {
        runCatching {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    private fun uninstall(app: SpringboardApp) {
        runCatching {
            startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }.onFailure { openAppInfo(app) }
    }

    private fun shareApp(app: SpringboardApp) {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "${app.label}: https://play.google.com/store/apps/details?id=${app.packageName}")
        }
        runCatching { startActivity(Intent.createChooser(send, app.label).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    // ───────────────────────────── AppIconView.Listener ─────────────────────────────

    override fun isEditMode() = editMode

    override fun onIconTap(view: AppIconView) {
        val app = view.app ?: return
        launch(app, view.iconView)
    }

    override fun onIconLongPress(view: AppIconView) {
        val app = view.app ?: return
        val inDock = app.key in dockKeys
        val items = listOf(
            SbMenuItem("Edit Home Screen", R.drawable.ic_tab_home) { enterEditMode() },
            SbMenuItem("Share App", R.drawable.ic_cc_airdrop) { shareApp(app) },
            SbMenuItem("App Info", R.drawable.ic_cc_signal_dots) { openAppInfo(app) },
            if (inDock) SbMenuItem("Remove from Dock", R.drawable.ic_expand_more) { moveDockToHome(app) }
            else SbMenuItem("Add to Dock", R.drawable.ic_cc_plus) { addToDock(app) },
            SbMenuItem("Remove App", null, destructive = true) { confirmRemove(app) }
        )
        ContextMenuOverlay(this, Sb.offsetIn(view.iconView, overlayLayer), app.icon, items).show()
    }

    override fun onIconRemove(view: AppIconView) {
        view.app?.let { confirmRemove(it) }
    }

    internal fun showLibraryMenu(app: SpringboardApp, anchor: View) {
        val onHome = app.key in homeOrder || app.key in dockKeys
        val items = ArrayList<SbMenuItem>()
        if (!onHome) items += SbMenuItem("Add to Home Screen", R.drawable.ic_cc_plus) { addToHome(app) }
        items += SbMenuItem("Share App", R.drawable.ic_cc_airdrop) { shareApp(app) }
        items += SbMenuItem("App Info", R.drawable.ic_cc_signal_dots) { openAppInfo(app) }
        items += SbMenuItem("Delete App", null, destructive = true) {
            IosAlert(this, "Delete \u201C${app.label}\u201D?", "Deleting this app will also delete its data.", listOf(
                IosAlert.Button("Delete", IosAlert.Style.DESTRUCTIVE) { uninstall(app) },
                IosAlert.Button("Cancel", IosAlert.Style.CANCEL) {}
            )).show()
        }
        ContextMenuOverlay(this, Sb.offsetIn(anchor, overlayLayer), app.icon, items).show()
    }

    private fun confirmRemove(app: SpringboardApp) {
        IosAlert(this, "Remove \u201C${app.label}\u201D?", "Removing from Home Screen will keep the app in your App Library.", listOf(
            IosAlert.Button("Delete App", IosAlert.Style.DESTRUCTIVE) { uninstall(app) },
            IosAlert.Button("Remove from Home Screen", IosAlert.Style.DEFAULT) { hideFromHome(app) },
            IosAlert.Button("Cancel", IosAlert.Style.CANCEL) {}
        )).show()
    }

    private fun hideFromHome(app: SpringboardApp) {
        hidden += app.key
        homeOrder.remove(app.key)
        dockKeys.remove(app.key)
        persist()
        refreshVisiblePages(false)
        bindDock()
        library.refresh()
    }

    private fun addToHome(app: SpringboardApp) {
        hidden -= app.key
        if (app.key !in homeOrder && app.key !in dockKeys) homeOrder.add(app.key)
        persist()
        refreshVisiblePages(false)
        Toast.makeText(this, "Added to Home Screen", Toast.LENGTH_SHORT).show()
    }

    private fun addToDock(app: SpringboardApp) {
        if (app.key in dockKeys) return
        if (dockKeys.size >= 4) {
            val bumped = dockKeys.removeAt(dockKeys.size - 1)
            homeOrder.add(0, bumped)
        }
        homeOrder.remove(app.key)
        dockKeys.add(app.key)
        persist()
        refreshVisiblePages(true)
        bindDock()
    }

    private fun moveDockToHome(app: SpringboardApp) {
        dockKeys.remove(app.key)
        if (app.key !in homeOrder) homeOrder.add(app.key)
        persist()
        refreshVisiblePages(true)
        bindDock()
    }

    // ───────────────────────────── edit mode & drag ─────────────────────────────

    private fun enterEditMode() {
        if (editMode) return
        editMode = true
        overlay?.dismiss(true)
        doneButton.visibility = View.VISIBLE
        doneButton.alpha = 0f
        doneButton.animate().alpha(1f).setDuration(200).start()
        refreshVisiblePages(false)
        bindDock()
        main.post { refreshJiggle() }
    }

    private fun exitEditMode() {
        if (!editMode) return
        editMode = false
        jiggle.stop()
        doneButton.animate().alpha(0f).setDuration(160).withEndAction { doneButton.visibility = View.GONE }.start()
        refreshVisiblePages(false)
        bindDock()
        persist()
    }

    private fun refreshJiggle() {
        if (!editMode) return
        val views = ArrayList<View>()
        currentHomePage()?.let { page -> for (i in 0 until page.childCount) views.add(page.getChildAt(i)) }
        for (i in 0 until dockRow.childCount) views.add(dockRow.getChildAt(i))
        jiggle.start(views)
    }

    internal fun isDragging() = dragKey != null

    override fun onIconDragStart(view: AppIconView, rawX: Float, rawY: Float) {
        val app = view.app ?: return
        overlay?.dismiss(true)
        if (!editMode) enterEditMode()
        dragKey = app.key
        root.getLocationOnScreen(tmpLoc)
        val rootX = tmpLoc[0]; val rootY = tmpLoc[1]
        view.iconView.getLocationOnScreen(tmpLoc)
        dragOffsetX = rawX - tmpLoc[0]
        dragOffsetY = rawY - tmpLoc[1]
        val f = ImageView(this).apply {
            setImageBitmap(app.icon)
            elevation = dpf(14f)
        }
        overlayLayer.addView(f, FrameLayout.LayoutParams(iconPx, iconPx))
        f.x = rawX - rootX - dragOffsetX
        f.y = rawY - rootY - dragOffsetY
        f.animate().scaleX(1.14f).scaleY(1.14f).setDuration(180).setInterpolator(Sb.SPRING).start()
        dragFloat = f
        view.alpha = 0f
        root.beginDragCapture()
    }

    internal fun onDragMove(rawX: Float, rawY: Float) {
        val key = dragKey ?: return
        val f = dragFloat ?: return
        root.getLocationOnScreen(tmpLoc)
        val rootX = tmpLoc[0]; val rootY = tmpLoc[1]
        f.x = rawX - rootX - dragOffsetX
        f.y = rawY - rootY - dragOffsetY
        val cx = f.x + iconPx / 2f
        val cy = f.y + iconPx / 2f

        // Over the dock?
        val dockTop = dockGlass.top.toFloat()
        if (cy >= dockTop - dp(8f)) {
            setEdge(0)
            val slot = if (dockRow.width > 0) ((cx - dockGlass.left - dockRow.left) / dockRow.width * max(1, dockKeys.size + if (key in dockKeys) 0 else 1)).toInt() else 0
            if (key in dockKeys) {
                val cur = dockKeys.indexOf(key)
                val target = slot.coerceIn(0, dockKeys.size - 1)
                if (cur != target) { dockKeys.removeAt(cur); dockKeys.add(target, key); bindDock(); main.post { refreshJiggle() } }
            } else if (dockKeys.size < 4) {
                homeOrder.remove(key)
                dockKeys.add(slot.coerceIn(0, dockKeys.size), key)
                bindDock()
                refreshVisiblePages(true)
            }
            return
        }

        // Edge paging
        val edge = dp(26f)
        setEdge(if (cx < edge) -1 else if (cx > root.width - edge) 1 else 0)

        val page = currentHomePage() ?: return
        val pageIndex = (page.tag as? Int) ?: return
        val pr = Sb.offsetIn(page, root)
        val cell = page.cellIndexAt(cx - pr.left, cy - pr.top)
        if (cell < 0) return
        val target = pageIndex * pageSize + cell
        if (key in dockKeys) {
            dockKeys.remove(key)
            homeOrder.add(target.coerceIn(0, homeOrder.size), key)
            bindDock()
            refreshVisiblePages(true)
        } else {
            val cur = homeOrder.indexOf(key)
            val t = target.coerceIn(0, homeOrder.size - 1)
            if (cur >= 0 && cur != t) {
                homeOrder.removeAt(cur)
                homeOrder.add(t, key)
                refreshVisiblePages(true)
            }
        }
    }

    private fun setEdge(dir: Int) {
        if (dir == edgeDir) return
        edgeDir = dir
        edgeRunnable?.let { main.removeCallbacks(it) }
        edgeRunnable = null
        if (dir == 0) return
        val r = object : Runnable {
            override fun run() {
                val next = pager.currentItem + edgeDir
                if (next in 1..homePageCount) {
                    pager.setCurrentItem(next, true)
                    main.postDelayed(this, 750)
                }
            }
        }
        edgeRunnable = r
        main.postDelayed(r, 520)
    }

    internal fun onDragEnd() {
        setEdge(0)
        val key = dragKey ?: return
        val f = dragFloat
        dragFloat = null
        persist()
        val target = findIconView(key)
        if (f != null && target != null && target.isAttachedToWindow) {
            val r = Sb.offsetIn(target.iconView, overlayLayer)
            f.animate().x(r.left.toFloat()).y(r.top.toFloat()).scaleX(1f).scaleY(1f)
                .setDuration(260).setInterpolator(Sb.SPRING)
                .withEndAction { finishDrop(f) }.start()
        } else {
            finishDrop(f)
        }
    }

    private fun finishDrop(f: ImageView?) {
        f?.let { overlayLayer.removeView(it) }
        dragKey = null
        refreshVisiblePages(false)
        bindDock()
        main.post { refreshJiggle() }
    }

    private fun findIconView(key: String): AppIconView? {
        for (i in 0 until dockRow.childCount) {
            val v = dockRow.getChildAt(i) as AppIconView
            if (v.app?.key == key) return v
        }
        val page = currentHomePage() ?: return null
        for (i in 0 until page.childCount) {
            val v = page.getChildAt(i) as AppIconView
            if (v.app?.key == key) return v
        }
        return null
    }

    // ───────────────────────────── overlays ─────────────────────────────

    internal fun attachOverlay(o: SbOverlayBase) {
        overlay?.dismiss(true)
        overlay = o
        overlayLayer.addView(o.root, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    internal fun detachOverlay(o: SbOverlayBase) {
        overlayLayer.removeView(o.root)
        if (overlay === o) overlay = null
        hideKeyboard(o.root)
    }

    internal fun overlayWidth() = overlayLayer.width.takeIf { it > 0 } ?: resources.displayMetrics.widthPixels
    internal fun overlayHeight() = overlayLayer.height.takeIf { it > 0 } ?: resources.displayMetrics.heightPixels

    internal fun openSpotlight() {
        if (overlay != null) return
        SpotlightOverlay(this).show()
    }

    private fun openControlCenter() {
        if (overlay != null) return
        ControlCenterOverlay(this).show()
    }

    private fun openNotifications() {
        runCatching {
            val service = getSystemService("statusbar")
            Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(service)
        }
    }

    private fun onHomeLongPress(page: HomePageView, x: Float, y: Float) {
        if (editMode) return
        val r = Sb.offsetIn(page, overlayLayer)
        val px = (r.left + x).toInt()
        val py = (r.top + y).toInt()
        val reduce = lite
        val items = listOf(
            SbMenuItem("Edit Home Screen", R.drawable.ic_tab_home) { enterEditMode() },
            SbMenuItem("Choose Wallpaper", R.drawable.ic_cc_camera) { wallpaperPicker.launch(arrayOf("image/*")) },
            SbMenuItem("Default Wallpaper", R.drawable.ic_cc_sun) { store.wallpaperUri = null; loadWallpaper() },
            SbMenuItem(if (reduce) "Full Liquid Glass" else "Reduce Glass Effects", R.drawable.ic_launcher_glass_monochrome) { setReduceGlass(!reduce) },
            SbMenuItem("Set as Default Home", R.drawable.ic_cc_power) { requestHomeRole() }
        )
        ContextMenuOverlay(this, Rect(px - 1, py - 1, px + 1, py + 1), null, items).show()
    }

    private fun setReduceGlass(reduce: Boolean) {
        store.reduceGlass = reduce
        lite = reduce
        dockGlass.applySpringboardGlass(dpf(34f), lite)
        searchPill.applySpringboardGlass(dpf(17f), lite)
        dockGlass.invalidate()
        searchPill.invalidate()
    }

    private fun requestHomeRole() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val rm = getSystemService(RoleManager::class.java)
            if (rm?.isRoleAvailable(RoleManager.ROLE_HOME) == true && !rm.isRoleHeld(RoleManager.ROLE_HOME)) {
                homeRoleRequest.launch(rm.createRequestRoleIntent(RoleManager.ROLE_HOME))
                return
            }
        }
        runCatching { startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) }
            .onFailure { runCatching { startActivity(Intent(Settings.ACTION_SETTINGS)) } }
    }

    internal fun canHandleHomeGestures(): Boolean =
        overlay == null && !editMode && dragKey == null &&
            pager.currentItem in 1..homePageCount && pager.scrollState == ViewPager2.SCROLL_STATE_IDLE

    internal fun onSwipeDown(startX: Float, startY: Float) {
        val topZone = statusInset + dp(36f)
        when {
            startY < topZone && startX > root.width * 0.55f -> openControlCenter()
            startY < topZone -> openNotifications()
            else -> openSpotlight()
        }
    }

    // ───────────────────────────── system state for Control Center ─────────────────────────────

    internal fun airplaneOn() = Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON, 0) == 1
    internal fun mobileDataOn() = runCatching { Settings.Global.getInt(contentResolver, "mobile_data", 1) == 1 }.getOrDefault(true)

    @Suppress("DEPRECATION")
    internal fun wifiOn() = runCatching {
        (applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager).isWifiEnabled
    }.getOrDefault(false)

    @Suppress("DEPRECATION", "MissingPermission")
    internal fun bluetoothOn() = runCatching {
        android.bluetooth.BluetoothAdapter.getDefaultAdapter()?.isEnabled == true
    }.getOrDefault(false)

    internal fun dndOn() = runCatching {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).currentInterruptionFilter > NotificationManager.INTERRUPTION_FILTER_ALL
    }.getOrDefault(false)

    internal fun rotationLocked() =
        Settings.System.getInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, 1) == 0

    internal fun ensureWriteSettings(): Boolean {
        if (Build.VERSION.SDK_INT < 23 || Settings.System.canWrite(this)) return true
        Toast.makeText(this, "Allow \u201CModify system settings\u201D for Control Center", Toast.LENGTH_LONG).show()
        runCatching {
            startActivity(Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
        return false
    }

    internal fun toggleRotationLock() {
        if (!ensureWriteSettings()) return
        runCatching {
            Settings.System.putInt(contentResolver, Settings.System.ACCELEROMETER_ROTATION, if (rotationLocked()) 1 else 0)
        }
    }

    internal fun currentBrightness(): Float =
        Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f

    internal fun setBrightness(v: Float) {
        runCatching {
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS_MODE, Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL)
            Settings.System.putInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, (v * 255).toInt().coerceIn(1, 255))
        }
    }

    internal fun toggleTorch() {
        runCatching {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val id = cm.cameraIdList.firstOrNull {
                cm.getCameraCharacteristics(it).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return
            cm.setTorchMode(id, !torchOn)
            torchOn = !torchOn
        }
    }

    // ───────────────────────────── wallpaper ─────────────────────────────

    private fun loadWallpaper() {
        if (worker.isShutdown) return
        val uri = store.wallpaperUri
        val w = resources.displayMetrics.widthPixels.coerceAtLeast(1)
        val h = resources.displayMetrics.heightPixels.coerceAtLeast(1)
        worker.execute {
            val bmp = (uri?.let { decodeUri(Uri.parse(it), w, h) })
                ?: systemWallpaper(w, h)
                ?: runCatching { BitmapFactory.decodeResource(resources, R.drawable.ios_wallpaper) }.getOrNull()
            val blur = bmp?.let { runCatching { SpringboardBlur.blurredCopy(it) }.getOrNull() }
            main.post {
                if (activity.isDestroyed) return@post
                wallpaperView.setImageBitmap(bmp)
                blurView.setImageBitmap(blur)
                blurredWallpaper = blur
                wallpaperReady = true
                if (active) activity.window.clearFlags(WindowManager.LayoutParams.FLAG_SHOW_WALLPAPER)
                dockGlass.invalidate()
                searchPill.invalidate()
            }
        }
    }

    private fun decodeUri(uri: Uri, screenW: Int, screenH: Int): Bitmap? = runCatching {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val maxSample = min(bounds.outWidth / screenW, bounds.outHeight / screenH).coerceAtLeast(1)
        var sample = 1
        while (sample * 2 <= maxSample) sample *= 2
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
    }.getOrNull()

    private fun systemWallpaper(w: Int, h: Int): Bitmap? = runCatching {
        val d: Drawable = WallpaperManager.getInstance(this).drawable ?: return@runCatching null
        if (d is BitmapDrawable && d.bitmap != null) return@runCatching d.bitmap
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        d.setBounds(0, 0, w, h)
        d.draw(Canvas(bmp))
        bmp
    }.getOrNull()

    // ───────────────────────────── keyboard & units ─────────────────────────────

    internal fun showKeyboard(v: View) {
        v.requestFocus()
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
    }

    internal fun hideKeyboard(v: View) {
        (getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager).hideSoftInputFromWindow(v.windowToken, 0)
    }

    private fun dp(v: Float) = Sb.dp(this, v)
    private fun dpf(v: Float) = Sb.dpf(this, v)

    /** Root view: owns the home vertical gestures and takes over the touch stream while dragging an icon. */
    private inner class SpringboardRoot(context: Context) : FrameLayout(context) {
        private val slop = ViewConfiguration.get(context).scaledTouchSlop
        private var startX = 0f
        private var startY = 0f
        private var decided = false
        private var capturing = false
        private var cancelSent = false

        fun beginDragCapture() {
            capturing = true
            cancelSent = false
        }

        override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
            if (capturing) {
                if (!cancelSent) {
                    cancelSent = true
                    val cancel = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                    super.dispatchTouchEvent(cancel)
                    cancel.recycle()
                }
                when (ev.actionMasked) {
                    MotionEvent.ACTION_MOVE -> onDragMove(ev.rawX, ev.rawY)
                    MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                        capturing = false
                        onDragEnd()
                    }
                }
                return true
            }
            return super.dispatchTouchEvent(ev)
        }

        override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    startX = ev.x; startY = ev.y; decided = false
                }
                MotionEvent.ACTION_MOVE -> if (!decided && canHandleHomeGestures()) {
                    val dx = ev.x - startX
                    val dy = ev.y - startY
                    if (abs(dy) > slop * 1.5f || abs(dx) > slop * 1.5f) {
                        decided = true
                        if (dy > 0 && abs(dy) > abs(dx) * 1.3f && startY < height - bottomReserved()) {
                            onSwipeDown(startX, startY)
                            return true
                        }
                    }
                }
            }
            return false
        }

        override fun onTouchEvent(event: MotionEvent): Boolean = true
    }

    companion object {
        private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val DOCK_H = 94f
        private const val T_TODAY = 0
        private const val T_HOME = 1
        private const val T_LIBRARY = 2
    }
}
