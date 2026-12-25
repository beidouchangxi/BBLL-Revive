package tv.bbll.revive.util

import android.content.Context
import android.graphics.Color
import android.view.View
import tv.bbll.revive.R
import tv.bbll.revive.data.prefs.AppPreferences

/**
 * Centralized theme-aware color & drawable palette so Dark ("黑色") and Pink ("粉红")
 * themes stay visually consistent across spinners, placeholders, surfaces, and TV focus highlights.
 */
object ThemePalette {

    const val GRAY_BG_HEX = "#FF313131"

    fun currentTheme(context: Context): String =
        PrefUtil.getString(context, AppPreferences.KEY_APP_THEME, "粉红")

    fun isDarkTheme(context: Context): Boolean =
        currentTheme(context) == "黑色"

    fun isGrayTheme(context: Context): Boolean =
        currentTheme(context) == "灰色"

    /** Unified high-saturation purple focus highlight across all themes so TV remote focus always stands out. */
    fun focusHighlightColor(@Suppress("UNUSED_PARAMETER") context: Context): Int =
        Color.parseColor("#FF7C4DFF")

    /** Translucent purple overlay used for focused thumbnail borders/backdrops. */
    fun focusTintOverlayColor(@Suppress("UNUSED_PARAMETER") context: Context): Int =
        Color.parseColor("#447C4DFF")

    /** Theme-matched active/primary button & badge fill (`?tabBarHighlight` / `?fourthBackgroundColor`). */
    fun activeHighlightColor(context: Context): Int = when (currentTheme(context)) {
        "黑色" -> Color.parseColor("#FF383D4A")
        "灰色" -> Color.parseColor("#FF4A4A4A")
        else -> Color.parseColor("#66D87A96")
    }

    /** High-contrast accent text color readable on dark dialog/overlay backgrounds (`?colorAccent`). */
    fun accentTextColor(context: Context): Int = when (currentTheme(context)) {
        "黑色" -> Color.parseColor("#FFE0E4EC")
        "灰色" -> Color.parseColor("#FFE6E6E6")
        else -> Color.parseColor("#FFFB7299")
    }

    /** Indeterminate ProgressBar / refresh spinner tint matching the active theme. */
    fun spinnerTintColor(context: Context): Int = accentTextColor(context)

    /** Video / poster cover placeholder drawable matching the active theme. */
    fun videoPlaceholderRes(context: Context): Int = when (currentTheme(context)) {
        "黑色", "灰色" -> R.drawable.video_placeholder_bg_dark
        else -> R.drawable.video_placeholder_bg
    }

    /** Applies the standard fullscreen overlay background matching the active theme. */
    fun applyPageBackground(view: View) {
        when (currentTheme(view.context)) {
            "黑色" -> view.setBackgroundColor(Color.BLACK)
            "灰色" -> view.setBackgroundColor(Color.parseColor(GRAY_BG_HEX))
            else -> view.setBackgroundResource(R.mipmap.background_image)
        }
    }
}
