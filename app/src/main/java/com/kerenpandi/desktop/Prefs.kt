package com.kerenpandi.desktop

import android.content.Context

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("desktop", Context.MODE_PRIVATE)

    private fun get(k: String): List<String> = (sp.getString(k, "") ?: "").split("|").filter { it.isNotBlank() }
    private fun put(k: String, v: List<String>) = sp.edit().putString(k, v.joinToString("|")).apply()
    private fun bool(k: String, def: Boolean) = sp.getBoolean(k, def)
    private fun setBool(k: String, v: Boolean) = sp.edit().putBoolean(k, v).apply()

    var pinned: List<String>
        get() = get("pinned")
        set(v) = put("pinned", v)
    var recents: List<String>
        get() = get("recents")
        set(v) = put("recents", v)
    var taskbarHidden: Boolean
        get() = bool("tb_hidden", false)
        set(v) = setBool("tb_hidden", v)
    var hideStatusBar: Boolean
        get() = bool("hide_sb", true)
        set(v) = setBool("hide_sb", v)
    var headsUp: Boolean
        get() = bool("heads_up", true)
        set(v) = setBool("heads_up", v)
    var useShizuku: Boolean
        get() = bool("use_shizuku", true)
        set(v) = setBool("use_shizuku", v)
    var desktopLabelsHidden: Boolean
        get() = bool("desk_labels_hidden", false)
        set(v) = setBool("desk_labels_hidden", v)
    var heroClock: Boolean
        get() = bool("hero_clock", true)
        set(v) = setBool("hero_clock", v)

    var iconShape: Int
        get() = sp.getInt("icon_shape", 0)
        set(v) = sp.edit().putInt("icon_shape", v).apply()
    var glassStrength: Int
        get() = sp.getInt("glass_strength", 1)
        set(v) = sp.edit().putInt("glass_strength", v).apply()
    var uiScale: Float
        get() = sp.getFloat("ui_scale", 1f)
        set(v) = sp.edit().putFloat("ui_scale", v).apply()
    var uiScalePortrait: Float
        get() = sp.getFloat("ui_scale_p", sp.getFloat("ui_scale", 1f))
        set(v) = sp.edit().putFloat("ui_scale_p", v).apply()
    var uiScaleLandscape: Float
        get() = sp.getFloat("ui_scale_l", sp.getFloat("ui_scale", 1f))
        set(v) = sp.edit().putFloat("ui_scale_l", v).apply()
    var sortDesc: Boolean
        get() = bool("sort_desc", false)
        set(v) = setBool("sort_desc", v)

    // ---------- desktop icons + widgets, stored separately for portrait / landscape ----------

    private fun migrate() {
        if (bool("split_v5", false)) return
        val d = get("desktop"); val w = get("widgets")
        sp.edit()
            .putString("desktop_l", d.joinToString("|")).putString("desktop_p", d.joinToString("|"))
            .putString("widgets_l", w.joinToString("|")).putString("widgets_p", w.joinToString("|"))
            .putBoolean("split_v5", true).apply()
    }

    fun desktop(land: Boolean): List<String> { migrate(); return get(if (land) "desktop_l" else "desktop_p") }
    fun setDesktop(land: Boolean, v: List<String>) { migrate(); put(if (land) "desktop_l" else "desktop_p", v.distinct()) }
    fun widgets(land: Boolean): List<String> { migrate(); return get(if (land) "widgets_l" else "widgets_p") }
    fun setWidgets(land: Boolean, v: List<String>) { migrate(); put(if (land) "widgets_l" else "widgets_p", v.distinct()) }

    /** cell positions per orientation: id -> [cx, cy, sx, sy] */
    fun positions(land: Boolean): MutableMap<String, IntArray> {
        val raw = sp.getString(if (land) "pos_l" else "pos_p", "") ?: ""
        val m = LinkedHashMap<String, IntArray>()
        raw.split(";").forEach { e ->
            val i = e.lastIndexOf('=')
            if (i <= 0) return@forEach
            val v = e.substring(i + 1).split(",").mapNotNull { it.toIntOrNull() }
            if (v.size == 4) m[e.substring(0, i)] = v.toIntArray()
        }
        return m
    }
    fun savePositions(land: Boolean, m: Map<String, IntArray>) {
        sp.edit().putString(if (land) "pos_l" else "pos_p", m.entries.joinToString(";") { "${it.key}=${it.value.joinToString(",")}" }).commit()
    }

    fun getSeeded5() = bool("seeded_v4", false)
    fun setSeeded5() = setBool("seeded_v4", true)

    fun addRecent(k: String) {
        recents = (listOf(k) + recents.filter { it != k }).take(8)
    }
}
