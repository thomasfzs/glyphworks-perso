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
    // Measured on the Phone (4a) Pro: knocks on the back peak at 2.2–2.4 m/s², and a phone lying
    // still reads about 0.8 of background movement (more than the 0.7 first assumed, which
    // rejected every first knock). Lower (1.5) let a lifted phone count again in tests.
    private val threshold: Float = 1.8f,
    private val tooStrong: Float = 14f,
    private val stillLimit: Float = 1.6f,
    /** Diagnostics: every knock seen, with its strength, how still the phone was, and what it counted as. */
    private val onKnock: ((magnitude: Float, calm: Float, verdict: String) -> Unit)? = null,
    /** Diagnostics: the movement during the half second after a first knock, in 10 ms steps. */
    private val onTrace: ((List<Float>) -> Unit)? = null,
) {
    private var gx = 0f; private var gy = 0f; private var gz = 0f
    private var primed = 0
    private var above = false
    private var lastKnockNs = 0L
    private var firstKnockNs = 0L
    private var cooldownUntilNs = 0L
    /** A pair was found; it only counts if the phone is still lying calm when this time comes. */
    private var confirmAtNs = 0L
    /** Samples with real movement during the confirmation window (a lift keeps moving). */
    private var busySamples = 0
    /** How still the phone was just before the first knock: the second is judged against it. */
    private var calmAtFirst = 0f
    /** Starts high: the phone has to prove it is still before a first knock can count. */
    private var calm = START_CALM
    private var traceFromNs = 0L
    private val trace = FloatArray(TRACE_STEPS)

    /** Feed one sample; returns true when it completes a double tap. */
    fun onSample(x: Float, y: Float, z: Float, timestampNs: Long): Boolean {
        if (primed < 20) { gx = x; gy = y; gz = z; primed++; return false }
        gx += (x - gx) * GRAVITY_SMOOTHING; gy += (y - gy) * GRAVITY_SMOOTHING; gz += (z - gz) * GRAVITY_SMOOTHING
        val lx = x - gx; val ly = y - gy; val lz = z - gz
        val magnitude = sqrt(lx * lx + ly * ly + lz * lz)
        val wasCalm = calm
        calm += (magnitude - calm) * CALM_SMOOTHING
        if (traceFromNs != 0L) {
            val step = ((timestampNs - traceFromNs) / 10_000_000L).toInt()
            if (step < TRACE_STEPS) trace[step] = maxOf(trace[step], magnitude)
            else { onTrace?.invoke(trace.toList()); traceFromNs = 0L }
        }
        if (confirmAtNs != 0L) {
            if (magnitude >= BUSY_LEVEL) busySamples++
            if (timestampNs >= confirmAtNs) {
                // Lifting the phone also makes two bumps, then keeps moving: a real double tap
                // leaves it lying still (at most a short extra knock).
                confirmAtNs = 0
                val still = calm <= stillLimit && busySamples < MAX_BUSY_SAMPLES
                onKnock?.invoke(magnitude, calm, if (still) "still afterwards ($busySamples busy samples): double tap confirmed" else "moving afterwards ($busySamples busy samples, lifted?): not a double tap")
                if (still) return true
            }
        }
        // A first knock with no second one in time is forgotten.
        if (firstKnockNs != 0L && timestampNs - firstKnockNs > MAX_PAIR_NS) firstKnockNs = 0
        if (magnitude >= tooStrong) { if (!above) onKnock?.invoke(magnitude, wasCalm, "too strong"); firstKnockNs = 0; confirmAtNs = 0; above = true; cooldownUntilNs = timestampNs + COOLDOWN_NS; return false }
        if (timestampNs < cooldownUntilNs) { above = magnitude >= threshold; return false }
        // Measured: the second knock is much softer than the first (0.7–1.3 against 1.5–4.5), but
        // the phone is nearly motionless around it (about 0.1), so it is judged against that calm.
        val needed = if (firstKnockNs != 0L) maxOf(SECOND_KNOCK_MIN, calmAtFirst * SECOND_KNOCK_OVER_CALM).coerceAtMost(threshold) else threshold
        val rising = magnitude >= needed && !above
        // Re-armed once the first knock's ringing has dropped back (it can last past the next knock
        // when the bar is too low: that is what made second knocks go unseen).
        above = magnitude >= needed * REARM_FACTOR && (above || rising)
        if (!rising || timestampNs - lastKnockNs < MIN_KNOCK_GAP_NS) return false
        lastKnockNs = timestampNs
        val sinceFirst = timestampNs - firstKnockNs
        return if (firstKnockNs != 0L && sinceFirst in MIN_PAIR_NS..MAX_PAIR_NS) {
            onKnock?.invoke(magnitude, wasCalm, "second knock after ${sinceFirst / 1_000_000} ms: checking the phone stays still")
            firstKnockNs = 0; cooldownUntilNs = timestampNs + COOLDOWN_NS; confirmAtNs = timestampNs + CONFIRM_NS; busySamples = 0; false
        } else {
            firstKnockNs = if (wasCalm <= stillLimit) timestampNs else 0L
            calmAtFirst = wasCalm
            if (firstKnockNs != 0L && onTrace != null && traceFromNs == 0L) { trace.fill(0f); traceFromNs = timestampNs }
            onKnock?.invoke(magnitude, wasCalm, if (firstKnockNs != 0L) "first knock" else "ignored: phone was moving")
            false
        }
    }

    fun reset() { traceFromNs = 0; confirmAtNs = 0; primed = 0; above = false; lastKnockNs = 0; firstKnockNs = 0; cooldownUntilNs = 0; calm = START_CALM }

    private companion object {
        const val START_CALM = 10f
        const val GRAVITY_SMOOTHING = 0.05f
        const val CALM_SMOOTHING = 0.08f
        const val MIN_KNOCK_GAP_NS = 70_000_000L
        const val MIN_PAIR_NS = 90_000_000L
        const val MAX_PAIR_NS = 450_000_000L
        const val COOLDOWN_NS = 600_000_000L
        const val CONFIRM_NS = 250_000_000L
        const val SECOND_KNOCK_MIN = 0.5f
        const val SECOND_KNOCK_OVER_CALM = 4f
        const val BUSY_LEVEL = 1.5f
        /** 75 ms at 200 Hz: a short extra knock passes, a lift doesn't. */
        const val MAX_BUSY_SAMPLES = 15
        const val REARM_FACTOR = 0.75f
        const val TRACE_STEPS = 50
    }
}
