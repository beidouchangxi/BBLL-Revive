package tv.bbll.revive.ui.dialog.profile

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.view.Gravity
import android.view.View
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.user.CheckRelationModel
import tv.bbll.revive.model.user.SignOutModel
import tv.bbll.revive.model.user.UserStatModel
import tv.bbll.revive.network.BiliExtApi
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseBaseResponse
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.ui.dialog.TvDialogs
import tv.bbll.revive.util.FormatUtils
import tv.bbll.revive.util.ImageUrlUtils
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.util.dp
import tv.bbll.revive.util.dpF

/**
 * Header view & data controller for [tv.bbll.revive.ui.dialog.UserProfileDialog]:
 * avatar, badges, stats/follow/account buttons, expandable bio, and profile metadata loading.
 */
class ProfileHeaderController(
    private val context: Context,
    private val scope: CoroutineScope,
    private val networkManager: NetworkManager,
    private val biliExtApi: BiliExtApi,
    private val appState: AppState,
    private val targetMid: Long,
    initialName: String,
    initialFace: String,
    private val isSelf: Boolean,
    private val isHostShowing: () -> Boolean,
    private val onDismissDialog: () -> Unit,
    private val onOpenFollowing: (() -> Unit)?,
    private val onOpenFollowers: (() -> Unit)?,
    private val onSwitchAccount: (() -> Unit)?,
    private val onSignedOut: (() -> Unit)?,
    private val onFollowChanged: ((Boolean) -> Unit)?,
    private val onSignFocusabilityChanged: (() -> Unit)? = null
) {

    data class FormattedSign(
        val summaryLabel: String,
        val fullBody: String,
        val isLong: Boolean
    )

    companion object {
        private const val LONG_SIGN_THRESHOLD = 40

        fun formatSign(rawSign: String): FormattedSign? {
            val clean = rawSign.replace("\r", "").trim()
            if (clean.isEmpty()) return null
            val compact = clean.replace(Regex("\\s*\n+\\s*"), "  ")
            val isLong = clean.length > LONG_SIGN_THRESHOLD || clean.contains('\n')
            val summaryLabel = if (isLong) {
                "简介 (点击查看完整): $compact"
            } else {
                "简介: $compact"
            }
            return FormattedSign(
                summaryLabel = summaryLabel,
                fullBody = clean,
                isLong = isLong
            )
        }
    }

    var displayName: String = initialName
        private set
    var displayFace: String = initialFace
        private set
    private var isFollowing: Boolean = false

    val rootView: LinearLayout
    private val avatarView: ImageView
    private val nameView: TextView
    private val levelBadgeView: TextView
    private val vipBadgeView: TextView
    private val subMetaView: TextView
    private val signView: TextView
    val btnFollowing: TextView?
    private val btnFollowers: TextView?
    private val textDynamicStat: TextView?
    private val btnSwitchAccount: TextView?
    val btnFollowToggle: TextView?

    val signViewId: Int get() = signView.id
    val isSignFocusable: Boolean get() = signView.visibility == View.VISIBLE && signView.isFocusable

    init {
        val focusColor = ThemePalette.focusHighlightColor(context)
        val activeColor = ThemePalette.activeHighlightColor(context)

        val header = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
        }

        val avatarSz = context.dp(60f)
        avatarView = ImageView(context).apply {
            layoutParams = LinearLayout.LayoutParams(avatarSz, avatarSz).apply {
                marginEnd = context.dp(16f)
            }
        }
        loadAvatar(displayFace)
        header.addView(avatarView)

        val infoCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(12f)
            }
        }

        val nameRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        nameView = TextView(context).apply {
            text = displayName.ifEmpty { if (isSelf) appState.nickname.ifEmpty { "用户" } else "UP主" }
            textSize = 20f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            maxWidth = context.dp(240f)
        }
        levelBadgeView = TextView(context).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(Color.parseColor("#CCFB7299"))
                cornerRadius = context.dpF(4f)
            }
            setPadding(context.dp(6f), context.dp(2f), context.dp(6f), context.dp(2f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = context.dp(8f) }
            visibility = View.GONE
        }
        vipBadgeView = TextView(context).apply {
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                setColor(activeColor)
                cornerRadius = context.dpF(4f)
            }
            setPadding(context.dp(7f), context.dp(2f), context.dp(7f), context.dp(2f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = context.dp(6f) }
            visibility = View.GONE
        }
        val uidView = TextView(context).apply {
            text = if (targetMid > 0L) "UID $targetMid" else ""
            textSize = 13f
            setTextColor(Color.parseColor("#AABBCC"))
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = context.dp(10f) }
        }
        if (isSelf) {
            if (appState.userLevel >= 0) {
                levelBadgeView.text = "LV${appState.userLevel}"
                levelBadgeView.visibility = View.VISIBLE
            }
            vipBadgeView.text = appState.userVip.ifEmpty { if (appState.isVip) "大会员" else "普通会员" }
            vipBadgeView.visibility = View.VISIBLE
        }
        nameRow.addView(nameView)
        nameRow.addView(levelBadgeView)
        nameRow.addView(vipBadgeView)
        nameRow.addView(uidView)
        infoCol.addView(nameRow)

        val statsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(6f) }
        }
        if (isSelf) {
            val followingBtn = makeHeaderChip("关注 --", focusColor) {
                onDismissDialog()
                onOpenFollowing?.invoke()
            }.apply { id = View.generateViewId() }
            val followersBtn = makeHeaderChip("粉丝 --", focusColor) {
                onDismissDialog()
                onOpenFollowers?.invoke()
            }.apply { id = View.generateViewId() }
            btnFollowing = followingBtn
            btnFollowers = followersBtn
            val dynStat = TextView(context).apply {
                text = "动态 --   ·   硬币 ${appState.coinMoney}"
                textSize = 13f
                setTextColor(ThemePalette.textSecondaryColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
                layoutParams = LinearLayout.LayoutParams(
                    0,
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    1f
                ).apply { marginStart = context.dp(10f) }
            }
            textDynamicStat = dynStat
            subMetaView = dynStat
            statsRow.addView(followingBtn)
            statsRow.addView(followersBtn)
            statsRow.addView(dynStat)
        } else {
            btnFollowing = null
            btnFollowers = null
            textDynamicStat = null
            subMetaView = TextView(context).apply {
                text = "加载 UP 主信息中..."
                textSize = 13f
                setTextColor(ThemePalette.textSecondaryColor)
                maxLines = 1
                ellipsize = TextUtils.TruncateAt.END
            }
            statsRow.addView(subMetaView)
        }
        infoCol.addView(statsRow)

        val signNormalBg = ColorDrawable(Color.TRANSPARENT)
        val signFocusBg = ThemePalette.roundedDrawable(focusColor, context.dpF(6f))
        val signNormalTextColor = Color.parseColor("#B8FFFFFF")
        signView = TextView(context).apply {
            id = View.generateViewId()
            textSize = 13f
            setTextColor(signNormalTextColor)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
            background = signNormalBg
            setPadding(context.dp(6f), context.dp(3f), context.dp(6f), context.dp(3f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = context.dp(4f) }
            setOnFocusChangeListener { v, hasFocus ->
                v.background = if (hasFocus) signFocusBg else signNormalBg
                (v as TextView).setTextColor(if (hasFocus) Color.WHITE else signNormalTextColor)
            }
        }
        infoCol.addView(signView)
        header.addView(infoCol)

        val actionsRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        if (isSelf) {
            btnFollowToggle = null
            val switchBtn = TvDialogs.makeActionButton(
                context = context,
                label = "切换账号",
                normalColor = ThemePalette.surfaceCardFocusedColor,
                focusColor = focusColor,
                padHDp = 16f,
                padVDp = 8f,
                textSp = 14f
            ) {
                onDismissDialog()
                onSwitchAccount?.invoke()
            }.apply {
                id = View.generateViewId()
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply { marginEnd = context.dp(10f) }
            }
            btnSwitchAccount = switchBtn
            val signOutBtn = TvDialogs.makeActionButton(
                context = context,
                label = "退出登录",
                normalColor = ThemePalette.dangerNormalColor,
                focusColor = ThemePalette.dangerFocusColor,
                padHDp = 16f,
                padVDp = 8f,
                textSp = 14f
            ) {
                networkManager.signOut(object : NetResultCallback<BaseResponse<SignOutModel>> {
                    override fun onResponse(response: BaseResponse<SignOutModel>?) {
                        appState.clearUser()
                        if (isHostShowing()) onDismissDialog()
                        onSignedOut?.invoke()
                    }

                    override fun onFailure(th: Throwable?) {
                        appState.clearUser()
                        if (isHostShowing()) onDismissDialog()
                        onSignedOut?.invoke()
                    }
                })
            }
            actionsRow.addView(switchBtn)
            actionsRow.addView(signOutBtn)
        } else {
            btnSwitchAccount = null
            val followBtn = TvDialogs.makeActionButton(
                context = context,
                label = "+ 关注",
                normalColor = activeColor,
                focusColor = focusColor,
                padHDp = 18f,
                padVDp = 8f,
                textSp = 14f
            ) {
                toggleFollowUp()
            }.apply {
                id = View.generateViewId()
                setTypeface(null, Typeface.BOLD)
            }
            btnFollowToggle = followBtn
            actionsRow.addView(followBtn)
        }
        header.addView(actionsRow)

        signView.nextFocusLeftId = signView.id
        signView.nextFocusRightId = btnFollowToggle?.id ?: btnSwitchAccount?.id ?: signView.id
        signView.nextFocusUpId = btnFollowing?.id ?: signView.id

        rootView = header
    }

    fun setSignNextFocusDownId(targetId: Int) {
        signView.nextFocusDownId = targetId
        if (!isSignFocusable) {
            btnFollowing?.nextFocusDownId = targetId
            btnFollowers?.nextFocusDownId = targetId
        }
    }

    fun topFocusTargetId(fallbackId: Int): Int =
        btnFollowToggle?.id?.takeIf { it != View.NO_ID }
            ?: btnFollowing?.id?.takeIf { it != View.NO_ID }
            ?: fallbackId

    fun loadProfileInfo() {
        if (isSelf) {
            networkManager.getUserStat(object : NetResultCallback<BaseResponse<UserStatModel>> {
                override fun onResponse(response: BaseResponse<UserStatModel>?) {
                    val stat = response?.data ?: return
                    if (!isHostShowing()) return
                    btnFollowing?.text = "关注 ${stat.following}"
                    btnFollowers?.text = "粉丝 ${stat.follower}"
                    textDynamicStat?.text = "动态 ${stat.dynamic_count}   ·   硬币 ${appState.coinMoney}"
                }

                override fun onFailure(th: Throwable?) {}
            })
            scope.launch {
                val card = biliExtApi.fetchUserCard(targetMid) ?: return@launch
                if (!isHostShowing()) return@launch
                bindUserSign(card.sign)
            }
        } else {
            if (appState.isLogin && targetMid > 0L) {
                networkManager.checkUserRelation(
                    targetMid.toString(),
                    object : NetResultCallback<BaseResponse<CheckRelationModel>> {
                        override fun onResponse(response: BaseResponse<CheckRelationModel>?) {
                            val attr = response?.data?.attribute ?: 0
                            isFollowing = (attr == 2 || attr == 6)
                            if (isHostShowing()) updateFollowButtonUi()
                        }

                        override fun onFailure(th: Throwable?) {}
                    }
                )
            }
            scope.launch {
                val card = biliExtApi.fetchUserCard(targetMid) ?: return@launch
                if (!isHostShowing()) return@launch
                if (card.name.isNotEmpty()) {
                    displayName = card.name
                    nameView.text = card.name
                }
                if (card.face.isNotEmpty() && displayFace.isEmpty()) {
                    displayFace = card.face
                    loadAvatar(card.face)
                }
                if (card.level >= 0) {
                    levelBadgeView.text = "LV${card.level}"
                    levelBadgeView.visibility = View.VISIBLE
                }
                if (card.vipLabel.isNotEmpty()) {
                    vipBadgeView.text = card.vipLabel
                    vipBadgeView.visibility = View.VISIBLE
                }
                val parts = mutableListOf<String>()
                if (card.following >= 0L) parts.add("关注 ${FormatUtils.formatCount(card.following)}")
                if (card.follower >= 0L) parts.add("粉丝 ${FormatUtils.formatCount(card.follower)}")
                subMetaView.text = parts.joinToString("  ·  ").ifEmpty { "UID $targetMid" }
                bindUserSign(card.sign)
            }
        }
    }

    private fun makeHeaderChip(label: String, focusColor: Int, onClick: () -> Unit): TextView {
        val radius = context.dpF(10f)
        val normalBg = ThemePalette.roundedDrawable(ThemePalette.surfaceChipColor, radius)
        val focusBg = ThemePalette.roundedDrawable(focusColor, radius)
        return TextView(context).apply {
            text = label
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.WHITE)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            isFocusable = true
            isClickable = true
            setPadding(context.dp(12f), context.dp(4f), context.dp(12f), context.dp(4f))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = context.dp(8f) }
            ThemePalette.bindFocusBackground(this, normalBg, focusBg)
            setOnClickListener { onClick() }
        }
    }

    private fun loadAvatar(rawUrl: String) {
        val norm = ImageUrlUtils.normalizeHttps(rawUrl)
        if (norm.isNotEmpty()) {
            Glide.with(context)
                .load(norm)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(avatarView)
        } else {
            avatarView.setImageResource(R.mipmap.default_avatar)
        }
    }

    private fun bindUserSign(rawSign: String) {
        val formatted = formatSign(rawSign)
        if (formatted == null) {
            signView.visibility = View.GONE
            signView.isFocusable = false
            signView.isClickable = false
            signView.setOnClickListener(null)
            btnFollowToggle?.nextFocusLeftId = btnFollowToggle?.id ?: View.NO_ID
            btnFollowing?.nextFocusDownId = View.NO_ID
            btnFollowers?.nextFocusDownId = View.NO_ID
            onSignFocusabilityChanged?.invoke()
            return
        }
        signView.text = formatted.summaryLabel
        signView.visibility = View.VISIBLE
        signView.isFocusable = true
        signView.isClickable = true
        signView.setOnClickListener {
            TvDialogs.showScrollableText(
                context = context,
                title = "${displayName.ifEmpty { "用户" }} 的个人介绍",
                body = formatted.fullBody
            )
        }
        btnFollowToggle?.nextFocusLeftId = signView.id
        btnFollowing?.nextFocusDownId = signView.id
        btnFollowers?.nextFocusDownId = signView.id
        onSignFocusabilityChanged?.invoke()
    }

    private fun updateFollowButtonUi() {
        btnFollowToggle?.text = if (isFollowing) "已关注" else "+ 关注"
    }

    private fun toggleFollowUp() {
        if (!appState.isLogin) {
            Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
            return
        }
        val act = if (isFollowing) 2 else 1
        networkManager.userRelationModify(
            targetMid.toString(),
            act,
            object : NetResultCallback<BaseBaseResponse> {
                override fun onResponse(response: BaseBaseResponse?) {
                    if (!isHostShowing()) return
                    if (response?.code == 0) {
                        isFollowing = (act == 1)
                        updateFollowButtonUi()
                        onFollowChanged?.invoke(isFollowing)
                        Toast.makeText(context, if (isFollowing) "已关注" else "已取消关注", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, response?.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    if (isHostShowing()) Toast.makeText(context, "操作失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            }
        )
    }
}
