package com.melo.music

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.setValue
import kotlin.math.abs
import kotlin.math.roundToInt

// One clock keeps each row phase-locked to the active timestamp, regardless of refresh rate.
private val followCurve = CubicBezierEasing(.265f, .035f, .19f, 1f)
internal data class LyricTiming(val moveMs: Int, val stepMs: Int) {
    val totalMs get() = moveMs + 4 * stepMs
    fun startMs(distance: Int) = abs(distance).coerceAtMost(4) * stepMs
    fun progress(elapsedMs: Float, distance: Int): Float {
        val t = ((elapsedMs - startMs(distance)) / moveMs).coerceIn(0f, 1f)
        return followCurve.transform(t)
    }
}
internal fun lyricTiming(gapMs: Long?, speedPercent: Int = 100, motionPercent: Int = 100): LyricTiming {
    val budget = gapMs?.let { (it.coerceIn(1, 30000) * 88f / speedPercent.coerceIn(50, 200)).roundToInt() } ?: 1200
    val normal = (59000f / motionPercent.coerceIn(50,150)).roundToInt()
    val total = minOf(budget, normal).coerceAtLeast(5)
    val step = (total * .043f).roundToInt().coerceIn(0, 30)
    return LyricTiming((total - 4 * step).coerceAtLeast(1), step)
}

internal class LyricFlight(
    private val target: Int, private val distance: Float,
    val timing: LyricTiming, private val carry: Map<Int, Float>
) {
    var elapsed by mutableFloatStateOf(0f)
    var scrolled by mutableFloatStateOf(0f)

    fun scrollTarget() = distance * timing.progress(elapsed, 0)
    fun offset(index: Int): Float {
        val fraction = timing.progress(elapsed, index - target)
        // Compensate for movement already consumed by the LazyColumn. A newly targeted
        // line starts exactly where its previous animation was interrupted.
        return scrolled - distance * fraction + (carry[index] ?: 0f) * (1f - fraction)
    }
}
