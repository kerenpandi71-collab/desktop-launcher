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

    fun version(): String? = if (loaded) {
        runCatching { nativeEngineVersion() }.getOrNull()
    } else null

    fun filterIndices(query: String, candidates: Array<String>): IntArray? {
        if (!loaded) return null
        return runCatching { nativeFilterIndices(query, candidates) }.getOrNull()
    }
}
