# BBLL Revive — Maintainer Guide

> Concise module map, invariants, and gotchas for developers and AI coding agents working in `project/`.

## 1. Fast Change Routing

| Task / Feature | Primary File(s) |
| :--- | :--- |
| App entry, tabs, theme, fullscreen, multi-account, startup update check | `ui/MainActivity.kt` |
| Strongly-typed prefs SSOT (`"BLBL"` SP), cache LRU, quality/danmaku mappers | `data/prefs/AppPreferences.kt` |
| Multi-account persistence (`"BBLL_ACCOUNTS"`) & switcher dialog | `data/account/AccountManager.kt`, `ui/dialog/AccountSwitchDialog.kt`, `ui/dialog/UserInfoDialog.kt` |
| Legacy Retrofit/OkHttp (frozen—do not add new endpoints here), WBI signing, cookie snapshot/restore | `network/NetworkManager.java`, `network/ApiService.java` |
| Coroutine Bilibili APIs (all new HTTP endpoints go here) | `network/BiliExtApi.kt` |
| Zero-dependency `seg.so` Protobuf danmaku decoder | `network/DanmakuSegDecoder.kt` |
| Player lifecycle, ExoPlayer, D-pad keys, heartbeat, cast bridge | `ui/player/VideoPlayerFragment.kt` |
| Player sub-controllers (edit these instead of growing the fragment) | `PlayerSettingsMenuController.kt`, `PlayerDanmakuController.kt`, `EpisodeTreeBuilder.kt`, `ContinuationPlanner.kt`, `StreamSelector.kt`, `SubtitleController.kt`, `HighEnergyBarController.kt`, `SkipClipController.kt`, `PlayerCommentsController.kt`, `SeekHudOverlay.kt` |
| Shared TV dialogs, card mappers, and formatters | `ui/dialog/TvDialogs.kt`, `ui/adapter/MediaCardMapper.kt`, `util/FormatUtils.kt` |
| Settings sidebar & all preference rows | `ui/fragment/SettingsFragment.kt`, `res/layout/fragment_settings.xml` |
| Optional video detail screen (`showVideoDetail`, shares dual-pane tree episode picker) | `ui/fragment/VideoDetailFragment.kt` |
| In-app GitHub Release updater (API + HTML fallback) | `update/AppUpdater.kt` |
| Hardware codec / HDR / audio / RAM / storage detector | `util/DeviceCapabilityDetector.kt` |
| Theme palette (focus highlight, active accent, spinner tint, page bg, placeholders) | `util/ThemePalette.kt`, `res/values/styles.xml` |
| BiliLink LAN cast receiver (SSDP + NVA + payload parser + debug HTTP/dialog) | `cast/CastManager.kt`, `cast/CastPayloadParser.kt`, `cast/ui/CastDebugDialog.kt` |
| Koin DI wiring | `AppController.kt` |
| Local offline verification script (unit tests + Release R8 APK) | `scripts/verify.sh` |

All paths above are relative to `app/src/main/java/tv/bbll/revive/` (except `res/` and `scripts/`).

## 2. Hard Invariants (Do Not Break)

- **Upgrade compatibility**: Never rename SharedPreferences `"BLBL"` keys (locked by `AppPreferencesContractTest`), `"CookiePersistence"` (used by `PersistentCookieJar`), or `"BBLL_ACCOUNTS"`. Existing users must keep login sessions on in-place `adb install -r` / OTA upgrade.
- **Preferences SSOT**: Always read/write app settings via `AppPreferences` rather than raw `PrefUtil` keys. `AppState` holds runtime user session state only.
- **Multi-account isolation**: Adding a new account must call `networkManager.clearLocalCookies()` ONLY—never server-side `signOut()`—so other saved accounts stay valid. Always preserve `pendingRestoreAccount` so backing out of `SignInFragment` restores the prior account.
- **No raw threads / `HttpURLConnection`**: All new HTTP calls must go through `BiliExtApi` (coroutines + `networkManager.httpClient`). Freeze `NetworkManager.java` instead of growing it.
- **No `protobuf-java`, `MultiDex`, or `jniLibs/libgdx.so`**: `minSdk = 21` supports native multi-dex; `seg.so` uses `DanmakuSegDecoder`; `libgdx.so` is bundled inside `com.kuaishou:akdanmaku:1.0.3`.
- **Theme color contract** (`styles.xml` + `ThemePalette.kt`):
  - **Focused (TV remote cursor)**: Always unified purple (`#CC9575CD` in XML `?colorControlHighlight`, `#FF9575CD` in `ThemePalette.focusHighlightColor`).
  - **Active / Selected**: Always theme-matched via `ThemePalette.activeHighlightColor` / `ThemePalette.accentTextColor` (`#FB7299` in `Theme.Blbl.Pink`, `#383D4A` / `#E0E4EC` in `Theme.Blbl.Dark`).
  - **Fullscreen overlays, spinners & placeholders**: Always route through `ThemePalette.applyPageBackground` / `spinnerTintColor` / `videoPlaceholderRes`.
- **Network security**: `res/xml/network_security_config.xml` defaults to `cleartextTrafficPermitted="false"`, whitelisting only `localhost`, `127.0.0.1`, `bilivideo.com`, `bilivideo.cn`, `hdslb.com`, `biliapi.net`.

## 3. Non-Obvious Gotchas (Save Trial-and-Error)

- **TV dialogs**: Prefer `TvDialogs` (`showOptionList`, `showConfirm`, `showScrollableText`, `createPanel` + `showWithWidthRatio` + `attachDpadScroll`) instead of raw `Dialog` / `AlertDialog`. Raw `Dialog` ignores `container.layoutParams.width` unless `window?.setLayout(...)` is called **after** `dialog.show()`, and `ScrollView` needs `isScrollbarFadingEnabled = false` + `KEYCODE_DPAD_UP/DOWN` interception.
- **Dynamic dimen lookup**: `HighEnergyProgressView.java` looks up `@dimen/px20` dynamically via `getResources().getIdentifier("px20", "dimen", ...)`. Never prune `px20` from `res/values/dimens.xml`.
- **Offline Gradle cache**: Do not enable `buildFeatures.viewBinding = true` without first caching `androidx.databinding:viewbinding`—the local offline toolchain under `../tools/.gradle` does not include it.
- **R8 & Gson safety**: `proguard-rules.pro` only keeps `tv.bbll.revive.model.**` and `tv.bbll.revive.network.response.**`. For JSON persistence outside those packages (e.g. `AccountManager`, `CastPayloadParser`), use `com.google.gson.JsonParser` / `JsonObject` (reflection-free, R8-safe, pure-JVM unit-testable without Android `org.json` stubs).
- **`Html.fromHtml()` eats newlines**: When parsing GitHub Release HTML in `AppUpdater`, decode entities directly without `Html.fromHtml()` so `\n` breaks survive. Avoid Unicode 11+ emoji (e.g., `🧱`) in release notes—older Android TV fonts miss them; stick to Unicode 6.0 (`✨`, `🎨`, `🔧`).
- **Decompiled POJO quirks**:
  - `NetworkManager.getVideoDetail(aid: Long?, bvid: String?, cb)` takes **`aid` first, `bvid` second**.
  - `VideoModel` (used in `SectionModel.episodes`) has `title`, **not** `long_title` (`EpisodeModel` has `long_title`).
  - `OwnerModel.mid` is `String`, not `Long`.
- **Read-only settings rows**: Pass `onClick = null` to `SettingsFragment.SettingRow` so the right `>` chevron (`R.id.image_arrow`) is hidden automatically.

## 4. Build & Release Conventions

- Run `scripts/verify.sh` (offline `testDebugUnitTest` + Release R8 `assembleRelease`) before pushing or completing a milestone; do **not** add `.github/workflows/*.yml`.
- **Release gate**: Never bump `versionCode`/`versionName`, tag `rvX.Y.Z`, or publish a GitHub Release without explicit user instruction. When releasing, bump `versionCode` (+1) and `versionName = "rvX.Y.Z"` in `app/build.gradle.kts`, tag `rvX.Y.Z`, and name the asset `BBLL-Revive-rvX.Y.Z.apk` (matches `AppUpdater` fallback).
