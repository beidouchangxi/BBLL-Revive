package tv.bbll.revive.data.account

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AccountManagerTest {

    @Test
    fun serializeAndParseAccountsJson_roundTripsMultipleAccounts() {
        val input = listOf(
            AccountManager.SavedAccount(
                mid = 123456L,
                nickname = "Alice",
                avatar = "https://i0.hdslb.com/a.jpg",
                level = 6,
                vipLabel = "年度大会员",
                cookies = linkedMapOf("SESSDATA" to "sess_a", "bili_jct" to "csrf_a")
            ),
            AccountManager.SavedAccount(
                mid = 789012L,
                nickname = "Bob",
                avatar = "",
                level = 4,
                vipLabel = "普通会员",
                cookies = linkedMapOf("SESSDATA" to "sess_b")
            )
        )

        val json = AccountManager.serializeAccountsJson(input)
        val parsed = AccountManager.parseAccountsJson(json)
        assertEquals(input, parsed)
    }

    @Test
    fun parseAccountsJson_ignoresInvalidOrZeroMidEntries() {
        assertTrue(AccountManager.parseAccountsJson("").isEmpty())
        assertTrue(AccountManager.parseAccountsJson("not-json").isEmpty())

        val partial = """[{"mid":0,"nickname":"bad"},{"mid":42,"nickname":"good","cookies":{"k":"v"}}]"""
        val parsed = AccountManager.parseAccountsJson(partial)
        assertEquals(1, parsed.size)
        assertEquals(42L, parsed.first().mid)
        assertEquals("v", parsed.first().cookies["k"])
    }
}
