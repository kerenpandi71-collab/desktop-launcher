package com.kerenpandi.desktop.ios

import com.example.liquidglass.*
import com.kerenpandi.desktop.R

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.os.BatteryManager
import android.text.Editable
import android.text.TextUtils
import android.text.TextWatcher
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextClock
import android.widget.TextView
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

private const val MATCH = ViewGroup.LayoutParams.MATCH_PARENT
private const val WRAP = ViewGroup.LayoutParams.WRAP_CONTENT

/** Square App Library folder: 3 big icons + a 4-icon cluster (or 4 big icons when it fits). */
class LibraryCardView(context: Context) : ViewGroup(context) {
    val big = List(4) { ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }
    val small = List(4) { ImageView(context).apply { scaleType = ImageView.ScaleType.FIT_CENTER } }
    val clusterHit = View(context)
    var clusterMode = false

    init {
        big.forEach { addView(it) }
        small.forEach { addView(it) }
        addView(clusterHit)
        background = Sb.frosted(context, 26f, 0x2EFFFFFF, 0x1AFFFFFF)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val w = MeasureSpec.getSize(widthMeasureSpec)
        setMeasuredDimension(w, w)
        for (i in 0 until childCount) getChildAt(i).measure(MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.EXACTLY))
    }

    override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
        val w = width
        val pad = (w * 0.1f).toInt()
        val gap = (w * 0.08f).toInt()
        val q = (w - pad * 2 - gap) / 2
        fun place(v: View, x: Int, y: Int, s: Int) {
            v.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY))
            v.layout(x, y, x + s, y + s)
        }
        place(big[0], pad, pad, q)
        place(big[1], pad + q + gap, pad, q)
        place(big[2], pad, pad + q + gap, q)
        val qx = pad + q + gap
        val qy = pad + q + gap
        place(big[3], qx, qy, q)
        val g2 = (q * 0.12f).toInt()
        val s = (q - g2) / 2
        place(small[0], qx, qy, s)
        place(small[1], qx + s + g2, qy, s)
        place(small[2], qx, qy + s + g2, s)
        place(small[3], qx + s + g2, qy + s + g2, s)
        place(clusterHit, qx, qy, q)
    }
}

/** The last Home Screen page: iOS App Library with category folders and an A–Z search list. */
class AppLibraryView(private val host: IosLauncher) : FrameLayout(host) {
    private var sections: List<Pair<String, List<SpringboardApp>>> = emptyList()
    private val grid = RecyclerView(host)
    private val searchList = RecyclerView(host)
    private val scrubber = LinearLayout(host)
    private val header = LinearLayout(host)
    private val pill = LinearLayout(host)
    private val field = EditText(host)
    private val cancel = TextView(host)
    private var searching = false
    private var expanded: FrameLayout? = null
    private var rows: List<Any> = emptyList()
    private val letterIndex = LinkedHashMap<String, Int>()

    private fun dp(v: Float) = Sb.dp(host, v)

    init {
        clipChildren = false
        grid.layoutManager = GridLayoutManager(host, 2)
        grid.adapter = CardAdapter()
        grid.clipToPadding = false
        grid.itemAnimator = null
        grid.overScrollMode = View.OVER_SCROLL_NEVER
        grid.setItemViewCacheSize(12)
        addView(grid, LayoutParams(MATCH, MATCH))

        searchList.layoutManager = LinearLayoutManager(host)
        searchList.adapter = SearchAdapter()
        searchList.clipToPadding = false
        searchList.itemAnimator = null
        searchList.visibility = View.GONE
        searchList.addOnScrollListener(object : RecyclerView.OnScrollListener() {
            override fun onScrollStateChanged(rv: RecyclerView, newState: Int) {
                if (newState == RecyclerView.SCROLL_STATE_DRAGGING) host.hideKeyboard(field)
            }
        })
        addView(searchList, LayoutParams(MATCH, MATCH))

        scrubber.orientation = LinearLayout.VERTICAL
        scrubber.gravity = Gravity.CENTER
        scrubber.visibility = View.GONE
        ("ABCDEFGHIJKLMNOPQRSTUVWXYZ#").forEach { ch ->
            scrubber.addView(TextView(host).apply {
                text = ch.toString()
                textSize = 10.5f
                typeface = Sb.font(600)
                setTextColor(Sb.IOS_BLUE)
                gravity = Gravity.CENTER
                includeFontPadding = false
            }, LinearLayout.LayoutParams(dp(18f), 0, 1f))
        }
        scrubber.setOnTouchListener { v, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN || e.actionMasked == MotionEvent.ACTION_MOVE) {
                v.parent?.requestDisallowInterceptTouchEvent(true)
                val i = (e.y / v.height * scrubber.childCount).toInt().coerceIn(0, scrubber.childCount - 1)
                val letter = (scrubber.getChildAt(i) as TextView).text.toString()
                letterIndex[letter]?.let { pos ->
                    (searchList.layoutManager as LinearLayoutManager).scrollToPositionWithOffset(pos, 0)
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                }
            }
            true
        }
        addView(scrubber, LayoutParams(dp(22f), MATCH, Gravity.END))

        header.orientation = LinearLayout.HORIZONTAL
        header.gravity = Gravity.CENTER_VERTICAL
        pill.orientation = LinearLayout.HORIZONTAL
        pill.gravity = Gravity.CENTER_VERTICAL
        pill.background = Sb.frosted(host, 20f, 0x3DFFFFFF, 0x1FFFFFFF)
        pill.setPadding(dp(12f), 0, dp(12f), 0)
        pill.addView(ImageView(host).apply {
            setImageResource(R.drawable.ic_launcher_search)
            setColorFilter(0xCCFFFFFF.toInt())
        }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
        field.apply {
            hint = "App Library"
            setHintTextColor(0xB3FFFFFF.toInt())
            setTextColor(Color.WHITE)
            textSize = 16f
            background = null
            setSingleLine(true)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(8f), 0, 0, 0)
            setOnFocusChangeListener { _, hasFocus -> if (hasFocus) enterSearch() }
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) = Unit
                override fun onTextChanged(s: CharSequence?, a: Int, b: Int, c: Int) { if (searching) filter(s?.toString().orEmpty()) }
                override fun afterTextChanged(s: Editable?) = Unit
            })
            setOnEditorActionListener { _, _, _ ->
                rows.firstOrNull { it is SpringboardApp }?.let { host.launch(it as SpringboardApp, null) }
                true
            }
        }
        pill.addView(field, LinearLayout.LayoutParams(0, MATCH, 1f))
        header.addView(pill, LinearLayout.LayoutParams(0, dp(40f), 1f))
        cancel.apply {
            text = "Cancel"
            textSize = 16f
            setTextColor(Color.WHITE)
            setPadding(dp(14f), dp(8f), dp(2f), dp(8f))
            visibility = View.GONE
            setOnClickListener { exitSearch() }
        }
        header.addView(cancel, LinearLayout.LayoutParams(WRAP, WRAP))
        addView(header, LayoutParams(MATCH, WRAP, Gravity.TOP))
        applyInsets()
    }

    fun applyInsets() {
        val top = host.statusInset + dp(10f)
        (header.layoutParams as LayoutParams).apply {
            topMargin = top; leftMargin = dp(20f); rightMargin = dp(20f)
            header.layoutParams = this
        }
        grid.setPadding(dp(16f), top + dp(58f), dp(16f), host.navInset + dp(28f))
        searchList.setPadding(dp(20f), top + dp(56f), dp(30f), host.navInset + dp(28f) + host.imeInset)
        (scrubber.layoutParams as LayoutParams).apply {
            topMargin = top + dp(70f); bottomMargin = host.navInset + dp(30f) + host.imeInset
            scrubber.layoutParams = this
        }
    }

    fun refresh() {
        sections = host.libraryCategories()
        grid.adapter?.notifyDataSetChanged()
        if (searching) filter(field.text.toString())
    }

    fun handleBack(): Boolean {
        if (expanded != null) { closeCategory(); return true }
        if (searching) { exitSearch(); return true }
        return false
    }

    fun reset() {
        if (expanded != null) closeCategory()
        if (searching) exitSearch()
        grid.scrollToPosition(0)
    }

    private fun enterSearch() {
        if (searching) return
        searching = true
        filter(field.text.toString())
        cancel.visibility = View.VISIBLE
        searchList.alpha = 0f; searchList.visibility = View.VISIBLE
        scrubber.visibility = View.VISIBLE
        searchList.animate().alpha(1f).setDuration(180).start()
        grid.animate().alpha(0f).setDuration(160).withEndAction { grid.visibility = View.INVISIBLE }.start()
        host.showKeyboard(field)
    }

    private fun exitSearch() {
        searching = false
        field.setText("")
        field.clearFocus()
        host.hideKeyboard(field)
        cancel.visibility = View.GONE
        scrubber.visibility = View.GONE
        grid.visibility = View.VISIBLE
        grid.animate().alpha(1f).setDuration(180).start()
        searchList.animate().alpha(0f).setDuration(150).withEndAction { searchList.visibility = View.GONE }.start()
    }

    private fun filter(query: String) {
        val q = query.trim()
        val list = host.allApps.filter { q.isEmpty() || matchesQuery(it, q) }
        val out = ArrayList<Any>()
        letterIndex.clear()
        list.groupBy { it.label.sbInitial() }.toSortedMap(compareBy<String> { if (it == "#") "{" else it }).forEach { (letter, apps) ->
            letterIndex[letter] = out.size
            out.add(letter)
            out.addAll(apps)
        }
        rows = out
        searchList.adapter?.notifyDataSetChanged()
    }

    fun onImeChanged() = applyInsets()

    private fun openCategory(title: String, apps: List<SpringboardApp>, from: View) {
        if (expanded != null) return
        val overlay = FrameLayout(host).apply {
            setBackgroundColor(0x80000000.toInt())
            isClickable = true
            setOnClickListener { closeCategory() }
        }
        val titleView = TextView(host).apply {
            text = title
            textSize = 26f
            typeface = Sb.font(700)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
        }
        overlay.addView(titleView, LayoutParams(MATCH, WRAP, Gravity.TOP).apply { topMargin = host.statusInset + dp(70f) })
        val cols = 4
        val cellH = dp(98f)
        val rowsCount = ceil(apps.size / cols.toDouble()).toInt()
        val maxH = height - host.statusInset - host.navInset - dp(220f)
        val listH = min(rowsCount * cellH + dp(24f), max(cellH, maxH))
        val panel = FrameLayout(host).apply {
            background = Sb.frosted(host, 38f, 0x40FFFFFF, 0x26FFFFFF)
            isClickable = true
        }
        val rv = RecyclerView(host).apply {
            layoutManager = GridLayoutManager(host, cols)
            setPadding(dp(8f), dp(12f), dp(8f), dp(12f))
            clipToPadding = false
            overScrollMode = View.OVER_SCROLL_NEVER
            adapter = object : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
                override fun getItemCount() = apps.size
                override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
                    val v = AppIconView(host, dp(58f), true)
                    v.layoutParams = RecyclerView.LayoutParams(MATCH, cellH)
                    return object : RecyclerView.ViewHolder(v) {}
                }
                override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
                    val v = holder.itemView as AppIconView
                    val app = apps[position]
                    v.bind(app)
                    v.listener = libraryIconListener
                }
            }
        }
        panel.addView(rv, LayoutParams(MATCH, MATCH))
        overlay.addView(panel, LayoutParams(MATCH, listH, Gravity.CENTER).apply {
            leftMargin = dp(26f); rightMargin = dp(26f); topMargin = dp(40f)
        })
        addView(overlay, LayoutParams(MATCH, MATCH))
        expanded = overlay
        val r = Sb.offsetIn(from, this)
        overlay.alpha = 0f
        overlay.animate().alpha(1f).setDuration(200).start()
        panel.post {
            val pr = Sb.offsetIn(panel, this)
            panel.pivotX = (r.centerX() - pr.left).toFloat()
            panel.pivotY = (r.centerY() - pr.top).toFloat()
            panel.scaleX = 0.25f; panel.scaleY = 0.25f
            panel.animate().scaleX(1f).scaleY(1f).setDuration(380).setInterpolator(Sb.SPRING).start()
        }
    }

    private fun closeCategory() {
        val ov = expanded ?: return
        expanded = null
        ov.animate().alpha(0f).setDuration(180).withEndAction { removeView(ov) }.start()
    }

    private val libraryIconListener = object : AppIconView.Listener {
        override fun isEditMode() = false
        override fun onIconTap(view: AppIconView) { view.app?.let { host.launch(it, view.iconView) } }
        override fun onIconLongPress(view: AppIconView) { view.app?.let { host.showLibraryMenu(it, view.iconView) } }
        override fun onIconDragStart(view: AppIconView, rawX: Float, rawY: Float) {}
        override fun onIconRemove(view: AppIconView) {}
    }

    private fun bindIcon(iv: ImageView, app: SpringboardApp?) {
        if (app == null) {
            iv.setImageDrawable(null); iv.visibility = View.INVISIBLE
            iv.setOnClickListener(null); iv.setOnLongClickListener(null)
            return
        }
        iv.visibility = View.VISIBLE
        iv.setImageBitmap(app.icon)
        iv.contentDescription = app.label
        iv.setOnClickListener { host.launch(app, iv) }
        iv.setOnLongClickListener {
            it.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
            host.showLibraryMenu(app, iv); true
        }
        iv.setOnTouchListener { v, e ->
            when (e.actionMasked) {
                MotionEvent.ACTION_DOWN -> (v as ImageView).setColorFilter(0x59000000)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> (v as ImageView).clearColorFilter()
            }
            false
        }
    }

    private inner class CardAdapter : RecyclerView.Adapter<CardAdapter.Holder>() {
        inner class Holder(val col: LinearLayout, val card: LibraryCardView, val label: TextView) : RecyclerView.ViewHolder(col)

        override fun getItemCount() = sections.size

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
            val col = LinearLayout(host).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(8f), 0, dp(8f), dp(14f))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            }
            val card = LibraryCardView(host)
            col.addView(card, LinearLayout.LayoutParams(MATCH, WRAP))
            val label = TextView(host).apply {
                textSize = 12f
                typeface = Sb.font(500)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                setShadowLayer(Sb.dpf(host, 2f), 0f, 0f, 0x55000000)
            }
            col.addView(label, LinearLayout.LayoutParams(MATCH, WRAP).apply { topMargin = dp(6f) })
            return Holder(col, card, label)
        }

        override fun onBindViewHolder(holder: Holder, position: Int) {
            val (title, apps) = sections[position]
            holder.label.text = title
            val card = holder.card
            val cluster = apps.size > 4 && title != SpringboardCategories.SUGGESTIONS
            card.clusterMode = cluster
            for (i in 0 until 3) bindIcon(card.big[i], apps.getOrNull(i))
            if (cluster) {
                bindIcon(card.big[3], null)
                for (i in 0 until 4) {
                    val app = apps.getOrNull(3 + i)
                    card.small[i].visibility = if (app == null) View.INVISIBLE else View.VISIBLE
                    card.small[i].setImageBitmap(app?.icon)
                    card.small[i].setOnClickListener(null)
                }
                card.clusterHit.visibility = View.VISIBLE
                card.clusterHit.setOnClickListener { openCategory(title, apps, card) }
            } else {
                bindIcon(card.big[3], apps.getOrNull(3))
                card.small.forEach { it.visibility = View.GONE }
                card.clusterHit.visibility = View.GONE
                card.clusterHit.setOnClickListener(null)
            }
            card.setOnClickListener(null)
        }
    }

    private inner class SearchAdapter : RecyclerView.Adapter<RecyclerView.ViewHolder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(position: Int) = if (rows[position] is String) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
            val v: View = if (viewType == 0) TextView(host).apply {
                textSize = 13f
                typeface = Sb.font(700)
                setTextColor(0x99FFFFFF.toInt())
                setPadding(dp(4f), dp(14f), 0, dp(4f))
                layoutParams = RecyclerView.LayoutParams(MATCH, WRAP)
            } else LinearLayout(host).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4f), dp(6f), dp(4f), dp(6f))
                isClickable = true
                layoutParams = RecyclerView.LayoutParams(MATCH, dp(58f))
                addView(ImageView(host).apply { tag = "icon" }, LinearLayout.LayoutParams(dp(42f), dp(42f)))
                addView(TextView(host).apply {
                    tag = "label"
                    textSize = 17f
                    setTextColor(Color.WHITE)
                    maxLines = 1
                    ellipsize = TextUtils.TruncateAt.END
                }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(14f) })
            }
            return object : RecyclerView.ViewHolder(v) {}
        }

        override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
            val item = rows[position]
            if (item is String) {
                (holder.itemView as TextView).text = item
                return
            }
            val app = item as SpringboardApp
            val row = holder.itemView
            val iv = row.findViewWithTag<ImageView>("icon")
            iv.setImageBitmap(app.icon)
            row.findViewWithTag<TextView>("label").text = app.label
            row.setOnClickListener { host.launch(app, iv) }
            row.setOnLongClickListener { host.showLibraryMenu(app, iv); true }
        }
    }
}

/** Today View (left of the first page): clock, calendar, battery and Siri Suggestions widgets. */
class TodayView(private val host: IosLauncher) : ScrollView(host) {
    private val column = LinearLayout(host)
    private val battery = BatteryRingView(host)
    private val batteryText = TextView(host)
    private val suggestionsRow = LinearLayout(host)

    private fun dp(v: Float) = Sb.dp(host, v)

    init {
        isVerticalScrollBarEnabled = false
        overScrollMode = View.OVER_SCROLL_NEVER
        column.orientation = LinearLayout.VERTICAL
        addView(column, LayoutParams(MATCH, WRAP))

        column.addView(LinearLayout(host).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = Sb.frosted(host, 20f, 0x3DFFFFFF, 0x1FFFFFFF)
            setPadding(dp(12f), 0, dp(12f), 0)
            isClickable = true
            addView(ImageView(host).apply {
                setImageResource(R.drawable.ic_launcher_search)
                setColorFilter(0xCCFFFFFF.toInt())
            }, LinearLayout.LayoutParams(dp(18f), dp(18f)))
            addView(TextView(host).apply {
                text = "Search"
                textSize = 16f
                setTextColor(0xB3FFFFFF.toInt())
            }, LinearLayout.LayoutParams(0, WRAP, 1f).apply { leftMargin = dp(8f) })
            setOnClickListener { host.openSpotlight() }
        }, LinearLayout.LayoutParams(MATCH, dp(40f)).apply { bottomMargin = dp(18f) })

        // Large clock widget
        column.addView(card().apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(18f), dp(16f), dp(18f), dp(18f))
            addView(TextClock(host).apply {
                format12Hour = "EEEE, d MMMM"
                format24Hour = "EEEE, d MMMM"
                textSize = 15f
                typeface = Sb.font(600)
                setTextColor(0xD9FFFFFF.toInt())
            })
            addView(TextClock(host).apply {
                format12Hour = "h:mm"
                format24Hour = "HH:mm"
                textSize = 64f
                typeface = Sb.font(300)
                setTextColor(Color.WHITE)
                includeFontPadding = false
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(4f) })
        }, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(16f) })

        // Two small widgets
        val pair = LinearLayout(host).apply { orientation = LinearLayout.HORIZONTAL }
        pair.addView(card().apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            val frame = FrameLayout(host)
            frame.addView(battery, FrameLayout.LayoutParams(dp(84f), dp(84f), Gravity.CENTER))
            batteryText.apply {
                textSize = 18f
                typeface = Sb.font(600)
                setTextColor(Color.WHITE)
                gravity = Gravity.CENTER
            }
            frame.addView(batteryText, FrameLayout.LayoutParams(WRAP, WRAP, Gravity.CENTER))
            addView(frame, LinearLayout.LayoutParams(WRAP, WRAP))
            addView(TextView(host).apply {
                text = "Batteries"
                textSize = 12f
                setTextColor(0xB3FFFFFF.toInt())
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(8f) })
        }, LinearLayout.LayoutParams(0, dp(160f), 1f).apply { rightMargin = dp(8f) })
        pair.addView(card().apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16f), dp(14f), dp(16f), dp(14f))
            addView(TextClock(host).apply {
                format12Hour = "EEEE"; format24Hour = "EEEE"
                textSize = 13f
                typeface = Sb.font(700)
                setTextColor(Sb.IOS_RED)
                isAllCaps = true
            })
            addView(TextClock(host).apply {
                format12Hour = "d"; format24Hour = "d"
                textSize = 50f
                typeface = Sb.font(300)
                setTextColor(Color.WHITE)
                includeFontPadding = false
            })
            addView(TextView(host).apply {
                text = "No events today"
                textSize = 12f
                setTextColor(0xB3FFFFFF.toInt())
            }, LinearLayout.LayoutParams(WRAP, WRAP).apply { topMargin = dp(6f) })
        }, LinearLayout.LayoutParams(0, dp(160f), 1f).apply { leftMargin = dp(8f) })
        column.addView(pair, LinearLayout.LayoutParams(MATCH, WRAP).apply { bottomMargin = dp(16f) })

        // Siri Suggestions
        column.addView(card().apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(10f), dp(14f), dp(10f), dp(6f))
            addView(TextView(host).apply {
                text = "Siri Suggestions"
                textSize = 13f
                typeface = Sb.font(600)
                setTextColor(0xB3FFFFFF.toInt())
                setPadding(dp(8f), 0, 0, dp(6f))
            })
            suggestionsRow.orientation = LinearLayout.HORIZONTAL
            addView(suggestionsRow, LinearLayout.LayoutParams(MATCH, WRAP))
        }, LinearLayout.LayoutParams(MATCH, WRAP))
        applyInsets()
    }

    private fun card() = LinearLayout(host).apply { background = Sb.frosted(host, 24f, 0x33FFFFFF, 0x1AFFFFFF) }

    fun applyInsets() {
        column.setPadding(dp(20f), host.statusInset + dp(12f), dp(20f), host.navInset + dp(30f))
    }

    fun refresh() {
        val status = runCatching { host.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED)) }.getOrNull()
        if (status != null) {
            val level = status.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = status.getIntExtra(BatteryManager.EXTRA_SCALE, 100).coerceAtLeast(1)
            val plugged = status.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) != 0
            if (level >= 0) {
                battery.level = level / scale.toFloat()
                batteryText.text = "${level * 100 / scale}%"
            }
            battery.charging = plugged
        }
        suggestionsRow.removeAllViews()
        host.suggestions(4).forEach { app ->
            val icon = AppIconView(host, dp(56f), true)
            icon.bind(app)
            icon.listener = object : AppIconView.Listener {
                override fun isEditMode() = false
                override fun onIconTap(view: AppIconView) = host.launch(app, view.iconView)
                override fun onIconLongPress(view: AppIconView) = host.showLibraryMenu(app, view.iconView)
                override fun onIconDragStart(view: AppIconView, rawX: Float, rawY: Float) {}
                override fun onIconRemove(view: AppIconView) {}
            }
            suggestionsRow.addView(icon, LinearLayout.LayoutParams(0, dp(90f), 1f))
        }
    }
}
