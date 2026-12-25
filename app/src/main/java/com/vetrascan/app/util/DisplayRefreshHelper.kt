package com.vetrascan.app.util

import android.app.Activity
import android.os.Build
import android.view.Display
import kotlin.math.roundToInt

data class RefreshRateInfo(
    val activeHz: Int = 60,
    val maxHz: Int = 60,
    val supportedRates: List<Int> = listOf(60)
)

object DisplayRefreshHelper {

    fun getDisplayCompat(activity: Activity): Display? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            activity.display
        } else {
            @Suppress("DEPRECATION")
            activity.windowManager.defaultDisplay
        }
    }

    /**
     * Mengatur jendela aplikasi agar memakai mode refresh rate tertinggi (90/120/144/165Hz)
     * pada resolusi layar native HP saat ini.
     */
    fun applyRefreshRatePreference(activity: Activity, enableMaxHz: Boolean): RefreshRateInfo {
        val display = getDisplayCompat(activity) ?: return RefreshRateInfo()
        val currentMode = display.mode
        val allModes = display.supportedModes.toList()
        if (allModes.isEmpty()) {
            val hz = currentMode.refreshRate.roundToInt().coerceAtLeast(60)
            return RefreshRateInfo(activeHz = hz, maxHz = hz, supportedRates = listOf(hz))
        }

        // Prioritaskan mode yang resolusi fisiknya sama dengan layar saat ini agar ketajaman tidak turun
        val sameResModes = allModes.filter {
            it.physicalWidth == currentMode.physicalWidth &&
                it.physicalHeight == currentMode.physicalHeight
        }.ifEmpty { allModes }

        val bestMode = sameResModes.maxByOrNull { it.refreshRate } ?: currentMode
        val rates = sameResModes.map { it.refreshRate.roundToInt() }.distinct().sorted()
        val maxHz = bestMode.refreshRate.roundToInt().coerceAtLeast(60)

        try {
            val attrs = activity.window.attributes
            if (enableMaxHz) {
                attrs.preferredDisplayModeId = bestMode.modeId
                attrs.preferredRefreshRate = bestMode.refreshRate
            } else {
                attrs.preferredDisplayModeId = 0
                attrs.preferredRefreshRate = 0f
            }
            activity.window.attributes = attrs
        } catch (_: Exception) {
            // Abaikan jika perangkat membatasi pengubahan mode display secara dinamis
        }

        val activeHz = if (enableMaxHz) maxHz else currentMode.refreshRate.roundToInt().coerceAtLeast(60)
        return RefreshRateInfo(
            activeHz = activeHz,
            maxHz = maxHz,
            supportedRates = rates
        )
    }
}
