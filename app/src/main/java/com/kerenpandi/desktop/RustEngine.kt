package com.kerenpandi.desktop

/**
 * Optional native Rust search engine.
 *
 * The launcher remains usable when the native library is unavailable (for example,
 * on an ABI for which no Rust binary has been packaged); callers must use the
 * Kotlin fallback in that case.
 */
internal object RustEngine {
    private val loaded: Boolean = runCatching {
        System.loadLibrary("desktop_engine")
        true
    }.getOrDefault(false)

    @JvmStatic
    private external fun nativeEngineVersion(): String

    @JvmStatic
    private external fun nativeFilterIndices(query: String, candidates: Array<String>): IntArray

    @JvmStatic
    private external fun nativeIsAreaFree(cols: Int, rows: Int, cx: Int, cy: Int, sx: Int, sy: Int, occupied: IntArray): Int

    @JvmStatic
    private external fun nativeFindFreeCell(cols: Int, rows: Int, sx: Int, sy: Int, px: Int, py: Int, occupied: IntArray): IntArray

    fun version(): String? = if (loaded) {
        runCatching { nativeEngineVersion() }.getOrNull()
    } else null

    fun isAreaFree(cols: Int, rows: Int, cx: Int, cy: Int, sx: Int, sy: Int, occupied: IntArray): Boolean? {
        if (!loaded) return null
        return runCatching { nativeIsAreaFree(cols, rows, cx, cy, sx, sy, occupied) == 1 }.getOrNull()
    }

    fun findFreeCell(cols: Int, rows: Int, sx: Int, sy: Int, px: Int, py: Int, occupied: IntArray): IntArray? {
        if (!loaded) return null
        return runCatching { nativeFindFreeCell(cols, rows, sx, sy, px, py, occupied) }.getOrNull()?.takeIf { it.size == 2 }
    }

    fun filterIndices(query: String, candidates: Array<String>): IntArray? {
        if (!loaded) return null
        return runCatching { nativeFilterIndices(query, candidates) }.getOrNull()
    }
}
