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

    @Test fun `every style ends on the target`() {
        RuleIntro.Style.entries.forEach { style -> assertArrayEquals(style.name, target, RuleIntro.frame(target, size, 1f, style)) }
    }

    @Test fun `no intro shows the target straight away`() {
        assertArrayEquals(target, RuleIntro.frame(target, size, 0f, RuleIntro.Style.NONE))
    }

    @Test fun `fade starts black and brightens`() {
        assertTrue(RuleIntro.frame(target, size, 0f, RuleIntro.Style.FADE).all { it == 0 })
        val mid = RuleIntro.frame(target, size, 0.5f, RuleIntro.Style.FADE)
        assertTrue(mid.all { it in 1 until 1000 })
    }

    @Test fun `sweep uncovers from the top`() {
        val mid = RuleIntro.frame(target, size, 0.5f, RuleIntro.Style.WIPE)
        assertEquals(1000, mid[0])
        assertEquals(0, mid[(size - 1) * size])
        assertTrue(mid.any { it == MAX_BRIGHTNESS })
    }

    @Test fun `sparkle reveals about half the dots halfway, the same ones each time`() {
        val mid = RuleIntro.frame(target, size, 0.5f, RuleIntro.Style.SPARKLE)
        assertTrue(mid.count { it > 0 } in 60..110)
        assertArrayEquals(mid, RuleIntro.frame(target, size, 0.5f, RuleIntro.Style.SPARKLE))
    }

    @Test fun `unknown saved names fall back to the ring`() {
        assertEquals(RuleIntro.Style.RING, RuleIntro.Style.parse(""))
        assertEquals(RuleIntro.Style.FADE, RuleIntro.Style.parse("FADE"))
    }
}
