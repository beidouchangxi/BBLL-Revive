# BBLL Revive — Maintainer Guide

> Concise module map, invariants, and gotchas for developers and AI coding agents working in `project/`.

## 1. Fast Change Routing

| Task / Feature | Primary File(s) |
| :--- | :--- |
| App entry, tabs, theme, fullscreen, multi-account, cast bridge, startup update check | `ui/MainActivity.kt`, `ui/MainAccountSessionController.kt`, `ui/MainCastBridge.kt` |
| Strongly-typed prefs SSOT (`"BLBL"` SP), cache LRU, quality/danmaku mappers, search history store | `data/prefs/AppPreferences.kt`, `data/prefs/SearchHistoryStore.kt` |
| Multi-account persistence (`"BBLL_ACCOUNTS"`) & switcher dialog | `data/account/AccountManager.kt`, `ui/dialog/AccountSwitchDialog.kt`, `ui/MainAccountSessionController.kt` |
| Unified UP / self profile card (uploads, dynamics, collections, date filter, quick-jump, focus) & followers | `ui/dialog/UserProfileDialog.kt`, `ui/dialog/profile/` (`ProfileHeaderController`, `ProfileVideosTabController`, `ProfileDynamicsTabController`, `ProfileCollectionsTabController`, `VideoDateFilterDialog`, `ProfileQuickJumpRail`, `ProfileFocusCoordinator`, `ProfileDynamicAdapter`, `ProfileCollectionAdapter`, `FollowersAdapter`), `ui/dialog/FollowersDialog.kt` |
| Dynamic feed & following UP rail (with live-room status and unfollow sync) | `ui/fragment/DynamicFragment.kt`, `ui/fragment/dynamic/` (`DynamicUpListLoader`, `DynamicUpListAdapter`) |
| Legacy Retrofit/OkHttp (frozen—do not add new endpoints here), WBI signing, cookie snapshot/restore | `network/NetworkManager.java`, `network/ApiService.java` |
| Coroutine Bilibili APIs & pure-JVM Gson parsers (all new HTTP endpoints go here) | `network/BiliExtApi.kt`, `network/BiliExtParsers.kt`, `network/GsonExt.kt` |
| Zero-dependency `seg.so` Protobuf danmaku decoder | `network/DanmakuSegDecoder.kt` |
| Player lifecycle, ExoPlayer, heartbeat, cast bridge | `ui/player/VideoPlayerFragment.kt` |
| Player sub-controllers (edit these instead of growing the fragment) | `PlayerStreamLoader.kt`, `PlayerHeartbeatReporter.kt`, `PlayerCastStateController.kt`, `PlayerMetadataController.kt`, `PlayerSubtitleBinder.kt`, `PlayerMediaSourceBuilder.kt`, `PlayerKeyDispatcher.kt`, `PlayerRelatedController.kt`, `DescV2Parser.kt`, `PlayerSettingsMenuController.kt`, `PlayerDanmakuController.kt`, `EpisodeTreeBuilder.kt`, `ContinuationPlanner.kt`, `StreamSelector.kt`, `SubtitleController.kt`, `HighEnergyBarController.kt`, `SkipClipController.kt`, `PlayerCommentsController.kt`, `SeekHudOverlay.kt` |
| Shared TV dialogs, image viewer, comments session/adapter, card mappers, grid focus & UI helpers | `ui/dialog/TvDialogs.kt`, `ui/dialog/TvImageViewer.kt`, `ui/comments/CommentsSessionController.kt`, `ui/dialog/DynamicCommentsDialog.kt`, `ui/adapter/CommentListAdapter.kt`, `ui/adapter/MediaCardMapper.kt`, `ui/adapter/SearchPillAdapter.kt`, `ui/view/GridFocusRecyclerView.kt`, `util/FormatUtils.kt`, `util/ImageUrlUtils.kt`, `util/UiMetricsExt.kt` |
| Settings sidebar & typed per-section preference builders | `ui/fragment/SettingsFragment.kt`, `ui/fragment/SettingsSectionBuilder.kt`, `res/layout/fragment_settings.xml` |
| Series lanes, all-series browser, dynamic year filter catalog & PGC launcher | `ui/fragment/SeriesLaneFragment.kt`, `ui/fragment/SeriesLaneAdapters.kt`, `ui/fragment/AllSeriesFragment.kt`, `ui/fragment/SeriesFilterCatalog.kt`, `ui/fragment/PgcEpisodeLauncher.kt` |
| In-app GitHub Release updater (API + HTML fallback) | `update/AppUpdater.kt` |
| Hardware codec / HDR / audio / RAM / storage detector | `util/DeviceCapabilityDetector.kt` |
| Theme palette (focus highlight, active accent, spinner tint, page bg, placeholders, surface tokens) | `util/ThemePalette.kt`, `res/values/styles.xml` |
| BiliLink LAN cast receiver, command dispatcher & LAN debug/log HTTP console | `cast/CastManager.kt`, `cast/CastCommandDispatcher.kt`, `cast/CastTcpServer.kt`, `cast/DebugHttpRouter.kt`, `cast/CastPayloadParser.kt`, `cast/ui/CastDebugDialog.kt`, `res/raw/debug_console.html` |
| Koin DI wiring (`NetworkManager`, `BiliExtApi`, `AppPreferences`, `AccountManager`, `AppUpdater`, `AppState`, `CastManager`) | `AppController.kt` |
| Local offline verification script (static hygiene guards + unit tests + Release R8 APK) | `scripts/verify.sh` |

All paths above are relative to `app/src/main/java/tv/bbll/revive/` (except `res/` and `scripts/`).

## 2. Hard Invariants (Do Not Break)

- **Upgrade compatibility**: Never rename SharedPreferences `"BLBL"` keys (locked by `AppPreferencesContractTest`), `"CookiePersistence"` (used by `PersistentCookieJar`), or `"BBLL_ACCOUNTS"`. Existing users must keep login sessions on in-place `adb install -r` / OTA upgrade.
- **Preferences SSOT**: Always read/write app settings via `AppPreferences` rather than raw `PrefUtil` keys. `AppState` holds runtime user session state only.
- **Multi-account isolation**: Adding a new account must call `networkManager.clearLocalCookies()` ONLY—never server-side `signOut()`—so other saved accounts stay valid. Always preserve `pendingRestoreAccount` so backing out of `SignInFragment` restores the prior account.
- **No raw threads / `HttpURLConnection`**: All new HTTP calls must go through `BiliExtApi` (coroutines + `networkManager.httpClient`). Freeze `NetworkManager.java` instead of growing it.
- **No `protobuf-java`, `MultiDex`, or `jniLibs/libgdx.so`**: `minSdk = 21` supports native multi-dex; `seg.so` uses `DanmakuSegDecoder`; `libgdx.so` is bundled inside `com.kuaishou:akdanmaku:1.0.3`.
- **Theme color contract** (`styles.xml` + `ThemePalette.kt`):
  - **Focused (TV remote cursor)**: Always unified high-saturation purple (`#DD7C4DFF` in XML `?colorControlHighlight`, `#FF7C4DFF` in `ThemePalette.focusHighlightColor`).
  - **Active / Selected**: Always theme-matched via `ThemePalette.activeHighlightColor` / `ThemePalette.accentTextColor` (`#66D87A96` / `#FFFB7299` in `Theme.Blbl.Pink`, `#FF4A4A4A` / `#FFE6E6E6` in `Theme.Blbl.Gray`, `#FF383D4A` / `#FFE0E4EC` in `Theme.Blbl.Dark`).
  - **Fullscreen overlays, spinners & placeholders**: Always route through `ThemePalette.applyPageBackground` / `spinnerTintColor` / `videoPlaceholderRes` / `roundedDrawable` / `bindFocusBackground`.
- **Network security**: `res/xml/network_security_config.xml` defaults to `cleartextTrafficPermitted="false"`, whitelisting only `localhost`, `127.0.0.1`, `bilivideo.com`, `bilivideo.cn`, `hdslb.com`, `biliapi.net`.

## 3. Non-Obvious Gotchas (Save Trial-and-Error)

- **TV dialogs**: Prefer `TvDialogs` (`showOptionList`, `showConfirm`, `showScrollableText`, `createPanel` + `showWithWidthRatio` + `attachDpadScroll` / `attachDpadScrollToView`) instead of raw `Dialog` / `AlertDialog`. Raw `Dialog` ignores `container.layoutParams.width` unless `window?.setLayout(...)` is called **after** `dialog.show()`, and `ScrollView` needs `isScrollbarFadingEnabled = false` + `KEYCODE_DPAD_UP/DOWN` interception.
- **Static hygiene guards**: `scripts/verify.sh` enforces no `GlobalScope`, no `org.json.*` in Kotlin files (use Gson `JsonParser`/`JsonObject` + `GsonExt`), no direct `PrefUtil.` calls outside `AppPreferences`/`AppState`/`NetworkManager`, and no bare `.printStackTrace()` (use `AppLog.w/e`).
- **In-app LAN log & debug HTTP endpoints** (`cast/DebugHttpRouter.kt`, served by `CastTcpServer` on default port `38589` when cast service is running): Useful for inspecting runtime logs on TV devices whose ROM restricts `adb logcat`. Available paths on `http://<device-ip>:38589`: `/debug` or `/logs` (HTML console), `/logs.txt` (supports `?level=D|I|W|E&q=...`), `/logs.json` (supports `?since=<seq>&level=...&q=...`), `/logs/crash`, `/logs/logcat`, `/debug.json`, and `/logs/clear` / `/debug/clear` / `/logs/crash/clear`.
- **Dynamic dimen lookup**: `HighEnergyProgressView.java` looks up `@dimen/px20` dynamically via `getResources().getIdentifier("px20", "dimen", ...)`. Never prune `px20` from `res/values/dimens.xml`.
- **Offline Gradle cache**: Do not enable `buildFeatures.viewBinding = true` without first caching `androidx.databinding:viewbinding`—the local offline toolchain under `../tools/.gradle` does not include it. Also keep explicit `androidx.activity:activity-ktx:1.9.2` and `androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.5` in `app/build.gradle.kts` to pin transitive versions to the offline cache.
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
