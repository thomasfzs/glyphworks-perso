package space.linuxct.glyphworks.pipeline.runtime

import org.junit.Assert.*
import org.junit.Test

class TapDetectorTest {
    /** Phone lying face down: gravity on -z, tiny noise, and knocks as short z spikes. */
    private fun run(knocksAtMs: List<Long>, spike: Float = 4f, secondSpike: Float = spike, noise: Float = 0.05f, totalMs: Long = 2000, liftFromMs: Long = Long.MAX_VALUE): Int {
        val detector = TapDetector()
        var detected = 0
        var t = 0L
        val rnd = java.util.Random(7)
        while (t < totalMs) {
            val hit = knocksAtMs.indexOfFirst { t in it until it + 10 }
            val knock = hit >= 0
            val strength = if (hit >= 1) secondSpike else spike
            // Lifting: an upward push (z further from 0), then the phone turns towards upright
            // (gravity moves from z to y) over about 0.7 s, as when picking it up to look at it.
            val since = (t - liftFromMs).toDouble()
            val push = if (since in 0.0..400.0) -3f * kotlin.math.sin(since / 400.0 * Math.PI).toFloat() else 0f
            val angle = if (since < 200) 0.0 else Math.toRadians(80.0 * ((since - 200) / 700.0).coerceAtMost(1.0))
            val y = (9.81 * kotlin.math.sin(angle)).toFloat() + (rnd.nextFloat() - 0.5f) * noise
            val z = (-9.81 * kotlin.math.cos(angle)).toFloat() + push + (if (knock) strength else 0f) + (rnd.nextFloat() - 0.5f) * noise
            if (detector.onSample((rnd.nextFloat() - 0.5f) * noise, y, z, t * 1_000_000)) detected++
            t += 5
        }
        return detected
    }

    @Test fun `two knocks close together are a double tap`() = assertEquals(1, run(listOf(800, 1000)))
    @Test fun `a single knock is not`() = assertEquals(0, run(listOf(800)))
    @Test fun `two knocks too far apart are not`() = assertEquals(0, run(listOf(500, 1300)))
    @Test fun `a hard shake is not a tap`() = assertEquals(0, run(listOf(800, 1000), spike = 20f))
    @Test fun `knocks while the phone is moving are ignored`() = assertEquals(0, run(listOf(800, 1000), noise = 6f))
    // Real readings: background around 0.8 m/s² and knocks of 2.2–2.4 m/s², 120 ms apart.
    @Test fun `soft knocks on a phone with real background noise count`() = assertEquals(1, run(listOf(800, 920, 1040), spike = 2.4f, noise = 1.6f))
    // Measured: lifting gives two bumps of ~2 m/s² 100–150 ms apart, then the phone keeps moving.
    @Test fun `lifting the phone is not a double tap`() = assertEquals(0, run(listOf(800, 920), spike = 2.2f, liftFromMs = 790))
    // Measured on the phone: a first knock of ~2 then a second of only ~0.9, the phone otherwise still.
    @Test fun `a soft second knock counts`() = assertEquals(1, run(listOf(800, 1020), spike = 2f, secondSpike = 0.9f))
    @Test fun `a lone knock followed by nothing is not a double tap`() = assertEquals(0, run(listOf(800), spike = 3f))
}
