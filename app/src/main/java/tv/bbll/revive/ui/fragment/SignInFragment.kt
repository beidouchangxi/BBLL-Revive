package tv.bbll.revive.ui.fragment

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.ImageView
import android.widget.ProgressBar
import android.widget.TextView
import androidx.fragment.app.Fragment
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import tv.bbll.revive.AppState
import tv.bbll.revive.R
import tv.bbll.revive.model.user.ScanQrModel
import tv.bbll.revive.model.user.SignInResultModel
import tv.bbll.revive.network.NetResultCallback
import tv.bbll.revive.network.NetworkManager
import tv.bbll.revive.network.response.BaseResponse
import tv.bbll.revive.ui.MainActivity
import tv.bbll.revive.ui.dialog.WebLoginDialog
import org.koin.android.ext.android.inject

class SignInFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    private lateinit var qrImage: ImageView
    private lateinit var progressBar: ProgressBar
    private lateinit var statusText: TextView
    private lateinit var checkButton: Button
    private lateinit var otherWayButton: TextView
    private var webLoginDialog: WebLoginDialog? = null

    private var qrcodeKey: String = ""
    private val handler = Handler(Looper.getMainLooper())
    private val pollRunnable = object : Runnable {
        override fun run() {
            if (isAdded && qrcodeKey.isNotEmpty()) {
                checkScanResult()
            }
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_sign_in, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        qrImage = view.findViewById(R.id.imageView)
        progressBar = view.findViewById(R.id.progressBar)
        statusText = view.findViewById(R.id.text_result)
        checkButton = view.findViewById(R.id.button_check_result)
        otherWayButton = view.findViewById(R.id.button_other_way_login)

        checkButton.setOnClickListener {
            if (qrcodeKey.isNotEmpty()) checkScanResult() else loadQrCode()
        }
        otherWayButton.setOnClickListener {
            openWebLoginDialog()
        }
        loadQrCode()
    }

    private fun openWebLoginDialog() {
        val ctx = context ?: return
        if (webLoginDialog?.isShowing == true) return
        handler.removeCallbacks(pollRunnable)
        webLoginDialog = WebLoginDialog(
            context = ctx,
            networkManager = networkManager,
            onCookiesCaptured = {
                webLoginDialog = null
                if (!isAdded) return@WebLoginDialog
                statusText.text = "网页登录成功！"
                appState.isLogin = true
                handler.removeCallbacks(pollRunnable)
                (activity as? MainActivity)?.onLoginSuccess()
            },
            onCancelled = {
                webLoginDialog = null
                if (isAdded && qrcodeKey.isNotEmpty()) {
                    handler.removeCallbacks(pollRunnable)
                    handler.postDelayed(pollRunnable, 3000L)
                }
            }
        ).also { it.show() }
    }

    private fun loadQrCode() {
        progressBar.visibility = View.VISIBLE
        statusText.text = "正在获取登录二维码..."
        networkManager.getQRLoginInfo(object : NetResultCallback<BaseResponse<ScanQrModel>> {
            override fun onResponse(response: BaseResponse<ScanQrModel>?) {
                if (!isAdded) return
                progressBar.visibility = View.GONE
                val data = response?.data
                if (data == null || data.url.isNullOrEmpty()) {
                    statusText.text = "获取二维码失败，请重试"
                    return
                }
                qrcodeKey = data.qrcode_key.orEmpty()
                qrImage.setImageBitmap(createQrBitmap(data.url, 512))
                statusText.text = "请使用哔哩哔哩 App 扫码登录"
                handler.removeCallbacks(pollRunnable)
                handler.postDelayed(pollRunnable, 3000L)
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded) return
                progressBar.visibility = View.GONE
                statusText.text = "网络异常: ${th?.message}"
            }
        })
    }

    private fun checkScanResult() {
        networkManager.checkSignInResult(qrcodeKey, object : NetResultCallback<BaseResponse<SignInResultModel>> {
            override fun onResponse(response: BaseResponse<SignInResultModel>?) {
                if (!isAdded) return
                val result = response?.data ?: return
                when (result.code) {
                    0 -> {
                        statusText.text = "登录成功！"
                        appState.isLogin = true
                        handler.removeCallbacks(pollRunnable)
                        (activity as? MainActivity)?.onLoginSuccess()
                    }
                    86101 -> {
                        statusText.text = "等待扫码..."
                        handler.postDelayed(pollRunnable, 3000L)
                    }
                    86090 -> {
                        statusText.text = "已扫码，请在手机上确认登录"
                        handler.postDelayed(pollRunnable, 2000L)
                    }
                    86038 -> {
                        statusText.text = "二维码已过期，点击刷新"
                        qrcodeKey = ""
                    }
                    else -> {
                        statusText.text = result.message ?: "状态码: ${result.code}"
                        handler.postDelayed(pollRunnable, 3000L)
                    }
                }
            }

            override fun onFailure(th: Throwable?) {
                if (!isAdded) return
                handler.postDelayed(pollRunnable, 4000L)
            }
        })
    }

    private fun createQrBitmap(content: String, size: Int): Bitmap {
        val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size)
        for (y in 0 until size) {
            val offset = y * size
            for (x in 0 until size) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, size, 0, 0, size, size)
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        webLoginDialog?.dismiss()
        webLoginDialog = null
        handler.removeCallbacksAndMessages(null)
    }
}
