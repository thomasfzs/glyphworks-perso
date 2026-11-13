package space.linuxct.glyphworks.pipeline.runtime

import kotlin.math.sqrt

/**
 * Finds two quick knocks on the phone's body in raw accelerometer samples.
 *
 * The Phone (4a) Pro has no touch surface on the back, so a tap shows up only as a short spike in
 * acceleration once gravity is removed. Two spikes 90–450 ms apart, while the phone was otherwise
 * still, count as a double tap. Shakes, drops and walking are rejected because the phone is not
 * still before the first knock or the spike is far too strong.
 */
class TapDetector(
    private val threshold: Float = 2.2f,
    private val tooStrong: Float = 14f,
    private val stillLimit: Float = 0.7f,
) {
    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var primed = 0
    private var above = false
    private var lastKnockNs = 0L
    private var firstKnockNs = 0L
    private var cooldownUntilNs = 0L
    /** Starts high: the phone has to prove it is still before a first knock can count. */
    private var calm = START_CALM

    /** Feed one sample; returns true when it completes a double tap. */
    fun onSample(x: Float, y: Float, z: Float, timestampNs: Long): Boolean {
        if (primed < 20) { gx = x; gy = y; gz = z; primed++; return false }
        gx += (x - gx) * GRAVITY_SMOOTHING; gy += (y - gy) * GRAVITY_SMOOTHING; gz += (z - gz) * GRAVITY_SMOOTHING
        val lx = x - gx; val ly = y - gy; val lz = z - gz
        val magnitude = sqrt(lx * lx + ly * ly + lz * lz)
        val wasCalm = calm
        calm += (magnitude - calm) * CALM_SMOOTHING
        if (magnitude >= tooStrong) { firstKnockNs = 0; above = true; cooldownUntilNs = timestampNs + COOLDOWN_NS; return false }
        if (timestampNs < cooldownUntilNs) { above = magnitude >= threshold; return false }
        val rising = magnitude >= threshold && !above
        above = magnitude >= threshold * 0.6f && (above || rising)
        if (!rising || timestampNs - lastKnockNs < MIN_KNOCK_GAP_NS) return false
        lastKnockNs = timestampNs
        val sinceFirst = timestampNs - firstKnockNs
        return if (firstKnockNs != 0L && sinceFirst in MIN_PAIR_NS..MAX_PAIR_NS) {
            firstKnockNs = 0; cooldownUntilNs = timestampNs + COOLDOWN_NS; true
        } else {
            firstKnockNs = if (wasCalm <= stillLimit) timestampNs else 0L
            false
        }
    }

    fun reset() { primed = 0; above = false; lastKnockNs = 0; firstKnockNs = 0; cooldownUntilNs = 0; calm = START_CALM }

    private companion object {
        const val START_CALM = 10f
        const val GRAVITY_SMOOTHING = 0.05f
        const val CALM_SMOOTHING = 0.08f
        const val MIN_KNOCK_GAP_NS = 70_000_000L
        const val MIN_PAIR_NS = 90_000_000L
        const val MAX_PAIR_NS = 450_000_000L
        const val COOLDOWN_NS = 600_000_000L
    }
}
