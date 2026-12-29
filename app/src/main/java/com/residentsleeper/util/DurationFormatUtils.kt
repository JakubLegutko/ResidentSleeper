package com.residentsleeper.util

import java.util.Locale
import kotlin.math.abs

object DurationFormatUtils {

    /**
     * Formats a duration in minutes.
     * When useHhMm is true:
     *   Formats as "hh:mm" (e.g. 75 -> "01:15", 5 -> "00:05", 120 -> "02:00")
     * When useHhMm is false:
     *   Formats as minutes with suffix (e.g. 75 -> "75 min" or "75m")
     */
    fun formatMinutes(
        minutes: Long,
        useHhMm: Boolean,
        unitSuffix: String = "min"
    ): String {
        val absMin = abs(minutes)
        val sign = if (minutes < 0) "-" else ""
        return if (useHhMm) {
            val h = absMin / 60
            val m = absMin % 60
            String.format(Locale.getDefault(), "%s%02d:%02d", sign, h, m)
        } else {
            if (unitSuffix.isBlank()) {
                "$minutes"
            } else if (unitSuffix.startsWith(" ")) {
                "$minutes$unitSuffix"
            } else {
                "$minutes $unitSuffix"
            }
        }
    }

    /**
     * Formats short duration without space (e.g. "45m" vs "00:45").
     */
    fun formatShort(minutes: Long, useHhMm: Boolean): String {
        val absMin = abs(minutes)
        val sign = if (minutes < 0) "-" else ""
        return if (useHhMm) {
            val h = absMin / 60
            val m = absMin % 60
            String.format(Locale.getDefault(), "%s%02d:%02d", sign, h, m)
        } else {
            "${sign}${absMin}m"
        }
    }
}
