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

    fun isDarkTheme(context: Context): Boolean =
        PrefUtil.getString(context, AppPreferences.KEY_APP_THEME, "粉红") == "黑色"

    /** Unified purple focus highlight across all themes so TV remote focus always stands out from active states. */
    fun focusHighlightColor(@Suppress("UNUSED_PARAMETER") context: Context): Int =
        Color.parseColor("#FF9575CD")

    /** Translucent purple overlay used for focused thumbnail borders/backdrops. */
    fun focusTintOverlayColor(@Suppress("UNUSED_PARAMETER") context: Context): Int =
        Color.parseColor("#339575CD")

    /** Theme-matched active/primary button & badge fill (`?tabBarHighlight` / `?fourthBackgroundColor`). */
    fun activeHighlightColor(context: Context): Int =
        if (isDarkTheme(context)) Color.parseColor("#FF383D4A") else Color.parseColor("#FFFB7299")

    /** High-contrast accent text color readable on dark dialog/overlay backgrounds (`?colorAccent`). */
    fun accentTextColor(context: Context): Int =
        if (isDarkTheme(context)) Color.parseColor("#FFE0E4EC") else Color.parseColor("#FFFB7299")

    /** Indeterminate ProgressBar / refresh spinner tint matching the active theme. */
    fun spinnerTintColor(context: Context): Int = accentTextColor(context)

    /** Video / poster cover placeholder drawable matching the active theme. */
    fun videoPlaceholderRes(context: Context): Int =
        if (isDarkTheme(context)) R.drawable.video_placeholder_bg_dark else R.drawable.video_placeholder_bg

    /** Applies the standard fullscreen overlay background matching the active theme. */
    fun applyPageBackground(view: View) {
        if (isDarkTheme(view.context)) {
            view.setBackgroundColor(Color.BLACK)
        } else {
            view.setBackgroundResource(R.mipmap.background_image)
        }
    }
}
