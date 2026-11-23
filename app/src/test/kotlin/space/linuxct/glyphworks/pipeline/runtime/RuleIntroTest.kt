package space.linuxct.glyphworks.pipeline.runtime

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import space.linuxct.glyphworks.matrix.MAX_BRIGHTNESS

class RuleIntroTest {
    private val size = 13
    private val target = IntArray(size * size) { 1000 }

    @Test fun `starts dark apart from the centre`() {
        val first = RuleIntro.frame(target, size, 0f)
        assertEquals(1, first.count { it > 0 })
        assertEquals(MAX_BRIGHTNESS, first[6 * size + 6])
    }

    @Test fun `halfway shows a ring around the revealed middle`() {
        val mid = RuleIntro.frame(target, size, 0.5f)
        assertEquals(1000, mid[6 * size + 6])
        assertTrue(mid.any { it == MAX_BRIGHTNESS })
        assertEquals(0, mid[0])
    }

    @Test fun `ends on the target`() {
        assertArrayEquals(target, RuleIntro.frame(target, size, 1f))
    }
}
