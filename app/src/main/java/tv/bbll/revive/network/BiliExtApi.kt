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

    data class UserCardInfo(
        val mid: Long,
        val name: String = "",
        val face: String = "",
        val sign: String = "",
        val level: Int = -1,
        val vipLabel: String = "",
        val following: Long = -1L,
        val follower: Long = -1L,
        val archiveCount: Int = -1
    )

    data class SpaceDynamicVideo(
        val bvid: String,
        val aid: Long,
        val title: String,
        val cover: String,
        val durationText: String,
        val playText: String,
        val danmakuText: String
    )

    data class SpaceDynamicEntry(
        val id: String,
        val type: String,
        val authorName: String,
        val pubTime: String,
        val pubAction: String,
        val text: String,
        val video: SpaceDynamicVideo? = null,
        val images: List<String> = emptyList(),
        val origAuthorName: String = "",
        val origSummary: String = "",
        val origVideo: SpaceDynamicVideo? = null,
        val origImages: List<String> = emptyList(),
        val commentId: Long = 0L,
        val commentType: Int = 17,
        var likeCount: Int = 0,
        var isLiked: Boolean = false,
        val commentCount: Int = 0,
        val forwardCount: Int = 0
    )

    data class SpaceDynamicPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val hasMore: Boolean = false,
        val nextOffset: String = "",
        val entries: List<SpaceDynamicEntry> = emptyList()
    )

    data class CollectionEntry(
        val id: Long,
        val isSeason: Boolean, // true = 合集 (season), false = 系列 (series)
        val title: String,
        val cover: String,
        val description: String,
        val total: Int
    )

    data class CollectionsPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val hasMore: Boolean = false,
        val entries: List<CollectionEntry> = emptyList()
    )

    data class CollectionVideoEntry(
        val bvid: String,
        val aid: Long,
        val title: String,
        val cover: String,
        val durationSec: Long,
        val viewCount: Long,
        val pubDate: Long
    )

    data class CollectionVideosPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val total: Int = 0,
        val hasMore: Boolean = false,
        val entries: List<CollectionVideoEntry> = emptyList()
    )

    data class UserVideoEntry(
        val bvid: String,
        val aid: Long,
        val title: String,
        val cover: String,
        val author: String,
        val playCount: Long,
        val danmakuCount: Long,
        val durationText: String,
        val createdSec: Long
    )

    data class UserVideosPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val total: Int = 0,
        val hasMore: Boolean = false,
        val entries: List<UserVideoEntry> = emptyList()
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

    suspend fun toggleCommentLike(
        oid: Long,
        rpid: Long,
        like: Boolean,
        replyType: Int = 1
    ): ApiOpResult = postCsrfForm(
        "https://api.bilibili.com/x/v2/reply/action",
        mapOf(
            "type" to replyType.toString(),
            "oid" to oid.toString(),
            "rpid" to rpid.toString(),
            "action" to if (like) "1" else "0"
        )
    )

    suspend fun toggleDynamicLike(
        dynamicId: String,
        uid: Long,
        like: Boolean
    ): ApiOpResult = postCsrfForm(
        "https://api.vc.bilibili.com/dynamic_like/v1/dynamic_like/thumb",
        mapOf(
            "dynamic_id" to dynamicId,
            "up" to if (like) "1" else "2",
            "uid" to uid.toString()
        )
    )

    suspend fun fetchComments(
        oid: Long,
        sort: Int,
        page: Int,
        replyType: Int = 1
    ): CommentPageResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/reply?type=$replyType&oid=$oid&sort=$sort&pn=$page&ps=20")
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
        page: Int,
        replyType: Int = 1
    ): CommentPageResult = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/v2/reply/reply?type=$replyType&oid=$oid&root=${rootComment.rpid}&pn=$page&ps=20")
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

    data class SegDanmakuFetchResult(
        val ok: Boolean,
        val elems: List<DanmakuSegDecoder.SegDanmakuElem> = emptyList()
    )

    /**
     * Fetches a 6-minute segment of protobuf danmaku from `x/v2/dm/web/seg.so` (with WBI signing)
     * and decodes it with the zero-dependency [DanmakuSegDecoder].
     * Distinguishes a valid (possibly empty) response from HTTP/network errors so callers can retry.
     */
    suspend fun fetchSegDanmakuResult(
        cid: Long,
        aid: Long,
        segmentIndex: Int
    ): SegDanmakuFetchResult = withContext(Dispatchers.IO) {
        try {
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
                if (!resp.isSuccessful) {
                    return@withContext SegDanmakuFetchResult(ok = false)
                }
                val bytes = resp.body?.bytes() ?: return@withContext SegDanmakuFetchResult(ok = true)
                SegDanmakuFetchResult(ok = true, elems = DanmakuSegDecoder.decode(bytes))
            }
        } catch (_: Exception) {
            SegDanmakuFetchResult(ok = false)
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
    ): List<DanmakuSegDecoder.SegDanmakuElem> = fetchSegDanmakuResult(cid, aid, segmentIndex).elems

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
     * Fetches a page of followed UPs for [vmid] via `x/relation/followings`.
     */
    suspend fun fetchFollowings(
        vmid: Long,
        page: Int = 1,
        pageSize: Int = 50
    ): FollowersPageResult = withContext(Dispatchers.IO) {
        if (vmid <= 0L) {
            return@withContext FollowersPageResult(ok = false, errorMessage = "请先登录")
        }
        try {
            val safePage = page.coerceAtLeast(1)
            val safeSize = pageSize.coerceIn(1, 50)
            val url = "https://api.bilibili.com/x/relation/followings".toHttpUrl().newBuilder()
                .addQueryParameter("vmid", vmid.toString())
                .addQueryParameter("pn", safePage.toString())
                .addQueryParameter("ps", safeSize.toString())
                .addQueryParameter("order", "desc")
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://space.bilibili.com/$vmid/fans/follow")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext FollowersPageResult(
                        ok = false,
                        errorMessage = "关注列表加载失败 (HTTP ${resp.code})"
                    )
                }
                val body = resp.body?.string().orEmpty()
                parseFollowersResponse(body, safePage, safeSize)
            }
        } catch (e: Exception) {
            FollowersPageResult(ok = false, errorMessage = "关注列表加载失败: ${e.message ?: "网络异常"}")
        }
    }

    /**
     * Fetches a user's current Bilibili level (`0..6`) via `x/web-interface/card`.
     * Returns `-1` if unavailable.
     */
    suspend fun fetchUserLevel(mid: Long): Int = fetchUserCard(mid)?.level ?: -1

    /**
     * Fetches a user's profile card (name, face, level, vip, following/follower counts)
     * via `x/web-interface/card`.
     */
    suspend fun fetchUserCard(mid: Long): UserCardInfo? = withContext(Dispatchers.IO) {
        if (mid <= 0L) return@withContext null
        runCatching {
            val url = "https://api.bilibili.com/x/web-interface/card".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://space.bilibili.com/$mid")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                parseUserCard(resp.body?.string().orEmpty(), mid)
            }
        }.getOrNull()
    }

    /**
     * Fetches a user's full uploaded video list via WBI-signed `x/space/wbi/arc/search`,
     * supporting full historical pagination beyond `x/space/arc/list`'s recent cap.
     */
    suspend fun fetchUserVideos(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 30
    ): UserVideosPageResult = withContext(Dispatchers.IO) {
        if (mid <= 0L) {
            return@withContext UserVideosPageResult(ok = false, errorMessage = "无效的用户 UID")
        }
        try {
            ensureBuvidCookies()
            val safePage = page.coerceAtLeast(1)
            val safePs = pageSize.coerceIn(1, 50)
            val params = LinkedHashMap<String, String>()
            params["mid"] = mid.toString()
            params["ps"] = safePs.toString()
            params["tid"] = "0"
            params["pn"] = safePage.toString()
            params["keyword"] = ""
            params["order"] = "pubdate"
            params["platform"] = "web"
            params["web_location"] = "1550101"
            params["order_avoided"] = "true"
            val signed = networkManager.signWbiParams(params)
            val urlBuilder = "https://api.bilibili.com/x/space/wbi/arc/search".toHttpUrl().newBuilder()
            signed.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("Referer", "https://space.bilibili.com/$mid/video")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext UserVideosPageResult(
                        ok = false,
                        errorMessage = "投稿列表加载失败 (HTTP ${resp.code})"
                    )
                }
                parseUserVideosResponse(resp.body?.string().orEmpty(), safePage, safePs)
            }
        } catch (e: Exception) {
            UserVideosPageResult(ok = false, errorMessage = "投稿列表加载失败: ${e.message ?: "网络异常"}")
        }
    }

    /**
     * Fetches a user's space dynamics via `x/polymer/web-dynamic/v1/feed/space`.
     */
    suspend fun fetchUserSpaceDynamics(
        mid: Long,
        offset: String = ""
    ): SpaceDynamicPageResult = withContext(Dispatchers.IO) {
        if (mid <= 0L) {
            return@withContext SpaceDynamicPageResult(ok = false, errorMessage = "无效的用户 UID")
        }
        try {
            val params = LinkedHashMap<String, String>()
            params["host_mid"] = mid.toString()
            if (offset.isNotEmpty()) params["offset"] = offset
            params["timezone_offset"] = "-480"
            params["features"] = "itemOpusStyle"
            val signed = networkManager.signWbiParams(params)
            val urlBuilder = "https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/space".toHttpUrl().newBuilder()
            signed.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
            val req = Request.Builder()
                .url(urlBuilder.build())
                .header("Referer", "https://space.bilibili.com/$mid/dynamic")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext SpaceDynamicPageResult(
                        ok = false,
                        errorMessage = "动态加载失败 (HTTP ${resp.code})"
                    )
                }
                parseSpaceDynamicsResponse(resp.body?.string().orEmpty())
            }
        } catch (e: Exception) {
            SpaceDynamicPageResult(ok = false, errorMessage = "动态加载失败: ${e.message ?: "网络异常"}")
        }
    }

    /**
     * Fetches a user's UGC collections (合集) and series (系列) via
     * `x/polymer/web-space/seasons_series_list`.
     */
    suspend fun fetchUserSeasonsAndSeries(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 20
    ): CollectionsPageResult = withContext(Dispatchers.IO) {
        if (mid <= 0L) {
            return@withContext CollectionsPageResult(ok = false, errorMessage = "无效的用户 UID")
        }
        try {
            val url = "https://api.bilibili.com/x/polymer/web-space/seasons_series_list".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .addQueryParameter("page_num", page.coerceAtLeast(1).toString())
                .addQueryParameter("page_size", pageSize.coerceIn(1, 20).toString())
                .build()
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://space.bilibili.com/$mid/channel/collectiondetail")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext CollectionsPageResult(
                        ok = false,
                        errorMessage = "合集与系列加载失败 (HTTP ${resp.code})"
                    )
                }
                parseSeasonsSeriesResponse(resp.body?.string().orEmpty(), page.coerceAtLeast(1), pageSize.coerceIn(1, 20))
            }
        } catch (e: Exception) {
            CollectionsPageResult(ok = false, errorMessage = "合集与系列加载失败: ${e.message ?: "网络异常"}")
        }
    }

    /**
     * Fetches videos inside a specific UGC collection (合集) or series (系列).
     */
    suspend fun fetchCollectionVideos(
        mid: Long,
        collectionId: Long,
        isSeason: Boolean,
        page: Int = 1,
        pageSize: Int = 20
    ): CollectionVideosPageResult = withContext(Dispatchers.IO) {
        if (mid <= 0L || collectionId <= 0L) {
            return@withContext CollectionVideosPageResult(ok = false, errorMessage = "无效的合集参数")
        }
        try {
            val url = if (isSeason) {
                "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list".toHttpUrl().newBuilder()
                    .addQueryParameter("mid", mid.toString())
                    .addQueryParameter("season_id", collectionId.toString())
                    .addQueryParameter("sort_reverse", "false")
                    .addQueryParameter("page_num", page.coerceAtLeast(1).toString())
                    .addQueryParameter("page_size", pageSize.coerceIn(1, 30).toString())
                    .build()
            } else {
                "https://api.bilibili.com/x/series/archives".toHttpUrl().newBuilder()
                    .addQueryParameter("mid", mid.toString())
                    .addQueryParameter("series_id", collectionId.toString())
                    .addQueryParameter("only_normal", "true")
                    .addQueryParameter("sort", "desc")
                    .addQueryParameter("pn", page.coerceAtLeast(1).toString())
                    .addQueryParameter("ps", pageSize.coerceIn(1, 30).toString())
                    .build()
            }
            val req = Request.Builder()
                .url(url)
                .header("Referer", "https://space.bilibili.com/$mid")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext CollectionVideosPageResult(
                        ok = false,
                        errorMessage = "合集视频加载失败 (HTTP ${resp.code})"
                    )
                }
                parseCollectionVideosResponse(resp.body?.string().orEmpty(), page.coerceAtLeast(1), pageSize.coerceIn(1, 30))
            }
        } catch (e: Exception) {
            CollectionVideosPageResult(ok = false, errorMessage = "合集视频加载失败: ${e.message ?: "网络异常"}")
        }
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

        internal fun parseUserCardLevel(body: String): Int =
            parseUserCard(body, 0L)?.level ?: -1

        internal fun parseUserCard(body: String, fallbackMid: Long): UserCardInfo? {
            if (body.isBlank()) return null
            return runCatching {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) return null
                val data = root.getAsJsonObject("data") ?: return null
                val card = data.getAsJsonObject("card") ?: return null
                val mid = card.get("mid")?.takeIf { !it.isJsonNull }?.asString?.toLongOrNull() ?: fallbackMid
                val name = card.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val face = card.get("face")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val sign = card.get("sign")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                val level = card.getAsJsonObject("level_info")
                    ?.get("current_level")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                val vipObj = card.getAsJsonObject("vip")
                val vipStatus = vipObj?.get("status")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val vipLabel = vipObj?.getAsJsonObject("label")
                    ?.get("text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                    .ifEmpty { if (vipStatus == 1) "大会员" else "" }
                val follower = data.get("follower")?.takeIf { !it.isJsonNull }?.asLong
                    ?: card.get("fans")?.takeIf { !it.isJsonNull }?.asLong ?: -1L
                val following = card.get("attention")?.takeIf { !it.isJsonNull }?.asLong ?: -1L
                val archiveCount = data.get("archive_count")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                UserCardInfo(
                    mid = mid,
                    name = name,
                    face = face,
                    sign = sign,
                    level = level,
                    vipLabel = vipLabel,
                    following = following,
                    follower = follower,
                    archiveCount = archiveCount
                )
            }.getOrNull()
        }

        internal fun parseSpaceDynamicsResponse(body: String): SpaceDynamicPageResult {
            if (body.isBlank()) {
                return SpaceDynamicPageResult(ok = false, errorMessage = "动态响应为空")
            }
            return try {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) {
                    val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?.takeIf { it.isNotBlank() } ?: "动态加载受限 ($code)"
                    return SpaceDynamicPageResult(ok = false, errorMessage = msg)
                }
                val data = root.getAsJsonObject("data")
                val hasMore = data?.get("has_more")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                val nextOffset = data?.get("offset")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                val itemsArr = data?.get("items")?.takeIf { it.isJsonArray }?.asJsonArray
                val entries = buildList {
                    if (itemsArr != null) {
                        for (el in itemsArr) {
                            if (!el.isJsonObject) continue
                            val item = el.asJsonObject
                            val id = item.get("id_str")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val type = item.get("type")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val modules = item.getAsJsonObject("modules") ?: continue
                            val author = modules.getAsJsonObject("module_author")
                            val authorName = author?.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val pubTime = author?.get("pub_time")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val pubAction = author?.get("pub_action")?.takeIf { !it.isJsonNull }?.asString.orEmpty()

                            val dyn = modules.getAsJsonObject("module_dynamic")
                            val major = dyn?.get("major")?.takeIf { it.isJsonObject }?.asJsonObject
                            val opus = major?.get("opus")?.takeIf { it.isJsonObject }?.asJsonObject

                            val descText = dyn?.get("desc")?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("text")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                                .ifEmpty {
                                    val opusTitle = opus?.get("title")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                                    val opusSummary = opus?.get("summary")?.takeIf { it.isJsonObject }?.asJsonObject
                                        ?.get("text")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                                    listOf(opusTitle, opusSummary).filter { it.isNotEmpty() }.joinToString("\n")
                                }

                            val archive = major?.get("archive")?.takeIf { it.isJsonObject }?.asJsonObject
                            val video = if (archive != null) {
                                val bvid = archive.get("bvid")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                val aid = archive.get("aid")?.takeIf { !it.isJsonNull }?.asString?.toLongOrNull() ?: 0L
                                val title = archive.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                val cover = archive.get("cover")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                val dur = archive.get("duration_text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                val st = archive.get("stat")?.takeIf { it.isJsonObject }?.asJsonObject
                                val play = st?.get("play")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                val dm = st?.get("danmaku")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                if (bvid.isNotEmpty() || aid > 0L) {
                                    SpaceDynamicVideo(bvid, aid, title, cover, dur, play, dm)
                                } else null
                            } else null

                            val images = buildList {
                                val drawItems = major?.get("draw")?.takeIf { it.isJsonObject }?.asJsonObject
                                    ?.get("items")?.takeIf { it.isJsonArray }?.asJsonArray
                                if (drawItems != null) {
                                    for (k in 0 until drawItems.size().coerceAtMost(9)) {
                                        val src = drawItems[k]?.takeIf { it.isJsonObject }?.asJsonObject
                                            ?.get("src")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                        if (src.isNotEmpty()) add(src)
                                    }
                                } else {
                                    val opusPics = opus?.get("pics")?.takeIf { it.isJsonArray }?.asJsonArray
                                    if (opusPics != null) {
                                        for (k in 0 until opusPics.size().coerceAtMost(9)) {
                                            val url = opusPics[k]?.takeIf { it.isJsonObject }?.asJsonObject
                                                ?.get("url")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                            if (url.isNotEmpty()) add(url)
                                        }
                                    }
                                }
                            }

                            val origObj = item.get("orig")?.takeIf { it.isJsonObject }?.asJsonObject
                            var origAuthorName = ""
                            var origVideo: SpaceDynamicVideo? = null
                            val origImages = mutableListOf<String>()
                            val origSummary = if (origObj != null) {
                                val origMods = origObj.getAsJsonObject("modules")
                                origAuthorName = origMods?.getAsJsonObject("module_author")
                                    ?.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                val origDyn = origMods?.getAsJsonObject("module_dynamic")
                                val origMajor = origDyn?.get("major")?.takeIf { it.isJsonObject }?.asJsonObject
                                val origOpus = origMajor?.get("opus")?.takeIf { it.isJsonObject }?.asJsonObject
                                val origArchive = origMajor?.get("archive")?.takeIf { it.isJsonObject }?.asJsonObject
                                if (origArchive != null) {
                                    val oBvid = origArchive.get("bvid")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                    val oAid = origArchive.get("aid")?.takeIf { !it.isJsonNull }?.asString?.toLongOrNull() ?: 0L
                                    val oTitle = origArchive.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                    val oCover = origArchive.get("cover")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                    val oDur = origArchive.get("duration_text")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                    val oSt = origArchive.get("stat")?.takeIf { it.isJsonObject }?.asJsonObject
                                    val oPlay = oSt?.get("play")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                    val oDm = oSt?.get("danmaku")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                    if (oBvid.isNotEmpty() || oAid > 0L) {
                                        origVideo = SpaceDynamicVideo(oBvid, oAid, oTitle, oCover, oDur, oPlay, oDm)
                                    }
                                }
                                val origDrawItems = origMajor?.get("draw")?.takeIf { it.isJsonObject }?.asJsonObject
                                    ?.get("items")?.takeIf { it.isJsonArray }?.asJsonArray
                                if (origDrawItems != null) {
                                    for (k in 0 until origDrawItems.size().coerceAtMost(9)) {
                                        val src = origDrawItems[k]?.takeIf { it.isJsonObject }?.asJsonObject
                                            ?.get("src")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                        if (src.isNotEmpty()) origImages.add(src)
                                    }
                                } else {
                                    val origOpusPics = origOpus?.get("pics")?.takeIf { it.isJsonArray }?.asJsonArray
                                    if (origOpusPics != null) {
                                        for (k in 0 until origOpusPics.size().coerceAtMost(9)) {
                                            val url = origOpusPics[k]?.takeIf { it.isJsonObject }?.asJsonObject
                                                ?.get("url")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                                            if (url.isNotEmpty()) origImages.add(url)
                                        }
                                    }
                                }
                                val origText = origDyn?.get("desc")?.takeIf { it.isJsonObject }?.asJsonObject
                                    ?.get("text")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                                    .ifEmpty {
                                        origOpus?.get("summary")?.takeIf { it.isJsonObject }?.asJsonObject
                                            ?.get("text")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty()
                                    }
                                    .ifEmpty { origVideo?.title.orEmpty() }
                                when {
                                    origAuthorName.isNotEmpty() && origText.isNotEmpty() -> "转发 @$origAuthorName: $origText"
                                    origText.isNotEmpty() -> "转发: $origText"
                                    origAuthorName.isNotEmpty() -> "转发了 @$origAuthorName 的动态"
                                    else -> ""
                                }
                            } else ""

                            val basic = item.get("basic")?.takeIf { it.isJsonObject }?.asJsonObject
                            val commentId = basic?.get("comment_id_str")?.takeIf { !it.isJsonNull }?.asString?.toLongOrNull()
                                ?: video?.aid
                                ?: id.toLongOrNull()
                                ?: 0L
                            val commentType = basic?.get("comment_type")?.takeIf { !it.isJsonNull }?.asInt
                                ?: if (video != null) 1 else 17

                            val stat = modules.get("module_stat")?.takeIf { it.isJsonObject }?.asJsonObject
                            val likeObj = stat?.get("like")?.takeIf { it.isJsonObject }?.asJsonObject
                            val likeCount = likeObj?.get("count")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                            val isLiked = likeObj?.get("status")?.takeIf { !it.isJsonNull }?.asBoolean ?: false
                            val commentCount = stat?.get("comment")?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("count")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                            val forwardCount = stat?.get("forward")?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("count")?.takeIf { !it.isJsonNull }?.asInt ?: 0

                            add(
                                SpaceDynamicEntry(
                                    id = id,
                                    type = type,
                                    authorName = authorName,
                                    pubTime = pubTime,
                                    pubAction = pubAction,
                                    text = descText,
                                    video = video,
                                    images = images,
                                    origAuthorName = origAuthorName,
                                    origSummary = origSummary,
                                    origVideo = origVideo,
                                    origImages = origImages,
                                    commentId = commentId,
                                    commentType = commentType,
                                    likeCount = likeCount,
                                    isLiked = isLiked,
                                    commentCount = commentCount,
                                    forwardCount = forwardCount
                                )
                            )
                        }
                    }
                }
                SpaceDynamicPageResult(
                    ok = true,
                    hasMore = hasMore && nextOffset.isNotEmpty(),
                    nextOffset = nextOffset,
                    entries = entries
                )
            } catch (e: Exception) {
                SpaceDynamicPageResult(ok = false, errorMessage = "动态解析失败: ${e.message ?: "格式异常"}")
            }
        }

        internal fun parseSeasonsSeriesResponse(
            body: String,
            page: Int,
            pageSize: Int
        ): CollectionsPageResult {
            if (body.isBlank()) {
                return CollectionsPageResult(ok = false, errorMessage = "合集列表响应为空")
            }
            return try {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) {
                    val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?.takeIf { it.isNotBlank() } ?: "合集加载失败 ($code)"
                    return CollectionsPageResult(ok = false, errorMessage = msg)
                }
                val lists = root.getAsJsonObject("data")?.getAsJsonObject("items_lists")
                val total = lists?.getAsJsonObject("page")?.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val entries = buildList {
                    val seasonsArr = lists?.get("seasons_list")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (seasonsArr != null) {
                        for (el in seasonsArr) {
                            val meta = el.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("meta")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                            val id = meta.get("season_id")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            if (id <= 0L) continue
                            add(
                                CollectionEntry(
                                    id = id,
                                    isSeason = true,
                                    title = meta.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                                    cover = meta.get("cover")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                                    description = meta.get("description")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty(),
                                    total = meta.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                )
                            )
                        }
                    }
                    val seriesArr = lists?.get("series_list")?.takeIf { it.isJsonArray }?.asJsonArray
                    if (seriesArr != null) {
                        for (el in seriesArr) {
                            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                            val meta = obj.get("meta")?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                            val id = meta.get("series_id")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            if (id <= 0L) continue
                            val fallbackCover = obj.get("archives")?.takeIf { it.isJsonArray }?.asJsonArray
                                ?.firstOrNull()?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("pic")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            add(
                                CollectionEntry(
                                    id = id,
                                    isSeason = false,
                                    title = meta.get("name")?.takeIf { !it.isJsonNull }?.asString.orEmpty(),
                                    cover = fallbackCover,
                                    description = meta.get("description")?.takeIf { !it.isJsonNull }?.asString?.trim().orEmpty(),
                                    total = meta.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                                )
                            )
                        }
                    }
                }
                val hasMore = entries.isNotEmpty() && page * pageSize < total
                CollectionsPageResult(ok = true, hasMore = hasMore, entries = entries)
            } catch (e: Exception) {
                CollectionsPageResult(ok = false, errorMessage = "合集解析失败: ${e.message ?: "格式异常"}")
            }
        }

        internal fun parseCollectionVideosResponse(
            body: String,
            page: Int,
            pageSize: Int
        ): CollectionVideosPageResult {
            if (body.isBlank()) {
                return CollectionVideosPageResult(ok = false, errorMessage = "合集视频响应为空")
            }
            return try {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) {
                    val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?.takeIf { it.isNotBlank() } ?: "合集视频加载失败 ($code)"
                    return CollectionVideosPageResult(ok = false, errorMessage = msg)
                }
                val data = root.getAsJsonObject("data")
                val total = data?.getAsJsonObject("page")?.get("total")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val archives = data?.get("archives")?.takeIf { it.isJsonArray }?.asJsonArray
                val entries = buildList {
                    if (archives != null) {
                        for (el in archives) {
                            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                            val bvid = obj.get("bvid")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val aid = obj.get("aid")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            if (bvid.isEmpty() && aid <= 0L) continue
                            val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val cover = obj.get("pic")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val dur = obj.get("duration")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            val view = obj.get("stat")?.takeIf { it.isJsonObject }?.asJsonObject
                                ?.get("view")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            val pubDate = obj.get("pubdate")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            add(CollectionVideoEntry(bvid, aid, title, cover, dur, view, pubDate))
                        }
                    }
                }
                val hasMore = entries.isNotEmpty() && (page * pageSize < total || (total == 0 && entries.size >= pageSize))
                CollectionVideosPageResult(ok = true, total = total, hasMore = hasMore, entries = entries)
            } catch (e: Exception) {
                CollectionVideosPageResult(ok = false, errorMessage = "合集视频解析失败: ${e.message ?: "格式异常"}")
            }
        }

        internal fun parseUserVideosResponse(
            body: String,
            page: Int,
            pageSize: Int
        ): UserVideosPageResult {
            if (body.isBlank()) {
                return UserVideosPageResult(ok = false, errorMessage = "投稿列表响应为空")
            }
            return try {
                val root = JsonParser.parseString(body).asJsonObject
                val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
                if (code != 0) {
                    val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                        ?.takeIf { it.isNotBlank() } ?: "投稿列表加载受限 ($code)"
                    return UserVideosPageResult(ok = false, errorMessage = msg)
                }
                val data = root.getAsJsonObject("data")
                val total = data?.getAsJsonObject("page")?.get("count")?.takeIf { !it.isJsonNull }?.asInt ?: 0
                val vlist = data?.getAsJsonObject("list")?.get("vlist")?.takeIf { it.isJsonArray }?.asJsonArray
                val entries = buildList {
                    if (vlist != null) {
                        for (el in vlist) {
                            val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                            val bvid = obj.get("bvid")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val aid = obj.get("aid")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            if (bvid.isEmpty() && aid <= 0L) continue
                            val title = obj.get("title")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val cover = obj.get("pic")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val author = obj.get("author")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val play = obj.get("play")?.takeIf { !it.isJsonNull }?.asString?.toLongOrNull() ?: 0L
                            val dm = obj.get("video_review")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            val length = obj.get("length")?.takeIf { !it.isJsonNull }?.asString.orEmpty()
                            val created = obj.get("created")?.takeIf { !it.isJsonNull }?.asLong ?: 0L
                            add(UserVideoEntry(bvid, aid, title, cover, author, play, dm, length, created))
                        }
                    }
                }
                val hasMore = entries.isNotEmpty() && (page * pageSize < total || (total == 0 && entries.size >= pageSize))
                UserVideosPageResult(ok = true, total = total, hasMore = hasMore, entries = entries)
            } catch (e: Exception) {
                UserVideosPageResult(ok = false, errorMessage = "投稿列表解析失败: ${e.message ?: "格式异常"}")
            }
        }
    }
}
