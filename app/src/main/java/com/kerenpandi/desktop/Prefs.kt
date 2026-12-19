package com.kerenpandi.desktop

import android.content.Context
import android.content.res.Configuration

class Prefs(private val ctx: Context) {
    private val sp = ctx.getSharedPreferences("desktop", Context.MODE_PRIVATE)
    private val orientationSuffix: String
        get() = if (ctx.resources.configuration.orientation == Configuration.ORIENTATION_PORTRAIT) "_p" else "_l"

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
    var parallax: Boolean
        get() = bool("parallax_3d", true)
        set(v) = setBool("parallax_3d", v)
    var launch3d: Boolean
        get() = bool("launch_3d", true)
        set(v) = setBool("launch_3d", v)
    var desktopLabelsHidden: Boolean
        get() = bool("desk_labels_hidden", false)
        set(v) = setBool("desk_labels_hidden", v)

    var iconShape: Int
        get() = sp.getInt("icon_shape", 1)
        set(v) = sp.edit().putInt("icon_shape", v).apply()
    var glassStrength: Int
        get() = sp.getInt("glass_strength", 1)
        set(v) = sp.edit().putInt("glass_strength", v).apply()
    var uiScale: Float
        get() = sp.getFloat("ui_scale", 1f)
        set(v) = sp.edit().putFloat("ui_scale", v).apply()
    var sortDesc: Boolean
        get() = bool("sort_desc", false)
        set(v) = setBool("sort_desc", v)

    // ---------- orientation-specific desktop layouts ----------

    private fun migrate() {
        if (bool("split_v5", false)) return
        val d = get("desktop"); val w = get("widgets")
        sp.edit()
            .putString("desktop_l", d.joinToString("|")).putString("desktop_p", d.joinToString("|"))
            .putString("widgets_l", w.joinToString("|")).putString("widgets_p", w.joinToString("|"))
            .putBoolean("split_v5", true).apply()
    }

    fun desktop(): List<String> { migrate(); return get("desktop$orientationSuffix") }
    fun setDesktop(v: List<String>) { migrate(); put("desktop$orientationSuffix", v.distinct()) }
    fun widgets(): List<String> { migrate(); return get("widgets$orientationSuffix") }
    fun setWidgets(v: List<String>) { migrate(); put("widgets$orientationSuffix", v.distinct()) }

    /** built-in launcher widgets on the desktop: "type:n" */
    fun launcherWidgets(): List<String> = get("lw$orientationSuffix")
    fun setLauncherWidgets(v: List<String>) = put("lw$orientationSuffix", v.distinct())

    /** last desktop page shown (portrait has several pages) */
    var homePage: Int
        get() = sp.getInt("home_page$orientationSuffix", 0)
        set(v) = sp.edit().putInt("home_page$orientationSuffix", v).apply()

    /** cell positions: id -> [cx, cy, sx, sy, page] (older entries have no page = page 0) */
    fun positions(): MutableMap<String, IntArray> {
        val raw = sp.getString("pos$orientationSuffix", "") ?: ""
        val m = LinkedHashMap<String, IntArray>()
        raw.split(";").forEach { e ->
            val i = e.lastIndexOf('=')
            if (i <= 0) return@forEach
            val v = e.substring(i + 1).split(",").mapNotNull { it.toIntOrNull() }
            if (v.size == 4) m[e.substring(0, i)] = (v + 0).toIntArray()
            else if (v.size >= 5) m[e.substring(0, i)] = v.take(5).toIntArray()
        }
        return m
    }
    fun savePositions(m: Map<String, IntArray>) {
        sp.edit().putString("pos$orientationSuffix", m.entries.joinToString(";") { "${it.key}=${it.value.joinToString(",")}" }).commit()
    }

    /** Aluminium OS layout (v7): taskbar pins and desktop glance / Google bar seeded once */
    fun alPinsSeeded() = bool("al_pins_v7", false)
    fun setAlPinsSeeded() = setBool("al_pins_v7", true)
    fun alHomeSeeded() = bool("al_home_v7$orientationSuffix", false)
    fun setAlHomeSeeded() = setBool("al_home_v7$orientationSuffix", true)

    fun getSeeded5() = bool("seeded_v4", false)
    fun setSeeded5() = setBool("seeded_v4", true)

    fun addRecent(k: String) {
        recents = (listOf(k) + recents.filter { it != k }).take(8)
    }
}
