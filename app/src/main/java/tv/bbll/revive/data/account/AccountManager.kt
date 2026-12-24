package tv.bbll.revive.data.account

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * Multi-account store backed by SharedPreferences ("BBLL_ACCOUNTS").
 * Each account keeps its profile metadata alongside a snapshot of its
 * CookiePersistence entries so switching accounts is instantaneous and
 * never invalidates other accounts' server-side sessions.
 */
class AccountManager(context: Context) {

    data class SavedAccount(
        val mid: Long,
        val nickname: String,
        val avatar: String,
        val level: Int,
        val vipLabel: String,
        val cookies: Map<String, String>
    )

    private val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun listAccounts(): List<SavedAccount> {
        val raw = prefs.getString(KEY_ACCOUNTS, null).orEmpty()
        if (raw.isEmpty()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            val result = mutableListOf<SavedAccount>()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val mid = obj.optLong("mid", 0L)
                if (mid <= 0L) continue
                val cookiesObj = obj.optJSONObject("cookies")
                val cookieMap = LinkedHashMap<String, String>()
                if (cookiesObj != null) {
                    val keys = cookiesObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        cookieMap[k] = cookiesObj.optString(k, "")
                    }
                }
                result.add(
                    SavedAccount(
                        mid = mid,
                        nickname = obj.optString("nickname", ""),
                        avatar = obj.optString("avatar", ""),
                        level = obj.optInt("level", 0),
                        vipLabel = obj.optString("vipLabel", ""),
                        cookies = cookieMap
                    )
                )
            }
            result
        }.getOrDefault(emptyList())
    }

    fun saveAccount(account: SavedAccount) {
        if (account.mid <= 0L || account.cookies.isEmpty()) return
        val current = listAccounts().toMutableList()
        val idx = current.indexOfFirst { it.mid == account.mid }
        if (idx >= 0) {
            current[idx] = account
        } else {
            current.add(account)
        }
        persist(current)
    }

    fun removeAccount(mid: Long) {
        if (mid <= 0L) return
        val filtered = listAccounts().filterNot { it.mid == mid }
        persist(filtered)
    }

    private fun persist(accounts: List<SavedAccount>) {
        val arr = JSONArray()
        accounts.forEach { acc ->
            val obj = JSONObject().apply {
                put("mid", acc.mid)
                put("nickname", acc.nickname)
                put("avatar", acc.avatar)
                put("level", acc.level)
                put("vipLabel", acc.vipLabel)
                val cObj = JSONObject()
                acc.cookies.forEach { (k, v) -> cObj.put(k, v) }
                put("cookies", cObj)
            }
            arr.put(obj)
        }
        prefs.edit().putString(KEY_ACCOUNTS, arr.toString()).apply()
    }

    companion object {
        private const val PREFS_NAME = "BBLL_ACCOUNTS"
        private const val KEY_ACCOUNTS = "saved_accounts_v1"
    }
}
