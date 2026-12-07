package com.ghostpanter.jsottplayer.util

import android.app.Activity
import android.content.res.Configuration
import android.graphics.Rect
import android.os.Build
import android.util.DisplayMetrics
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat

/**
 * Pads content away from the physical edges so text/chrome is not clipped on
 * non-standard 1080 panels (e.g. 1804×1080), TV overscan, and cutouts.
 * Uses WindowInsets when the support library can deliver them, plus a minimum
 * overscan margin derived from the reported display size. Safe on API 19.
 */
object SafeArea {
    private const val TAG_APPLIED = 0x51FEA5EA

    /** Apply to the activity content root (after setContentView). */
    fun apply(activity: Activity) {
        val root = activity.findViewById<ViewGroup>(android.R.id.content)?.getChildAt(0) ?: return
        applyTo(activity, root)
    }

    fun applyTo(activity: Activity, root: View) {
        if (root.getTag(TAG_APPLIED) == true) return
        root.setTag(TAG_APPLIED, true)
        val base = computeBase(activity)
        val pl = root.paddingLeft
        val pt = root.paddingTop
        val pr = root.paddingRight
        val pb = root.paddingBottom

        fun applyInsets(system: Rect) {
            root.setPadding(
                pl + maxOf(base.left, system.left),
                pt + maxOf(base.top, system.top),
                pr + maxOf(base.right, system.right),
                pb + maxOf(base.bottom, system.bottom)
            )
        }

        // First pass with display-based overscan (works on API 19).
        applyInsets(Rect())

        // Refine with window insets when available (AppCompat / AndroidX backports).
        ViewCompat.setOnApplyWindowInsetsListener(root) { _, insets ->
            val sys = insets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            applyInsets(Rect(sys.left, sys.top, sys.right, sys.bottom))
            insets
        }
        ViewCompat.requestApplyInsets(root)
    }

    /**
     * Extra padding for fullscreen player chrome (info overlay, guide, EPG)
     * without shrinking the video surface.
     */
    fun chromeInsets(activity: Activity): Rect = computeBase(activity)

    private fun computeBase(activity: Activity): Rect {
        val dm = DisplayMetrics()
        @Suppress("DEPRECATION")
        activity.windowManager.defaultDisplay.getMetrics(dm)
        val w = dm.widthPixels.coerceAtLeast(1)
        val h = dm.heightPixels.coerceAtLeast(1)
        val density = dm.density.coerceAtLeast(0.75f)
        val landscape = activity.resources.configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
            || w > h

        // Minimum overscan in px. Non-standard 1080 widths (not 1920/1280/2560…) get a bump.
        val standard = isStandardSize(w, h)
        val ultraWide = landscape && w.toFloat() / h.toFloat() >= 2.0f // e.g. 3200×1440
        val pct = when {
            !standard && landscape -> 0.034f
            ultraWide -> 0.028f
            landscape -> 0.022f
            else -> 0.018f
        }
        val minDp = when {
            !standard && landscape -> 30f
            ultraWide -> 26f
            else -> 20f
        }
        val side = maxOf((w * pct).toInt(), (minDp * density).toInt())
        val vertPct = if (ultraWide) 0.018f else 0.012f
        val vert = maxOf((h * vertPct).toInt(), (12f * density).toInt())

        // Non-standard panels have clipped both the left sidebar and the EPG clock on the right.
        val left = if (landscape) (side * 1.2f).toInt() else side
        val right = if (!standard && landscape) (side * 1.25f).toInt() else side
        val top = vert
        val bottom = vert
        return Rect(left, top, right, bottom)
    }

    private fun isStandardSize(w: Int, h: Int): Boolean {
        val standards = intArrayOf(1280, 1366, 1600, 1920, 2048, 2560, 3840)
        val widthOk = standards.any { kotlin.math.abs(it - w) <= 8 }
        // Common heights for 1080/1440/2160 class panels.
        val heights = intArrayOf(720, 800, 1080, 1200, 1440, 1600, 2160)
        val heightOk = heights.any { kotlin.math.abs(it - h) <= 8 }
        return widthOk && heightOk
    }
}
