package com.xx.blbl.ui.fragment

import android.os.Build
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.appcompat.widget.AppCompatTextView
import androidx.fragment.app.Fragment
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.xx.blbl.AppState
import com.xx.blbl.BuildConfig
import com.xx.blbl.R
import com.xx.blbl.model.user.SignOutModel
import com.xx.blbl.network.NetResultCallback
import com.xx.blbl.network.NetworkManager
import com.xx.blbl.network.response.BaseResponse
import com.xx.blbl.ui.MainActivity
import com.xx.blbl.util.PrefUtil
import org.koin.android.ext.android.inject

class SettingsFragment : Fragment() {

    private val networkManager: NetworkManager by inject()
    private val appState: AppState by inject()

    data class SettingRow(val title: String, val value: String, val onClick: () -> Unit)

    private lateinit var recyclerView: RecyclerView
    private lateinit var aboutContainer: View
    private var currentSection = 0

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View = inflater.inflate(R.layout.fragment_settings, container, false)

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)
        recyclerView = view.findViewById(R.id.recyclerViewSetting)
        aboutContainer = view.findViewById(R.id.container_about)
        recyclerView.layoutManager = LinearLayoutManager(requireContext())

        view.findViewById<View>(R.id.button_setting_common).setOnClickListener { showSection(0) }
        view.findViewById<View>(R.id.button_setting_play).setOnClickListener { showSection(1) }
        view.findViewById<View>(R.id.button_setting_dm).setOnClickListener { showSection(2) }
        view.findViewById<View>(R.id.button_setting_about).setOnClickListener { showSection(3) }
        view.findViewById<View>(R.id.button_setting_device).setOnClickListener { showSection(4) }

        showSection(0)
    }

    private fun showSection(section: Int) {
        currentSection = section
        if (section == 3) {
            recyclerView.visibility = View.GONE
            aboutContainer.visibility = View.VISIBLE
            return
        }
        aboutContainer.visibility = View.GONE
        recyclerView.visibility = View.VISIBLE

        val ctx = requireContext()
        val rows = when (section) {
            0 -> listOf(
                SettingRow("账号状态", if (appState.isLogin) "${appState.nickname} (点击退出)" else "未登录 (点击扫码)") {
                    if (appState.isLogin) {
                        networkManager.signOut(object : NetResultCallback<BaseResponse<SignOutModel>> {
                            override fun onResponse(response: BaseResponse<SignOutModel>?) {
                                appState.clearUser()
                                (activity as? MainActivity)?.refreshUserProfile()
                                showSection(0)
                            }

                            override fun onFailure(th: Throwable?) {
                                appState.clearUser()
                                (activity as? MainActivity)?.refreshUserProfile()
                                showSection(0)
                            }
                        })
                    } else {
                        (activity as? MainActivity)?.openSignIn()
                    }
                },
                SettingRow("清理缓存", "BBLLCache") {
                    appState.diskCache.clear()
                    Toast.makeText(ctx, "缓存已清理", Toast.LENGTH_SHORT).show()
                },
                SettingRow("显示调试信息", if (PrefUtil.getBoolean(ctx, "showDebug", false)) "开" else "关") {
                    PrefUtil.putBoolean(ctx, "showDebug", !PrefUtil.getBoolean(ctx, "showDebug", false))
                    showSection(0)
                }
            )
            1 -> listOf(
                SettingRow("默认画质", qualityLabel(PrefUtil.getInt(ctx, "defaultQuality", 80))) {
                    val qns = listOf(120, 112, 80, 64, 32)
                    val cur = PrefUtil.getInt(ctx, "defaultQuality", 80)
                    val next = qns[(qns.indexOf(cur) + 1) % qns.size]
                    PrefUtil.putInt(ctx, "defaultQuality", next)
                    showSection(1)
                },
                SettingRow("高能进度条", if (PrefUtil.getBoolean(ctx, "showHighEnergyProgress", true)) "开" else "关") {
                    PrefUtil.putBoolean(ctx, "showHighEnergyProgress", !PrefUtil.getBoolean(ctx, "showHighEnergyProgress", true))
                    showSection(1)
                },
                SettingRow("跳过片头片尾", if (PrefUtil.getBoolean(ctx, "skipIntroOutro", true)) "开" else "关") {
                    PrefUtil.putBoolean(ctx, "skipIntroOutro", !PrefUtil.getBoolean(ctx, "skipIntroOutro", true))
                    showSection(1)
                }
            )
            2 -> listOf(
                SettingRow("默认开启弹幕", if (PrefUtil.getBoolean(ctx, "dmSwitch", true)) "开" else "关") {
                    PrefUtil.putBoolean(ctx, "dmSwitch", !PrefUtil.getBoolean(ctx, "dmSwitch", true))
                    showSection(2)
                },
                SettingRow("弹幕字号缩放", "${PrefUtil.getFloat(ctx, "dmTextScale", 1.0f)}x") {
                    val scales = listOf(0.8f, 1.0f, 1.2f, 1.4f)
                    val cur = PrefUtil.getFloat(ctx, "dmTextScale", 1.0f)
                    val next = scales[(scales.indexOfFirst { kotlin.math.abs(it - cur) < 0.05f } + 1) % scales.size]
                    PrefUtil.putFloat(ctx, "dmTextScale", next)
                    showSection(2)
                }
            )
            else -> listOf(
                SettingRow("应用版本", "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})") {},
                SettingRow("设备型号", "${Build.MANUFACTURER} ${Build.MODEL}") {},
                SettingRow("Android 版本", "${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})") {},
                SettingRow("ABI", Build.SUPPORTED_ABIS.joinToString(", ")) {}
            )
        }
        recyclerView.adapter = SettingAdapter(rows)
    }

    private fun qualityLabel(qn: Int): String = when (qn) {
        120 -> "4K"
        112 -> "1080P+"
        80 -> "1080P"
        64 -> "720P"
        32 -> "480P"
        else -> "${qn}P"
    }

    private class SettingAdapter(private val rows: List<SettingRow>) : RecyclerView.Adapter<SettingAdapter.VH>() {
        class VH(view: View) : RecyclerView.ViewHolder(view) {
            val clickView: View = view.findViewById(R.id.click_view)
            val title: AppCompatTextView = view.findViewById(R.id.text_title)
            val sub: AppCompatTextView = view.findViewById(R.id.text_sub)
        }

        override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
            val v = LayoutInflater.from(parent.context).inflate(R.layout.cell_setting, parent, false)
            return VH(v)
        }

        override fun onBindViewHolder(holder: VH, position: Int) {
            val row = rows[position]
            holder.title.text = row.title
            holder.sub.text = row.value
            holder.clickView.setOnClickListener { row.onClick() }
        }

        override fun getItemCount(): Int = rows.size
    }
}
