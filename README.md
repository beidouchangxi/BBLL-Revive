# BBLL Revive

![BBLL Revive](docs/screenshots/banner.png)

#### 一个第三方哔哩哔哩 TV 客户端（BBLL 重构维护版），仅供学习与交流使用。该应用仅作为个人兴趣开发，没有任何破解行为，只是对 B 站已有官方 API 进行封装，所有数据均直接来自 B 站官方接口，不包含任何第三方数据统计或崩溃上报 SDK。
#### A third-party Bilibili Android TV client (revived and maintained fork of BBLL), for learning and communication only. This application is developed as a personal interest with no cracking behavior — it simply encapsulates official Bilibili APIs, and includes no third-party analytics or crash-reporting SDKs.

🔗 [Releases 下载](https://github.com/beidouchangxi/BBLL-Revive/releases)

## ✨ 主要功能与亮点

### 📱 局域网手机投屏（哔哩必连 · `rv2.0.0` 新增）
遥控器在电视上打字搜视频太费劲？现在可以直接用**手机官方 B 站 App** 局域网投屏到 BBLL Revive：
- **原生高画质 + 弹幕**：自动解析手机投屏携带的视频 ID（支持普通视频、番剧、直播），由 TV 端使用自身登录态直接拉取 **1080P / 4K / 杜比** 流与弹幕，突破普通 DLNA 低画质、无弹幕的限制。
- **完整手机播控**：支持手机端实时同步播放进度、暂停/继续、拖动进度条、调节音量、连续切换下一个视频与停止退出。
- **开箱即用 & 可配置**：打开 App 自动开启局域网发现；支持在「设置 → 通用设置」中开关投屏、自定义设备名称，并内置实时调试台与网页日志页（`http://<TV_IP>:38589/debug`）。
- **已知限制说明**：手机 B 站投屏列表中不会标识为「云视听小电视官方投屏」（会显示在下方设备列表中并提示清晰度较低，但**不影响 TV 端实际播放的高清晰度与弹幕**）；暂不支持从手机客户端直接开关弹幕或切换清晰度（按 TV 端自身设置播放，可在电视端用遥控器随时调整），其余播放控制均正常可用。

### 🎬 大屏内容与播放体验
- **完整内容浏览**：首页推荐、热门、番剧（含新番时间表与全部番剧筛选）、影视、分区、关注动态、直播、历史记录、稍后再看、收藏夹及 UP 主空间。
- **专业播放器**：基于 Media3 ExoPlayer，支持 DASH 高码率/4K/HEVC/AV1、倍速、音轨/清晰度切换、高能进度条、跳过片头片尾、点播与直播实时弹幕（AkDanmaku）。
- **双栏树形选集**：同时支持单列表分P/合集以及「合集 + 多P」左右双栏树形选集，遥控器左右键无缝切换层级。
- **交互与搜索**：支持点赞/投币/收藏/三连、评论与楼中楼浏览；搜索页支持内置 T9/全键盘、手机扫码输入以及遥控器中键直唤 TV 系统输入法。
- **纯净轻量**：无广告、无第三方统计与崩溃上报 SDK，支持在设置中一键检查更新。

## Q&A

#### 软件收费吗？
BBLL Revive 是个学习交流应用，不存在收费内容。部分功能需要 B 站的会员才可以使用，仅需要开网页/手机端会员即可使用全部功能。大家还是多支持支持叔叔的会员，可以看 1080P 以上的视频。

#### 快进快退的操作
双击屏幕左右侧、拖动进度条、播放控件隐藏时按遥控器 D-Pad 按钮的左右键、多媒体遥控器上的快进快退按钮等方式。

#### 如何刷新当前页面
左侧点击高亮的 Tab，或点击顶部子分类 Tab /「全部动态」，即可带动画刷新当前页面。

#### 无法播放的问题
应用播放功能基于硬件解码，暂时未加入其他软件解码器。不敢保证所有设备都可以正常播放视频，播放失败可以尝试切换视频清晰度和视频编码来试试。

#### 系统要求
支持 Android 5.0（API 21）及以上的 Android TV、投影仪、电视盒子及平板设备。

## Screenshot

![Home](docs/screenshots/01_home.jpg)

![Category](docs/screenshots/02_category.jpg)

![Dynamic](docs/screenshots/03_dynamic.jpg)

![Live](docs/screenshots/04_live.jpg)

![History](docs/screenshots/05_me.jpg)

![Settings](docs/screenshots/06_settings.jpg)

![Tree Episodes](docs/screenshots/07_tree_episodes.png)
