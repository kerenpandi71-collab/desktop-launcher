package com.kerenpandi.desktop

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/** Gives the taskbar real Back / Home / Recents buttons (like Samsung DeX). */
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
    override fun onDestroy() { instance = null; super.onDestroy() }
}
