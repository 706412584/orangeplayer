# OrangePlayer UI 2.0 迁移指南：从 XML 控件到橘瓣 Compose

适用于已有 `OrangevideoView` 的 **Android 手机端点播页**。2.0 将橘瓣 Compose 并入核心 `:palyerlibrary`，`OrangevideoView` 默认装配 Compose 控制层；旧点播控件 `PrepareView`、`TitleView`、`VodControlView`、`CompleteView`、`ErrorView`、`LiveControlView`、`GestureView` 已从 2.0 分支移除。完整接入见 [MainActivity.java](../app/src/main/java/com/orange/player/MainActivity.java)、[OpenWithActivity.java](../app/src/main/java/com/orange/player/OpenWithActivity.java) 和 [activity_main.xml](../app/src/main/res/layout/activity_main.xml)。

**先判断是否需要迁移：**

- 本仓库的 `:app` 主播放页和外部打开页已使用默认 2.0 控制层，不要再手动创建第二个 `CitrusPlayer`。
- 核心 `minSdk 23`。需要 API 14–22、旧 UI 或旧 TV 控制层的宿主使用 `release/1.x-legacy` 分支（基于 1.5.7）；本分支不再包含 `:app-legacy`、`:app-tv` 构建。
- **SDK 2.0 起已发布到 Maven Central（当前 2.1）**：坐标为 `io.github.706412584:orangeplayer:2.1`，橘瓣 Compose 已随核心 AAR 提供；旧版 1.x（例如 1.5.7）不包含 `getComposeUi()` 与 2.0 控制层，只升级旧版 AAR 的版本号而不迁移宿主生命周期也不够。源码接入与 Maven 接入的完整步骤见下文。

## 1. 默认装配与替换点

| 原来的做法 | 2.0 做法 |
| --- | --- |
| XML 使用 `com.orange.playerlibrary.OrangevideoView` | 继续使用同一个 `OrangevideoView`；`CitrusVideoView` 只保留为兼容别名，不再要求切换 XML 类 |
| 新建 controller，调用 `addDefaultControlComponent(...)` | 复用 `video.getVideoController()`；控制层由 `OrangevideoView` 自动创建。`addDefaultControlComponent()` 保留为幂等兼容入口，只设置标题并初始化弹幕，不创建旧 `VodControlView` |
| 通过 `getTitleView()`、`getVodControlView()` 改文字或模拟点击 | 这些旧控件类及 getter 已移除。标题用 `controller.setVideoTitle()`，选集和业务动作走 `VideoEventManager` |
| 标准屏和全屏各建一个播放器 | 同一个 View 切换容器；标准屏详情可挂在 `player_details`，没有该容器时设置面板走播放器内覆盖层 |
| 宿主直接处理返回、退出全屏 | 先调用 `ui.handleBack()`；只有返回 `false` 才交给宿主 |
| 销毁时只调 `video.release()` | 先 `ui.dispose()` 解绑控制层，再释放宿主持有的播放器及相关资源 |

`OrangevideoView` 在初始化时创建唯一的 `CitrusPlayer`（可通过 `video.getComposeUi()` 获取），并移除自身旧点播控件。**每个播放器只绑定一个控制层**，不要在 `onResume()`、横竖屏切换或 Compose 重组时重新创建 `CitrusPlayer`。当前接入方式是 Android View 宿主，不是对外暴露的 `@Composable` 播放器函数。

## 2. 接入核心模块

2.0 的 Compose 源码、Compose 依赖和单测已经合并进 `:palyerlibrary`，**不再有独立的 `:orange-player-compose` 模块**。手机宿主只需依赖核心库（本仓库的 `:app` 已经这样配置）：

```groovy
// 手机宿主的 build.gradle
dependencies {
    implementation project(':palyerlibrary')
}
```

[核心构建配置](../palyerlibrary/build.gradle) 已启用 Kotlin 2.2.21 和 Compose，核心 `minSdk 23`、`compileSdk 36`，JDK 17 运行 Gradle，Java/Kotlin 字节码目标 11。只从 Java 调用的宿主不必改写成 Kotlin。若单独移植源码，还要带上同一分支的 `OrangevideoView` 首帧/手势钩子、`VideoEventManager` 业务接口，以及字幕、扩展回调修复。

## 3. 调整布局和 Activity

### 3.1 预留区域

`OrangevideoView` 默认已经是 2.0 控制层。标准屏使用 `wrap_content` 时按宽度计算 16:9 高度。`player_details` 和 `demo_tools` 都是可选宿主容器：前者承载列表与标准屏设置，后者放宿主的调试工具；缺失时播放器仍可工作，设置面板在播放器内覆盖层打开。全屏容器放在根布局最后，**不要放进播放器内部或滚动列表**。

```xml
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    android:layout_width="match_parent" android:layout_height="match_parent">

    <LinearLayout android:orientation="vertical"
        android:layout_width="match_parent" android:layout_height="match_parent">
        <com.orange.playerlibrary.OrangevideoView
            android:id="@+id/video_view"
            android:layout_width="match_parent" android:layout_height="wrap_content" />
        <!-- 可选：标准屏播放列表与设置面板 -->
        <FrameLayout android:id="@+id/player_details"
            android:layout_width="match_parent" android:layout_height="0dp"
            android:layout_weight="1" />
        <!-- 可选：宿主调试工具 -->
        <LinearLayout android:id="@+id/demo_tools" android:orientation="vertical"
            android:layout_width="match_parent" android:layout_height="0dp"
            android:layout_weight="1" android:visibility="gone">
            <Button android:id="@+id/close_demo_tools" android:text="返回播放列表"
                android:layout_width="match_parent" android:layout_height="wrap_content" />
        </LinearLayout>
    </LinearLayout>

    <FrameLayout android:id="@+id/player_fullscreen_container"
        android:layout_width="match_parent" android:layout_height="match_parent"
        android:background="@android:color/black" android:visibility="gone" />
</FrameLayout>
```

### 3.2 绑定宿主容器与回调（可选）

`OrangevideoView` 会在构造时自动创建 `CitrusPlayer`。宿主只需在 `setContentView()` 后取回它，按需要配置标准屏容器、工具区和回调；不配置也能播放和打开全屏面板。

```java
import androidx.activity.OnBackPressedCallback;
import com.orange.player.compose.CitrusPlayer;
import com.orange.playerlibrary.OrangeVideoController;
import com.orange.playerlibrary.OrangevideoView;
import com.orange.playerlibrary.PlayerSettingsManager;
import java.util.ArrayList;
import java.util.HashMap;
```

```java
private OrangevideoView video;
private OrangeVideoController controller;
private CitrusPlayer ui;

private void bindPlayer(String title, String url, ArrayList<HashMap<String, Object>> episodes,
                        Runnable pickFile, Runnable history) {
    video = findViewById(R.id.video_view);
    video.setFullscreenContainer(findViewById(R.id.player_fullscreen_container));
    controller = video.getVideoController();
    ui = video.getComposeUi(); // 自动装配，不需要 new CitrusPlayer(...)
    if (ui != null) {
        ui.setHost(findViewById(R.id.player_details), findViewById(R.id.demo_tools),
                pickFile, history,
                () -> getOnBackPressedDispatcher().onBackPressed(), this::playLink);
        findViewById(R.id.close_demo_tools).setOnClickListener(v -> ui.closeTools());
    }
    if (controller.getDanmakuController() == null) controller.initDanmaku();
    controller.setVideoList(episodes);
    controller.setVideoTitle(title);

    PlayerSettingsManager prefs = PlayerSettingsManager.getInstance(this);
    video.setKeepVideoPlaying(prefs.isMemoryPlayEnabled());
    video.setAutoRotateOnFullscreen(prefs.isAutoRotateEnabled());
    video.setUp(url, true, title);

    getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
        @Override public void handleOnBackPressed() {
            if (ui != null && ui.handleBack()) return;
            setEnabled(false);
            try {
                getOnBackPressedDispatcher().onBackPressed();
            } finally {
                setEnabled(true);
            }
        }
    });
}

private void playLink(String url) {
    video.release(); // 先按旧地址保存进度，再设置新地址
    controller.setVideoTitle("自定义视频");
    video.setUrl(url);
    video.post(video::startPlayLogic);
}
```

`setHost()` 的六个参数依次是标准屏容器、工具区、本地视频选择、历史列表、返回、打开视频链接；后四个可省略。示例面向不带请求头的直链；需要鉴权时，待播源和手动换源都使用 `video.setUrl(url, headers)`，不要把请求头丢掉。

### 3.3 补齐生命周期

对照 [AndroidManifest.xml](../app/src/main/AndroidManifest.xml) 中 `.MainActivity` 的 `android:configChanges="screenSize|smallestScreenSize|screenLayout|orientation|keyboardHidden"`。沿用示例单实例切屏方案时，由宿主接收配置变化并转发。画中画还需原有的系统能力声明和 PiP 处理逻辑。

| 宿主回调 | 必须保留或增加的处理 |
| --- | --- |
| `onConfigurationChanged(Configuration)` | 调用 `super` 后执行 `video.onConfigurationChanged()`，让全屏切换完成收尾 |
| 返回键及左上角返回 | `handleBack()` 依次处理解锁、面板逐级返回、退出全屏、关闭工具区。不要在回调启用时递归分发返回键 |
| `onActivityResult(...)` | 先处理宿主自己的视频选择；其余结果转给 `controller.getVideoEventManager().handleActivityResult(requestCode, resultCode, data)`，否则本地字幕、ASR 文件选择无响应 |
| `onPictureInPictureModeChanged(...)` | 调用 `ui.setInPip(isInPiP)`，并保留原 PiP 回调。它只控制覆盖层，不负责进入系统画中画 |
| `onStart` / `onStop` / `onResume` | 保留 MediaSession、PiP 判断、进度保存和暂停/恢复策略；切后台不是销毁，不要 `dispose()` |
| `onDestroy()` | 先解绑 UI，再执行原有的会话、弹幕、播放器、事件和字幕清理。不要在普通换集时释放事件管理器或字幕管理器 |

以下清理片段适用于 Activity 独占播放器的情况，合并进现有 `onDestroy()`，保留 `super.onDestroy()` 和宿主其他清理代码：

```java
if (ui != null) ui.dispose();
if (controller != null) controller.releaseDanmaku();
if (video != null) {
    video.savePlaybackProgress();
    video.release();
}
if (controller != null) {
    if (controller.getVideoEventManager() != null) controller.getVideoEventManager().release();
    controller.releaseSubtitle();
}
```

## 4. 迁移注意事项与排错

### 播放源、选集和偏好

- **有列表但不能播放**：`setVideoList()` 不会选中或准备首集。每项用可写的 `HashMap<String, Object>`，包含 `url`、`name`，可选 `headers`（`Map<String, String>`）。先设置列表，再指定初始源；恢复集数时先检查 `getLastEpisodeIndex()` 是否在列表范围内。不要对空列表取第 0 项。
- **换源后仍高亮上一集**：手动打开直链、本地文件或历史记录时用 `setUrl()` 明确选源。`getSourceUrl()` 是原始地址，`getUrl()` 可能已被内核改写为代理地址。不要把内部代理重载当成一次新选集，也不要用上次记忆的下标代替当前高亮。
- **切集后标题、进度不一致**：列表播放调 `controller.getVideoEventManager().playEpisode(index)`，下标从 0 起，使用原始列表下标。SDK 已处理顺序连播，不要在播放完成回调里再切一次。宿主若维护历史、通知或 PiP 标题，在 `STATE_PLAYING` 同步当前源和标题，不要只读输入框。
- **偏好重启后丢失**：不要在初始化里硬编码 `setLooping(false)`、`setAutoRotateOnFullscreen(true)` 或强制打开记忆。`setLooping(false)` 会把模式改回顺序播放。自定义记忆开关要同时更新 `prefs.setMemoryPlayEnabled(...)` 和 `video.setKeepVideoPlaying(...)`。
- **记住集数但从头播放**：集数与时间点是两套逻辑。[PlaybackProgressManager](../palyerlibrary/src/main/java/com/orange/playerlibrary/PlaybackProgressManager.java) 对已知时长要求已播、剩余均至少 60 秒。验证断点请用超过两分钟的影片，短片从头开始不代表迁移失败。

### 全屏、字幕和扩展

- **双控制栏或重复起播**：检查是否手动添加了第二层控件、第二个 controller 或第二个播放器。`addDefaultControlComponent()` 在此分支不再创建旧控制栏。主动切屏只用 `video.getFullscreenHelper().request(...)`，目标为 `FullscreenMode.NORMAL`、`PORTRAIT_FULLSCREEN` 或 `LANDSCAPE_FULLSCREEN`。不要在旋转时重新 `setUp()`、替换 Surface 或手动搬移 Compose 覆盖层。参见[全屏设计](features/FULLSCREEN_REARCHITECTURE.md)。
- **字幕开关与画面不一致**：开关走 `VideoEventManager.setSubtitlesVisible()`，不要只改偏好或隐藏文本 View。用户主动加载文本字幕成功后会打开显示；自动恢复应尊重关闭状态。换集后旧请求的成功、失败回调都应失效，避免旧字幕或失败提示落到新视频上。
- **同步单位**：`applySubtitleDelay(long)` 用毫秒，正值延后，UI 每步 500 ms；`applyAudioDelay(long)` 仅 MPV 可调，每步 100 ms，以返回值判断是否生效。调整字幕时间不要 seek 视频。
- **扩展显示未安装**：按[示例 Application](../app/src/main/java/com/orange/player/OrangeApplication.java) 在 `onCreate()` 调用 `NativeLibManager.install(this)`，并确认 Manifest 使用该 Application。它加载已有组件，不会自动下载。UI 不能补齐宿主缺少的 Java 依赖、ABI 或离线模型。
- **扩展安装与切核**：以 [NativeLibManager](../palyerlibrary/src/main/java/com/orange/playerlibrary/tool/NativeLibManager.java) 的 `installSource()`、`getDownloadState()` 为准。内置包不可删，下载包删除前需确认；下载完成不等于当前进程已加载。不要在重开面板时覆盖切核下载回调。切核用 `selectEngine()`，解码用 `selectDecodeMode()`，不要先写偏好假定成功。

### 视频下载和任务管理

标准屏「下载」、全屏「播放设置 → 下载」和 Demo「测试台 → 工具 → 下载视频」共用 [DownloadPanel](../palyerlibrary/src/main/java/com/orange/player/compose/DownloadPanel.kt)。任务管理也可从「播放设置 → 下载管理」独立打开，和安装内核、模型的「扩展包管理」不是同一个入口。

```java
// 宿主下载按钮：尊重下载开关和 setOnDownloadClickListener()。已注册监听时由宿主处理。
video.getVideoController().getVideoEventManager().performControlAction(
        com.orange.playerlibrary.VideoEventManager.ControlAction.DOWNLOAD);
```

```java
// 宿主任务列表按钮：直接查看内置任务；不是发起下载。
if (video.getComposeUi() != null) video.getComposeUi().showDownloadManager();
```

- 内置面板按原始 HTTP(S) 地址去重，携带对应播放源的请求头。默认只勾选可下载的当前源；当前为本地文件时，仍可选择列表中的网络视频。已有任务在管理页继续或重试。
- 任务列表在面板显示期间读取下载器状态，不用 `setGlobalDownloadListener()` 替换宿主的监听。自定义加载器和外部下载回调的任务不会自动导入内置列表。关闭面板不会暂停任务。
- 从测试台进入子面板时，返回键逐级退回测试台；右上角关闭按钮直接返回播放页。测试台属于 `:app`，不传 `tools` 就不会出现该入口。

### 界面迁移范围与保留边界

| 入口 | 当前界面与迁移边界 |
| --- | --- |
| 播放控制、选集、倍速、画面、定时关闭、片头片尾、字幕首页、扩展包、视频下载与管理 | 默认走橘瓣 Compose。MPV 滤镜和 Anime4K 在画面设置中选择；直接调用 `VIDEO_FILTER` 也进入同一画面设置页。 |
| 发弹幕、弹幕设置 | Compose 输入、颜色选择及字号、速度、不透明度调节，复用原弹幕业务。 |
| 语音生成字幕、OCR、AI 翻译 | 设置、引擎/语言/模型选择、OCR 语言包、扫描区域编辑均为 Compose；语音模型支持暂停/续传，任务确认和下载/翻译进度使用 Compose 任务层。ASR 后台识别以可点击状态条显示，不再使用旧悬浮圆环。没有组件或模型时明确提示，不模拟进度。 |
| 网页嗅探、切核补装 | Compose 嗅探结果、录制入口、补装确认和任务提示，继续调用原嗅探与下载业务。`SniffingView` 保留为业务桥接与旧路径回退，并非移除了 WebView 嗅探实现。 |
| 投屏 | Compose 设备搜索、选择、播放/暂停/停止及进度控制；使用宿主可选 DLNA 库解析设备和发送控制请求。搜索 socket 由当前任务持有，离页停止搜索；关闭面板不停止电视播放。暂不提供本地文件的 HTTP 服务。 |
| Demo 与系统界面 | 播放历史、更多测试已改为 Compose，返回可回到测试台。测试台本身仍是宿主的 Material View 布局；系统权限窗和文件选择器保留系统流程。 |
| 旧接口回退 | 核心仍有无 Compose 实例时的原生回退代码。宿主若自行 `new DownloadProgressDialog(context)`，不会自动接管；传入 `video.getComposeUi()` 的构造重载才委派 Compose 任务层。 |

核查调用路径见 [Playback.kt](../palyerlibrary/src/main/java/com/orange/player/compose/Playback.kt)、[SubtitlePanel.kt](../palyerlibrary/src/main/java/com/orange/player/compose/SubtitlePanel.kt) 和 [VideoEventManager.java](../palyerlibrary/src/main/java/com/orange/playerlibrary/VideoEventManager.java)。迁移时保留这些流程需要的资源、权限和回调。

## 5. 验收与回退

在仓库根目录运行（Windows PowerShell）：

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :palyerlibrary:testDebugUnitTest --tests '*PlaybackTest' --tests '*Episode*Test' --tests '*SubtitleDelayTest' --tests '*NativeLibManagerTest' --tests '*DownloadTasksTest'
```

首次构建先准备 [Demo 构建依赖](../README.md#demo)。用 `app/build/outputs/apk/debug/app-debug.apk` 验收实际播放页，建议按以下顺序检查：

- [ ] 首次进入只有一套控制栏；播放、暂停、拖动、倍速与长按恢复正常。
- [ ] 暂停后依次切到竖屏全屏、横屏全屏、打开设置、逐级返回；同一画面和时间点不变，正常切屏不重复触发 `onPrepared`。
- [ ] 从列表换到自定义源再换回，检查标题、高亮、顺序连播、播完暂停；用长视频验证退出重进续播。
- [ ] 加载 SRT，调字号和延迟，关闭后重开；让旧字幕请求延迟返回再换集，确认不会串集，当前源的错误仍有提示。
- [ ] 检查扩展来源、下载中关闭再打开面板、安装后重启读回；不要用删除已有组件或清应用数据代替验证。

- [ ] 播放页和测试台分别进入下载，检查多选、取消全选和逐级返回。只用自有样片测试下载，暂停后冷启动核对进度，续传完成后断开样片服务再播放；删除确认可点取消验证。
- [ ] 在横屏和竖屏分别打开下载、字幕和设置，确认进度与当前播放源不因切换面板而改变。

黑鲨 SKW-A0（Android 10、arm64）实测覆盖主要播放路径、网络 SRT、FFmpeg 按需安装和 MP4 暂停、重启续传与本地回放。

本轮二级界面迁移补测：

- 弹幕输入与发送、语音缺组件提示、AI 翻译引擎选项、OCR 语言包列表、扫描框拖动/重置/保存、历史列表及诊断页返回测试台已检查。扫描框编辑时不展示普通播放控件和可操作选集。
- 缺失的官方 OCR 扩展实际下载约 2.8 MB，完成解压并成功加载，扩展列表由 2/8 变为 3/8；未删除原有组件。没有下载 OCR 语言包、语音或翻译大模型，也没有调用付费翻译。
- 投屏搜索、无设备提示、快速重搜和离页重入无新增崩溃。未发现电视，远端发现、播放、暂停和进度同步仍未验收；不能据此宣称完整投屏通过。
- `:app:assembleDebug` 成功；Compose 聚焦单测 9 项通过。核心全量单测 463 项中 460 项通过、3 项失败，均为 `LoadingStateHelperTest.calculateSpeed_*` 在普通 JVM 中触发 `MediaHandler.getLooper() == null`。未证明干净基线是否同样失败，本轮未修改该路径，也没有将全量结果记为通过。

批量并发、HLS 合并、实际删除、MPV 切核及音频同步、系统文件选择、真实网页嗅探/录制、PiP 下任务显示、模型下载与实际语音/OCR/翻译仍需按目标宿主单独验收。

**回退到旧 UI**：使用 `release/1.x-legacy` 分支或匹配的 1.x 制品和宿主代码。2.0 没有可单独移除的 Compose 模块，仅删除 `setHost()` 或改 XML 类名不会恢复旧控制器。

## 6. 2.0 默认替代状态与兼容边界

本分支已完成大版本替代：

- Compose UI 并入核心 `:palyerlibrary`，核心 `minSdk 23`，不再有独立 `:orange-player-compose` 模块。
- `OrangevideoView` 自动创建并挂载 `CitrusPlayer`，宿主可继续使用原 XML 类名；`CitrusVideoView` 只保留为兼容别名。
- 首帧、16:9 测量、进度、显示/隐藏和手势 HUD 钩子已下沉到 `OrangevideoView`。
- `CitrusPlayer` 的 `details`、`tools`、文件选择、历史、返回和打开链接回调均为可选；主 `MainActivity` 通过 `setHost()` 配置容器，`OpenWithActivity` 使用无容器的覆盖层回退。
- 旧点播控件类及其布局、旧组件测试已删除；`OrangeVideoController.addDefaultControlComponent()` 保留为幂等兼容入口，只设置标题并初始化弹幕。
- `:app-legacy`、`:app-tv` 不再参与 2.0 构建；旧 UI 和旧 TV 控制层保存在 `release/1.x-legacy` 分支。

### 兼容边界

| 层面 | 2.0 的处理 |
| --- | --- |
| 编译与链接兼容 | 保留 `OrangevideoView`、`OrangeVideoController`、`VideoEventManager`、`PlayerSettingsManager` 的播放业务类、包名和既有 public 方法签名 |
| 播放行为兼容 | 继续走原 controller、`VideoEventManager`、`SubtitleManager`、`NativeLibManager`；不在 Compose 里复制业务 |
| `addDefaultControlComponent()` | 保留且可重复调用，只设置标题并确保 2.0 控制层已存在，不再创建旧 `VodControlView` |
| 旧控件 getter / 类 | `getPrepareView()`、`getTitleView()`、`getVodControlView()` 等旧控件 API 已删除；依赖旧 View 树二次定制的宿主需改用 `setVideoTitle()`、`VideoEventManager` 等业务 API，或使用旧版分支 |
| API 14–22 / TV | 使用 `release/1.x-legacy`；2.0 核心不保留 API 14 或 TV 旧控件的兼容分支 |
| 回退 | 回退到 `release/1.x-legacy` 分支或旧版 artifact，不在 2.0 内保留双控制层 |
