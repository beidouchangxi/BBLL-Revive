package tv.bbll.revive.ui.player

import com.google.gson.Gson
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.fix.SkipSegment

class SkipClipControllerTest {

    private fun segment(type: String, start: Double, end: Double): SkipSegment {
        val json = """{"clipType":"$type","start":$start,"end":$end}"""
        return Gson().fromJson(json, SkipSegment::class.java)
    }

    @Test
    fun isSupported_acceptsOpAndEdWithValidRange() {
        assertTrue(SkipClipController.isSupported(segment("CLIP_TYPE_OP", 5.0, 95.0)))
        assertTrue(SkipClipController.isSupported(segment("CLIP_TYPE_ED", 1200.0, 1290.0)))
        assertFalse(SkipClipController.isSupported(segment("CLIP_TYPE_OP", 95.0, 95.0)))
        assertFalse(SkipClipController.isSupported(segment("CLIP_TYPE_OTHER", 5.0, 95.0)))
    }

    @Test
    fun findEligibleSegment_matchesInsideRangeAndRespectsMinRemaining() {
        val op = segment("CLIP_TYPE_OP", 10.0, 100.0)
        val ed = segment("CLIP_TYPE_ED", 1300.0, 1390.0)
        val list = listOf(op, ed)

        // Before OP
        assertNull(SkipClipController.findEligibleSegment(list, 5_000L, 1_400_000L))
        // Inside OP with plenty of remaining time
        val matched = SkipClipController.findEligibleSegment(list, 15_000L, 1_400_000L)
        assertNotNull(matched)
        assertEquals("CLIP_TYPE_OP", matched!!.clipType)
        // Too close to end of OP (< 3500ms remaining)
        assertNull(SkipClipController.findEligibleSegment(list, 97_500L, 1_400_000L))
        // Inside ED
        val matchedEd = SkipClipController.findEligibleSegment(list, 1_310_000L, 1_400_000L)
        assertNotNull(matchedEd)
        assertEquals("CLIP_TYPE_ED", matchedEd!!.clipType)
    }
}
