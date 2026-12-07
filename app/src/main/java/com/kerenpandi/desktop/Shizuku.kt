package com.kerenpandi.desktop

import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import rikka.shizuku.Shizuku
import java.util.concurrent.Executors

/**
 * Small Shizuku bridge: runs shell commands with ADB (shell uid) privileges.
 * Used for: real Back/Home/Recents, Wi-Fi / Bluetooth / Data / Airplane toggles,
 * brightness/rotation without WRITE_SETTINGS, power menu (lock/restart/shutdown),
 * freeform window launch, auto-granting launcher permissions.
 */
object Sh {
    const val REQ = 7101
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    var onChanged: (() -> Unit)? = null

    private val permListener = Shizuku.OnRequestPermissionResultListener { _, _ -> main.post { onChanged?.invoke() } }
    private val binderListener = Shizuku.OnBinderReceivedListener { main.post { onChanged?.invoke() } }
    private val deadListener = Shizuku.OnBinderDeadListener { main.post { onChanged?.invoke() } }

    fun init() {
        runCatching {
            Shizuku.addRequestPermissionResultListener(permListener)
            Shizuku.addBinderReceivedListenerSticky(binderListener)
            Shizuku.addBinderDeadListener(deadListener)
        }
    }

    fun release() {
        runCatching {
            Shizuku.removeRequestPermissionResultListener(permListener)
            Shizuku.removeBinderReceivedListener(binderListener)
            Shizuku.removeBinderDeadListener(deadListener)
        }
    }

    /** Shizuku app is installed and its service is running */
    fun running(): Boolean = runCatching { Shizuku.pingBinder() }.getOrDefault(false)

    fun granted(): Boolean = running() && runCatching {
        !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    }.getOrDefault(false)

    fun request(): Boolean {
        if (!running()) return false
        return runCatching {
            if (Shizuku.shouldShowRequestPermissionRationale()) false
            else { Shizuku.requestPermission(REQ); true }
        }.getOrDefault(false)
    }

    /** blocking: run [cmd] in `sh -c`, returns stdout or null when unavailable/failed */
    fun runSync(cmd: String): String? {
        if (!granted()) return null
        return runCatching {
            val m = Shizuku::class.java.getDeclaredMethod("newProcess", Array<String>::class.java, Array<String>::class.java, String::class.java)
            m.isAccessible = true
            val p = m.invoke(null, arrayOf("sh", "-c", cmd), null, null) as Process
            val out = p.inputStream.bufferedReader().readText()
            p.errorStream.bufferedReader().readText()
            p.waitFor()
            out
        }.getOrNull()
    }

    /** fire-and-forget on a worker thread; [done] runs on main with the output */
    fun run(cmd: String, done: ((String?) -> Unit)? = null): Boolean {
        if (!granted()) return false
        exec.execute {
            val r = runSync(cmd)
            if (done != null) main.post { done(r) }
        }
        return true
    }

    fun key(code: Int) = run("input keyevent $code")
}
