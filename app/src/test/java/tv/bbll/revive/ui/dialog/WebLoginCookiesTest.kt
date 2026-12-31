package tv.bbll.revive.ui.dialog

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class WebLoginCookiesTest {

    @Test
    fun parseHeaders_mergesMultipleDomainsAndIgnoresBlankParts() {
        val parsed = WebLoginCookies.parseHeaders(
            null,
            "buvid3=ABC123; sid=xyz; ",
            "DedeUserID=429854; SESSDATA=secret%2Ctoken; bili_jct=csrf123",
            "invalid_no_equals; =emptyName; emptyVal="
        )
        assertEquals("ABC123", parsed["buvid3"])
        assertEquals("xyz", parsed["sid"])
        assertEquals("429854", parsed["DedeUserID"])
        assertEquals("secret%2Ctoken", parsed["SESSDATA"])
        assertEquals("csrf123", parsed["bili_jct"])
        assertEquals(5, parsed.size)
        assertTrue(WebLoginCookies.hasAuthCookies(parsed))
    }

    @Test
    fun hasAuthCookies_requiresBothSessdataAndDedeUserId() {
        assertFalse(WebLoginCookies.hasAuthCookies(emptyMap()))
        assertFalse(WebLoginCookies.hasAuthCookies(mapOf("SESSDATA" to "abc")))
        assertFalse(WebLoginCookies.hasAuthCookies(mapOf("DedeUserID" to "123")))
        assertFalse(WebLoginCookies.hasAuthCookies(mapOf("SESSDATA" to "  ", "DedeUserID" to "123")))
        assertTrue(WebLoginCookies.hasAuthCookies(mapOf("SESSDATA" to "abc", "DedeUserID" to "123")))
    }
}
