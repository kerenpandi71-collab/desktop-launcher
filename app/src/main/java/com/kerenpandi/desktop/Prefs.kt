package com.kerenpandi.desktop

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class AppFolder(val id: String, val name: String, val items: List<String>)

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

    var iconShape: Int
        get() = sp.getInt("icon_shape", 0)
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

    // ---------- desktop icons + widgets (landscape-only since v5.4.0; keys kept for continuity) ----------

    private fun migrate() {
        if (bool("split_v5", false)) return
        val d = get("desktop"); val w = get("widgets")
        sp.edit()
            .putString("desktop_l", d.joinToString("|")).putString("desktop_p", d.joinToString("|"))
            .putString("widgets_l", w.joinToString("|")).putString("widgets_p", w.joinToString("|"))
            .putBoolean("split_v5", true).apply()
    }

    fun desktop(): List<String> { migrate(); return get("desktop_l") }
    fun setDesktop(v: List<String>) { migrate(); put("desktop_l", v.distinct()) }
    fun widgets(): List<String> { migrate(); return get("widgets_l") }
    fun setWidgets(v: List<String>) { migrate(); put("widgets_l", v.distinct()) }

    /** cell positions: id -> [cx, cy, sx, sy] */
    fun positions(): MutableMap<String, IntArray> {
        val raw = sp.getString("pos_l", "") ?: ""
        val m = LinkedHashMap<String, IntArray>()
        raw.split(";").forEach { e ->
            val i = e.lastIndexOf('=')
            if (i <= 0) return@forEach
            val v = e.substring(i + 1).split(",").mapNotNull { it.toIntOrNull() }
            if (v.size == 4) m[e.substring(0, i)] = v.toIntArray()
        }
        return m
    }
    fun savePositions(m: Map<String, IntArray>) {
        sp.edit().putString("pos_l", m.entries.joinToString(";") { "${it.key}=${it.value.joinToString(",")}" }).commit()
    }

    fun getSeeded5() = bool("seeded_v4", false)
    fun setSeeded5() = setBool("seeded_v4", true)

    fun addRecent(k: String) {
        recents = (listOf(k) + recents.filter { it != k }).take(8)
    }

    fun folders(): List<AppFolder> {
        val raw = sp.getString("folders_v1", "[]") ?: return emptyList()
        return runCatching {
            val array = JSONArray(raw)
            List(array.length()) { i ->
                val obj = array.getJSONObject(i)
                val items = obj.optJSONArray("items") ?: JSONArray()
                AppFolder(
                    obj.getString("id"),
                    obj.getString("name"),
                    List(items.length()) { items.optString(it) }
                )
            }
        }.getOrDefault(emptyList())
    }

    fun saveFolders(folders: List<AppFolder>) {
        val array = JSONArray()
        folders.forEach { folder ->
            val items = JSONArray()
            folder.items.forEach { items.put(it) }
            array.put(JSONObject()
                .put("id", folder.id)
                .put("name", folder.name)
                .put("items", items))
        }
        sp.edit().putString("folders_v1", array.toString()).apply()
    }
}
