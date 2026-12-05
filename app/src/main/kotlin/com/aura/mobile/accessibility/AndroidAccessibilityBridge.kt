package com.aura.mobile.accessibility

import android.content.Context
import android.content.Intent
import android.provider.Settings
import com.aura.mobile.core.domain.tool.AccessibilityBridge
import com.aura.mobile.core.domain.tool.ScreenHierarchySnapshot

class AndroidAccessibilityBridge(
    private val context: Context
) : AccessibilityBridge {

    override fun isServiceEnabled(): Boolean =
        AuraAccessibilityService.current() != null

    override fun openAccessibilitySettings() {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    override fun captureScreenHierarchy(): ScreenHierarchySnapshot? =
        AuraAccessibilityService.current()?.captureHierarchy()

    override fun tapAt(x: Int, y: Int): Boolean =
        AuraAccessibilityService.current()?.dispatchTap(x, y) ?: false

    override fun clickByText(text: String): Boolean =
        AuraAccessibilityService.current()?.clickByText(text) ?: false
}
