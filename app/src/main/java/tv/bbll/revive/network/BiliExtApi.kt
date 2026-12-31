package tv.bbll.revive.network

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request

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
        val subReplyCount: Int,
        val mid: Long = 0L,
        val isUpper: Boolean = false,
        val location: String = ""
    )

    data class CommentPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val totalCount: Int = 0,
        val totalPages: Int = 1,
        val entries: List<CommentEntry> = emptyList()
    )

    data class LiveHistoryDm(val uid: String, val timeline: String, val text: String)

    data class LiveRoomEntry(
        val roomId: Long,
        val uid: Long,
        val uname: String,
        val title: String,
        val cover: String,
        val areaName: String,
        val online: Long,
        val watchedText: String = ""
    )

    data class LiveSubArea(
        val id: Long,
        val name: String,
        val isHot: Boolean = false
    )

    data class LiveParentArea(
        val id: Long,
        val name: String,
        val subAreas: List<LiveSubArea> = emptyList()
    )

    data class LiveRoomPageResult(
        val ok: Boolean,
        val errorMessage: String = "",
        val hasMore: Boolean = false,
        val entries: List<LiveRoomEntry> = emptyList()
    )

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

    data class RecentDynamicUpEntry(
        val mid: Long,
        val uname: String,
        val face: String,
        val latestPubTime: Long
    )

    data class DynamicVideoFeedUpsResult(
        val ok: Boolean,
        val hasMore: Boolean = false,
        val offset: Long = 0L,
        val entries: List<RecentDynamicUpEntry> = emptyList()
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
        try {
            val req = Request.Builder()
                .url("https://api.bilibili.com/x/frontend/finger/spi")
                .build()
            client.newCall(req).execute().use { resp ->
                val (b3, b4) = BiliExtParsers.parseBuvidFingerResponse(resp.body?.string().orEmpty())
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
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            ""
        }
    }

    private fun buildWbiUrl(baseUrl: String, params: Map<String, String>): String {
        val signed = networkManager.signWbiParams(params)
        val urlBuilder = baseUrl.toHttpUrl().newBuilder()
        signed.forEach { (k, v) -> urlBuilder.addQueryParameter(k, v) }
        return urlBuilder.build().toString()
    }

    private suspend inline fun <T> executeGet(
        url: String,
        referer: String? = null,
        crossinline onHttpError: (Int) -> T,
        crossinline onException: (Exception) -> T,
        crossinline onSuccess: (String) -> T
    ): T = withContext(Dispatchers.IO) {
        try {
            val reqBuilder = Request.Builder().url(url)
            if (!referer.isNullOrEmpty()) reqBuilder.header("Referer", referer)
            client.newCall(reqBuilder.build()).execute().use { resp ->
                if (!resp.isSuccessful) {
                    onHttpError(resp.code)
                } else {
                    onSuccess(resp.body?.string().orEmpty())
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            onException(e)
        }
    }

    suspend fun fetchSearchSuggestions(term: String): List<String> {
        val url = "https://s.search.bilibili.com/main/suggest".toHttpUrl().newBuilder()
            .addQueryParameter("term", term)
            .addQueryParameter("main_ver", "v1")
            .addQueryParameter("highlight", "")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://search.bilibili.com/",
            onHttpError = { emptyList() },
            onException = { emptyList() },
            onSuccess = { BiliExtParsers.parseSearchSuggestionsResponse(it) }
        )
    }

    suspend fun fetchLiveHistoryDanmaku(roomId: Long): List<LiveHistoryDm> = executeGet(
        url = "https://api.live.bilibili.com/xlive/web-room/v1/dM/gethistory?roomid=$roomId",
        referer = "https://live.bilibili.com/$roomId",
        onHttpError = { emptyList() },
        onException = { emptyList() },
        onSuccess = { BiliExtParsers.parseLiveHistoryDanmakuResponse(it) }
    )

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
                BiliExtParsers.parseCommentsResponse(resp.body?.string().orEmpty(), page)
            }
        } catch (e: CancellationException) {
            throw e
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
                BiliExtParsers.parseCommentThreadResponse(resp.body?.string().orEmpty(), rootComment, page)
            }
        } catch (e: CancellationException) {
            throw e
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
            val req = Request.Builder().url(buildWbiUrl("https://api.bilibili.com/x/v2/dm/web/seg.so", params)).build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) {
                    return@withContext SegDanmakuFetchResult(ok = false)
                }
                val bytes = resp.body?.bytes() ?: return@withContext SegDanmakuFetchResult(ok = true)
                SegDanmakuFetchResult(ok = true, elems = DanmakuSegDecoder.decode(bytes))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            SegDanmakuFetchResult(ok = false)
        }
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
        try {
            val params = LinkedHashMap<String, String>()
            if (aid != null && aid > 0L) params["aid"] = aid.toString()
            if (!bvid.isNullOrEmpty()) params["bvid"] = bvid
            params["cid"] = cid.toString()
            val req = Request.Builder().url(buildWbiUrl("https://api.bilibili.com/x/player/wbi/v2", params)).build()
            val subUrl = client.newCall(req).execute().use { resp ->
                BiliExtParsers.parseSubtitleListUrl(resp.body?.string().orEmpty())
            }
            if (subUrl.isEmpty()) return@withContext emptyList()
            val subReq = Request.Builder().url(subUrl).build()
            client.newCall(subReq).execute().use { resp ->
                BiliExtParsers.parseSubtitleCues(resp.body?.string().orEmpty())
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            emptyList()
        }
    }

    /**
     * Fetches a page of followers for [vmid] via `x/relation/followers`.
     */
    suspend fun fetchFollowers(
        vmid: Long,
        page: Int = 1,
        pageSize: Int = 20
    ): FollowersPageResult {
        if (vmid <= 0L) return FollowersPageResult(ok = false, errorMessage = "请先登录")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val url = "https://api.bilibili.com/x/relation/followers".toHttpUrl().newBuilder()
            .addQueryParameter("vmid", vmid.toString())
            .addQueryParameter("pn", safePage.toString())
            .addQueryParameter("ps", safeSize.toString())
            .addQueryParameter("order", "desc")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$vmid/fans/fans",
            onHttpError = { FollowersPageResult(ok = false, errorMessage = "粉丝列表加载失败 (HTTP $it)") },
            onException = { FollowersPageResult(ok = false, errorMessage = "粉丝列表加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseFollowersResponse(it, safePage, safeSize) }
        )
    }

    /**
     * Fetches a page of followed UPs for [vmid] via `x/relation/followings`.
     */
    suspend fun fetchFollowings(
        vmid: Long,
        page: Int = 1,
        pageSize: Int = 50
    ): FollowersPageResult {
        if (vmid <= 0L) return FollowersPageResult(ok = false, errorMessage = "请先登录")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 50)
        val url = "https://api.bilibili.com/x/relation/followings".toHttpUrl().newBuilder()
            .addQueryParameter("vmid", vmid.toString())
            .addQueryParameter("pn", safePage.toString())
            .addQueryParameter("ps", safeSize.toString())
            .addQueryParameter("order", "desc")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$vmid/fans/follow",
            onHttpError = { FollowersPageResult(ok = false, errorMessage = "关注列表加载失败 (HTTP $it)") },
            onException = { FollowersPageResult(ok = false, errorMessage = "关注列表加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseFollowersResponse(it, safePage, safeSize) }
        )
    }

    /**
     * Fetches a page of chronological video dynamic uploads via
     * `x/polymer/web-dynamic/desktop/v1/feed/video` to determine each UP's latest upload time.
     */
    suspend fun fetchDynamicVideoFeedUps(
        page: Int = 1,
        offset: Long? = null
    ): DynamicVideoFeedUpsResult {
        val safePage = page.coerceAtLeast(1)
        val urlBuilder = "https://api.bilibili.com/x/polymer/web-dynamic/desktop/v1/feed/video".toHttpUrl().newBuilder()
            .addQueryParameter("page", safePage.toString())
        if (offset != null && offset > 0L) {
            urlBuilder.addQueryParameter("offset", offset.toString())
        }
        return executeGet(
            url = urlBuilder.build().toString(),
            referer = "https://t.bilibili.com/",
            onHttpError = { DynamicVideoFeedUpsResult(ok = false) },
            onException = { DynamicVideoFeedUpsResult(ok = false) },
            onSuccess = { BiliExtParsers.parseDynamicVideoFeedUpsResponse(it) }
        )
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
    suspend fun fetchUserCard(mid: Long): UserCardInfo? {
        if (mid <= 0L) return null
        val url = "https://api.bilibili.com/x/web-interface/card".toHttpUrl().newBuilder()
            .addQueryParameter("mid", mid.toString())
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$mid",
            onHttpError = { null },
            onException = { null },
            onSuccess = { BiliExtParsers.parseUserCard(it, mid) }
        )
    }

    /**
     * Fetches a user's full uploaded video list via WBI-signed `x/space/wbi/arc/search`,
     * supporting full historical pagination beyond `x/space/arc/list`'s recent cap.
     */
    suspend fun fetchUserVideos(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 30
    ): UserVideosPageResult {
        if (mid <= 0L) return UserVideosPageResult(ok = false, errorMessage = "无效的用户 UID")
        ensureBuvidCookies()
        val safePage = page.coerceAtLeast(1)
        val safePs = pageSize.coerceIn(1, 50)
        val params = LinkedHashMap<String, String>().apply {
            put("mid", mid.toString())
            put("ps", safePs.toString())
            put("tid", "0")
            put("pn", safePage.toString())
            put("keyword", "")
            put("order", "pubdate")
            put("platform", "web")
            put("web_location", "1550101")
            put("order_avoided", "true")
        }
        val primary = executeGet(
            url = buildWbiUrl("https://api.bilibili.com/x/space/wbi/arc/search", params),
            referer = "https://space.bilibili.com/$mid/video",
            onHttpError = { UserVideosPageResult(ok = false, errorMessage = "投稿列表加载失败 (HTTP $it)") },
            onException = { UserVideosPageResult(ok = false, errorMessage = "投稿列表加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseUserVideosResponse(it, safePage, safePs) }
        )
        if (primary.ok) return primary

        val fallbackUrl = "https://api.bilibili.com/x/space/arc/list".toHttpUrl().newBuilder()
            .addQueryParameter("mid", mid.toString())
            .addQueryParameter("pn", safePage.toString())
            .addQueryParameter("ps", safePs.toString())
            .build()
            .toString()
        val fallback = executeGet(
            url = fallbackUrl,
            referer = "https://space.bilibili.com/$mid/video",
            onHttpError = { UserVideosPageResult(ok = false, errorMessage = primary.errorMessage.ifEmpty { "投稿列表加载失败 (HTTP $it)" }) },
            onException = { UserVideosPageResult(ok = false, errorMessage = primary.errorMessage.ifEmpty { "投稿列表加载失败: ${it.message ?: "网络异常"}" }) },
            onSuccess = { BiliExtParsers.parseUserVideosLegacyResponse(it, safePage, safePs) }
        )
        return if (fallback.ok) fallback else primary
    }

    /**
     * Fetches a user's space dynamics via `x/polymer/web-dynamic/v1/feed/space`.
     */
    suspend fun fetchUserSpaceDynamics(
        mid: Long,
        offset: String = ""
    ): SpaceDynamicPageResult {
        if (mid <= 0L) return SpaceDynamicPageResult(ok = false, errorMessage = "无效的用户 UID")
        val params = LinkedHashMap<String, String>().apply {
            put("host_mid", mid.toString())
            if (offset.isNotEmpty()) put("offset", offset)
            put("timezone_offset", "-480")
            put("features", "itemOpusStyle")
        }
        return executeGet(
            url = buildWbiUrl("https://api.bilibili.com/x/polymer/web-dynamic/v1/feed/space", params),
            referer = "https://space.bilibili.com/$mid/dynamic",
            onHttpError = { SpaceDynamicPageResult(ok = false, errorMessage = "动态加载失败 (HTTP $it)") },
            onException = { SpaceDynamicPageResult(ok = false, errorMessage = "动态加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseSpaceDynamicsResponse(it) }
        )
    }

    /**
     * Fetches a user's UGC collections (合集) and series (系列) via
     * `x/polymer/web-space/seasons_series_list`.
     */
    suspend fun fetchUserSeasonsAndSeries(
        mid: Long,
        page: Int = 1,
        pageSize: Int = 20
    ): CollectionsPageResult {
        if (mid <= 0L) return CollectionsPageResult(ok = false, errorMessage = "无效的用户 UID")
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 20)
        val url = "https://api.bilibili.com/x/polymer/web-space/seasons_series_list".toHttpUrl().newBuilder()
            .addQueryParameter("mid", mid.toString())
            .addQueryParameter("page_num", safePage.toString())
            .addQueryParameter("page_size", safeSize.toString())
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$mid/channel/collectiondetail",
            onHttpError = { CollectionsPageResult(ok = false, errorMessage = "合集与系列加载失败 (HTTP $it)") },
            onException = { CollectionsPageResult(ok = false, errorMessage = "合集与系列加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseSeasonsSeriesResponse(it, safePage, safeSize) }
        )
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
    ): CollectionVideosPageResult {
        if (mid <= 0L || collectionId <= 0L) {
            return CollectionVideosPageResult(ok = false, errorMessage = "无效的合集参数")
        }
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(1, 30)
        val url = if (isSeason) {
            "https://api.bilibili.com/x/polymer/web-space/seasons_archives_list".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .addQueryParameter("season_id", collectionId.toString())
                .addQueryParameter("sort_reverse", "false")
                .addQueryParameter("page_num", safePage.toString())
                .addQueryParameter("page_size", safeSize.toString())
                .build()
        } else {
            "https://api.bilibili.com/x/series/archives".toHttpUrl().newBuilder()
                .addQueryParameter("mid", mid.toString())
                .addQueryParameter("series_id", collectionId.toString())
                .addQueryParameter("only_normal", "true")
                .addQueryParameter("sort", "desc")
                .addQueryParameter("pn", safePage.toString())
                .addQueryParameter("ps", safeSize.toString())
                .build()
        }.toString()
        return executeGet(
            url = url,
            referer = "https://space.bilibili.com/$mid",
            onHttpError = { CollectionVideosPageResult(ok = false, errorMessage = "合集视频加载失败 (HTTP $it)") },
            onException = { CollectionVideosPageResult(ok = false, errorMessage = "合集视频加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseCollectionVideosResponse(it, safePage, safeSize) }
        )
    }

    /**
     * Fetches personalized live recommendations via WBI-signed
     * `xlive/web-interface/v1/webMain/getMoreRecList` (with `webMain/getList` fallback),
     * matching Bilibili's personalized live recommendation feed rather than global top-online dump.
     */
    suspend fun fetchLiveUserRecommend(
        page: Int = 1,
        pageSize: Int = 12
    ): LiveRoomPageResult {
        val safePage = page.coerceAtLeast(1)
        val params = LinkedHashMap<String, String>().apply {
            put("platform", "web")
            put("page", safePage.toString())
            put("web_location", "444.7")
        }
        val primary = executeGet(
            url = buildWbiUrl("https://api.live.bilibili.com/xlive/web-interface/v1/webMain/getMoreRecList", params),
            referer = "https://live.bilibili.com/",
            onHttpError = { LiveRoomPageResult(ok = false, errorMessage = "推荐直播加载失败 (HTTP $it)") },
            onException = { LiveRoomPageResult(ok = false, errorMessage = "推荐直播加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseLiveRoomListResponse(it, pageSize) }
        )
        if (primary.ok && primary.entries.isNotEmpty()) {
            return primary
        }
        val fallbackParams = LinkedHashMap<String, String>().apply {
            put("platform", "web")
            put("web_location", "444.7")
        }
        return executeGet(
            url = buildWbiUrl("https://api.live.bilibili.com/xlive/web-interface/v1/webMain/getList", fallbackParams),
            referer = "https://live.bilibili.com/",
            onHttpError = { LiveRoomPageResult(ok = false, errorMessage = "推荐直播加载失败 (HTTP $it)") },
            onException = { LiveRoomPageResult(ok = false, errorMessage = "推荐直播加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseLiveRoomListResponse(it, pageSize) }
        )
    }

    /**
     * Fetches the live parent area list dynamically from Bilibili's official
     * `xlive/web-interface/v1/index/getWebAreaList?source_id=2` endpoint.
     */
    suspend fun fetchLiveWebAreaList(): List<LiveParentArea> = executeGet(
        url = "https://api.live.bilibili.com/xlive/web-interface/v1/index/getWebAreaList?source_id=2",
        referer = "https://live.bilibili.com/",
        onHttpError = { emptyList() },
        onException = { emptyList() },
        onSuccess = { BiliExtParsers.parseLiveWebAreaListResponse(it) }
    )

    /**
     * Fetches the real-time viewer count for a live room via `getOnlineGoldRank` (`onlineNum`),
     * resolving the streamer UID from `room/v1/Room/get_info` when omitted and falling back to
     * `get_info.online` if `onlineNum` is unavailable.
     */
    suspend fun fetchLiveOnlineCount(roomId: Long, streamerUid: Long = 0L): Long {
        if (roomId <= 0L) return 0L
        var uid = streamerUid
        var fallbackOnline = 0L
        if (uid <= 0L) {
            val info = executeGet(
                url = "https://api.live.bilibili.com/room/v1/Room/get_info?room_id=$roomId",
                referer = "https://live.bilibili.com/$roomId",
                onHttpError = { 0L to 0L },
                onException = { 0L to 0L },
                onSuccess = { BiliExtParsers.parseLiveRoomBasicInfo(it) }
            )
            uid = info.first
            fallbackOnline = info.second
        }
        if (uid > 0L) {
            val url = "https://api.live.bilibili.com/xlive/general-interface/v1/rank/getOnlineGoldRank".toHttpUrl()
                .newBuilder()
                .addQueryParameter("ruid", uid.toString())
                .addQueryParameter("roomId", roomId.toString())
                .addQueryParameter("page", "1")
                .addQueryParameter("pageSize", "1")
                .build()
                .toString()
            val onlineNum = executeGet(
                url = url,
                referer = "https://live.bilibili.com/$roomId",
                onHttpError = { 0L },
                onException = { 0L },
                onSuccess = { BiliExtParsers.parseLiveOnlineGoldRankCount(it) }
            )
            if (onlineNum > 0L) return onlineNum
        }
        if (fallbackOnline > 0L) return fallbackOnline
        return executeGet(
            url = "https://api.live.bilibili.com/room/v1/Room/get_info?room_id=$roomId",
            referer = "https://live.bilibili.com/$roomId",
            onHttpError = { 0L },
            onException = { 0L },
            onSuccess = { BiliExtParsers.parseLiveRoomBasicInfo(it).second }
        )
    }

    /**
     * Fetches live rooms for a parent/sub area via WBI-signed `xlive/web-interface/v1/second/getList`,
     * falling back transparently to `room/v3/area/getRoomList` if risk-controlled or unavailable.
     */
    suspend fun fetchLiveAreaRooms(
        parentAreaId: Long,
        areaId: Long = 0L,
        page: Int = 1,
        pageSize: Int = 24
    ): LiveRoomPageResult {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(10, 30)
        val params = LinkedHashMap<String, String>().apply {
            put("platform", "web")
            put("parent_area_id", parentAreaId.toString())
            put("area_id", areaId.toString())
            put("page", safePage.toString())
            put("sort_type", "online")
            put("web_location", "444.8")
        }
        val primary = executeGet(
            url = buildWbiUrl("https://api.live.bilibili.com/xlive/web-interface/v1/second/getList", params),
            referer = "https://live.bilibili.com/p/eden/area-tags?parentAreaId=$parentAreaId&areaId=$areaId",
            onHttpError = { LiveRoomPageResult(ok = false, errorMessage = "直播分区加载失败 (HTTP $it)") },
            onException = { LiveRoomPageResult(ok = false, errorMessage = "直播分区加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseLiveRoomListResponse(it, safeSize) }
        )
        val primaryHasActiveRooms = primary.entries.any {
            it.online > 0L || (it.watchedText.isNotEmpty() && it.watchedText != "0")
        }
        if (primary.ok && primaryHasActiveRooms) {
            return primary
        }
        val fallbackUrl = "https://api.live.bilibili.com/room/v3/area/getRoomList".toHttpUrl().newBuilder()
            .addQueryParameter("platform", "web")
            .addQueryParameter("parent_area_id", parentAreaId.toString())
            .addQueryParameter("area_id", areaId.toString())
            .addQueryParameter("page", safePage.toString())
            .addQueryParameter("page_size", safeSize.toString())
            .addQueryParameter("sort_type", "online")
            .build()
            .toString()
        return executeGet(
            url = fallbackUrl,
            referer = "https://live.bilibili.com/",
            onHttpError = { LiveRoomPageResult(ok = false, errorMessage = "直播分区加载失败 (HTTP $it)") },
            onException = { LiveRoomPageResult(ok = false, errorMessage = "直播分区加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseLiveRoomListResponse(it, safeSize) }
        )
    }

    /**
     * Fetches currently live streamers followed by the signed-in user via
     * `xlive/web-ucenter/user/following`.
     */
    suspend fun fetchFollowingLiveRooms(
        page: Int = 1,
        pageSize: Int = 24
    ): LiveRoomPageResult {
        val safePage = page.coerceAtLeast(1)
        val safeSize = pageSize.coerceIn(10, 29)
        val url = "https://api.live.bilibili.com/xlive/web-ucenter/user/following".toHttpUrl().newBuilder()
            .addQueryParameter("page", safePage.toString())
            .addQueryParameter("page_size", safeSize.toString())
            .addQueryParameter("ignoreRecord", "1")
            .addQueryParameter("hit_ab", "true")
            .build()
            .toString()
        return executeGet(
            url = url,
            referer = "https://live.bilibili.com/",
            onHttpError = { LiveRoomPageResult(ok = false, errorMessage = "关注直播加载失败 (HTTP $it)") },
            onException = { LiveRoomPageResult(ok = false, errorMessage = "关注直播加载失败: ${it.message ?: "网络异常"}") },
            onSuccess = { BiliExtParsers.parseFollowingLiveResponse(it, safePage) }
        )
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
                    BiliExtParsers.parseCsrfOpResponse(resp.body?.string().orEmpty())
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ApiOpResult(false, "操作失败: ${e.message ?: "网络异常"}")
            }
        }
}
