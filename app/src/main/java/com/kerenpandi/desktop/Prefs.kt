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
    var desktop: List<String>
        get() = get("desktop")
        set(v) = put("desktop", v)
    var recents: List<String>
        get() = get("recents")
        set(v) = put("recents", v)
    var showClock: Boolean
        get() = bool("clock", true)
        set(v) = setBool("clock", v)
    var taskbarHidden: Boolean
        get() = bool("tb_hidden", false)
        set(v) = setBool("tb_hidden", v)
    var seeded: Boolean
        get() = bool("seeded", false)
        set(v) = setBool("seeded", v)
    var freeformHint: Boolean
        get() = bool("ff_hint", false)
        set(v) = setBool("ff_hint", v)

    var iconShape: Int
        get() = sp.getInt("icon_shape", 0)
        set(v) = sp.edit().putInt("icon_shape", v).apply()
    var overlayTaskbar: Boolean
        get() = bool("overlay_tb", true)
        set(v) = setBool("overlay_tb", v)
    var overlayHidden: Boolean
        get() = bool("overlay_hidden", false)
        set(v) = setBool("overlay_hidden", v)
    var glassStrength: Int
        get() = sp.getInt("glass_strength", 1)
        set(v) = sp.edit().putInt("glass_strength", v).apply()

    var uiScale: Float
        get() = sp.getFloat("ui_scale", 1f)
        set(v) = sp.edit().putFloat("ui_scale", v).apply()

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
        sp.edit().putString(if (land) "pos_l" else "pos_p", m.entries.joinToString(";") { "${it.key}=${it.value.joinToString(",")}" }).apply()
    }

    var widgets: List<String>
        get() = get("widgets")
        set(v) = put("widgets", v)
    var sortDesc: Boolean
        get() = bool("sort_desc", false)
        set(v) = setBool("sort_desc", v)
    var askedA11y: Boolean
        get() = bool("asked_a11y", false)
        set(v) = setBool("asked_a11y", v)

    fun getSeeded4() = bool("seeded_v4", false)
    fun setSeeded4() = setBool("seeded_v4", true)

    fun addRecent(k: String) {
        recents = (listOf(k) + recents.filter { it != k }).take(8)
    }
}
