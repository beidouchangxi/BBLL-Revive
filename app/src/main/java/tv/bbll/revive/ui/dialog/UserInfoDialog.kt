package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.Window
import androidx.appcompat.widget.AppCompatImageView
import androidx.appcompat.widget.AppCompatTextView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.user.SignOutModel
import tv.bbll.revive.model.user.UserStatModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse

class UserInfoDialog(
    context: Context,
    private val networkManager: NetworkManager,
    private val appState: AppState,
    private val onOpenFollowing: () -> Unit,
    private val onOpenFollowers: () -> Unit,
    private val onSwitchAccount: () -> Unit,
    private val onSignedOut: () -> Unit
) : Dialog(context) {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.dialog_user_info)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val imageAvatar = findViewById<AppCompatImageView>(R.id.image_avatar)
        val textName = findViewById<AppCompatTextView>(R.id.text_name)
        val textVip = findViewById<AppCompatTextView>(R.id.text_vip)
        val textLevel = findViewById<AppCompatTextView>(R.id.text_level)
        val textCoin = findViewById<AppCompatTextView>(R.id.text_coin)
        val textFollowing = findViewById<AppCompatTextView>(R.id.text_following)
        val textFollower = findViewById<AppCompatTextView>(R.id.text_follower)
        val textDynamic = findViewById<AppCompatTextView>(R.id.text_dynamic)
        val buttonSpace = findViewById<View>(R.id.button_view_space)
        val buttonSignOut = findViewById<View>(R.id.button_sign_out)

        val avatarUrl = normalizeUrl(appState.avatar)
        if (avatarUrl.isNotEmpty()) {
            Glide.with(context)
                .load(avatarUrl)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(imageAvatar)
        } else {
            imageAvatar.setImageResource(R.mipmap.default_avatar)
        }

        textName.text = appState.nickname.ifEmpty { "用户" }
        textVip.text = appState.userVip.ifEmpty { if (appState.isVip) "大会员" else "普通会员" }
        textLevel.text = "LV${appState.userLevel}"
        textCoin.text = if (appState.userMid > 0L) {
            "UID: ${appState.userMid}  ·  硬币数: ${appState.coinMoney}"
        } else {
            "硬币数: ${appState.coinMoney}"
        }
        textFollowing.text = "--\n关注"
        textFollower.text = "--\n粉丝"
        textDynamic.text = "--\n动态"

        networkManager.getUserStat(object : NetResultCallback<BaseResponse<UserStatModel>> {
            override fun onResponse(response: BaseResponse<UserStatModel>?) {
                val stat = response?.data ?: return
                if (!isShowing) return
                textFollowing.text = "${stat.following}\n关注"
                textFollower.text = "${stat.follower}\n粉丝"
                textDynamic.text = "${stat.dynamic_count}\n动态"
            }

            override fun onFailure(th: Throwable?) {}
        })

        textFollowing.setOnClickListener {
            dismiss()
            onOpenFollowing()
        }

        textFollower.setOnClickListener {
            dismiss()
            onOpenFollowers()
        }

        buttonSpace.setOnClickListener {
            dismiss()
            onSwitchAccount()
        }

        buttonSignOut.setOnClickListener {
            networkManager.signOut(object : NetResultCallback<BaseResponse<SignOutModel>> {
                override fun onResponse(response: BaseResponse<SignOutModel>?) {
                    appState.clearUser()
                    dismiss()
                    onSignedOut()
                }

                override fun onFailure(th: Throwable?) {
                    appState.clearUser()
                    dismiss()
                    onSignedOut()
                }
            })
        }

        textFollowing.requestFocus()
    }

    private fun normalizeUrl(url: String?): String {
        if (url.isNullOrEmpty()) return ""
        return when {
            url.startsWith("//") -> "https:$url"
            url.startsWith("http://") -> url.replaceFirst("http://", "https://")
            else -> url
        }
    }
}
