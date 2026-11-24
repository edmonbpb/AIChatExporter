package com.example.domain.exporter

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.util.DisplayMetrics
import android.view.WindowManager

internal fun pixelsToPdfPoints(pixels: Int, density: Float): Float =
    (pixels / density.coerceAtLeast(0.1f))

internal fun currentDevicePdfPageSize(context: Context): PdfPageSize? {
    return try {
        val hostContext = context.findActivity() ?: context
        val windowManager = hostContext.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            ?: return null
        val density = hostContext.resources?.displayMetrics?.density ?: return null
        if (!density.isFinite() || density <= 0f) return null

        val (widthPx, heightPx) = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            legacyDisplayPixels(windowManager)
        }

        if (widthPx <= 0 || heightPx <= 0) return null

        val widthPt = pixelsToPdfPoints(widthPx, density)
        val heightPt = pixelsToPdfPoints(heightPx, density)
        if (!widthPt.isFinite() || !heightPt.isFinite() || widthPt <= 0f || heightPt <= 0f) {
            return null
        }

        PdfPageSize(widthPt = widthPt, heightPt = heightPt)
    } catch (_: Throwable) {
        null
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext?.findActivity()
    else -> null
}

@Suppress("DEPRECATION")
private fun legacyDisplayPixels(windowManager: WindowManager): Pair<Int, Int> {
    val metrics = DisplayMetrics()
    windowManager.defaultDisplay?.getRealMetrics(metrics)
    return metrics.widthPixels to metrics.heightPixels
}
