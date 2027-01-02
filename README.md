<a id="top"></a>

<p align="center">
  <a href="docs/preview/orangeplayer.jpg">
    <img src="docs/preview/orangeplayer.jpg" alt="OrangePlayer 橘子播放器 · 橘瓣 UI 2.0" width="100%">
  </a>
</p>

# OrangePlayer 橘子播放器

<p align="center">
  <strong>面向 Android 的多内核视频播放器 SDK</strong><br>
  多播放内核 · 单实例全屏 · 橘瓣 Compose UI 2.0 · 字幕与扩展包
</p>

<p align="center">
  <a href="https://central.sonatype.com/artifact/io.github.706412584/orangeplayer"><img src="https://img.shields.io/maven-central/v/io.github.706412584/orangeplayer.svg" alt="Maven Central"></a>
  <img src="https://img.shields.io/badge/Android-API%2023%2B-3DDC84.svg" alt="Android API 23+">
  <img src="https://img.shields.io/badge/UI-%E6%A9%98%E7%93%A3%20Compose%202.0-FF8B50.svg" alt="橘瓣 Compose UI 2.0">
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue.svg" alt="Apache License 2.0"></a>
</p>

<p align="center">
  <a href="#quick-start">快速开始</a> ·
  <a href="#features">能力一览</a> ·
  <a href="#docs">架构与文档</a> ·
  <a href="#preview">实机预览</a> ·
  <a href="#recent">近期版本</a> ·
  <a href="#extensions">扩展包</a> ·
  <a href="#faq">FAQ 与混淆</a> ·
  <a href="#license">License</a>
</p>

> **先确认版本与分支：** Maven Central 当前正式版是 **2.1**，已包含 **橘瓣 Compose UI 2.0**：`OrangevideoView` 默认装配唯一控制层，核心最低 **API 23**，旧点播控件已移除。需要旧点播控件、TV 旧控制层或 API 14–22，请使用 [`release/1.x-legacy`](https://github.com/706412584/orangeplayer/tree/release/1.x-legacy)（基于 1.5.7）。

OrangePlayer 是基于 [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer) 的 Android 视频播放器 SDK，提供系统、ExoPlayer、IJK、阿里云和 MPV 多套内核，以及网页嗅探、M3U8 去广告、弹幕、字幕与 AI 字幕、种子边下边播、投屏、画中画、视频下载与扩展包管理。当前版本把手机端点播从多套 XML 控件统一为**单实例橘瓣 Compose 控制层**，同时保留 Java + XML 的宿主接入方式。

[GitHub](https://github.com/706412584/orangeplayer) · [Gitee 镜像](https://gitee.com/wu-yongchengsvip/orangeplayer) · [v2.1 发布页](https://github.com/706412584/orangeplayer/releases/tag/v2.1) · [UI 2.0 迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md)

---

<a id="quick-start"></a>

## 一、快速开始

### 环境与分支

| 项目 | `main` 源码 / UI 2.0 | 说明 |
| --- | --- | --- |
| Android | `minSdk 23`，`compileSdk 36`，`targetSdk 36` | API 14–22 与旧控件在 `release/1.x-legacy` |
| 构建环境 | JDK 17，Gradle 8.13，Android Gradle Plugin 8.12.0 | 核心使用 Kotlin 2.2.21，字节码目标 Java 11 |
| MPV 内核 | Android 8.0+（API 26+） | 可选模块，不随核心 AAR 默认打包 |
| UI 接入方式 | `OrangevideoView` 自动挂载 `CitrusPlayer` | 仍是 View 宿主，Java/XML 工程无需改用 Kotlin 或 Compose 写页面 |

<a id="demo"></a>

### 构建并运行 Demo

想直接看橘瓣 UI 2.0、下载管理和播放器测试台，建议先跑仓库自带的 `:app`：

```bash
git clone https://github.com/706412584/orangeplayer.git
cd orangeplayer

# macOS / Linux
./gradlew :app:assembleDebug

# Windows
gradlew.bat :app:assembleDebug
```

产物在 `app/build/outputs/apk/debug/app-debug.apk`。首次构建需要准备 JDK 17 与 Android SDK（`compileSdk 36`）。

- Demo 的 Debug 默认只打包 `arm64-v8a`；多 ABI 用 `-PorangeAppDebugAbis=arm64-v8a,armeabi-v7a`。
- 默认 APK 为按需下载原生组件的 slim 形态；加 `-PorangeFullNativeLibs=true` 可把可选 so 一并打进 APK，用于对比或离线演示。
- Demo 的下载与管理入口均在「测试台」内；测试台修改播放状态后可直接切回播放列表查看真实界面。

### 在已有工程中接入

**使用 Maven Central 正式版 2.1**（已包含橘瓣 UI 2.0，核心 `minSdk 23`）：

```groovy
// settings.gradle：确认仓库包含 mavenCentral()
dependencyResolutionManagement {
    repositories {
        google()
        mavenCentral()
    }
}

// app/build.gradle
dependencies {
    implementation 'io.github.706412584:orangeplayer:2.1'

    // 可选播放内核，不在核心 POM 中，按需选择：
    implementation 'io.github.706412584:gsyVideoPlayer-exo_player2:2.1'
    // implementation 'io.github.706412584:gsyVideoPlayer-ex_so:2.1' // 或按 ABI 引入 armv64 / armv7a / x86 / x86_64
}
```

核心 2.1 的 POM 已带上 `gsyVideoPlayer-base`、`gsyVideoPlayer-proxy_cache`、`gsyVideoPlayer-java`、`orange-downloader`、`orange-ffmpeg` 以及 Compose Foundation 等 UI 2.0 运行依赖。`gsyVideoPlayer-ex_so` 与按 ABI 拆分的 `gsyVideoPlayer-armv64 / armv7a / x86 / x86_64` **二选一**，不要同时引入。需要 API 14–22 或旧点播控件请使用 1.5.7 / `release/1.x-legacy`。

**接入当前 `main` 源码的 UI 2.0** 时，直接依赖仓库里的核心模块（目录拼写就是 `palyerlibrary`）：

```groovy
dependencies {
    implementation project(':palyerlibrary')
}
```

Compose 源码、依赖和单测已经并入 `:palyerlibrary`，不再有独立的 Compose 模块。宿主只写 Java/XML 也不需要额外应用 Compose 插件。源码工程可直接对照 [app/build.gradle](app/build.gradle) 与 [OrangeApplication.java](app/src/main/java/com/orange/player/OrangeApplication.java)。

### 播放第一条视频

> 下面示例按 **SDK 2.1 / 橘瓣 UI 2.0** 接入，使用自动装配的 `CitrusPlayer`。Maven Central 2.1 正式版已包含 `getComposeUi()` 与 2.0 控制层；1.5.7 及更早版本没有这些 API，不要直接套用这段代码到旧版本。

`res/layout/activity_player.xml`：

```xml
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent"
    android:layout_height="match_parent">

    <LinearLayout
        android:orientation="vertical"
        android:layout_width="match_parent"
        android:layout_height="match_parent">
        <com.orange.playerlibrary.OrangevideoView
            android:id="@+id/video_view"
            android:layout_width="match_parent"
            android:layout_height="wrap_content" />
        <!-- 可选：标准屏的播放列表和设置面板容器 -->
        <FrameLayout
            android:id="@+id/player_details"
            android:layout_width="match_parent"
            android:layout_height="0dp"
            android:layout_weight="1" />
    </LinearLayout>

    <!-- 单实例全屏容器，始终放在页面根布局最后 -->
    <FrameLayout
        android:id="@+id/player_fullscreen_container"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:background="@android:color/black"
        android:visibility="gone" />
</FrameLayout>
```

`PlayerActivity.java`：

```java
import com.orange.player.compose.CitrusPlayer;
import com.orange.playerlibrary.OrangeVideoController;
import com.orange.playerlibrary.OrangevideoView;

public class PlayerActivity extends AppCompatActivity {
    private OrangevideoView video;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_player);

        video = findViewById(R.id.video_view);
        video.setFullscreenContainer(findViewById(R.id.player_fullscreen_container));

        OrangeVideoController controller = video.getVideoController();
        CitrusPlayer ui = video.getComposeUi(); // 自动装配，不要手动 new
        if (ui != null) {
            ui.setHost(findViewById(R.id.player_details), null, null, null, null, null);
        }

        controller.setVideoTitle("示例视频");
        video.setUp("https://example.com/video.mp4", true, "示例视频");
        video.post(video::startPlayLogic);
    }
}
```

联网播放需声明 `android.permission.INTERNET`，其余权限按播放内核、本地选择、投屏等功能参考 [AndroidManifest.xml](app/src/main/AndroidManifest.xml)。

上面只演示最小起播。**硬件返回键逐级关闭面板 / 退出全屏、`onConfigurationChanged`、`onActivityResult`、画中画回调与 `onDestroy()` 释放顺序**都需要补齐；带完整回调的宿主绑定请直接参考 [UI 2.0 迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md)。有请求头的播放源用 `video.setUrl(url, headers)`，不要把鉴权头丢掉。

---

<a id="features"></a>

## 二、能力一览

| 方向 | 能力 |
| --- | --- |
| 播放内核与解码 | 系统 MediaPlayer、ExoPlayer（Media3）、IJK、阿里云、MPV（可选）；运行时选择内核与软硬解；GL 滤镜与 MPV 画质增强 |
| 橘瓣 Compose UI | 标准竖屏、竖屏全屏、横屏全屏三种控制台；单实例切换不重启播放；亮度/音量/进度手势、长按倍速、播放锁、底部进度与画中画 |
| 播放列表 | 选集列表、顺序/单集循环/播完暂停；播放历史与进度续播；选集去重追加、空槽位容错 |
| 网络与媒体 | HTTP(S)、本地文件、HLS/M3U8；M3U8 去广告；代理缓存边看边存；网页视频嗅探与 MSE 录制 |
| 字幕与文本 | 内嵌/外挂字幕；SRT/VTT 网络字幕；字号、字幕延迟；MPV 音画延迟；批量语音生成字幕、OCR 硬字幕识别与翻译 |
| 弹幕与投屏 | DanmakuFlameMaster 弹幕显示、发送与参数设置（可选依赖）；DLNA 投屏（可选依赖） |
| 种子播放 | `.torrent` / 磁力链接边下边播，基于 libtorrent4j（可选组件） |
| 视频下载 | 橘瓣下载选集面板：当前源、多选、全选/取消全选；任务管理：进度、暂停/继续、重试、删除确认、完成项本地回放 |
| 扩展包管理 | 按需下载播放内核 so、FFmpeg 合并、种子、语音、OCR 与翻译组件；区分内置组件和可删除的下载组件 |

### 播放内核

| 内核 | 依赖 | 适用场景 |
| --- | --- | --- |
| 系统 MediaPlayer | 核心内置 | 零额外 so、包体最小，基础格式播放 |
| ExoPlayer（Media3） | `gsyVideoPlayer-exo_player2` | 格式与字幕支持较全，适合作为默认增强内核 |
| IJK | `gsyVideoPlayer-ex_so` 或按 ABI 模块 | FFmpeg 解码、协议面广；`ex_so` 支持加密视频且包含全架构 |
| 阿里云 | `gsyVideoPlayer-aliplay` | 商业播放场景、低延迟直播；需按 SDK 要求配置额外依赖与 License |
| MPV | `orangeplayer-mpv`，运行时配合 `libmpv` | Android 8.0+，libplacebo 渲染、Anime4K 超分与画面滤镜 |

各内核的依赖坐标、切换方式与限制见 [播放内核切换指南](docs/PLAYER_ENGINES.md)。

### 常用入口速查

- **网页嗅探**：`VideoSniffing.startSniffing(context, url, headers, callback)`；MSE 录制使用 `VideoSniffing.startRecording(context, outDir)` / `stopRecording()`（返回录制文件列表）。见 [VideoSniffing.java](palyerlibrary/src/main/java/com/orange/playerlibrary/VideoSniffing.java)。
- **M3U8 去广告**：`com.orange.playerlibrary.M3U8AdManager.getInstance(context).setEnabled(true)`；设置面板的开关会同时写入 `PlayerSettingsManager.isAdRemovalEnabled` 并在下次启动恢复，下载时也会按该开关处理清单。
- **种子边下边播**：`video.playMagnet(magnetUri, saveDir, callback)` / `video.playTorrent(torrentFile, saveDir, callback)`，停止用 `video.stopTorrent()`；需要先安装种子播放组件，应用启动时别忘了 `NativeLibManager.install(this)`。
- **视频下载**：内置面板按原始地址去重并携带对应源的请求头；宿主监听可通过 `VideoEventManager.ControlAction.DOWNLOAD` 发起，任务列表可通过 `video.getComposeUi().showDownloadManager()` 独立打开（尊重 `setOnDownloadClickListener()` 与下载总开关）。

### 橘瓣 UI 2.0 的当前范围

播放控制、选集、倍速、画面、字幕、扩展包、定时关闭、片头片尾及视频下载/管理默认由 Compose 页面提供。弹幕输入与设置、语音/OCR/AI 二级设置、语言与模型选择、扫描区域编辑、任务进度与确认、嗅探结果、投屏选择与控制，以及 Demo 历史/更多测试也已接入同一控制层。**系统权限窗和文件选择器保持系统流程；Demo 测试台主体仍为宿主 Material View，旧接口的无 Compose 回退代码仍保留。** UI 接入不代表实际电视投屏、语音模型或翻译链路已全部完成设备验收。完整边界和迁移排查见 [UI 2.0 迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md)。

---

<a id="docs"></a>

## 三、架构与文档

### 模块结构（`main`）

| 模块 | 作用 |
| --- | --- |
| `:app` | Java Demo、播放器测试台、Application/Manifest 接入示例 |
| `:palyerlibrary` | SDK 核心：`OrangevideoView`、`OrangeVideoController`、`VideoEventManager`、橘瓣 Compose 控制层、下载面板、扩展管理器 |
| `:orange-downloader` | 下载队列、任务状态持久化、分片/HLS 下载与合并调度 |
| `:orange-ffmpeg` | 精简 FFmpeg 工具，用于下载后的合并 |
| `:orange-player-session` | 前台服务 / MediaSession 适配 |
| `:orangeplayer-mpv` | 可选的 MPV 播放内核封装 |
| `:orangeplayer-sherpa` | 可选的 sherpa-onnx 批量语音识别组件 |
| `:libmpv-central` | libmpv AAR 的坐标再分发模块 |
| `com.shuyu.gsyvideoplayer` 系列 | 仓库内置的 GSYVideoPlayer v16 源码模块：base、proxy_cache、java、ExoPlayer/Ali 内核及 IJK so |

```text
OrangevideoView（XML / Java）
   └─ CitrusPlayer（橘瓣 Compose，唯一控制层）
        ├─ Playback / 面板 / 设置 / 字幕 / 下载管理
        ├─ FullscreenHelper（NORMAL / PORTRAIT / LANDSCAPE，单实例）
        └─ OrangeVideoController / VideoEventManager
             ├─ 字幕、弹幕、M3U8 去广告、嗅探、下载、投屏、扩展包
             └─ GSYVideoPlayer 内核：系统 / ExoPlayer / IJK / AliPlayer / MPV
```

### 文档索引

| 文档 | 内容 |
| --- | --- |
| [UI 2.0 迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md) | 默认装配、宿主容器与回调、生命周期、下载入口、仍为原生的界面清单、验收与回退 |
| [API 参考](docs/API.md) | `OrangevideoView`、控制器、字幕、设置、监听器与下载接口 |
| [播放内核切换](docs/PLAYER_ENGINES.md) | 五套内核的依赖、切换和常见问题 |
| [全屏重构](docs/features/FULLSCREEN_REARCHITECTURE.md) | 单实例三态全屏的设计与容器契约 |
| [字幕功能](docs/features/subtitle.md) / [OCR 字幕](docs/OCR_GUIDE.md) / [语音字幕](docs/SPEECH_RECOGNITION.md) | 外挂字幕、OCR 识别翻译与批量语音转字幕 |
| [投屏指南](docs/CAST_GUIDE.md) / [播放历史](docs/features/play-history.md) / [视频截图](docs/features/screenshot.md) | DLNA 投屏、续播记忆与截图 |
| [更新日志](docs/CHANGELOG.md) | 每次版本的具体改动与修复证据 |
| [常见问题](docs/FAQ.md) / [完整示例](docs/EXAMPLES.md) / [项目结构](docs/STRUCTURE.md) | 排查、集成示例与目录说明 |
| [TV 快速开始](docs/TV_QUICK_START.md) | 旧 TV 控制层参考；当前 `main` 不再构建 TV 示例，TV 请使用 `release/1.x-legacy` |

部分 `docs/` 下的设计文档写于 1.x 阶段（例如旧点播控件、Vosk 语音方案或早期版本号），可能与当前源码不一致。以 [迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md)、[CHANGELOG](docs/CHANGELOG.md) 和同分支源码为准。

---

<a id="preview"></a>

## 四、实机预览

以下截图来自 **黑鲨 SKW-A0（Android 10，竖屏 1080×2340 / 横屏 2340×1080）** 上的仓库 Demo。外层手机壳是围绕实机截图绘制的预览框；下载任务与离线/本地回环播放使用的是本地测试样片，不是预置在线片源。点击图片可查看原图。

<p align="center">
  <a href="docs/preview/player.jpg"><img src="docs/preview/player.jpg" width="260" alt="橘瓣标准播放页"></a>
  <a href="docs/preview/portrait.jpg"><img src="docs/preview/portrait.jpg" width="260" alt="橘瓣竖屏全屏"></a>
  <a href="docs/preview/demo.jpg"><img src="docs/preview/demo.jpg" width="260" alt="播放器测试台"></a>
</p>
<p align="center"><sub>标准播放页与播放列表 · 竖屏全屏手势控制 · 重排后的播放器测试台</sub></p>

<p align="center">
  <a href="docs/preview/download.jpg"><img src="docs/preview/download.jpg" width="260" alt="下载视频选集面板"></a>
  <a href="docs/preview/tasks.jpg"><img src="docs/preview/tasks.jpg" width="260" alt="下载管理面板"></a>
  <a href="docs/preview/extensions.jpg"><img src="docs/preview/extensions.jpg" width="260" alt="扩展包管理面板"></a>
</p>
<p align="center"><sub>下载视频多选 · 下载管理（进行中与已完成）· 扩展包管理（内核与功能组件）</sub></p>

<p align="center">
  <a href="docs/preview/settings.jpg"><img src="docs/preview/settings.jpg" width="400" alt="横屏播放设置抽屉"></a>
  <a href="docs/preview/subtitles.jpg"><img src="docs/preview/subtitles.jpg" width="400" alt="横屏字幕设置抽屉"></a>
</p>
<p align="center"><sub>横屏播放设置 · 横屏字幕设置</sub></p>

---

<a id="recent"></a>

## 五、近期版本

### v2.1（2027-01-02，Maven Central 当前正式版）

- 修复磁力/种子播放无法起播与 libtorrent4j 2.x 崩溃；种子边下边播恢复真流式：顺序下载不再乱序，mp4 的 moov 在文件尾时经 time-critical 通道插队，无需等整个文件下完（实测 Cosmos Laundromat 下载 1% 即起播、全程无缓冲）。
- 本地代理只绑定 IPv4 127.0.0.1、文件名 URL 编解码、按 piece 位图等待未下载区间；Compose 加载层实时显示磁力解析/下载进度与网速；切换播放源自动停止旧种子任务。

完整内容见 [CHANGELOG](docs/CHANGELOG.md) 与 [v2.1 Release](https://github.com/706412584/orangeplayer/releases/tag/v2.1)。

### v2.0（2027-01-02）

- 橘瓣 Compose UI 2.0 并入核心 `:palyerlibrary`：`OrangevideoView` 默认装配唯一的 `CitrusPlayer`，标准屏、竖屏全屏和横屏全屏共享同一实例与播放会话；核心 `minSdk 23`，旧点播控件已移除，API 14–22 与旧 UI 保留在 `release/1.x-legacy`。
- 弹幕、语音/OCR/AI 设置、语言包、扫描区域编辑、嗅探、投屏、历史与诊断等二级界面迁移为 Compose，复用原播放业务。
- 下载与下载管理适配为新版面板：默认仅勾选当前可下载源，支持多选、暂停/继续/重试、跨进程恢复任务、完成后本地回放，删除前二次确认；补齐任务恢复、断点续传与 HLS 合并边界处理。
- 合并上游 GSYVideoPlayer v16.0.0；Demo 重构为播放源卡片 +「播放 / 选集 / 弹幕字幕 / 工具」四个标签页，新增橘瓣 2.0 自适应启动图标。

完整内容、验证与兼容边界见 [CHANGELOG](docs/CHANGELOG.md) 与 [v2.0 Release](https://github.com/706412584/orangeplayer/releases/tag/v2.0)。

### v1.5.7（2026-10-11，1.x 旧 UI / API 14–22 分支）

- 新增 MSE 录制模式，可录制 `blob:` 视频的 fMP4 分片；完善网页嗅探结果排序、超时收尾与嗅探结果下载入口。
- 新增选集去重追加 API、选集空槽位容错与 `clearEpisodeList` 等门面能力。
- 全屏切换改为三态单实例状态机，修复快速旋转 / 切换产生的重复实例与黑屏问题。
- 修复加密 HLS 下载缺少 `EXT-X-KEY` 密钥、续传丢失密钥及明文误判为 AES 的问题，并补齐下载任务合并恢复的多个边界。

完整内容、修复证据和升级说明见 [CHANGELOG](docs/CHANGELOG.md) 与 [v1.5.7 Release](https://github.com/706412584/orangeplayer/releases/tag/v1.5.7)。

---

<a id="extensions"></a>

## 六、扩展包与按需原生组件

Demo 默认以 **slim** 形态构建：可选内核和 AI 组件的 `.so` 不打进 APK，首次使用某项能力时在「播放设置 → 扩展包管理」按需下载，下载源按 Gitee / 镜像 / GitHub 依次回退并支持断点续传。`-PorangeFullNativeLibs=true` 构建的 **full** 版本会把 so 全部内置，安装即用，但体积很大；GitHub Release 同时提供两种 APK，Gitee 受单附件 100MB 限制，full APK 请从 GitHub 下载。

宿主接入时，在 `Application.onCreate()` 调用 `NativeLibManager.install(this)`，它只加载当前已存在的组件，**不会自动联网下载，也不会阻塞启动**：

```java
try {
    NativeLibManager.install(this);
} catch (Throwable error) {
    Log.w(TAG, "可选原生组件加载失败，功能入口会提示安装", error);
}
```

「扩展包管理」管理的是内核 so 和系统能力组件（种子、语音识别、OCR、翻译、FFmpeg 合并等），与视频任务的「下载管理」不是同一个入口。自定义宿主如果启用弹幕、投屏、OCR、翻译或种子播放，需要在宿主的 `build.gradle` 中补齐对应的可选依赖，参考 [app/build.gradle](app/build.gradle) 与 [palyerlibrary/build.gradle](palyerlibrary/build.gradle)。

---

<a id="faq"></a>

## 七、常见问题与混淆

### 常见问题

- **引入 1.5.5 解析依赖失败？** v1.5.5 只发布了主模块，缺少同版本传递依赖；请使用 **1.5.6 或更高版本（当前 2.1）**，并确认 `settings.gradle` 包含 `mavenCentral()`。
- **为什么依赖 1.5.7 看不到橘瓣 UI 2.0 或新版下载管理？** 橘瓣 UI 2.0 从 **2.0** 起随 AAR 发布，1.5.7 只保留旧点播界面；请升级到 `orangeplayer:2.1` 并按[迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md)补齐宿主生命周期回调。
- **IJK 的 so 报重复冲突？** `gsyVideoPlayer-ex_so`（全架构、支持加密视频）与 `gsyVideoPlayer-armv64 / armv7a / x86 / x86_64` 只能选一种。
- **还能用 API 14–22 或 TV 旧界面吗？** 当前 `main` 只包含手机端橘瓣 UI，核心为 `minSdk 23`。旧版 SDK 与 TV 示例请查看 [`release/1.x-legacy`](https://github.com/706412584/orangeplayer/tree/release/1.x-legacy)。
- **哪些页面仍保留系统或旧 View？** 系统权限窗、系统文件选择器不替换；Demo 测试台主体仍为宿主 Material View。弹幕、语音/OCR/AI 设置与任务提示、嗅探、切核补装、投屏、历史及更多测试已走 Compose。无 Compose 实例或宿主显式创建旧 Dialog 时仍有原生回退。详见[迁移指南](docs/COMPOSE_UI_V2_MIGRATION.md)。
- **语音字幕到底用 Vosk 还是 sherpa-onnx？** 当前主干批量语音字幕使用 `:orangeplayer-sherpa`（sherpa-onnx，可选）；旧文档里的 Vosk 与旧 UI 说明属于历史方案。

### 混淆配置

核心 AAR 已通过 `consumer-rules.pro` 保留 JNI、反射加载、JS 桥接与可选内核/扩展所需的类，通常无需再复制旧版的全量 ProGuard 规则。只有复制并使用 Demo 中的 iApp 门面（`test/VideoPlayerManager.java`，**不在 AAR 内**）时，需要额外保留：

```proguard
-keep class com.orange.player.VideoPlayerManager { public *; }
```

---

## 贡献与反馈

欢迎提交 Issue 和 Pull Request。反馈播放问题时请附上：设备型号与 Android 版本、使用的播放内核、复现步骤，以及去除鉴权链接后的最小日志。

- 作者 QQ：706412584
- QQ 群：630713969

## 致谢

- [GSYVideoPlayer](https://github.com/CarGuo/GSYVideoPlayer)（播放器核心与控件基础）
- [Media3 / ExoPlayer](https://github.com/androidx/media)、[ijkplayer](https://github.com/bilibili/ijkplayer)
- [DanmakuFlameMaster](https://github.com/bilibili/DanmakuFlameMaster)、[Tesseract4Android](https://github.com/adaptech-cz/Tesseract4Android)、[ML Kit Translate](https://developers.google.com/ml-kit/language/translation)
- [UaoanDLNA](https://github.com/uaoan/UaoanDLNA)、[sherpa-onnx](https://github.com/k2-fsa/sherpa-onnx)、[libtorrent4j](https://github.com/aldenml/libtorrent4j)、[libmpv](https://github.com/mpv-player/mpv)

<a id="license"></a>

## License

[Apache License 2.0](LICENSE)
