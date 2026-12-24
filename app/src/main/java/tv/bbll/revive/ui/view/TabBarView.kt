package tv.bbll.revive.ui.view

import android.content.Context
import android.util.AttributeSet
import android.view.LayoutInflater
import android.widget.FrameLayout
import androidx.appcompat.widget.AppCompatImageView
import com.bumptech.glide.Glide
import com.bumptech.glide.request.RequestOptions
import tv.bbll.revive.R

class TabBarView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : FrameLayout(context, attrs, defStyleAttr) {

    enum class Tab {
        SEARCH, HOME, CATEGORY, DYNAMIC, LIVE, ME, AVATAR, SETTING
    }

    var onTabSelected: ((Tab) -> Unit)? = null

    val buttonSearch: AppCompatImageView
    val buttonHome: AppCompatImageView
    val buttonCategory: AppCompatImageView
    val buttonDynamic: AppCompatImageView
    val buttonLive: AppCompatImageView
    val buttonMe: AppCompatImageView
    val imageAvatar: AppCompatImageView
    val buttonSetting: AppCompatImageView

    private val tabButtons: Map<Tab, AppCompatImageView>

    init {
        LayoutInflater.from(context).inflate(R.layout.view_tab_bar, this, true)
        buttonSearch = findViewById(R.id.button_search)
        buttonHome = findViewById(R.id.button_home)
        buttonCategory = findViewById(R.id.button_category)
        buttonDynamic = findViewById(R.id.button_dynamic)
        buttonLive = findViewById(R.id.button_live)
        buttonMe = findViewById(R.id.button_me)
        imageAvatar = findViewById(R.id.image_avatar)
        buttonSetting = findViewById(R.id.button_setting)

        tabButtons = mapOf(
            Tab.SEARCH to buttonSearch,
            Tab.HOME to buttonHome,
            Tab.CATEGORY to buttonCategory,
            Tab.DYNAMIC to buttonDynamic,
            Tab.LIVE to buttonLive,
            Tab.ME to buttonMe,
            Tab.AVATAR to imageAvatar,
            Tab.SETTING to buttonSetting
        )

        tabButtons.forEach { (tab, view) ->
            view.setOnClickListener {
                selectTab(tab)
                onTabSelected?.invoke(tab)
            }
        }
    }

    fun selectTab(tab: Tab) {
        tabButtons.forEach { (t, view) ->
            view.isSelected = (t == tab)
        }
    }

    fun updateAvatar(url: String?) {
        val normalized = when {
            url.isNullOrEmpty() -> ""
            url.startsWith("//") -> "https:$url"
            url.startsWith("http://") -> url.replaceFirst("http://", "https://")
            else -> url
        }
        if (normalized.isNotEmpty()) {
            Glide.with(context)
                .load(normalized)
                .apply(RequestOptions.circleCropTransform())
                .placeholder(R.mipmap.default_avatar)
                .error(R.mipmap.default_avatar)
                .into(imageAvatar)
        } else {
            imageAvatar.setImageResource(R.mipmap.default_avatar)
        }
    }
}
