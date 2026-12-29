package tv.bbll.revive.ui.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.DrawableCompat
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.model.common.CheckGiveCoinModel
import tv.bbll.revive.model.common.CollectionResultModel
import tv.bbll.revive.model.common.GiveCoinResultModel
import tv.bbll.revive.model.video.detail.VideoDetailModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.network.response.FavoriteFoldersWrapper
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.ui.view.exoplayer.MyPlayerControlView
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ThemePalette

/**
 * Self-contained controller for the player control bar's interactive metadata row:
 * - Like / Coin / Favorite / Share stat buttons + remote status sync (with generation guard)
 * - Original part filename indicator
 * - Clickable video Tag chips (jump to search)
 * - Rich-text `desc_v2` video description with clickable `@UP` mentions
 * - Share QR code dialog
 */
class PlayerMetadataController(
    private val contextProvider: () -> Context?,
    private val controllerProvider: () -> MyPlayerControlView,
    private val networkManager: NetworkManager,
    private val appState: AppState,
    private val appPrefs: AppPreferences,
    private val isHostAlive: () -> Boolean,
    private val onSearchTag: (String) -> Unit,
    private val onOpenMentionProfile: (mid: String, name: String) -> Unit
) {
    private var metadataGeneration = 0
    private var currentAid: Long = 0L
    private var currentBvid: String = ""
    private var currentLiked = false
    private var currentCoined = false
    private var currentCollected = false
    private var currentLikeCount = 0L
    private var currentCoinCount = 0L
    private var currentFavoriteCount = 0L
    private var currentShareCount = 0L

    fun bind(
        isLive: Boolean,
        detail: VideoDetailModel?,
        aid: Long,
        bvid: String,
        cid: Long,
        currentTitle: String
    ) {
        val ctrl = controllerProvider()
        val viewInfo = detail?.view
        if (isLive || viewInfo == null) {
            metadataGeneration++
            ctrl.viewStatsRow.visibility = View.GONE
            ctrl.textOrigFilename.visibility = View.GONE
            ctrl.textOrigFilename.setOnClickListener(null)
            ctrl.scrollVideoTags.visibility = View.GONE
            ctrl.viewVideoTags.removeAllViews()
            ctrl.textVideoDesc.visibility = View.GONE
            ctrl.updateTopMetadataFocusChain()
            return
        }

        val ctx = contextProvider() ?: return
        val dp = ctx.resources.displayMetrics.density
        val focusColor = ThemePalette.focusHighlightColor(ctx)
        val accentColor = ThemePalette.accentTextColor(ctx)

        val reqGeneration = ++metadataGeneration
        currentAid = aid
        currentBvid = bvid
        currentLiked = false
        currentCoined = false
        currentCollected = false
        viewInfo.stat?.let { st ->
            currentLikeCount = st.like
            currentCoinCount = st.coin
            currentFavoriteCount = st.favorite
            currentShareCount = st.share
        }

        val iconSize = (18f * dp).toInt()
        val iconPad = (6f * dp).toInt()
        fun applyStatIconAndText(btn: TextView, iconRes: Int, count: Long, active: Boolean) {
            val tint = if (active) accentColor else Color.parseColor("#E6FFFFFF")
            val rawDrawable = ContextCompat.getDrawable(ctx, iconRes)?.mutate()
            if (rawDrawable != null) {
                val wrapped = DrawableCompat.wrap(rawDrawable)
                DrawableCompat.setTint(wrapped, tint)
                wrapped.setBounds(0, 0, iconSize, iconSize)
                btn.setCompoundDrawablesRelative(wrapped, null, null, null)
                btn.compoundDrawablePadding = iconPad
            }
            btn.gravity = Gravity.CENTER_VERTICAL
            btn.text = FormatUtils.formatCount(count)
            btn.setTextColor(tint)
        }

        fun refreshStatButtons() {
            if (!isHostAlive()) return
            applyStatIconAndText(ctrl.buttonStatLike, R.drawable.icon_like, currentLikeCount, currentLiked)
            applyStatIconAndText(ctrl.buttonStatCoin, R.drawable.icon_coin, currentCoinCount, currentCoined)
            applyStatIconAndText(ctrl.buttonStatFavorite, R.drawable.icon_favorite, currentFavoriteCount, currentCollected)
            applyStatIconAndText(ctrl.buttonStatShare, R.drawable.icon_share, currentShareCount, false)
        }

        fun styleStatButton(btn: TextView, onClick: () -> Unit) {
            val normalBg = ColorDrawable(Color.TRANSPARENT)
            val focusBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 10f * dp
            }
            btn.background = if (btn.hasFocus()) focusBg else normalBg
            btn.setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) focusBg else normalBg
                if (hasFocus) ctrl.resetAutoHide()
            }
            btn.setOnClickListener {
                ctrl.resetAutoHide()
                onClick()
            }
        }

        val aidArg = aid.takeIf { it > 0L }
        val bvidArg = bvid.takeIf { it.isNotEmpty() }

        styleStatButton(ctrl.buttonStatLike) {
            if (!appState.isLogin) {
                Toast.makeText(ctx, "请先登录", Toast.LENGTH_SHORT).show()
                return@styleStatButton
            }
            val op = if (currentLiked) 2 else 1
            networkManager.like(aidArg, bvidArg, op, object : NetResultCallback<BaseResponse<Int>> {
                override fun onResponse(response: BaseResponse<Int>?) {
                    if (!isHostAlive() || reqGeneration != metadataGeneration) return
                    if (response?.code == 0) {
                        currentLiked = (op == 1)
                        currentLikeCount = (currentLikeCount + if (currentLiked) 1 else -1).coerceAtLeast(0L)
                        refreshStatButtons()
                        Toast.makeText(ctx, if (currentLiked) "已点赞" else "已取消点赞", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, response?.message ?: "点赞失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isHostAlive()) Toast.makeText(ctx, "点赞失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        styleStatButton(ctrl.buttonStatCoin) {
            if (!appState.isLogin) {
                Toast.makeText(ctx, "请先登录", Toast.LENGTH_SHORT).show()
                return@styleStatButton
            }
            val coinNum = appPrefs.defaultCoinCount
            networkManager.giveCoin(aidArg, bvidArg, coinNum, object : NetResultCallback<BaseResponse<GiveCoinResultModel>> {
                override fun onResponse(response: BaseResponse<GiveCoinResultModel>?) {
                    if (!isHostAlive() || reqGeneration != metadataGeneration) return
                    if (response?.code == 0) {
                        currentCoined = true
                        currentCoinCount += coinNum
                        refreshStatButtons()
                        Toast.makeText(ctx, "投币成功 (+$coinNum)", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, response?.message ?: "投币失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isHostAlive()) Toast.makeText(ctx, "投币失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        fun performFavoriteWithFolder(folderId: String) {
            if (currentAid <= 0L) return
            val add = !currentCollected
            networkManager.collection(currentAid, add, folderId, object : NetResultCallback<BaseResponse<CollectionResultModel>> {
                override fun onResponse(response: BaseResponse<CollectionResultModel>?) {
                    if (!isHostAlive() || reqGeneration != metadataGeneration) return
                    if (response?.code == 0) {
                        currentCollected = add
                        currentFavoriteCount = (currentFavoriteCount + if (add) 1 else -1).coerceAtLeast(0L)
                        refreshStatButtons()
                        Toast.makeText(ctx, if (add) "已收藏到默认收藏夹" else "已取消收藏", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(ctx, response?.message ?: "收藏失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isHostAlive()) Toast.makeText(ctx, "收藏失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        styleStatButton(ctrl.buttonStatFavorite) {
            if (!appState.isLogin) {
                Toast.makeText(ctx, "请先登录", Toast.LENGTH_SHORT).show()
                return@styleStatButton
            }
            val cachedFid = appState.defaultFavoriteId.takeIf { it > 0L }?.toString()
            if (!cachedFid.isNullOrEmpty()) {
                performFavoriteWithFolder(cachedFid)
            } else if (appState.userMid > 0L) {
                networkManager.getFavoriteFolders(appState.userMid, object : NetResultCallback<BaseResponse<FavoriteFoldersWrapper>> {
                    override fun onResponse(response: BaseResponse<FavoriteFoldersWrapper>?) {
                        if (!isHostAlive() || reqGeneration != metadataGeneration) return
                        val firstId = response?.data?.list?.firstOrNull()?.id ?: 0L
                        if (firstId > 0L) {
                            appState.defaultFavoriteId = firstId
                            performFavoriteWithFolder(firstId.toString())
                        } else {
                            Toast.makeText(ctx, "未找到默认收藏夹", Toast.LENGTH_SHORT).show()
                        }
                    }

                    override fun onFailure(th: Throwable?) {
                        if (isHostAlive()) Toast.makeText(ctx, "获取收藏夹失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                    }
                })
            }
        }

        styleStatButton(ctrl.buttonStatShare) {
            ctrl.resetAutoHide(60_000L)
            showShareQrDialog()
        }

        refreshStatButtons()

        if (appState.isLogin) {
            networkManager.hasLike(aidArg, bvidArg, object : NetResultCallback<BaseResponse<Int>> {
                override fun onResponse(response: BaseResponse<Int>?) {
                    if (!isHostAlive() || reqGeneration != metadataGeneration) return
                    currentLiked = (response?.data ?: 0) == 1
                    refreshStatButtons()
                }
                override fun onFailure(th: Throwable?) {}
            })
            networkManager.hasGiveCoin(aidArg, bvidArg, object : NetResultCallback<BaseResponse<CheckGiveCoinModel>> {
                override fun onResponse(response: BaseResponse<CheckGiveCoinModel>?) {
                    if (!isHostAlive() || reqGeneration != metadataGeneration) return
                    currentCoined = (response?.data?.multiply ?: 0) > 0
                    refreshStatButtons()
                }
                override fun onFailure(th: Throwable?) {}
            })
        }

        val origFileName = (viewInfo.pages
            ?.firstOrNull { it.cid == cid }?.part?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?: viewInfo.pages?.firstOrNull()?.part?.trim()?.takeIf { it.isNotEmpty() })
            ?.takeIf { it != currentTitle.trim() && it != viewInfo.title.orEmpty().trim() }
        if (!origFileName.isNullOrEmpty()) {
            ctrl.textOrigFilename.text = "|   原始名: $origFileName"
            val origNormalBg = ColorDrawable(Color.TRANSPARENT)
            val origFocusBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 10f * dp
            }
            ThemePalette.bindFocusBackground(ctrl.textOrigFilename, origNormalBg, origFocusBg) { hasFocus ->
                if (hasFocus) ctrl.resetAutoHide()
            }
            ctrl.textOrigFilename.setOnClickListener {
                ctrl.resetAutoHide(60_000L)
                TvDialogs.showScrollableText(
                    context = ctx,
                    title = "原始文件名",
                    body = origFileName,
                    hintText = "遥控器上下键滚动 · 确认/返回键关闭"
                )
            }
            ctrl.textOrigFilename.visibility = View.VISIBLE
        } else {
            ctrl.textOrigFilename.setOnClickListener(null)
            ctrl.textOrigFilename.onFocusChangeListener = null
            ctrl.textOrigFilename.visibility = View.GONE
        }
        ctrl.viewStatsRow.visibility = View.VISIBLE

        bindTagChips(ctx, ctrl, detail, dp, focusColor)
        bindDescription(ctx, ctrl, viewInfo.desc_v2, viewInfo.desc, dp, focusColor, accentColor)
        ctrl.updateTopMetadataFocusChain()
    }

    private fun bindTagChips(
        ctx: Context,
        ctrl: MyPlayerControlView,
        detail: VideoDetailModel,
        dp: Float,
        focusColor: Int
    ) {
        val tagNames = detail.tag.orEmpty()
            .mapNotNull { it.tag_name?.trim()?.trim('#')?.trim()?.takeIf { name -> name.isNotEmpty() } }
            .distinct()
        ctrl.viewVideoTags.removeAllViews()
        if (tagNames.isEmpty()) {
            ctrl.scrollVideoTags.visibility = View.GONE
            return
        }
        tagNames.forEach { tagName ->
            val normalBg = GradientDrawable().apply {
                setColor(Color.parseColor("#38FFFFFF"))
                cornerRadius = 14f * dp
                setStroke((1f * dp).toInt().coerceAtLeast(1), Color.parseColor("#44FFFFFF"))
            }
            val focusBg = GradientDrawable().apply {
                setColor(focusColor)
                cornerRadius = 14f * dp
            }
            val chip = TextView(ctx).apply {
                id = View.generateViewId()
                text = tagName
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.WHITE)
                isFocusable = true
                isClickable = true
                maxLines = 1
                background = normalBg
                setPadding((12f * dp).toInt(), (4f * dp).toInt(), (12f * dp).toInt(), (4f * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginEnd = (8f * dp).toInt()
                }
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = if (hasFocus) focusBg else normalBg
                    if (hasFocus) ctrl.resetAutoHide()
                }
                setOnClickListener {
                    ctrl.hide()
                    onSearchTag(tagName)
                }
            }
            ctrl.viewVideoTags.addView(chip)
        }
        ctrl.scrollVideoTags.visibility = View.VISIBLE
    }

    private fun bindDescription(
        ctx: Context,
        ctrl: MyPlayerControlView,
        descV2: List<tv.bbll.revive.model.video.DescV2Item>?,
        rawDesc: String?,
        dp: Float,
        focusColor: Int,
        accentColor: Int
    ) {
        val parsed = DescV2Parser.parse(descV2, rawDesc)
        if (!parsed.isDisplayable) {
            ctrl.textVideoDesc.visibility = View.GONE
            ctrl.textVideoDesc.setOnClickListener(null)
            return
        }
        val formattedFullDesc = DescV2Parser.buildSpannable(parsed, accentColor)
        ctrl.textVideoDesc.text = parsed.summaryLabel
        val descNormalBg = ColorDrawable(Color.TRANSPARENT)
        val descFocusBg = GradientDrawable().apply {
            setColor(focusColor)
            cornerRadius = 8f * dp
        }
        ctrl.textVideoDesc.background = descNormalBg
        ctrl.textVideoDesc.setOnFocusChangeListener { v, hasFocus ->
            v.background = if (hasFocus) descFocusBg else descNormalBg
            if (hasFocus) ctrl.resetAutoHide()
        }
        ctrl.textVideoDesc.setOnClickListener {
            ctrl.resetAutoHide(60_000L)
            val hint = if (parsed.mentions.isNotEmpty()) {
                "上键滚动简介 · 左右选 @UP主 · 确认打开个人卡片"
            } else {
                "遥控器上下键滚动 · 确认/返回键关闭"
            }
            TvDialogs.showScrollableText(
                context = ctx,
                title = "视频简介",
                body = formattedFullDesc,
                hintText = hint,
                mentions = parsed.mentions,
                onMentionClick = if (parsed.mentions.isNotEmpty()) {
                    { mid, name ->
                        ctrl.hide()
                        onOpenMentionProfile(mid, name)
                    }
                } else null
            )
        }
        ctrl.textVideoDesc.visibility = View.VISIBLE
    }

    private fun showShareQrDialog() {
        val ctx = contextProvider() ?: return
        val shareUrl = when {
            currentBvid.isNotEmpty() -> "https://www.bilibili.com/video/$currentBvid"
            currentAid > 0L -> "https://www.bilibili.com/video/av$currentAid"
            else -> return
        }
        val dp = ctx.resources.displayMetrics.density
        val dialog = TvDialogs.createDialog(ctx)
        val panel = TvDialogs.createPanel(ctx, cornerRadiusDp = 16f, padHDp = 28f, padVDp = 22f).apply {
            gravity = Gravity.CENTER_HORIZONTAL
        }
        panel.addView(TextView(ctx).apply {
            text = "分享 / 扫码观看"
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (14f * dp).toInt())
        })
        val qrSize = (220f * dp).toInt()
        val qrBitmap = runCatching {
            val matrix = MultiFormatWriter().encode(shareUrl, BarcodeFormat.QR_CODE, qrSize, qrSize)
            Bitmap.createBitmap(qrSize, qrSize, Bitmap.Config.RGB_565).apply {
                for (x in 0 until qrSize) {
                    for (y in 0 until qrSize) {
                        setPixel(x, y, if (matrix.get(x, y)) Color.BLACK else Color.WHITE)
                    }
                }
            }
        }.getOrNull()
        if (qrBitmap != null) {
            panel.addView(ImageView(ctx).apply {
                setImageBitmap(qrBitmap)
                setPadding((10f * dp).toInt(), (10f * dp).toInt(), (10f * dp).toInt(), (10f * dp).toInt())
                setBackgroundColor(Color.WHITE)
                layoutParams = LinearLayout.LayoutParams(qrSize + (20f * dp).toInt(), qrSize + (20f * dp).toInt()).apply {
                    bottomMargin = (14f * dp).toInt()
                }
            })
        }
        panel.addView(TextView(ctx).apply {
            text = shareUrl
            textSize = 14f
            setTextColor(Color.parseColor("#CCFFFFFF"))
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, (16f * dp).toInt())
        })
        val closeBtn = TvDialogs.makeActionButton(
            context = ctx,
            label = "关闭",
            normalColor = ThemePalette.focusHighlightColor(ctx),
            focusColor = ThemePalette.focusHighlightColor(ctx),
            padHDp = 32f,
            padVDp = 10f
        ) { dialog.dismiss() }
        panel.addView(closeBtn)
        TvDialogs.showWithWidthRatio(dialog, panel, widthRatio = 0.42f, minWidthDp = 420f)
        closeBtn.requestFocus()
    }
}
