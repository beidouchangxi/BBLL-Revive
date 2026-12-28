package tv.bbll.revive.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import tv.bbll.revive.model.video.VideoModel
import tv.bbll.revive.model.video.VideoPvModel

class VideoCidResolverTest {

    private fun videoWith(cid: Long, vararg pageCids: Long): VideoModel = VideoModel().apply {
        this.cid = cid
        if (pageCids.isNotEmpty()) {
            this.pages = ArrayList(pageCids.map { pCid ->
                VideoPvModel().apply { this.cid = pCid }
            })
        }
    }

    @Test
    fun missingRequestedCid_usesDetailCidWithoutMarkingStale() {
        val res = VideoCidResolver.resolve(0L, videoWith(44860571740L, 44860571740L))
        assertEquals(44860571740L, res.cid)
        assertFalse(res.wasStale)
        assertEquals(0L, res.staleCid)
    }

    @Test
    fun matchingSinglePartCid_keepsCidWithoutMarkingStale() {
        val res = VideoCidResolver.resolve(44860571740L, videoWith(44860571740L, 44860571740L))
        assertEquals(44860571740L, res.cid)
        assertFalse(res.wasStale)
    }

    @Test
    fun matchingMultiPartPageCid_keepsRequestedPageCid() {
        val res = VideoCidResolver.resolve(2002L, videoWith(1001L, 1001L, 2002L, 3003L))
        assertEquals(2002L, res.cid)
        assertFalse(res.wasStale)
    }

    @Test
    fun staleCidAfterReupload_fallsBackToLatestCidAndMarksStale() {
        val res = VideoCidResolver.resolve(44858806041L, videoWith(44860571740L, 44860571740L))
        assertEquals(44860571740L, res.cid)
        assertTrue(res.wasStale)
        assertEquals(44858806041L, res.staleCid)
    }

    @Test
    fun staleMultiPartCid_fallsBackToFirstPageWhenViewCidMissing() {
        val res = VideoCidResolver.resolve(9999L, videoWith(0L, 1001L, 2002L))
        assertEquals(1001L, res.cid)
        assertTrue(res.wasStale)
        assertEquals(9999L, res.staleCid)
    }

    @Test
    fun detailWithoutAnyCid_preservesRequestedCid() {
        val res = VideoCidResolver.resolve(44858806041L, videoWith(0L))
        assertEquals(44858806041L, res.cid)
        assertFalse(res.wasStale)
    }

    @Test
    fun nullViewInfo_preservesRequestedCid() {
        val res = VideoCidResolver.resolve(44858806041L, null)
        assertEquals(44858806041L, res.cid)
        assertFalse(res.wasStale)
    }
}
