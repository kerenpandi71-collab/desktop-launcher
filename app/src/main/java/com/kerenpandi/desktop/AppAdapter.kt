package com.kerenpandi.desktop

import android.graphics.Color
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
        const val GRID = 0
        const val DESK = 1
        const val DOCK = 2
    }

    var items: List<AppInfo> = emptyList()
        set(v) { field = v; notifyDataSetChanged() }
    var running: Set<String> = emptySet()

    class VH(val root: LinearLayout, val icon: ImageView, val label: TextView?, val dot: View?) : RecyclerView.ViewHolder(root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val c = parent.context
        val root = LinearLayout(c).apply { orientation = LinearLayout.VERTICAL }
        return if (mode == DOCK) {
            root.gravity = Gravity.CENTER
            root.layoutParams = RecyclerView.LayoutParams(c.dp(48), c.dp(52)).apply {
                leftMargin = c.dp(1); rightMargin = c.dp(1)
            }
            root.background = c.ripple(Color.TRANSPARENT, 14)
            val icon = ImageView(c)
            root.addView(icon, LinearLayout.LayoutParams(c.dp(34), c.dp(34)).apply { topMargin = c.dp(5) })
            val dot = View(c).apply { background = c.rounded(Ui.ACCENT, 2, Color.TRANSPARENT) }
            root.addView(dot, LinearLayout.LayoutParams(c.dp(14), c.dp(3)).apply { topMargin = c.dp(4) })
            VH(root, icon, null, dot)
        } else {
            root.gravity = Gravity.CENTER_HORIZONTAL
            root.layoutParams = RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT)
            root.setPadding(c.dp(4), c.dp(10), c.dp(4), c.dp(10))
            root.background = c.ripple(Color.TRANSPARENT, 18)
            val icon = ImageView(c)
            root.addView(icon, LinearLayout.LayoutParams(c.dp(50), c.dp(50)))
            val label = TextView(c).apply {
                textSize = 12f
                setTextColor(Ui.TEXT)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                gravity = Gravity.CENTER
                if (mode == DESK) setShadowLayer(c.dp(3).toFloat(), 0f, c.dp(1).toFloat(), 0xCC000000.toInt())
            }
            root.addView(label, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply { topMargin = c.dp(6) })
            VH(root, icon, label, null)
        }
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
