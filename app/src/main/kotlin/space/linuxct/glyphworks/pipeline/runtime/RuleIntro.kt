package space.linuxct.glyphworks.pipeline.runtime

import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import kotlin.math.abs
import kotlin.math.hypot

/**
 * The short animation played when a rule takes the Matrix: a bright ring grows from the centre
 * and uncovers what the rule shows. Pure, so it can be tested frame by frame.
 */
object RuleIntro {
    const val DURATION_MS = 800L

    /** The frame at [progress] (0 → 1) of the intro, revealing [target]. */
    fun frame(target: IntArray, size: Int, progress: Float): IntArray {
        val t = progress.coerceIn(0f, 1f)
        if (t >= 1f) return target.copyOf()
        val centre = (size - 1) / 2f
        // Up to past the farthest corner, so the ring has left the grid completely at the end.
        val radius = t * (hypot(centre, centre) + RING_WIDTH)
        val out = IntArray(size * size)
        for (y in 0 until size) for (x in 0 until size) {
            val i = y * size + x
            val distance = hypot(x - centre, y - centre)
            out[i] = when {
                abs(distance - radius) <= RING_WIDTH / 2 -> MAX_BRIGHTNESS
                distance < radius -> target.getOrElse(i) { 0 }
                else -> 0
            }
        }
        return out
    }

    private const val RING_WIDTH = 1.2f
}
