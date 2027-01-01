package tv.bbll.revive.ui.dialog.profile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileHeaderSignTest {

    @Test
    fun formatSign_returnsNullForBlankSign() {
        assertNull(ProfileHeaderController.formatSign(""))
        assertNull(ProfileHeaderController.formatSign("   \r\n  "))
    }

    @Test
    fun formatSign_shortSingleLine_isStillExpandableWithPrefix() {
        val result = ProfileHeaderController.formatSign("  专注 Android TV 开发  ")
        assertNotNull(result)
        assertFalse(result!!.isLong)
        assertEquals("简介: 专注 Android TV 开发", result.summaryLabel)
        assertEquals("专注 Android TV 开发", result.fullBody)
    }

    @Test
    fun formatSign_longSingleLine_putsExpandHintAtStartSoEllipsisNeverHidesIt() {
        val raw = "这是一个超过四十个字符的很长的个人介绍，用来测试在电视端单行或两行显示时提示语不会被末尾省略号截断。"
        val result = ProfileHeaderController.formatSign(raw)
        assertNotNull(result)
        assertTrue(result!!.isLong)
        assertTrue(result.summaryLabel.startsWith("简介 (点击查看完整): "))
        assertEquals(raw, result.fullBody)
    }

    @Test
    fun formatSign_multiline_compactsSummaryAndPreservesNewlinesInBody() {
        val raw = "第一行介绍\r\n\n第二行介绍"
        val result = ProfileHeaderController.formatSign(raw)
        assertNotNull(result)
        assertTrue(result!!.isLong)
        assertEquals("简介 (点击查看完整): 第一行介绍  第二行介绍", result.summaryLabel)
        assertEquals("第一行介绍\n\n第二行介绍", result.fullBody)
    }
}
