package tv.bbll.revive.ui.dialog

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.view.View
import android.view.Window
import android.widget.Toast
import androidx.appcompat.widget.AppCompatImageView
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences
import tv.bbll.revive.util.ThemePalette
import tv.bbll.revive.model.common.CheckGiveCoinModel
import tv.bbll.revive.model.common.CollectionResultModel
import tv.bbll.revive.model.common.GiveCoinResultModel
import tv.bbll.revive.model.common.TripleActionResultModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse

class VideoActionDialog(
    context: Context,
    private val networkManager: NetworkManager,
    private val appState: AppState,
    private val aid: Long,
    private val bvid: String
) : Dialog(context) {

    private var liked = false
    private var coined = false
    private var collected = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setContentView(R.layout.dialog_action)
        window?.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))

        val btnLike = findViewById<View>(R.id.button_like)
        val btnCoin = findViewById<View>(R.id.button_coin)
        val btnCol = findViewById<View>(R.id.button_collection)
        val btnTriple = findViewById<View>(R.id.button_triple)

        val iconLike = findViewById<AppCompatImageView>(R.id.icon_like)
        val iconCoin = findViewById<AppCompatImageView>(R.id.icon_coin)
        val iconCol = findViewById<AppCompatImageView>(R.id.icon_collection)

        fun refreshTint() {
            val active = ThemePalette.accentTextColor(context)
            val normal = Color.WHITE
            iconLike.setColorFilter(if (liked) active else normal)
            iconCoin.setColorFilter(if (coined) active else normal)
            iconCol.setColorFilter(if (collected) active else normal)
        }

        val aidArg = aid.takeIf { it > 0L }
        val bvidArg = bvid.takeIf { it.isNotEmpty() }

        networkManager.hasLike(aidArg, bvidArg, object : NetResultCallback<BaseResponse<Int>> {
            override fun onResponse(response: BaseResponse<Int>?) {
                liked = (response?.data ?: 0) == 1
                if (isShowing) refreshTint()
            }

            override fun onFailure(th: Throwable?) {}
        })

        networkManager.hasGiveCoin(aidArg, bvidArg, object : NetResultCallback<BaseResponse<CheckGiveCoinModel>> {
            override fun onResponse(response: BaseResponse<CheckGiveCoinModel>?) {
                coined = (response?.data?.multiply ?: 0) > 0
                if (isShowing) refreshTint()
            }

            override fun onFailure(th: Throwable?) {}
        })

        btnLike.setOnClickListener {
            if (!appState.isLogin) {
                Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val op = if (liked) 2 else 1
            networkManager.like(aidArg, bvidArg, op, object : NetResultCallback<BaseResponse<Int>> {
                override fun onResponse(response: BaseResponse<Int>?) {
                    if (response?.code == 0) {
                        liked = (op == 1)
                        refreshTint()
                        Toast.makeText(context, if (liked) "已点赞" else "已取消点赞", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, response?.message ?: "操作失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    Toast.makeText(context, "点赞失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        btnCoin.setOnClickListener {
            if (!appState.isLogin) {
                Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val coinNum = AppPreferences(context).defaultCoinCount
            networkManager.giveCoin(aidArg, bvidArg, coinNum, object : NetResultCallback<BaseResponse<GiveCoinResultModel>> {
                override fun onResponse(response: BaseResponse<GiveCoinResultModel>?) {
                    if (response?.code == 0) {
                        coined = true
                        refreshTint()
                        Toast.makeText(context, "投币成功", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, response?.message ?: "投币失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    Toast.makeText(context, "投币失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        btnCol.setOnClickListener {
            if (!appState.isLogin) {
                Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val fid = appState.defaultFavoriteId.takeIf { it > 0L }?.toString() ?: ""
            if (fid.isEmpty() || aid <= 0L) {
                Toast.makeText(context, "请先使用一键三连自动收藏到默认收藏夹", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            networkManager.collection(aid, !collected, fid, object : NetResultCallback<BaseResponse<CollectionResultModel>> {
                override fun onResponse(response: BaseResponse<CollectionResultModel>?) {
                    if (response?.code == 0) {
                        collected = !collected
                        refreshTint()
                        Toast.makeText(context, if (collected) "已收藏" else "已取消收藏", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(context, response?.message ?: "收藏失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    Toast.makeText(context, "收藏失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        btnTriple.setOnClickListener {
            if (!appState.isLogin) {
                Toast.makeText(context, "请先登录", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            networkManager.tripleAction(aidArg, bvidArg, object : NetResultCallback<BaseResponse<TripleActionResultModel>> {
                override fun onResponse(response: BaseResponse<TripleActionResultModel>?) {
                    if (response?.code == 0) {
                        liked = true
                        coined = true
                        collected = true
                        refreshTint()
                        Toast.makeText(context, "一键三连成功！", Toast.LENGTH_SHORT).show()
                        dismiss()
                    } else {
                        Toast.makeText(context, response?.message ?: "三连失败", Toast.LENGTH_SHORT).show()
                    }
                }

                override fun onFailure(th: Throwable?) {
                    Toast.makeText(context, "三连失败: ${th?.message}", Toast.LENGTH_SHORT).show()
                }
            })
        }

        btnTriple.requestFocus()
    }
}
