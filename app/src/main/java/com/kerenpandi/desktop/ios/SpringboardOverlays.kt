package com.kerenpandi.desktop.ios

import com.example.liquidglass.*
import com.kerenpandi.desktop.R

import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Rect
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import java.util.Locale
import kotlin.math.abs

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Base for every full-screen layer (menus, alerts, Control Center, Spotlight). */
abstract class SbOverlayBase(protected val host: IosLauncher, blurred: Boolean = true) {
    val root = FrameLayout(host)
    protected val backdrop = ImageView(host)
    private var closing = false

    protected fun dp(v: Float) = Sb.dp(host, v)

    init {
        root.isClickable = true
        root.isFocusable = true
        backdrop.scaleType = ImageView.ScaleType.CENTER_CROP
        val blur: Bitmap? = if (blurred) host.blurredWallpaper else null
        if (blur != null) {
            backdrop.setImageBitmap(blur)
            backdrop.setColorFilter(0x33000000)
        } else {
            backdrop.setBackgroundColor(if (blurred) 0xE6141418.toInt() else 0x66000000)
        }
        root.addView(backdrop, FrameLayout.LayoutParams(MATCH, MATCH))
    }

    fun show() {
        host.attachOverlay(this)
        backdrop.alpha = 0f
        backdrop.animate().alpha(1f).setDuration(220).setInterpolator(Sb.EASE_OUT).start()
        onShow()
    }

    protected abstract fun onShow()

    protected open fun onHide(end: () -> Unit) = end()

    fun dismiss(immediate: Boolean = false) {
        if (closing) return
        closing = true
        if (immediate) {
            host.detachOverlay(this)
            return
        }
        backdrop.animate().alpha(0f).setDuration(200).start()
        onHide { host.detachOverlay(this) }
    }

    open fun onBack(): Boolean {
        dismiss()
        return true
    }

    open fun onImeInset(px: Int) {}
}

data class SbMenuItem(val title: String, val iconRes: Int? = null, val destructive: Boolean = false, val action: () -> Unit)

/** iOS Haptic Touch menu: the icon lifts, the background blurs and a menu springs out of it. */
class ContextMenuOverlay(
    host: IosLauncher,
    private val anchor: Rect,
    private val lifted: Bitmap?,
    private val items: List<SbMenuItem>
) : SbOverlayBase(host) {
    private val card = LinearLayout(host)
    private var liftedView: ImageView? = null

    init {
        root.setOnClickListener { dismiss() }
        if (lifted != null) {
            liftedView = ImageView(host).apply {
                setImageBitmap(lifted)
                elevation = Sb.dpf(host, 10f)
            }
            root.addView(liftedView, FrameLayout.LayoutParams(anchor.width(), anchor.height()).apply {
                leftMargin = anchor.left
                topMargin = anchor.top
            })
        }
        card.orientation = LinearLayout.VERTICAL
        card.background = Sb.round(0xF0262629.toInt(), Sb.dpf(host, 16f))
        card.elevation = Sb.dpf(host, 16f)
        card.clipToOutline = true
        items.forEachIndexed { i, item ->
            if (i > 0) card.addView(View(host).apply { setBackgroundColor(0x26FFFFFF) }, LinearLayout.LayoutParams(MATCH, Sb.dp(host, 0.6f).coerceAtLeast(1)))
            card.addView(row(item), LinearLayout.LayoutParams(MATCH, dp(46f)))
        }
    }

    private fun row(item: SbMenuItem): View = LinearLayout(host).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(16f), 0, dp(14f), 0)
        isClickable = true
        background = android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE)
        )
        val color = if (item.destructive) Sb.IOS_RED else Color.WHITE
        addView(TextView(host).apply {
            text = item.title
            textSize = 16f
            setTextColor(color)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }, LinearLayout.LayoutParams(0, WRAP, 1f))
        item.iconRes?.let { res ->
            addView(ImageView(host).apply {
                setImageResource(res)
                setColorFilter(color)
            }, LinearLayout.LayoutParams(dp(19f), dp(19f)))
        }
        setOnClickListener {
            dismiss()
            host.main.postDelayed({ item.action() }, 140)
        }
    }

    override fun onShow() {
        val rootW = host.overlayWidth()
        val rootH = host.overlayHeight()
        val cardW = dp(250f)
        card.measure(View.MeasureSpec.makeMeasureSpec(cardW, View.MeasureSpec.EXACTLY), View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED))
        val cardH = card.measuredHeight
        val margin = dp(14f)
        val below = anchor.bottom + dp(12f) + cardH < rootH - host.navInset - margin
        val top = if (below) anchor.bottom + dp(12f) else (anchor.top - dp(12f) - cardH).coerceAtLeast(host.statusInset + margin)
        val alignRight = anchor.centerX() > rootW / 2
        val left = (if (alignRight) anchor.right - cardW else anchor.left).coerceIn(margin, rootW - cardW - margin)
        root.addView(card, FrameLayout.LayoutParams(cardW, cardH).apply { leftMargin = left; topMargin = top })
        card.pivotX = (anchor.centerX() - left).toFloat().coerceIn(0f, cardW.toFloat())
        card.pivotY = if (below) 0f else cardH.toFloat()
        card.scaleX = 0.4f; card.scaleY = 0.4f; card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(340).setInterpolator(Sb.SPRING).start()
        liftedView?.animate()?.scaleX(1.08f)?.scaleY(1.08f)?.setDuration(260)?.setInterpolator(Sb.SPRING)?.start()
    }

    override fun onHide(end: () -> Unit) {
        liftedView?.animate()?.scaleX(1f)?.scaleY(1f)?.setDuration(180)?.start()
        card.animate().scaleX(0.6f).scaleY(0.6f).alpha(0f).setDuration(180).setInterpolator(Sb.EASE_IN).withEndAction(end).start()
    }
}

/** iOS UIAlertController look-alike (stacked buttons). */
class IosAlert(
    host: IosLauncher,
    private val title: String,
    private val message: String?,
    private val buttons: List<Button>
) : SbOverlayBase(host, blurred = false) {
    enum class Style { DEFAULT, CANCEL, DESTRUCTIVE }
    data class Button(val label: String, val style: Style, val action: () -> Unit)

    private val card = LinearLayout(host)

    init {
        card.orientation = LinearLayout.VERTICAL
        card.background = Sb.round(0xF22C2C2E.toInt(), Sb.dpf(host, 15f))
        card.clipToOutline = true
        val textBox = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16f), dp(19f), dp(16f), dp(18f))
            addView(TextView(host).apply {
                text = title
                textSize = 17f
                typeface = Sb.font(600)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP))
            if (!message.isNullOrBlank()) addView(TextView(host).apply {
                text = message
                textSize = 13f
                setTextColor(0xE6FFFFFF.toInt())
                gravity = Gravity.CENTER
            }, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(4f) })
        }
        card.addView(textBox)
        buttons.forEach { b ->
            card.addView(View(host).apply { setBackgroundColor(0x33FFFFFF) }, LinearLayout.LayoutParams(MATCH, Sb.dp(host, 0.6f).coerceAtLeast(1)))
            card.addView(TextView(host).apply {
                text = b.label
                textSize = 17f
                gravity = Gravity.CENTER
                setTextColor(if (b.style == Style.DESTRUCTIVE) Sb.IOS_RED else Sb.IOS_BLUE)
                typeface = Sb.font(if (b.style == Style.CANCEL) 600 else 400)
                isClickable = true
                background = android.graphics.drawable.RippleDrawable(
                    android.content.res.ColorStateList.valueOf(0x22FFFFFF), null, android.graphics.drawable.ColorDrawable(Color.WHITE)
                )
                setOnClickListener {
                    dismiss()
                    host.main.postDelayed({ b.action() }, 120)
                }
            }, LinearLayout.LayoutParams(MATCH, dp(45f)))
        }
        root.addView(card, FrameLayout.LayoutParams(dp(272f), WRAP, Gravity.CENTER))
    }

    override fun onShow() {
        card.scaleX = 1.18f; card.scaleY = 1.18f; card.alpha = 0f
        card.animate().scaleX(1f).scaleY(1f).alpha(1f).setDuration(260).setInterpolator(Sb.EASE_OUT).start()
    }

    override fun onHide(end: () -> Unit) {
        card.animate().alpha(0f).setDuration(160).withEndAction(end).start()
    }
}

/** iOS 18/26 Control Center: circular toggles, connectivity block, media, sliders, shortcuts. */
class ControlCenterOverlay(host: IosLauncher) : SbOverlayBase(host) {
    private val panel = LinearLayout(host)
    private val grid = SpanGrid(host, 4, Sb.dp(host, 14f))
    private val audio = host.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private var downY = 0f
    private var tracking = false
    private val refreshers = mutableListOf<() -> Unit>()

    init {
        panel.orientation = LinearLayout.VERTICAL
        panel.setPadding(dp(26f), host.statusInset + dp(34f), dp(26f), dp(24f))
        panel.addView(grid, LinearLayout.LayoutParams(MATCH, WRAP))
        root.addView(ScrollView(host).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
            addView(panel, FrameLayout.LayoutParams(MATCH, WRAP))
        }, FrameLayout.LayoutParams(MATCH, MATCH))
        buildModules()
        root.setOnTouchListener { _, e -> handleSwipe(e) }
        panel.setOnTouchListener { _, e -> handleSwipe(e) }
    }

    private fun handleSwipe(e: MotionEvent): Boolean {
        when (e.actionMasked) {
            MotionEvent.ACTION_DOWN -> { downY = e.rawY; tracking = true }
            MotionEvent.ACTION_MOVE -> if (tracking) {
                val dy = (e.rawY - downY).coerceAtMost(0f)
                panel.translationY = dy * 0.7f
                panel.alpha = 1f + dy / (host.overlayHeight() * 0.8f)
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracking = false
                val dy = e.rawY - downY
                if (dy < -dp(70f) || abs(dy) < dp(8f)) dismiss()
                else panel.animate().translationY(0f).alpha(1f).setDuration(260).setInterpolator(Sb.SPRING).start()
            }
        }
        return true
    }

    private fun startSafely(intent: Intent) {
        dismiss()
        host.main.postDelayed({ runCatching { host.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, 120)
    }

    private fun toggle(iconRes: Int, activeColor: Int, isActive: () -> Boolean, label: String, onTap: (View) -> Unit): View {
        val frame = FrameLayout(host)
        val icon = ImageView(host).apply { setImageResource(iconRes); scaleType = ImageView.ScaleType.FIT_CENTER }
        frame.addView(icon, FrameLayout.LayoutParams(dp(24f), dp(24f), Gravity.CENTER))
        frame.contentDescription = label
        frame.isClickable = true
        val refresh = {
            val on = isActive()
            frame.background = Sb.circle(if (on) activeColor else 0x3DFFFFFF)
            icon.setColorFilter(if (on && activeColor == Color.WHITE) 0xFF1C1C1E.toInt() else Color.WHITE)
        }
        refresh()
        refreshers += refresh
        frame.setOnClickListener {
            it.performHapticFeedback(android.view.HapticFeedbackConstants.VIRTUAL_KEY)
            onTap(it)
            refresh()
        }
        frame.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> v.animate().scaleX(0.92f).scaleY(0.92f).setDuration(90).start()
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> v.animate().scaleX(1f).scaleY(1f).setDuration(240).setInterpolator(Sb.SPRING).start()
            }
            false
        }
        return frame
    }

    private fun module(radius: Float = 30f): FrameLayout = FrameLayout(host).apply {
        background = Sb.frosted(host, radius, 0x33FFFFFF, 0x1AFFFFFF)
    }

    private fun buildModules() {
        // Connectivity block
        val conn = module(34f)
        val inner = SpanGrid(host, 2, dp(12f)).apply { setPadding(dp(14f), dp(14f), dp(14f), dp(14f)) }
        inner.addView(toggle(R.drawable.ic_cc_airplane, Sb.IOS_ORANGE, { host.airplaneOn() }, "Airplane Mode") {
            startSafely(Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS))
        }, SpanGrid.LP(0, 0))
        inner.addView(toggle(R.drawable.ic_cc_antenna, Sb.IOS_GREEN, { host.mobileDataOn() }, "Cellular Data") {
            startSafely(if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY) else Intent(Settings.ACTION_WIRELESS_SETTINGS))
        }, SpanGrid.LP(1, 0))
        inner.addView(toggle(R.drawable.ic_cc_wifi, Sb.IOS_BLUE, { host.wifiOn() }, "Wi-Fi") {
            startSafely(if (Build.VERSION.SDK_INT >= 29) Intent(Settings.Panel.ACTION_WIFI) else Intent(Settings.ACTION_WIFI_SETTINGS))
        }, SpanGrid.LP(0, 1))
        inner.addView(toggle(R.drawable.ic_cc_bluetooth, Sb.IOS_BLUE, { host.bluetoothOn() }, "Bluetooth") {
            startSafely(Intent(Settings.ACTION_BLUETOOTH_SETTINGS))
        }, SpanGrid.LP(1, 1))
        conn.addView(inner, FrameLayout.LayoutParams(MATCH, WRAP, Gravity.CENTER))
        grid.addView(conn, SpanGrid.LP(0, 0, 2, 2))

        // Now Playing
        val media = module(34f)
        val mediaCol = LinearLayout(host).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
        }
        mediaCol.addView(ImageView(host).apply {
            setImageResource(R.drawable.ic_cc_airplay)
            setColorFilter(0xB3FFFFFF.toInt())
        }, LinearLayout.LayoutParams(dp(20f), dp(20f)).apply { gravity = Gravity.END })
        mediaCol.addView(View(host), LinearLayout.LayoutParams(1, 0, 1f))
        mediaCol.addView(TextView(host).apply {
            text = "Not Playing"
            textSize = 15f
            typeface = Sb.font(600)
            setTextColor(0xD9FFFFFF.toInt())
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        mediaCol.addView(View(host), LinearLayout.LayoutParams(1, 0, 1f))
        val controls = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf(
            R.drawable.ic_cc_backward to KeyEvent.KEYCODE_MEDIA_PREVIOUS,
            R.drawable.ic_cc_play to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
            R.drawable.ic_cc_forward to KeyEvent.KEYCODE_MEDIA_NEXT
        ).forEach { (res, code) ->
            controls.addView(ImageView(host).apply {
                setImageResource(res)
                setColorFilter(Color.WHITE)
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
                isClickable = true
                setOnClickListener {
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
                    audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
                }
            }, LinearLayout.LayoutParams(0, dp(34f), 1f))
        }
        mediaCol.addView(controls, LinearLayout.LayoutParams(MATCH, WRAP))
        media.addView(mediaCol, FrameLayout.LayoutParams(MATCH, MATCH))
        grid.addView(media, SpanGrid.LP(2, 0, 2, 2))

        // Row 2: rotation lock, screen mirroring, brightness, volume
        grid.addView(toggle(R.drawable.ic_cc_lock_rotation, Color.WHITE, { host.rotationLocked() }, "Orientation Lock") {
            host.toggleRotationLock()
        }, SpanGrid.LP(0, 2))
        grid.addView(toggle(R.drawable.ic_cc_mirror, Color.WHITE, { false }, "Screen Mirroring") {
            startSafely(Intent(Settings.ACTION_CAST_SETTINGS))
        }, SpanGrid.LP(1, 2))

        val brightness = SbSlider(host, R.drawable.ic_cc_sun).apply {
            value = host.currentBrightness()
            onStart = { host.ensureWriteSettings() }
            onChange = { host.setBrightness(it) }
        }
        grid.addView(brightness, SpanGrid.LP(2, 2, 1, 2))

        val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        val volume = SbSlider(host, R.drawable.ic_cc_speaker).apply {
            value = audio.getStreamVolume(AudioManager.STREAM_MUSIC) / max.toFloat()
            onChange = { v -> runCatching { audio.setStreamVolume(AudioManager.STREAM_MUSIC, (v * max).toInt(), 0) } }
        }
        grid.addView(volume, SpanGrid.LP(3, 2, 1, 2))

        // Focus
        val focus = module(30f)
        val focusRow = LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(12f), 0, dp(12f), 0)
        }
        val moon = ImageView(host).apply {
            setImageResource(R.drawable.ic_cc_moon)
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        focusRow.addView(moon, LinearLayout.LayoutParams(dp(38f), dp(38f)))
        focusRow.addView(TextView(host).apply {
            text = "Focus"
            textSize = 15f
            typeface = Sb.font(600)
            setTextColor(Color.WHITE)
        }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(10f) })
        val refreshFocus = {
            val on = host.dndOn()
            moon.background = Sb.circle(if (on) Sb.IOS_PURPLE else 0x3DFFFFFF)
            moon.setColorFilter(Color.WHITE)
        }
        refreshFocus()
        refreshers += refreshFocus
        focus.addView(focusRow, FrameLayout.LayoutParams(MATCH, MATCH))
        focus.isClickable = true
        focus.setOnClickListener { startSafely(Intent("android.settings.ZEN_MODE_SETTINGS")) }
        grid.addView(focus, SpanGrid.LP(0, 3, 2, 1))

        // Shortcuts row
        grid.addView(toggle(R.drawable.ic_cc_flashlight, Color.WHITE, { host.torchOn }, "Flashlight") {
            host.toggleTorch()
        }, SpanGrid.LP(0, 4))
        grid.addView(toggle(R.drawable.ic_cc_timer, Color.WHITE, { false }, "Timer") {
            startSafely(if (Build.VERSION.SDK_INT >= 26) Intent(android.provider.AlarmClock.ACTION_SHOW_TIMERS) else Intent(android.provider.AlarmClock.ACTION_SET_TIMER))
        }, SpanGrid.LP(1, 4))
        grid.addView(toggle(R.drawable.ic_cc_calculator, Color.WHITE, { false }, "Calculator") {
            startSafely(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_CALCULATOR))
        }, SpanGrid.LP(2, 4))
        grid.addView(toggle(R.drawable.ic_cc_camera, Color.WHITE, { false }, "Camera") {
            startSafely(Intent(android.provider.MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA))
        }, SpanGrid.LP(3, 4))
    }

    fun refreshStates() = refreshers.forEach { it() }

    override fun onShow() {
        panel.translationY = -dp(40f).toFloat()
        panel.alpha = 0f
        panel.scaleX = 0.96f; panel.scaleY = 0.96f
        panel.animate().translationY(0f).alpha(1f).scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(Sb.SPRING).start()
    }

    override fun onHide(end: () -> Unit) {
        panel.animate().translationY(-dp(60f).toFloat()).alpha(0f).setDuration(200).setInterpolator(Sb.EASE_IN).withEndAction(end).start()
    }
}

/** iOS 26 Spotlight: Siri Suggestions on top, search field at the bottom above the keyboard. */
class SpotlightOverlay(host: IosLauncher) : SbOverlayBase(host) {
    private val content = LinearLayout(host)
    private val results = LinearLayout(host)
    private val suggestionsBox = LinearLayout(host)
    private val bar = LinearLayout(host)
    private val field = EditText(host)
    private var bottomBase = 0

    init {
        root.setOnClickListener { dismiss() }
        content.orientation = LinearLayout.VERTICAL
        content.setPadding(dp(18f), host.statusInset + dp(18f), dp(18f), 0)

        suggestionsBox.orientation = LinearLayout.VERTICAL
        suggestionsBox.addView(sectionTitle("Siri Suggestions"))
        val row = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        host.suggestions(4).forEach { app ->
            val icon = AppIconView(host, dp(58f), true)
            icon.bind(app)
            icon.setOnClickListener(null)
            icon.listener = object : AppIconView.Listener {
                override fun isEditMode() = false
                override fun onIconTap(view: AppIconView) { host.launch(app, view.iconView); dismiss(true) }
                override fun onIconLongPress(view: AppIconView) {}
                override fun onIconDragStart(view: AppIconView, rawX: Float, rawY: Float) {}
                override fun onIconRemove(view: AppIconView) {}
            }
            row.addView(icon, LinearLayout.LayoutParams(0, dp(92f), 1f))
        }
        suggestionsBox.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))
        suggestionsBox.background = Sb.frosted(host, 26f, 0x26FFFFFF, 0x14FFFFFF)
        suggestionsBox.setPadding(dp(8f), dp(12f), dp(8f), dp(6f))
        content.addView(suggestionsBox, LinearLayout.LayoutParams(MATCH, WRAP))

        results.orientation = LinearLayout.VERTICAL
        content.addView(ScrollView(host).apply {
            isVerticalScrollBarEnabled = false
            addView(results, FrameLayout.LayoutParams(MATCH, WRAP))
        }, LinearLayout.LayoutParams(MATCH, 0, 1f).apply { topMargin = dp(12f) })
        root.addView(content, FrameLayout.LayoutParams(MATCH, MATCH).apply { bottomMargin = dp(80f) })

        bar.orientation = LinearLayout.HORIZONTAL
        bar.gravity = Gravity.CENTER_VERTICAL
        bar.background = Sb.frosted(host, 24f, 0x40FFFFFF, 0x26FFFFFF)
        bar.setPadding(dp(14f), 0, dp(14f), 0)
        bar.addView(ImageView(host).apply {
            setImageResource(R.drawable.ic_launcher_search)
            setColorFilter(0xCCFFFFFF.toInt())
        }, LinearLayout.LayoutParams(dp(20f), dp(20f)))
        field.apply {
            hint = "Search"
            setHintTextColor(0x99FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 17f
            background = null
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(10f), 0, 0, 0)
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = updateResults(s?.toString().orEmpty())
                override fun afterTextChanged(s: Editable?) = Unit
            })
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    val q = text.toString().trim()
                    val first = host.searchApps(q).firstOrNull()
                    if (first != null) { host.launch(first, null); dismiss(true) } else if (q.isNotEmpty()) webSearch(q)
                    true
                } else false
            }
        }
        bar.addView(field, LinearLayout.LayoutParams(0, MATCH, 1f))
        bottomBase = host.navInset + dp(14f)
        root.addView(bar, FrameLayout.LayoutParams(MATCH, dp(48f), Gravity.BOTTOM).apply {
            leftMargin = dp(18f); rightMargin = dp(18f); bottomMargin = bottomBase
        })
    }

    private fun sectionTitle(text: String) = TextView(host).apply {
        this.text = text
        textSize = 13f
        typeface = Sb.font(600)
        setTextColor(0xB3FFFFFF.toInt())
        setPadding(dp(10f), 0, 0, dp(6f))
    }

    private fun updateResults(query: String) {
        results.removeAllViews()
        val q = query.trim()
        suggestionsBox.visibility = if (q.isEmpty()) View.VISIBLE else View.GONE
        if (q.isEmpty()) return
        val matches = host.searchApps(q).take(12)
        if (matches.isNotEmpty()) {
            results.addView(sectionTitle(if (matches.size == 1) "Top Hit" else "Applications"))
            val box = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                background = Sb.frosted(host, 22f, 0x26FFFFFF, 0x14FFFFFF)
                setPadding(0, dp(4f), 0, dp(4f))
            }
            matches.forEach { app ->
                box.addView(LinearLayout(host).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(12f), dp(6f), dp(12f), dp(6f))
                    isClickable = true
                    val iv = ImageView(host).apply { setImageBitmap(app.icon) }
                    addView(iv, LinearLayout.LayoutParams(dp(38f), dp(38f)))
                    addView(TextView(host).apply {
                        text = app.label
                        textSize = 16f
                        setTextColor(Color.WHITE)
                        maxLines = 1
                        ellipsize = TextUtils.TruncateAt.END
                    }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(12f) })
                    setOnClickListener { host.launch(app, iv); dismiss(true) }
                }, LinearLayout.LayoutParams(MATCH, WRAP))
            }
            results.addView(box, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(14f) })
        }
        results.addView(sectionTitle("Search Web"))
        results.addView(LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Sb.frosted(host, 22f, 0x26FFFFFF, 0x14FFFFFF)
            setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            isClickable = true
            addView(ImageView(host).apply {
                setImageResource(R.drawable.ic_launcher_search)
                setColorFilter(Sb.IOS_BLUE)
            }, LinearLayout.LayoutParams(dp(22f), dp(22f)))
            addView(TextView(host).apply {
                text = "Search Web for \u201C$q\u201D"
                textSize = 16f
                setTextColor(Color.WHITE)
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(12f) })
            setOnClickListener { webSearch(q) }
        }, LinearLayout.LayoutParams(MATCH, WRAP))
    }

    private fun webSearch(q: String) {
        dismiss(true)
        val search = Intent(Intent.ACTION_WEB_SEARCH).putExtra(android.app.SearchManager.QUERY, q).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { host.startActivity(search) }.onFailure {
            runCatching {
                host.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=" + Uri.encode(q))).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        }
    }

    override fun onImeInset(px: Int) {
        val lp = bar.layoutParams as FrameLayout.LayoutParams
        lp.bottomMargin = maxOf(bottomBase, px + dp(10f))
        bar.layoutParams = lp
        val clp = content.layoutParams as FrameLayout.LayoutParams
        clp.bottomMargin = lp.bottomMargin + dp(60f)
        content.layoutParams = clp
    }

    override fun onShow() {
        content.alpha = 0f
        content.translationY = -dp(24f).toFloat()
        content.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Sb.EASE_OUT).start()
        bar.alpha = 0f
        bar.translationY = dp(30f).toFloat()
        bar.animate().alpha(1f).translationY(0f).setDuration(320).setInterpolator(Sb.SPRING).start()
        field.requestFocus()
        host.main.postDelayed({ host.showKeyboard(field) }, 120)
        onImeInset(host.imeInset)
    }

    override fun onHide(end: () -> Unit) {
        host.hideKeyboard(field)
        content.animate().alpha(0f).translationY(-dp(20f).toFloat()).setDuration(180).start()
        bar.animate().alpha(0f).translationY(dp(20f).toFloat()).setDuration(180).withEndAction(end).start()
    }
}

internal fun String.sbInitial(): String {
    val c = trim().firstOrNull()?.uppercaseChar() ?: return "#"
    return if (c in 'A'..'Z') c.toString() else "#"
}

internal fun matchesQuery(app: SpringboardApp, q: String): Boolean {
    val query = q.lowercase(Locale.getDefault())
    return app.label.lowercase(Locale.getDefault()).contains(query) || app.packageName.contains(query)
}
