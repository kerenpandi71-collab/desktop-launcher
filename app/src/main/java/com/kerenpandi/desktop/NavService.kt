package com.kerenpandi.desktop

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * Only performs Back / Home / Recents for the launcher taskbar.
 * (The floating overlay taskbar was removed in v5.0.0.)
 * When Shizuku is available the launcher uses `input keyevent` instead and this service is optional.
 */
class NavService : AccessibilityService() {
    companion object {
        var instance: NavService? = null
        fun enabled(ctx: Context): Boolean {
            val s = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
            return s.contains(ctx.packageName + "/") && instance != null
        }
        fun act(action: Int): Boolean = instance?.performGlobalAction(action) ?: false
    }

    override fun onServiceConnected() { instance = this }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}
    override fun onDestroy() { if (instance === this) instance = null; super.onDestroy() }
}
