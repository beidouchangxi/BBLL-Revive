package tv.bbll.revive.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WbiGeneratorTest {

    @Test
    fun generatorWbi_addsWtsAndValidMd5WRid() {
        val generator = WbiGenerator()
        val params = hashMapOf("bvid" to "BV1xx411c7mD", "cid" to "123456")
        val imgKey = "7cd084941338484aae1ad9425b84077c"
        val subKey = "4932caff0ff746eab6f01bf08b70ac45"

        val signed = generator.generatorWbi(params, imgKey, subKey)

        assertNotNull(signed["wts"])
        val wRid = signed["w_rid"]
        assertNotNull(wRid)
        assertEquals(32, wRid!!.length)
        assertTrue(wRid.all { it in '0'..'9' || it in 'a'..'f' })
    }

    @Test
    fun generatorWbi_filtersDisallowedCharacters() {
        val generator = WbiGenerator()
        val params = hashMapOf("keyword" to "test!('hello')*,.")
        val imgKey = "7cd084941338484aae1ad9425b84077c"
        val subKey = "4932caff0ff746eab6f01bf08b70ac45"

        val signed = generator.generatorWbi(params, imgKey, subKey)

        assertEquals("testhello", signed["keyword"])
    }

    @Test
    fun generatorWbi_skipsSigningWhenKeysMissing() {
        val generator = WbiGenerator()
        val params = hashMapOf("cid" to "999")

        val result = generator.generatorWbi(params, "", "")

        assertFalse(result.containsKey("w_rid"))
        assertFalse(result.containsKey("wts"))
    }
}
