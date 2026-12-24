# BBLL Revive — Maintainer Guide

> Concise module map, invariants, and gotchas for developers and AI coding agents working in `project/`.

## 1. Fast Change Routing

| Task / Feature | Primary File(s) |
| :--- | :--- |
| App entry, tabs, theme, fullscreen, multi-account, startup update check | `ui/MainActivity.kt` |
| Strongly-typed prefs (`"BLBL"` SP), cache LRU, quality/danmaku mappers | `data/prefs/AppPreferences.kt` |
| Multi-account persistence (`"BBLL_ACCOUNTS"`) & switcher dialog | `data/account/AccountManager.kt`, `ui/dialog/AccountSwitchDialog.kt`, `ui/dialog/UserInfoDialog.kt` |
| Retrofit/OkHttp, WBI signing, cookie snapshot/restore | `network/NetworkManager.java` |
| Coroutine Bilibili APIs (comments, search, seg.so, subtitles, live history) | `network/BiliExtApi.kt` |
| Zero-dependency `seg.so` Protobuf danmaku decoder | `network/DanmakuSegDecoder.kt` |
| Player lifecycle, ExoPlayer, D-pad keys, end-of-playback continuation | `ui/player/VideoPlayerFragment.kt` |
| Player sub-controllers (prefer editing these over growing the fragment) | `StreamSelector.kt`, `SubtitleController.kt`, `HighEnergyBarController.kt`, `SkipClipController.kt`, `PlayerCommentsController.kt`, `SeekHudOverlay.kt` |
| Settings sidebar & all preference rows | `ui/fragment/SettingsFragment.kt`, `res/layout/fragment_settings.xml` |
| Optional video detail screen (`showVideoDetail`) | `ui/fragment/VideoDetailFragment.kt` |
| In-app GitHub Release updater (API + HTML fallback) | `update/AppUpdater.kt` |
| Hardware codec / HDR / audio / RAM / storage detector | `util/DeviceCapabilityDetector.kt` |
| Theme palette (focus highlight, spinner tint, placeholder drawable) | `util/ThemePalette.kt`, `res/values/styles.xml` |
| BiliLink LAN cast receiver (SSDP + NVA + debug HTTP/dialog) | `cast/CastManager.kt`, `cast/ui/CastDebugDialog.kt` |
| Koin DI wiring | `AppController.kt` |

All paths above are relative to `app/src/main/java/tv/bbll/revive/` (except `res/`).

## 2. Hard Invariants (Do Not Break)

- **Upgrade compatibility**: Never rename SharedPreferences `"BLBL"` keys, `"CookiePersistence"` (used by `PersistentCookieJar`), or `"BBLL_ACCOUNTS"`. Existing users must keep login sessions on in-place `adb install -r` / OTA upgrade.
- **Multi-account isolation**: Adding a new account must call `networkManager.clearLocalCookies()` ONLY—never server-side `signOut()`—so other saved accounts stay valid. Always preserve `pendingRestoreAccount` so backing out of `SignInFragment` restores the prior account.
- **No raw threads / `HttpURLConnection`**: All new HTTP calls must go through `BiliExtApi` (coroutines + `networkManager.httpClient`).
- **No `protobuf-java` or `jniLibs/libgdx.so`**: Protobuf dead code was removed; `seg.so` uses `DanmakuSegDecoder`. `libgdx.so` is already bundled inside `com.kuaishou:akdanmaku:1.0.3`—do not commit `.so` copies to `src/main/jniLibs/`.
- **Theme color contract** (`styles.xml` + `ThemePalette.kt`):
  - **Focused (TV remote cursor)**: Always unified purple (`#CC9575CD` in XML `?colorControlHighlight`, `#FF9575CD` in `ThemePalette.focusHighlightColor`).
  - **Active / Selected**: Always theme-matched (`?tabBarHighlight` == `?fourthBackgroundColor`: `#FB7299` in `Theme.Blbl.Pink`, `#383D4A` in `Theme.Blbl.Dark`).
  - **Spinners & placeholders**: Always route through `ThemePalette.spinnerTintColor` / `ThemePalette.videoPlaceholderRes` (`RefreshSpinnerOverlay` must refresh tint even when reusing an existing overlay view).
- **Network security**: `res/xml/network_security_config.xml` defaults to `cleartextTrafficPermitted="false"`, whitelisting only `localhost`, `127.0.0.1`, `bilivideo.com`, `bilivideo.cn`, `hdslb.com`, `biliapi.net`.

## 3. Non-Obvious Gotchas (Save Trial-and-Error)

- **TV `Dialog` sizing**: `dialog.setContentView(container)` ignores `container.layoutParams.width` unless you set `container.layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, WRAP_CONTENT)` AND call `dialog.window?.setLayout((dm.widthPixels * ratio).toInt(), WRAP_CONTENT)` **after** `dialog.show()`.
- **Scrollable TV dialogs**: `ScrollView` hides scrollbars by default and loses D-pad scroll when focus is on a footer button. Always set `isScrollbarFadingEnabled = false` and intercept `KEYCODE_DPAD_UP` / `KEYCODE_DPAD_DOWN` in `dialog.setOnKeyListener` -> `scroll.smoothScrollBy(...)`.
- **`Html.fromHtml()` eats newlines**: When parsing GitHub Release HTML in `AppUpdater`, decode entities directly without `Html.fromHtml()` so `\n` breaks survive. Avoid Unicode 11+ emoji (e.g., `🧱`) in release notes—older Android TV fonts miss them; stick to Unicode 6.0 (`✨`, `🎨`, `🔧`).
- **Decompiled POJO quirks**:
  - `NetworkManager.getVideoDetail(aid: Long?, bvid: String?, cb)` takes **`aid` first, `bvid` second**.
  - `VideoModel` (used in `SectionModel.episodes`) has `title`, **not** `long_title` (`EpisodeModel` has `long_title`).
  - `OwnerModel.mid` is `String`, not `Long`.
- **Read-only settings rows**: Pass `onClick = null` to `SettingsFragment.SettingRow` so the right `>` chevron (`R.id.image_arrow`) is hidden automatically.

## 4. Build & Release Conventions

- Run `./gradlew assembleRelease` for quick Release verification (R8 minified), and `./gradlew testDebugUnitTest assembleRelease` before tagging a release.
- **Release versioning**: Bump `versionCode` (+1) and `versionName = "rvX.Y.Z"` in `app/build.gradle.kts`, tag `rvX.Y.Z`, and name the GitHub Release asset `BBLL-Revive-rvX.Y.Z.apk` (matches `AppUpdater` fallback).
