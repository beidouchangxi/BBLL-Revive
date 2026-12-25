package tv.bbll.revive.network

import com.google.gson.JsonParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import org.json.JSONObject
import tv.bbll.revive.util.ImageUrlUtils

/**
 * Coroutine-based OkHttp API facade unifying all secondary endpoints that previously used
 * ad-hoc raw Threads and HttpURLConnection calls. Shares NetworkManager's OkHttpClient and CookieJar.
 */
class BiliExtApi(private val networkManager: NetworkManager) {

    data class ApiOpResult(val ok: Boolean, val message: String)

    data class CommentEntry(
        val rpid: Long,
        val author: String,
        val avatar: String,
        val level: Int,
        val isTop: Boolean,
        val ctime: Long,
        var likes: Int,
        var isLiked: Boolean = false,
        val message: String,
        val pictures: List<String>,
        val subReplies: List<Pair<String, String>>,
        val subReplyCount: Int
    )

    data class CommentPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val totalCount: Int = 0,
        val totalPages: Int = 1,
        val entries: List<CommentEntry> = emptyList()
    )

    data class LiveHistoryDm(val uid: String, val timeline: String, val text: String)

    data class SubtitleCue(val fromMs: Long, val toMs: Long, val content: String)

    data class FollowerEntry(
        val mid: Long,
        val uname: String,
        val face: String,
        val sign: String,
        val attribute: Int,
        val mtime: Long,
        val level: Int = -1
    ) {
        val isMutualFollow: Boolean get() = attribute == 6
        val isFollowing: Boolean get() = attribute == 2 || attribute == 6
    }

    data class FollowersPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val total: Int = 0,
        val hasMore: Boolean = false,
        val entries: List<FollowerEntry> = emptyList()
    )

    private val client get() = networkManager.httpClient

    suspend fun ensureBuvidCookies(): String = withContext(Dispatchers.IO) {
        val existing = networkManager.getCookieValue("buvid3")
        if (existing.isNotEmpty()) return@withContext existing
        runCatching {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .build()
            client.newCall(req).execute().use { resp ->
                val txt = resp.body?.string().orEmpty()
                val data = JSONObject(txt).optJSONObject("data")
                val b3 = data?.optString("b_3").orEmpty()
                val b4 = data?.optString("b_4").orEmpty()
                val toSave = mutableListOf<Cookie>()
                if (b3.isNotEmpty()) {
                    toSave += Cookie.Builder().name("buvid3").value(b3).domain("bilibili.com").path("/").build()
                }
                if (b4.isNotEmpty()) {
                    toSave += Cookie.Builder().name("buvid4").value(b4).domain("bilibili.com").path("/").build()
                }
                if (toSave.isNotEmpty()) {
                    networkManager.cookiePersistor.saveAll(toSave)
                    networkManager.loadCookie()
                }
                b3
            }
        }.getOrDefault("")
    }

    suspend fun fetchSearchSuggestions(term: String): List<String> = withContext(Dispatchers.IO) {
        runCatching {
            val url = "https://s.search.bilibili.com/main/suggest".toHttpUrl().newBuilder()
                .addQueryParameter("term", term)
                .addQueryParameter("main_ver", "v1")
                .addQueryParameter("highlight", "")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://search.bilibili.com/")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val tagArr = JSONObject(body).optJSONObject("result")?.optJSONArray("tag")
                    ?: return@use emptyList()
                buildList {
                    for (i in 0 until tagArr.length()) {
                        val value = tagArr.optJSONObject(i)?.optString("value", "")?.trim().orEmpty()
                        if (value.isNotEmpty()) add(value)
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun fetchLiveHistoryDanmaku(roomId: Long): List<LiveHistoryDm> = withContext(Dispatchers.IO) {
        runCatching {
            val req = Request.Builder()
                .url("https://api.live.bilibili.com/xlive/web-room/v1/dM/gethistory?roomid=$roomId")
                .header("Referer", "https://live.bilibili.com/$roomId")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val roomArr = JSONObject(body).optJSONObject("data")?.optJSONArray("room")
                    ?: return@use emptyList()
                buildList {
                    for (i in 0 until roomArr.length()) {
                        val item = roomArr.optJSONObject(i) ?: continue
                        val text = item.optString("text", "").trim()
                        if (text.isEmpty()) continue
                        add(
                            LiveHistoryDm(
                                uid = item.optString("uid", ""),
                                timeline = item.optString("timeline", ""),
                                text = text
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    suspend fun deleteHistory(kid: String): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v2/history/delete",
        mapOf("kid" to kid)
    )

    suspend fun deleteFavorite(aid: Long, mediaId: Long): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v3/fav/resource/batch-del",
        mapOf("resources" to "$aid:2", "media_id" to mediaId.toString())
    )

    suspend fun deleteLaterWatch(aid: Long): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v2/history/toview/del",
        mapOf("aid" to aid.toString())
    )

    suspend fun toggleCommentLike(oid: Long, rpid: Long, like: Boolean): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v2/reply/action",
        mapOf(
            "type" to "1",
            "oid" to oid.toString(),
            "rpid" to rpid.toString(),
            "action" to if (like) "1" else "0"
        )
    )

    suspend fun fetchComments(oid: Long, sort: Int, page: Int): CommentPageResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/reply?type=1&oid=$oid&sort=$sort&pn=$page&ps=20")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val json = JSONObject(body)
                val code = json.optInt("code", 0)
                if (code != 0) {
                    return@withContext CommentPageResult(
                        ok = false,
                        errorMessage = json.optString("message", "评论加载受限 ($code)")
                    )
                }
                val data = json.optJSONObject("data")
                val replies = data?.optJSONArray("replies")
                val upperTop = data?.optJSONObject("upper")?.optJSONObject("top")
                val totalCount = data?.optJSONObject("page")?.optInt("count", 0) ?: 0
                val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)

                val parsed = mutableListOf<CommentEntry>()
                if (page == 1 && upperTop != null) {
                    parseReplyObj(upperTop, pinned = true)?.let { parsed.add(it) }
                }
                if (replies != null) {
                    for (i in 0 until replies.length()) {
                        val r = replies.optJSONObject(i) ?: continue
                        parseReplyObj(r, pinned = false)?.let { parsed.add(it) }
                    }
                }
                CommentPageResult(
                    ok = true,
                    totalCount = totalCount,
                    totalPages = totalPages,
                    entries = parsed
                )
            }
        } catch (e: Exception) {
            CommentPageResult(ok = false, errorMessage = "评论加载失败: ${e.message}")
        }
    }

    suspend fun fetchCommentThread(
        oid: Long,
        rootComment: CommentEntry,
        page: Int
    ): CommentPageResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/reply/reply?type=1&oid=$oid&root=${rootComment.rpid}&pn=$page&ps=20")
                .build()
            client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val data = JSONObject(body).optJSONObject("data")
                val replies = data?.optJSONArray("replies")
                val totalCount = data?.optJSONObject("page")?.optInt("count", 0) ?: 0
                val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)

                val parsed = mutableListOf<CommentEntry>()
                if (page == 1) {
                    parsed.add(rootComment.copy(subReplies = emptyList(), subReplyCount = 0))
                }
                if (replies != null) {
                    for (i in 0 until replies.length()) {
                        val r = replies.optJSONObject(i) ?: continue
                        parseReplyObj(r, pinned = false)?.let { parsed.add(it) }
                    }
                }
                CommentPageResult(
                    ok = true,
                    totalCount = totalCount,
                    totalPages = totalPages,
                    entries = parsed
                )
            }
        } catch (e: Exception) {
            CommentPageResult(ok = false, errorMessage = "楼中楼加载失败: ${e.message}")
        }
    }

    /**
     * Fetches a 6-minute segment of protobuf danmaku from `x/v2/dm/web/seg.so` (with WBI signing)
     * and decodes it with the zero-dependency [DanmakuSegDecoder].
     */
    suspend fun fetchSegDanmaku(
        cid: Long,
        aid: Long,
        segmentIndex: Int
    ): List<DanmakuSegDecoder.SegDanmakuElem> = withContext(Dispatchers.IO) {
        runCatching {
            val params = LinkedHashMap<String, String>()
            params["type"] = "1"
            params["oid"] = cid.toString()
            if (aid > 0L) params["pid"] = aid.toString()
            params["segment_index"] = segmentIndex.toString()
            val signed = networkManager.signWbiParams(params)
            val urlBuilder = "https://api.bilibili.com/x/v2/dm/web/seg.so".toHttpUrl().newBuilder()
            signed.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val req = Request.Builder().url(urlBuilder.build()).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use emptyList()
                val bytes = resp.body?.bytes() ?: return@use emptyList()
                DanmakuSegDecoder.decode(bytes)
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Fetches Bilibili CC / AI subtitle cues for a video via `x/player/wbi/v2`.
     */
    suspend fun fetchVideoSubtitles(
        aid: Long?,
        bvid: String?,
        cid: Long
    ): List<SubtitleCue> = withContext(Dispatchers.IO) {
        if (cid <= 0L) return@withContext emptyList()
        runCatching {
            val params = LinkedHashMap<String, String>()
            if (aid != null && aid > 0L) params["aid"] = aid.toString()
            if (!bvid.isNullOrEmpty()) params["bvid"] = bvid
            params["cid"] = cid.toString()
            val signed = networkManager.signWbiParams(params)
            val urlBuilder = "https://api.bilibili.com/x/player/wbi/v2".toHttpUrl().newBuilder()
            signed.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val req = Request.Builder().url(urlBuilder.build()).build()
            val subUrl = client.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val list = JSONObject(body)
                    .optJSONObject("data")
                    ?.optJSONObject("subtitle")
                    ?.optJSONArray("subtitles")
                    ?: return@use ""
                var chosen = ""
                for (i in 0 until list.length()) {
                    val obj = list.optJSONObject(i) ?: continue
                    val raw = obj.optString("subtitle_url", "").trim()
                    if (raw.isEmpty()) continue
                    val lan = obj.optString("lan", "")
                    if (chosen.isEmpty() || lan.startsWith("zh")) {
                        chosen = ImageUrlUtils.normalizeHttps(raw)
                        if (lan.startsWith("zh")) break
                    }
                }
                chosen
            }
            if (subUrl.isEmpty()) return@withContext emptyList()
            val subReq = Request.Builder().url(subUrl).build()
            client.newCall(subReq).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                val arr = JSONObject(body).optJSONArray("body") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val cue = arr.optJSONObject(i) ?: continue
                        val content = cue.optString("content", "").trim()
                        if (content.isEmpty()) continue
                        val fromMs = (cue.optDouble("from", 0.0) * 1000.0).toLong()
                        val toMs = (cue.optDouble("to", 0.0) * 1000.0).toLong()
                        if (toMs > fromMs) {
                            add(SubtitleCue(fromMs, toMs, content))
                        }
                    }
                }.sortedBy { it.fromMs }
            }
        }.getOrDefault(emptyList())
    }

    /**
     * Fetches a page of followers for [vmid] via `x/relation/followers`.
     */
    suspend fun fetchFollowers(
        vmid: Long,
        page: Int = 1,
        pageSize: Int = 20
    ): FollowersPageResult = withContext(Dispatchers.IO) {
        if (vmid <= 0L) {
            return@withContext FollowersPageResult(ok = false, errorMessage = "请先登录")
        }
        try {
            val url = "https://api.bilibili.com/x/relation/followers".toHttpUrl().newBuilder()
                .addQueryParameter("vmid", vmid.toString())
                .addQueryParameter("pn", page.coerceAtLeast(1).toString())
                .addQueryParameter("ps", pageSize.coerceIn(1, 50).toString())
                .addQueryParameter("order", "desc")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://space.bilibili.com/$vmid/fans/fans")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext FollowersPageResult(
                        ok = false,
                        errorMessage = "粉丝列表加载失败 (HTTP ${resp.code})"
                    )
                }
                val body = resp.body?.string().orEmpty()
                parseFollowersResponse(body, page.coerceAtLeast(1), pageSize.coerceIn(1, 50))
            }
        } catch (e: Exception) {
            FollowersPageResult(ok = false, errorMessage = "粉丝列表加载失败: ${e.message ?: "网络异常"}")
        }
    }

    /**
     * Fetches a user's current Bilibili level (`0..6`) via `x/web-interface/card`.
     * Returns `-1` if unavailable.
     */
    suspend fun fetchUserLevel(mid: Long): Int = withContext(Dispatchers.IO) {
        if (mid <= 0L) return@withContext -1
        runCatching {
            val url = "https://api.bilibili.com/x/web-interface/card".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://space.bilibili.com/$mid")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use -1
                parseUserCardLevel(resp.body?.string().orEmpty())
            }
        }.getOrDefault(-1)
    }

    private suspend fun postCsrfForm(url: String, fields: Map<String, String>): ApiOpResult =
        withContext(Dispatchers.IO) {
            val csrf = networkManager.getCsrfToken()
            if (csrf.isEmpty()) {
                return@withContext ApiOpResult(false, "请先登录")
            }
            try {
                val formBuilder = FormBody.Builder()
                fields.forEach { (k, v) -> formBuilder.add(k, v) }
                formBuilder.add("csrf", csrf)
                val req = Request.Builder()
                    .url(url)
                    .post(formBuilder.build())
                    .build()
                client.newCall(req).execute().use { resp ->
                    val body = resp.body?.string().orEmpty()
                    val json = JSONObject(body)
                    val code = json.optInt("code", -1)
                    if (code == 0) {
                        ApiOpResult(true, "ok")
                    } else {
                        ApiOpResult(false, json.optString("message", "操作失败 ($code)"))
                    }
                }
            } catch (e: Exception) {
                ApiOpResult(false, "操作失败: ${e.message ?: "网络异常"}")
            }
        }

    private fun parseReplyObj(r: JSONObject, pinned: Boolean): CommentEntry? {
        val member = r.optJSONObject("member")
        val content = r.optJSONObject("content")
        val msg = content?.optString("message").orEmpty()
        if (msg.isEmpty()) return null
        val pics = mutableListOf<String>()
        val picArr = content?.optJSONArray("pictures")
        if (picArr != null) {
            for (k in 0 until picArr.length().coerceAtMost(3)) {
                val src = picArr.optJSONObject(k)?.optString("img_src").orEmpty()
                if (src.isNotEmpty()) pics.add(src)
            }
        }
        val subs = mutableListOf<Pair<String, String>>()
        val subArr = r.optJSONArray("replies")
        if (subArr != null) {
            for (k in 0 until subArr.length().coerceAtMost(2)) {
                val sr = subArr.optJSONObject(k) ?: continue
                val sName = sr.optJSONObject("member")?.optString("uname").orEmpty()
                val sMsg = sr.optJSONObject("content")?.optString("message").orEmpty()
                if (sMsg.isNotEmpty()) subs.add(sName to sMsg)
            }
        }
        return CommentEntry(
            rpid = r.optLong("rpid", 0L),
            author = member?.optString("uname").orEmpty(),
            avatar = member?.optString("avatar").orEmpty(),
            level = member?.optJSONObject("level_info")?.optInt("current_level", 0) ?: 0,
            isTop = pinned,
            ctime = r.optLong("ctime", 0L),
            likes = r.optInt("like", 0),
            isLiked = r.optInt("action", 0) == 1,
            message = msg,
            pictures = pics,
            subReplies = subs,
            subReplyCount = r.optInt("rcount", subs.size)
        )
    }

    companion object {
        internal fun parseFollowersResponse(
            body: String,
            page: Int,
            pageSize: Int
        ): FollowersPageResult {
            if (body.isBlank()) {
                return FollowersPageResult(ok = false, errorMessage = "粉丝列表响应为空")
            }
            return try {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) {
                    val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?.takeIf { it.isNotBlank() } ?: "粉丝列表加载受限 ($code)"
                    return FollowersPageResult(ok = false, errorMessage = msg)
                }
                val data = root.getAsJsonObject("data")
                val total = data?.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val listArr = data?.get("list")?.takeIf { it.isJsonArray }?.asJsonArray
                val entries = buildList {
                    if (listArr != null) {
                        for (el in listArr) {
                            if (!el.isJsonObject) continue
                            val obj = el.asJsonObject
                            val mid = obj.get("mid")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            if (mid <= 0L) continue
                            val uname = obj.get("uname")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val face = obj.get("face")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val sign = obj.get("sign")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                            val attribute = obj.get("attribute")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                            val mtime = obj.get("mtime")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            val level = obj.get("level_info")
                                ?.takeIf { it.isJsonObject }
                                ?.asJsonObject
                                ?.get("current_level")
                                ?.takeIf { !it.isJsonNull }
                                ?.asInt ?: -1
                            add(
                                FollowerEntry(
                                    mid = mid,
                                    uname = uname.ifEmpty { "UID $mid" },
                                    face = face,
                                    sign = sign,
                                    attribute = attribute,
                                    mtime = mtime,
                                    level = level
                                )
                            )
                        }
                    }
                }
                val hasMore = entries.isNotEmpty() && (page * pageSize < total || (total == 0 && entries.size >= pageSize))
                FollowersPageResult(
                    ok = true,
                    total = total,
                    hasMore = hasMore,
                    entries = entries
                )
            } catch (e: Exception) {
                FollowersPageResult(ok = false, errorMessage = "粉丝列表解析失败: ${e.message ?: "格式异常"}")
            }
        }

        internal fun parseUserCardLevel(body: String): Int {
            if (body.isBlank()) return -1
            return runCatching {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) return -1
                val card = root.getAsJsonObject("data")?.getAsJsonObject("card") ?: return -1
                card.getAsJsonObject("level_info")
                    ?.get("current_level")
                    ?.takeIf { !it.isJsonNull }
                    ?.asInt ?: -1
            }.getOrDefault(-1)
        }
    }
}
