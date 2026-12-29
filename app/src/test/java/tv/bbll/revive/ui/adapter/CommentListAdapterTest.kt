package tv.bbll.revive.ui.adapter

import org.junit.Assert.assertEquals
import org.junit.Test
import tv.bbll.revive.network.BiliExtApi.CommentEntry
import tv.bbll.revive.ui.adapter.CommentListAdapter.ThreadRole

class CommentListAdapterTest {

    private fun entry(rpid: Long, mid: Long) = CommentEntry(
        rpid = rpid,
        author = "user-$mid",
        avatar = "",
        level = 4,
        isTop = false,
        ctime = 1700000000L,
        likes = 1,
        message = "msg-$rpid",
        pictures = emptyList(),
        subReplies = emptyList(),
        subReplyCount = 0,
        mid = mid
    )

    @Test
    fun resolveThreadRole_distinguishesOpRootOpReplyAndNormalInThreadMode() {
        val root = entry(rpid = 100L, mid = 500L)
        val opReply = entry(rpid = 101L, mid = 500L)
        val otherReply = entry(rpid = 102L, mid = 600L)

        assertEquals(
            ThreadRole.OP_ROOT,
            CommentListAdapter.resolveThreadRole(true, root.rpid, root.mid, root)
        )
        assertEquals(
            ThreadRole.OP_REPLY,
            CommentListAdapter.resolveThreadRole(true, root.rpid, root.mid, opReply)
        )
        assertEquals(
            ThreadRole.NORMAL,
            CommentListAdapter.resolveThreadRole(true, root.rpid, root.mid, otherReply)
        )
    }

    @Test
    fun resolveThreadRole_alwaysNormalOutsideThreadMode() {
        val root = entry(rpid = 100L, mid = 500L)
        assertEquals(
            ThreadRole.NORMAL,
            CommentListAdapter.resolveThreadRole(false, root.rpid, root.mid, root)
        )
    }

    @Test
    fun resolveThreadRole_doesNotFalseMatchZeroMid() {
        val root = entry(rpid = 100L, mid = 0L)
        val other = entry(rpid = 102L, mid = 0L)

        assertEquals(
            ThreadRole.OP_ROOT,
            CommentListAdapter.resolveThreadRole(true, root.rpid, root.mid, root)
        )
        assertEquals(
            ThreadRole.NORMAL,
            CommentListAdapter.resolveThreadRole(true, root.rpid, root.mid, other)
        )
    }

    @Test
    fun formatFooterText_placesIpLocationRightAfterLikes() {
        val withLoc = entry(rpid = 200L, mid = 1L).copy(
            likes = 42,
            isLiked = false,
            subReplyCount = 3,
            location = "广东"
        )
        assertEquals(
            "👍 42   ·   广东   ·   确定: 楼中楼  ·  长按点赞",
            CommentListAdapter.formatFooterText(withLoc, isThreadMode = false)
        )

        val likedInThread = withLoc.copy(isLiked = true, location = "北京")
        assertEquals(
            "👍 42 (已赞)   ·   北京   ·   长按取消赞",
            CommentListAdapter.formatFooterText(likedInThread, isThreadMode = true)
        )

        val withoutLoc = withLoc.copy(subReplyCount = 0, location = "")
        assertEquals(
            "👍 42   ·   长按点赞",
            CommentListAdapter.formatFooterText(withoutLoc, isThreadMode = false)
        )
    }
}
