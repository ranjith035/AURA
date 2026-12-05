package com.aura.mobile.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.Rect
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.aura.mobile.core.domain.tool.ScreenHierarchySnapshot
import com.aura.mobile.core.domain.tool.UiElementNode
import java.lang.ref.WeakReference

/**
 * Optional, user-enabled AccessibilityService that reads visible UI hierarchy
 * and (x, y) element coordinates for explicit automation tasks.
 * Never reads password fields.
 */
class AuraAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instanceRef = WeakReference(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        super.onDestroy()
        if (instanceRef?.get() === this) {
            instanceRef = null
        }
    }

    fun captureHierarchy(): ScreenHierarchySnapshot? {
        val root = rootInActiveWindow ?: return null
        val elements = mutableListOf<UiElementNode>()
        traverseNode(root, elements, maxElements = 80)
        val pkg = root.packageName?.toString().orEmpty()
        return ScreenHierarchySnapshot(
            packageName = pkg,
            elements = elements
        )
    }

    fun dispatchTap(x: Int, y: Int): Boolean {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 60L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun clickByText(query: String): Boolean {
        val root = rootInActiveWindow ?: return false
        val targetNode = findNodeByText(root, query.trim()) ?: return false
        var clickable: AccessibilityNodeInfo? = targetNode
        while (clickable != null && !clickable.isClickable) {
            clickable = clickable.parent
        }
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            return true
        }
        val rect = Rect()
        targetNode.getBoundsInScreen(rect)
        return if (!rect.isEmpty) dispatchTap(rect.centerX(), rect.centerY()) else false
    }

    private fun findNodeByText(node: AccessibilityNodeInfo, query: String): AccessibilityNodeInfo? {
        if (node.isPassword) return null
        val text = node.text?.toString().orEmpty()
        val desc = node.contentDescription?.toString().orEmpty()
        if (text.contains(query, ignoreCase = true) || desc.contains(query, ignoreCase = true)) {
            return node
        }
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            findNodeByText(child, query)?.let { return it }
        }
        return null
    }

    private fun traverseNode(
        node: AccessibilityNodeInfo,
        out: MutableList<UiElementNode>,
        maxElements: Int
    ) {
        if (out.size >= maxElements) return

        // Privacy boundary: never collect passwords, PINs, or sensitive masked text
        if (node.isPassword) {
            return
        }

        val rect = Rect()
        node.getBoundsInScreen(rect)
        val text = node.text?.toString().orEmpty().trim()
        val desc = node.contentDescription?.toString().orEmpty().trim()
        val viewId = node.viewIdResourceName.orEmpty()

        val hasMeaningfulInfo = text.isNotEmpty() || desc.isNotEmpty() || node.isClickable || node.isEditable
        if (hasMeaningfulInfo && !rect.isEmpty) {
            out.add(
                UiElementNode(
                    index = out.size,
                    text = text.take(120),
                    contentDescription = desc.take(120),
                    viewId = viewId,
                    className = node.className?.toString()?.substringAfterLast('.').orEmpty(),
                    clickable = node.isClickable,
                    editable = node.isEditable,
                    boundsLeft = rect.left,
                    boundsTop = rect.top,
                    boundsRight = rect.right,
                    boundsBottom = rect.bottom,
                    centerX = rect.centerX(),
                    centerY = rect.centerY()
                )
            )
        }

        for (i in 0 until node.childCount) {
            if (out.size >= maxElements) break
            val child = node.getChild(i) ?: continue
            traverseNode(child, out, maxElements)
        }
    }

    companion object {
        @Volatile
        private var instanceRef: WeakReference<AuraAccessibilityService>? = null

        fun current(): AuraAccessibilityService? = instanceRef?.get()
    }
}
