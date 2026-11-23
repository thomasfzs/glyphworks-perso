package space.linuxct.glyphworks.pipeline.runtime

import kotlinx.serialization.Serializable
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * The short animation played when a rule takes the Matrix, chosen per rule. Pure, so it can be
 * tested frame by frame.
 */
object RuleIntro {
    const val DURATION_MS = 800L

    @Serializable
    enum class Style {
        /** Straight to the toy. */
        NONE,
        /** A bright ring grows from the centre and uncovers the toy. */
        RING,
        /** The toy brightens from black. */
        FADE,
        /** A bright line sweeps down and uncovers the toy. */
        WIPE,
        /** The toy's dots light up one by one, in a scattered order. */
        SPARKLE;

        companion object {
            /** Unknown or missing names fall back to the ring, the original intro. */
            fun parse(name: String?): Style = entries.firstOrNull { it.name == name } ?: RING
        }
    }

    /** The frame at [progress] (0 → 1) of the intro, revealing [target]. */
    fun frame(target: IntArray, size: Int, progress: Float, style: Style = Style.RING): IntArray {
        val t = progress.coerceIn(0f, 1f)
        if (t >= 1f || style == Style.NONE) return target.copyOf()
        val out = IntArray(size * size)
        when (style) {
            Style.RING -> {
                val centre = (size - 1) / 2f
                // Up to past the farthest corner, so the ring has left the grid completely at the end.
                val radius = t * (hypot(centre, centre) + RING_WIDTH)
                for (y in 0 until size) for (x in 0 until size) {
                    val i = y * size + x
                    val distance = hypot(x - centre, y - centre)
                    out[i] = when {
                        abs(distance - radius) <= RING_WIDTH / 2 -> MAX_BRIGHTNESS
                        distance < radius -> target.getOrElse(i) { 0 }
                        else -> 0
                    }
                }
            }
            Style.FADE -> for (i in out.indices) out[i] = (target.getOrElse(i) { 0 } * t * t).roundToInt()
            Style.WIPE -> {
                // The line starts above the grid and ends below it.
                val line = t * (size + 1) - 1
                for (y in 0 until size) for (x in 0 until size) {
                    val i = y * size + x
                    out[i] = when {
                        abs(y - line) < 0.5f -> MAX_BRIGHTNESS
                        y < line -> target.getOrElse(i) { 0 }
                        else -> 0
                    }
                }
            }
            Style.SPARKLE -> for (i in out.indices) {
                // A fixed scattered order (the same every time), so the dots don't flicker.
                val rank = ((i * 7919L + 104_729L) % 1009L) / 1009f
                out[i] = if (rank < t) target.getOrElse(i) { 0 } else 0
            }
            Style.NONE -> Unit
        }
        return out
    }

    private const val RING_WIDTH = 1.2f
}
