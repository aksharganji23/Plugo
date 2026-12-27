package com.aksharganji23.plugo.data

import kotlin.math.roundToLong

/**
 * Estimates how long charging will take. Uses how fast THIS phone charged in each 10% band before
 * (phones slow down a lot after ~80%); where there's no history yet, uses the current speed with
 * a typical slow-down after 80% and 90%.
 */
object ChargeEta {
    private fun slowdown(level: Int): Double = when {
        level >= 90 -> 2.5
        level >= 80 -> 1.6
        else -> 1.0
    }

    /** Minutes to go from [level] to [target], or null if there's nothing to estimate from yet. */
    fun minutes(level: Int, target: Int, perMinuteNow: Double, bands: Array<Double?>): Long? {
        if (level < 0 || target <= level) return if (target <= level) 0L else null
        val baseNow = if (perMinuteNow > 0.05) (1.0 / perMinuteNow) / slowdown(level) else null
        var total = 0.0
        for (l in level until target.coerceAtMost(100)) {
            val known = bands[(l / 10).coerceIn(0, 9)]
            total += known ?: (baseNow ?: return null) * slowdown(l)
        }
        return total.roundToLong()
    }

    /** Typical minutes for a 20% → 90% charge from history, or null when unknown. */
    fun typical20to90(bands: Array<Double?>): Long? {
        var total = 0.0
        for (l in 20 until 90) total += bands[l / 10] ?: return null
        return total.roundToLong()
    }
}
