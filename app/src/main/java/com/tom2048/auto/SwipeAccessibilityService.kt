package com.tom2048.auto

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Context
import android.graphics.Path
import android.graphics.Rect
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import kotlin.random.Random

class SwipeAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No-op: we only use this service to dispatch swipe gestures
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    fun swipe(dir: Direction, gridRect: Rect) {
        val cx = gridRect.exactCenterX() + Random.nextInt(-18, 19)
        val cy = gridRect.exactCenterY() + Random.nextInt(-18, 19)
        val dx = (gridRect.width() * 0.28f).coerceAtLeast(120f)
        val dy = (gridRect.height() * 0.28f).coerceAtLeast(120f)

        val (startX, startY, endX, endY) = when (dir) {
            Direction.LEFT -> floatArrayOf(cx + dx * 0.5f, cy, cx - dx * 0.5f, cy)
            Direction.RIGHT -> floatArrayOf(cx - dx * 0.5f, cy, cx + dx * 0.5f, cy)
            Direction.UP -> floatArrayOf(cx, cy + dy * 0.5f, cx, cy - dy * 0.5f)
            Direction.DOWN -> floatArrayOf(cx, cy - dy * 0.5f, cx, cy + dy * 0.5f)
        }.let { Quad(it[0], it[1], it[2], it[3]) }

        val path = Path().apply {
            moveTo(startX, startY)
            lineTo(endX, endY)
        }
        val duration = Random.nextLong(95L, 145L)
        val stroke = GestureDescription.StrokeDescription(path, 0L, duration)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        dispatchGesture(gesture, null, null)
    }

    private data class Quad(val a: Float, val b: Float, val c: Float, val d: Float)

    companion object {
        @Volatile
        var instance: SwipeAccessibilityService? = null
            private set

        fun isEnabled(context: Context): Boolean {
            if (instance != null) return true
            val expected = "${context.packageName}/${SwipeAccessibilityService::class.java.name}"
            val enabledServices = Settings.Secure.getString(
                context.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabledServices.split(':').any { it.equals(expected, ignoreCase = true) }
        }
    }
}
