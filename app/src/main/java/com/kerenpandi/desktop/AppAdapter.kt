package com.kerenpandi.desktop

import android.graphics.Color
import android.graphics.Typeface
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class AppAdapter(
    private val mode: Int,
    private val onClick: (AppInfo, View) -> Unit,
    private val onLong: (AppInfo, View) -> Unit
) : RecyclerView.Adapter<AppAdapter.VH>() {

    companion object {
        const val DESK = 0
        const val DRAWER = 1
        const val TASK = 2
    }

    var items: List<AppInfo> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }
    var running: Set<String> = emptySet()

    class VH(val root: LinearLayout, val icon: ImageView, val label: TextView?, val dot: View?) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        if (mode == TASK) {
            root.gravity = Gravity.CENTER
            root.layoutParams = RecyclerView.LayoutParams(c.dp(48), RecyclerView.LayoutParams.MATCH_PARENT)
            root.background = c.ripple(Color.TRANSPARENT, 12, rippleColor = 0x33FFFFFF)
            val icon = ImageView(c)
            root.addView(icon, LinearLayout.LayoutParams(c.dp(34), c.dp(34)).apply { topMargin = c.dp(4) })
            val dot = View(c).apply { background = c.rounded(0xFF8AB4FF.toInt(), 2) }
            root.addView(dot, LinearLayout.LayoutParams(c.dp(12), c.dp(3)).apply { topMargin = c.dp(4) })
            return VH(root, icon, null, dot)
        }
        root.gravity = Gravity.CENTER_HORIZONTAL
        root.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
        root.setPadding(c.dp(2), c.dp(8), c.dp(2), c.dp(8))
        root.background = c.ripple(Color.TRANSPARENT, 16, rippleColor = if (mode == DESK) 0x33FFFFFF else Ui.RIPPLE)
        val iconSize = if (mode == DESK) 58 else 54
        val icon = ImageView(c).apply { elevation = c.dp(2).toFloat() }
        root.addView(icon, LinearLayout.LayoutParams(c.dp(iconSize), c.dp(iconSize)))
        val label = TextView(c).apply {
            textSize = 11.5f
            setTextColor(if (mode == DESK) Color.WHITE else Ui.TEXT)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            gravity = Gravity.CENTER
            includeFontPadding = false
            if (mode == DESK) setShadowLayer(c.dp(4).toFloat(), 0f, c.dp(1).toFloat(), 0x99000000.toInt())
        }
        root.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(6) })
        return VH(root, icon, label, null)
    }

    override fun onBindViewHolder(h: VH, position: Int) {
        val a = items[position]
        h.icon.setImageBitmap(a.icon)
        h.label?.text = a.label
        h.dot?.visibility = if (a.key in running) View.VISIBLE else View.INVISIBLE
        h.root.contentDescription = a.label
        h.root.setOnClickListener { onClick(a, h.icon) }
        h.root.setOnLongClickListener { onLong(a, h.root); true }
    }

    override fun getItemCount() = items.size
}
