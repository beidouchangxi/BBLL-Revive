package tv.bbll.revive.network

import com.google.gson.JsonObject
import com.google.gson.JsonParser
import tv.bbll.revive.network.GsonExt.optArr
import tv.bbll.revive.network.GsonExt.optBool
import tv.bbll.revive.network.GsonExt.optDouble
import tv.bbll.revive.network.GsonExt.optInt
import tv.bbll.revive.network.GsonExt.optLong
import tv.bbll.revive.network.GsonExt.optObj
import tv.bbll.revive.network.GsonExt.optStr
import tv.bbll.revive.util.ImageUrlUtils

/**
 * Pure-JVM, reflection-free Gson parsers for all [BiliExtApi] endpoints.
 * Keeping response parsing decoupled from OkHttp makes every parser directly unit-testable on JVM.
 */
internal object BiliExtParsers {

    fun parseBuvidFingerResponse(body: String): Pair<String, String> {
        if (body.isBlank()) return "" to ""
        return runCatching {
            val data = JsonParser.parseString(body).asJsonObject.optObj("data") ?: return "" to ""
            data.optStr("b_3") to data.optStr("b_4")
        }.getOrDefault("" to "")
    }

    fun parseSearchSuggestionsResponse(body: String): List<String> {
        if (body.isBlank()) return emptyList()
        return runCatching {
            val tagArr = JsonParser.parseString(body).asJsonObject
                .optObj("result")?.optArr("tag") ?: return emptyList()
            buildList {
                for (el in tagArr) {
                    val value = el.takeIf { it.isJsonObject }?.asJsonObject?.optStr("value")?.trim().orEmpty()
                    if (value.isNotEmpty()) add(value)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun parseLiveHistoryDanmakuResponse(body: String): List<BiliExtApi.LiveHistoryDm> {
        if (body.isBlank()) return emptyList()
        return runCatching {
            val roomArr = JsonParser.parseString(body).asJsonObject
                .optObj("data")?.optArr("room") ?: return emptyList()
            buildList {
                for (el in roomArr) {
                    val item = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val text = item.optStr("text").trim()
                    if (text.isEmpty()) continue
                    add(
                        BiliExtApi.LiveHistoryDm(
                            uid = item.optStr("uid"),
                            timeline = item.optStr("timeline"),
                            text = text
                        )
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    fun parseCsrfOpResponse(body: String): BiliExtApi.ApiOpResult {
        if (body.isBlank()) return BiliExtApi.ApiOpResult(false, "响应为空")
        return runCatching {
            val json = JsonParser.parseString(body).asJsonObject
            val code = json.optInt("code", -1)
            if (code == 0) {
                BiliExtApi.ApiOpResult(true, "ok")
            } else {
                BiliExtApi.ApiOpResult(false, json.optStr("message", "操作失败 ($code)").ifBlank { "操作失败 ($code)" })
            }
        }.getOrElse { e ->
            BiliExtApi.ApiOpResult(false, "操作失败: ${e.message ?: "格式异常"}")
        }
    }

    fun parseCommentsResponse(body: String, page: Int): BiliExtApi.CommentPageResult {
        if (body.isBlank()) return BiliExtApi.CommentPageResult(ok = false, errorMessage = "评论响应为空")
        return try {
            val json = JsonParser.parseString(body).asJsonObject
            val code = json.optInt("code", 0)
            if (code != 0) {
                return BiliExtApi.CommentPageResult(
                    ok = false,
                    errorMessage = json.optStr("message", "评论加载受限 ($code)").ifBlank { "评论加载受限 ($code)" }
                )
            }
            val data = json.optObj("data")
            val replies = data?.optArr("replies")
            val upperObj = data?.optObj("upper")
            val upperMid = upperObj?.optLong("mid", 0L) ?: 0L
            val upperTop = upperObj?.optObj("top")
            val totalCount = data?.optObj("page")?.optInt("count", 0) ?: 0
            val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)

            val parsed = mutableListOf<BiliExtApi.CommentEntry>()
            if (page == 1 && upperTop != null) {
                parseReplyObj(upperTop, pinned = true, upperMid = upperMid)?.let { parsed.add(it) }
            }
            if (replies != null) {
                for (el in replies) {
                    val r = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    parseReplyObj(r, pinned = false, upperMid = upperMid)?.let { parsed.add(it) }
                }
            }
            BiliExtApi.CommentPageResult(
                ok = true,
                totalCount = totalCount,
                totalPages = totalPages,
                entries = parsed
            )
        } catch (e: Exception) {
            BiliExtApi.CommentPageResult(ok = false, errorMessage = "评论解析失败: ${e.message ?: "格式异常"}")
        }
    }

    fun parseCommentThreadResponse(
        body: String,
        rootComment: BiliExtApi.CommentEntry,
        page: Int
    ): BiliExtApi.CommentPageResult {
        if (body.isBlank()) return BiliExtApi.CommentPageResult(ok = false, errorMessage = "楼中楼响应为空")
        return try {
            val data = JsonParser.parseString(body).asJsonObject.optObj("data")
            val replies = data?.optArr("replies")
            val upperMid = data?.optObj("upper")?.optLong("mid", 0L) ?: 0L
            val totalCount = data?.optObj("page")?.optInt("count", 0) ?: 0
            val totalPages = ((totalCount + 19) / 20).coerceAtLeast(1)

            val parsed = mutableListOf<BiliExtApi.CommentEntry>()
            if (page == 1) {
                val rootIsUpper = rootComment.isUpper || (upperMid > 0L && rootComment.mid == upperMid)
                val rootLocation = rootComment.location.ifBlank {
                    normalizeReplyLocation(
                        data?.optObj("root")?.optObj("reply_control")?.optStr("location").orEmpty()
                    )
                }
                parsed.add(
                    rootComment.copy(
                        subReplies = emptyList(),
                        subReplyCount = 0,
                        isUpper = rootIsUpper,
                        location = rootLocation
                    )
                )
            }
            if (replies != null) {
                for (el in replies) {
                    val r = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    parseReplyObj(r, pinned = false, upperMid = upperMid)?.let { parsed.add(it) }
                }
            }
            BiliExtApi.CommentPageResult(
                ok = true,
                totalCount = totalCount,
                totalPages = totalPages,
                entries = parsed
            )
        } catch (e: Exception) {
            BiliExtApi.CommentPageResult(ok = false, errorMessage = "楼中楼解析失败: ${e.message ?: "格式异常"}")
        }
    }

    fun parseSubtitleListUrl(body: String): String {
        if (body.isBlank()) return ""
        return runCatching {
            val list = JsonParser.parseString(body).asJsonObject
                .optObj("data")?.optObj("subtitle")?.optArr("subtitles") ?: return ""
            var chosen = ""
            for (el in list) {
                val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val raw = obj.optStr("subtitle_url").trim()
                if (raw.isEmpty()) continue
                val lan = obj.optStr("lan")
                if (chosen.isEmpty() || lan.startsWith("zh")) {
                    chosen = ImageUrlUtils.normalizeHttps(raw)
                    if (lan.startsWith("zh")) break
                }
            }
            chosen
        }.getOrDefault("")
    }

    fun parseSubtitleCues(body: String): List<BiliExtApi.SubtitleCue> {
        if (body.isBlank()) return emptyList()
        return runCatching {
            val arr = JsonParser.parseString(body).asJsonObject.optArr("body") ?: return emptyList()
            buildList {
                for (el in arr) {
                    val cue = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val content = cue.optStr("content").trim()
                    if (content.isEmpty()) continue
                    val fromMs = (cue.optDouble("from", 0.0) * 1000.0).toLong()
                    val toMs = (cue.optDouble("to", 0.0) * 1000.0).toLong()
                    if (toMs > fromMs) {
                        add(BiliExtApi.SubtitleCue(fromMs, toMs, content))
                    }
                }
            }.sortedBy { it.fromMs }
        }.getOrDefault(emptyList())
    }

    private fun parseReplyObj(r: JsonObject, pinned: Boolean, upperMid: Long = 0L): BiliExtApi.CommentEntry? {
        val member = r.optObj("member")
        val content = r.optObj("content")
        val msg = content?.optStr("message").orEmpty()
        if (msg.isEmpty()) return null
        val pics = mutableListOf<String>()
        val picArr = content?.optArr("pictures")
        if (picArr != null) {
            for (k in 0 until picArr.size().coerceAtMost(3)) {
                val src = picArr.get(k)?.takeIf { it.isJsonObject }?.asJsonObject?.optStr("img_src").orEmpty()
                if (src.isNotEmpty()) pics.add(src)
            }
        }
        val subs = mutableListOf<Pair<String, String>>()
        val subArr = r.optArr("replies")
        if (subArr != null) {
            for (k in 0 until subArr.size().coerceAtMost(2)) {
                val sr = subArr.get(k)?.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                val sName = sr.optObj("member")?.optStr("uname").orEmpty()
                val sMsg = sr.optObj("content")?.optStr("message").orEmpty()
                if (sName.isNotEmpty() && sMsg.isNotEmpty()) {
                    subs.add(sName to sMsg)
                }
            }
        }
        val mid = r.optLong("mid", 0L).takeIf { it > 0L }
            ?: member?.optStr("mid").orEmpty().toLongOrNull()
            ?: 0L
        val location = normalizeReplyLocation(r.optObj("reply_control")?.optStr("location").orEmpty())
        return BiliExtApi.CommentEntry(
            rpid = r.optLong("rpid", 0L),
            author = member?.optStr("uname", "匿名用户").orEmpty().ifEmpty { "匿名用户" },
            avatar = member?.optStr("avatar").orEmpty(),
            level = member?.optObj("level_info")?.optInt("current_level", 0) ?: 0,
            isTop = pinned,
            ctime = r.optLong("ctime", 0L),
            likes = r.optInt("like", 0),
            isLiked = r.optInt("action", 0) == 1,
            message = msg,
            pictures = pics,
            subReplies = subs,
            subReplyCount = r.optInt("rcount", subs.size),
            mid = mid,
            isUpper = upperMid > 0L && mid == upperMid,
            location = location
        )
    }

    internal fun normalizeReplyLocation(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        return trimmed
            .removePrefix("IP属地：")
            .removePrefix("IP属地:")
            .trim()
    }

    internal fun parseFollowersResponse(
        body: String,
        page: Int,
        pageSize: Int
    ): BiliExtApi.FollowersPageResult {
        if (body.isBlank()) {
            return BiliExtApi.FollowersPageResult(ok = false, errorMessage = "粉丝列表响应为空")
        }
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 0) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?.takeIf { it.isNotBlank() } ?: "粉丝列表加载受限 ($code)"
                return BiliExtApi.FollowersPageResult(ok = false, errorMessage = msg)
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
                            BiliExtApi.FollowerEntry(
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
            BiliExtApi.FollowersPageResult(
                ok = true,
                total = total,
                hasMore = hasMore,
                entries = entries
            )
        } catch (e: Exception) {
            BiliExtApi.FollowersPageResult(ok = false, errorMessage = "粉丝列表解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseUserCardLevel(body: String): Int =
        parseUserCard(body, 0L)?.level ?: -1

    internal fun parseUserCard(body: String, fallbackMid: Long): BiliExtApi.UserCardInfo? {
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
            BiliExtApi.UserCardInfo(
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

    internal fun parseSpaceDynamicsResponse(body: String): BiliExtApi.SpaceDynamicPageResult {
        if (body.isBlank()) {
            return BiliExtApi.SpaceDynamicPageResult(ok = false, errorMessage = "动态响应为空")
        }
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 0) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?.takeIf { it.isNotBlank() } ?: "动态加载受限 ($code)"
                return BiliExtApi.SpaceDynamicPageResult(ok = false, errorMessage = msg)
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
                                BiliExtApi.SpaceDynamicVideo(bvid, aid, title, cover, dur, play, dm)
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
                        var origVideo: BiliExtApi.SpaceDynamicVideo? = null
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
                                    origVideo = BiliExtApi.SpaceDynamicVideo(oBvid, oAid, oTitle, oCover, oDur, oPlay, oDm)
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
                            BiliExtApi.SpaceDynamicEntry(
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
            BiliExtApi.SpaceDynamicPageResult(
                ok = true,
                hasMore = hasMore && nextOffset.isNotEmpty(),
                nextOffset = nextOffset,
                entries = entries
            )
        } catch (e: Exception) {
            BiliExtApi.SpaceDynamicPageResult(ok = false, errorMessage = "动态解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseSeasonsSeriesResponse(
        body: String,
        page: Int,
        pageSize: Int
    ): BiliExtApi.CollectionsPageResult {
        if (body.isBlank()) {
            return BiliExtApi.CollectionsPageResult(ok = false, errorMessage = "合集列表响应为空")
        }
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 0) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?.takeIf { it.isNotBlank() } ?: "合集加载失败 ($code)"
                return BiliExtApi.CollectionsPageResult(ok = false, errorMessage = msg)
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
                            BiliExtApi.CollectionEntry(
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
                            BiliExtApi.CollectionEntry(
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
            BiliExtApi.CollectionsPageResult(ok = true, hasMore = hasMore, entries = entries)
        } catch (e: Exception) {
            BiliExtApi.CollectionsPageResult(ok = false, errorMessage = "合集解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseCollectionVideosResponse(
        body: String,
        page: Int,
        pageSize: Int
    ): BiliExtApi.CollectionVideosPageResult {
        if (body.isBlank()) {
            return BiliExtApi.CollectionVideosPageResult(ok = false, errorMessage = "合集视频响应为空")
        }
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 0) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?.takeIf { it.isNotBlank() } ?: "合集视频加载失败 ($code)"
                return BiliExtApi.CollectionVideosPageResult(ok = false, errorMessage = msg)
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
                        add(BiliExtApi.CollectionVideoEntry(bvid, aid, title, cover, dur, view, pubDate))
                    }
                }
            }
            val hasMore = entries.isNotEmpty() && (page * pageSize < total || (total == 0 && entries.size >= pageSize))
            BiliExtApi.CollectionVideosPageResult(ok = true, total = total, hasMore = hasMore, entries = entries)
        } catch (e: Exception) {
            BiliExtApi.CollectionVideosPageResult(ok = false, errorMessage = "合集视频解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseUserVideosResponse(
        body: String,
        page: Int,
        pageSize: Int
    ): BiliExtApi.UserVideosPageResult {
        if (body.isBlank()) {
            return BiliExtApi.UserVideosPageResult(ok = false, errorMessage = "投稿列表响应为空")
        }
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 0) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?.takeIf { it.isNotBlank() } ?: "投稿列表加载受限 ($code)"
                return BiliExtApi.UserVideosPageResult(ok = false, errorMessage = msg)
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
                        add(BiliExtApi.UserVideoEntry(bvid, aid, title, cover, author, play, dm, length, created))
                    }
                }
            }
            val hasMore = entries.isNotEmpty() && (page * pageSize < total || (total == 0 && entries.size >= pageSize))
            BiliExtApi.UserVideosPageResult(ok = true, total = total, hasMore = hasMore, entries = entries)
        } catch (e: Exception) {
            BiliExtApi.UserVideosPageResult(ok = false, errorMessage = "投稿列表解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseUserVideosLegacyResponse(
        body: String,
        page: Int,
        pageSize: Int
    ): BiliExtApi.UserVideosPageResult {
        if (body.isBlank()) {
            return BiliExtApi.UserVideosPageResult(ok = false, errorMessage = "投稿列表响应为空")
        }
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.get("code")?.takeIf { !it.isJsonNull }?.asInt ?: -1
            if (code != 0) {
                val msg = root.get("message")?.takeIf { !it.isJsonNull }?.asString
                    ?.takeIf { it.isNotBlank() } ?: "投稿列表加载受限 ($code)"
                return BiliExtApi.UserVideosPageResult(ok = false, errorMessage = msg)
            }
            val data = root.getAsJsonObject("data")
            val total = data?.getAsJsonObject("page")?.get("count")?.takeIf { !it.isJsonNull }?.asInt ?: 0
            val archives = data?.get("archives")?.takeIf { it.isJsonArray }?.asJsonArray
            val entries = buildList {
                if (archives != null) {
                    for (el in archives) {
                        val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val bvid = obj.optStr("bvid")
                        val aid = obj.optLong("aid")
                        if (bvid.isEmpty() && aid <= 0L) continue
                        val title = obj.optStr("title")
                        val cover = obj.optStr("pic")
                        val author = obj.optObj("author")?.optStr("name").orEmpty()
                        val stat = obj.optObj("stat")
                        val play = stat?.optLong("view") ?: 0L
                        val dm = stat?.optLong("danmaku") ?: 0L
                        val durationSec = obj.optLong("duration")
                        val length = if (durationSec > 0L) tv.bbll.revive.util.FormatUtils.formatDuration(durationSec) else ""
                        val created = obj.optLong("pubdate")
                        add(BiliExtApi.UserVideoEntry(bvid, aid, title, cover, author, play, dm, length, created))
                    }
                }
            }
            val hasMore = entries.isNotEmpty() && (page * pageSize < total || (total == 0 && entries.size >= pageSize))
            BiliExtApi.UserVideosPageResult(ok = true, total = total, hasMore = hasMore, entries = entries)
        } catch (e: Exception) {
            BiliExtApi.UserVideosPageResult(ok = false, errorMessage = "投稿列表解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseDynamicVideoFeedUpsResponse(body: String): BiliExtApi.DynamicVideoFeedUpsResult {
        if (body.isBlank()) return BiliExtApi.DynamicVideoFeedUpsResult(ok = false)
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            if (root.optInt("code", -1) != 0) {
                return BiliExtApi.DynamicVideoFeedUpsResult(ok = false)
            }
            val data = root.optObj("data") ?: return BiliExtApi.DynamicVideoFeedUpsResult(ok = false)
            val hasMore = data.optBool("has_more", false)
            val offset = data.optLong("offset", 0L)
            val items = data.optArr("items")
            val entries = buildList {
                if (items != null) {
                    for (el in items) {
                        val item = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val owner = item.optObj("owner") ?: continue
                        val mid = owner.optLong("mid", 0L)
                        val uname = owner.optStr("name").trim()
                        if (mid <= 0L || uname.isEmpty()) continue
                        val face = ImageUrlUtils.normalizeHttps(owner.optStr("face"))
                        val pubDate = item.optLong("pubdate", 0L)
                        val pubTime = if (pubDate > 0L) pubDate else item.optLong("pub_time", 0L)
                        add(BiliExtApi.RecentDynamicUpEntry(mid, uname, face, pubTime))
                    }
                }
            }
            BiliExtApi.DynamicVideoFeedUpsResult(
                ok = true,
                hasMore = hasMore,
                offset = offset,
                entries = entries
            )
        } catch (_: Exception) {
            BiliExtApi.DynamicVideoFeedUpsResult(ok = false)
        }
    }

    internal fun parseLiveWebAreaListResponse(body: String): List<BiliExtApi.LiveParentArea> {
        if (body.isBlank()) return emptyList()
        return runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            if (root.optInt("code", -1) != 0) return emptyList()
            val dataArr = root.optObj("data")?.optArr("data") ?: return emptyList()
            buildList {
                for (el in dataArr) {
                    val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                    val id = obj.optLong("id", 0L)
                    val name = obj.optStr("name").trim()
                    if (id <= 0L || name.isEmpty()) continue
                    val subArr = obj.optArr("list")
                    val subs = buildList {
                        if (subArr != null) {
                            for (subEl in subArr) {
                                val subObj = subEl.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                                val subId = subObj.optLong("id", 0L)
                                    .takeIf { it > 0L }
                                    ?: subObj.optStr("id").trim().toLongOrNull()
                                    ?: 0L
                                val subName = subObj.optStr("name").trim()
                                if (subId > 0L && subName.isNotEmpty()) {
                                    add(
                                        BiliExtApi.LiveSubArea(
                                            id = subId,
                                            name = subName,
                                            isHot = subObj.optInt("hot_status", 0) == 1
                                        )
                                    )
                                }
                            }
                        }
                    }
                    add(BiliExtApi.LiveParentArea(id = id, name = name, subAreas = subs))
                }
            }
        }.getOrDefault(emptyList())
    }

    internal fun parseLiveRoomListResponse(body: String, pageSize: Int = 20): BiliExtApi.LiveRoomPageResult {
        if (body.isBlank()) return BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = "直播响应为空")
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.optInt("code", -1)
            if (code != 0) {
                val msg = root.optStr("message").ifBlank { "直播加载失败 ($code)" }
                return BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = msg)
            }
            val data = root.optObj("data") ?: return BiliExtApi.LiveRoomPageResult(ok = true, hasMore = false)
            val arr = data.optArr("list") ?: data.optArr("recommend_room_list")
            val entries = buildList {
                if (arr != null) {
                    for (el in arr) {
                        val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val roomId = obj.optLong("roomid", 0L)
                        if (roomId <= 0L) continue
                        val cover = firstNonBlank(
                            obj.optStr("cover"),
                            obj.optStr("user_cover"),
                            obj.optStr("system_cover"),
                            obj.optStr("keyframe")
                        )
                        val areaName = firstNonBlank(
                            obj.optStr("area_name"),
                            obj.optStr("area_v2_name"),
                            obj.optStr("parent_name")
                        )
                        val watched = obj.optObj("watched_show")?.optStr("text_small").orEmpty().trim()
                        add(
                            BiliExtApi.LiveRoomEntry(
                                roomId = roomId,
                                uid = obj.optLong("uid", 0L),
                                uname = obj.optStr("uname").trim(),
                                title = obj.optStr("title").trim(),
                                cover = ImageUrlUtils.normalizeHttps(cover),
                                areaName = areaName,
                                online = obj.optLong("online", 0L),
                                watchedText = watched
                            )
                        )
                    }
                }
            }
            val hasMoreInt = data.optInt("has_more", -1)
            val hasMore = when {
                entries.isEmpty() -> false
                hasMoreInt >= 0 -> hasMoreInt == 1
                else -> entries.size >= (pageSize / 2).coerceAtLeast(1)
            }
            BiliExtApi.LiveRoomPageResult(ok = true, hasMore = hasMore, entries = entries)
        } catch (e: Exception) {
            BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = "直播数据解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseFollowingLiveResponse(body: String, page: Int): BiliExtApi.LiveRoomPageResult {
        if (body.isBlank()) return BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = "关注直播响应为空")
        return try {
            val root = JsonParser.parseString(body).asJsonObject
            val code = root.optInt("code", -1)
            if (code == -101) {
                return BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = "请先登录后查看关注的直播")
            }
            if (code != 0) {
                val msg = root.optStr("message").ifBlank { "关注直播加载失败 ($code)" }
                return BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = msg)
            }
            val data = root.optObj("data") ?: return BiliExtApi.LiveRoomPageResult(ok = true, hasMore = false)
            val totalPage = data.optInt("totalPage", 1)
            val arr = data.optArr("list")
            var sawOffline = false
            val entries = buildList {
                if (arr != null) {
                    for (el in arr) {
                        val obj = el.takeIf { it.isJsonObject }?.asJsonObject ?: continue
                        val liveStatus = obj.optInt("live_status", 0)
                        if (liveStatus != 1) {
                            sawOffline = true
                            continue
                        }
                        val roomId = obj.optLong("roomid", 0L)
                        if (roomId <= 0L) continue
                        val cover = firstNonBlank(
                            obj.optStr("room_cover"),
                            obj.optStr("cover"),
                            obj.optStr("pic"),
                            obj.optStr("face")
                        )
                        val areaName = firstNonBlank(
                            obj.optStr("area_name_v2"),
                            obj.optStr("area_name")
                        )
                        val watched = firstNonBlank(
                            obj.optStr("text_small"),
                            obj.optObj("watched_show")?.optStr("text_small").orEmpty()
                        )
                        add(
                            BiliExtApi.LiveRoomEntry(
                                roomId = roomId,
                                uid = obj.optLong("uid", 0L),
                                uname = obj.optStr("uname").trim(),
                                title = obj.optStr("title").trim(),
                                cover = ImageUrlUtils.normalizeHttps(cover),
                                areaName = areaName,
                                online = obj.optLong("online", 0L),
                                watchedText = watched
                            )
                        )
                    }
                }
            }
            val hasMore = entries.isNotEmpty() && !sawOffline && page < totalPage
            BiliExtApi.LiveRoomPageResult(ok = true, hasMore = hasMore, entries = entries)
        } catch (e: Exception) {
            BiliExtApi.LiveRoomPageResult(ok = false, errorMessage = "关注直播解析失败: ${e.message ?: "格式异常"}")
        }
    }

    internal fun parseLiveRoomBasicInfo(body: String): Pair<Long, Long> {
        if (body.isBlank()) return 0L to 0L
        return runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            if (root.optInt("code", -1) != 0) return 0L to 0L
            val data = root.optObj("data") ?: return 0L to 0L
            data.optLong("uid", 0L) to data.optLong("online", 0L)
        }.getOrDefault(0L to 0L)
    }

    internal fun parseLiveOnlineGoldRankCount(body: String): Long {
        if (body.isBlank()) return 0L
        return runCatching {
            val root = JsonParser.parseString(body).asJsonObject
            if (root.optInt("code", -1) != 0) return 0L
            root.optObj("data")?.optLong("onlineNum", 0L) ?: 0L
        }.getOrDefault(0L)
    }

    private fun firstNonBlank(vararg values: String): String {
        for (v in values) {
            val trimmed = v.trim()
            if (trimmed.isNotEmpty()) return trimmed
        }
        return ""
    }
}
