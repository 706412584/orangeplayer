# OrangePlayer 更新日志
## [2.1] - 2027-01-02

### 🐛 修复

- **磁力/种子播放无法起播与崩溃**：`types()` 改为显式订阅 AddTorrent / PieceFinished / ReadPiece / StateUpdate / TorrentFinished（libtorrent4j 2.x 下空数组等于订阅 0 种 alert，回调永不触发）；不再持有 `alert.handle()` 非拥有指针（alert 释放后悬空致真机 SIGSEGV/SIGABRT），跨 alert 改用 `cacheTorrentInfo()` 拷出的纯 Java 数据；onReady 改为等目标文件首个 piece 的 ReadPieceAlert 落盘确认后再触发，修复提前起播 / piece_finished 早于写盘导致的 IJK -10000。
- **种子边下边播（顺序下载失效）**：目标文件优先级 `TOP_PRIORITY(7)` 在 libtorrent 顺序模式下会被随机打乱（实测首 piece 到 73% 才下完，界面一直停在下载中），改为 `SIX(6)` 走正常顺序游标；播放器阻塞等待 / Range 开头未下载的 piece 经 `setPieceDeadline(piece, 0)` 走 time-critical 通道插队，mp4 的 moov 在文件尾时无需等整个文件下完；session 的 `request_queue_time` 从 3s 降到 1s，避免顺序下载把 peer 队列占满、插队请求永远排不上。
- **本地 HTTP 代理**：只绑定 IPv4 127.0.0.1（安全 + 修复 IPv6 ::1 连接被拒）；文件名 URL 编解码（空格/中文/括号）；按 piece 位图对未下载区间阻塞等待，不再把 sparse 文件的 0 当数据读给播放器。
- **进度与生命周期**：Compose 加载层实时显示磁力解析 x/120s、下载中 x% · 网速、读取种子文件进度，失败切 ERROR 态而不是永久转圈；loadMagnet/loadTorrent 先 stop() 重置状态并移除旧 torrent，切换普通源时自动停掉旧种子任务；fetchMagnet 单次 60s 超时自动重试一次；下载完成后 pause 停种；缓存只保留当前种子根目录；修复 loadTorrent 重复创建代理导致旧端口 URL Connection refused。

### 🏗️ 构建与发布

- Maven Central 发布 `io.github.706412584:orangeplayer:2.1` 及全部同版本模块。
- 原生组件包与多架构 APK 作为 `v2.1` Release 资产发布，`NativeLibManager.RELEASE_TAG` 同步为 `v2.1`，支持 Gitee / GitHub 镜像回退与断点续传。

### ✅ 验证与边界

- `:palyerlibrary` 全量单测通过；`:app:assembleDebug` 构建通过。
- 黑鲨 SKW-A0（Android 10、arm64）真机验证：Sintel / Big Buck Bunny / Cosmos Laundromat 磁力与本地 `.torrent` 起播；Cosmos（moov 在文件尾）下载 1%（2.5MB/210MB）即起播、全程无缓冲；Tears of Steel webm 0-1% 起播；自建单文件 MKV + webseed 种子播放通过。

---

## [2.0] - 2027-01-02

### ⚠️ 不兼容变更与兼容边界

- **橘瓣 Compose UI 2.0 并入核心 `:palyerlibrary`**：不再有独立的 `:orange-player-compose` 模块，`OrangevideoView` 默认装配唯一控制层 `CitrusPlayer`，标准屏、竖屏全屏、横屏全屏共享同一实例和播放会话；单实例全屏改为 `NORMAL / PORTRAIT_FULLSCREEN / LANDSCAPE_FULLSCREEN` 三态状态机，宿主通过 `FullscreenHelper.request(...)` 切换。
- **核心 `minSdk 23`**：旧点播控件 `PrepareView`、`TitleView`、`VodControlView`、`CompleteView`、`ErrorView`、`LiveControlView`、`GestureView` 及其布局和旧控件 getter 已移除。API 14–22、旧 UI 或 TV 旧控制层请使用 `release/1.x-legacy` 分支（基于 1.5.7）。
- **兼容保留**：`OrangevideoView`、`OrangeVideoController`、`VideoEventManager`、`PlayerSettingsManager` 的播放业务包名和既有 public 方法签名保留；`addDefaultControlComponent()` 保留为幂等兼容入口，只设置标题并确保 2.0 控制层存在。宿主通过 `controller.setVideoTitle()`、`VideoEventManager`、`video.getComposeUi()` 等业务 API 接入，不再直接操作旧 View 树。

### ✨ 新增

- **播放与设置面板**：标准屏、竖屏全屏、横屏全屏控制台；选集、倍速、长按倍速、画面设置、播放偏好、内核与解码、字幕、扩展包、定时关闭、片头片尾均由橘瓣 Compose 页面提供。
- **二级界面统一迁移**：弹幕输入/发送/参数设置、语音生成字幕、OCR 扫描区域编辑与语言包、AI 翻译/模型设置、网页视频嗅探与录制入口、DLNA 投屏设备搜索与控制、播放历史与诊断工具、内核补装确认及任务进度统一接入 Compose 任务层；系统权限窗与系统文件选择器保持系统流程。
- **视频下载与任务管理**：下载面板按原始 HTTP(S) 地址去重并携带对应播放源请求头，默认仅勾选当前可下载源，支持多选、全选/取消全选；任务管理支持暂停/继续/重试、进度展示、删除二次确认、跨进程任务恢复与完成后本地回放。
- **宿主容器与回调**：`CitrusPlayer.setHost()` 支持标准屏详情容器、调试工具区、本地文件选择、历史、返回和打开链接回调；无详情容器时设置面板使用播放器内覆盖层，完整生命周期与返回键接入见 UI 2.0 迁移指南。
- **Demo 2.0**：测试台重构为「播放 / 选集 / 弹幕字幕 / 工具」四个标签页，新增橘瓣 2.0 自适应启动图标、Android 13 单色主题图标及全密度兼容 PNG。

### 🐛 修复

- **字幕扫描框编辑**：编辑期间隐藏普通播放控件和选集，阻止点击穿透与误触播放；扫描区域归一化处理非法、NaN、过窄或反向坐标。
- **字幕与翻译**：文本字幕加载、显示开关与延迟单位统一为毫秒；换集后旧字幕请求的成功/失败回调失效，避免旧结果串集；AI 模型列表仅在请求发起时的 baseUrl/API Key 未变化时回写，API Key 输入采用密码遮罩。
- **下载任务状态**：修复暂停后旧解析/下载回调复活任务、删除时回调重新写入任务、恢复任务时覆盖活动任务、HLS 合并恢复重复标记完成、已完成 HLS 的播放校验、断点续传服务器返回 200 时从零写入、分片越界及重命名重复等问题；未完成的半截文件不再作为本地视频直接播放。
- **投屏稳定性**：投屏搜索改为由当前任务持有独立 SSDP Socket，修复异步初始化尚未完成时立即发送导致空指针的问题；离页停止搜索，关闭面板不停止电视播放。
- **二级面板稳定性**：语音/OCR 缺组件时给出明确提示且仍可进入扫描框和语言包；OCR 扫描区域与语言包选择复用原业务；诊断页静音/恢复音量可用；任务进度回调切主线程，画中画时隐藏 Compose 任务覆盖层，释放后不再更新界面。
- **构建与单测**：GSYVideoPlayer 合入 v16.0.0 源码后，更新 release APK 工作流对上游已 strip 的 IJK 原生库体积校验阈值；修复普通 JVM 环境未初始化 Looper 时 `LoadingStateHelper.calculateSpeed()` 的空指针，核心全量单测 463 项全部通过。

### 🏗️ 构建与发布

- 合并上游 GSYVideoPlayer v16.0.0 源码（核心/子模块最低 API 23、`compileSdk 36`），同步上游 native so、请求头按请求冻结与外挂字幕管线变更。
- Maven Central 发布 `io.github.706412584:orangeplayer:2.0` 及全部 14 个同版本模块（GSY 系列、`orange-downloader`、`orange-ffmpeg`、`orangeplayer-mpv`）；`libmpv:1.0.0` 保持已发布坐标不重复上传。
- 原生组件包和多架构 APK 继续作为 `v2.0` Release 资产发布，`NativeLibManager.RELEASE_TAG` 同步为 `v2.0`，支持 Gitee / GitHub 镜像回退与断点续传。

### ✅ 验证与边界

- `:app:assembleDebug` 构建通过；Compose 聚焦单测 9 项通过；核心全量单测 463 项全部通过。
- 黑鲨 SKW-A0（Android 10、arm64）覆盖主要播放路径、扫描框、二级面板、网页投屏无设备搜索、本地小型 OCR 扩展下载与安装、MP4 暂停/重启续传与本地回放。
- 真实电视投屏控制、实际语音/OCR/翻译模型链路、PiP 下任务显示、系统文件选择、真实网页嗅探/录制及付费翻译 API 未完整设备验收，升级前请按目标宿主单独验证。

---

## [1.5.7] - 2026-10-11

### ✨ 新增

- **MSE 录制模式**：站点用 `<video src="blob:...">` + MediaSource 时网络层拿不到可用地址，改为 hook `MediaSource.addSourceBuffer` / `SourceBuffer.appendBuffer`，把播放器已拿到的 fMP4 分片落盘。fMP4 分片（init 段 + 媒体段）按序拼接即标准 fragmented MP4，**不需要 mux**。入口 `VideoSniffing.startRecording(context, outDir)` / `stopRecording()`；面板上有开关。注意：**video/audio 是两条独立轨道**，合并音视频需要额外的 mux 步骤（本版不做）；必须边播边录；开启后需重载页面。
- **选集去重追加 API**：`addVideosFromJsonArrayDedup`（门面）/ `OrangeVideoController.addVideosDedup`（SDK），按 URL 精确比对跳过已存在的集。`containsVideoUrl` 可查询。适合分批加载、多来源合并选集。
- **门面 `setMemoryPlayEnabled` / `isMemoryPlayEnabled`**：此前宿主只能改 SharedPreferences。
- **门面 `clearEpisodeList`**：重新填充剧集前清空列表。

> **给 iApp 宿主的建议**：不要在宿主侧自己切 `vod_play_url` 拼 `JSONArray`——宿主那套切分逻辑会把有效剧集丢到只剩一部分（真机实测：26 集的数据只进 21 条）。直接把采集接口原文交给 `addVideosFromMacCmsJson(json)`（或 `addVideosFromMacCmsItem(vod_play_url, vod_play_from)`），由 SDK 侧选可播线路并解析，实测稳定得到 26 集。

> **本次修复的证据**（便于复核，不依赖本文档自述）：
> 1. 真机 logcat 原件在 `docs/evidence/device-v3-episodes-20260920.logcat.txt`（01:48）与 `...-1215.logcat.txt`（12:15）；
> 2. 官方 demo 上可跑 `adb broadcast -a com.orange.player.TEST_CMD --es cmd v3_episodes_smoke` 复现，输出打 `logcat -s V3Smoke:D`，其中含**整批写法 vs 逐条写法的 A/B 对照**（同一数组：整批 15 集 / 逐条 21 集）——这是「整批会在第一个 null 处丢集」的直接证据；
> 3. 日志消息格式由 **AOSP 源码**佐证（无需信任探针）：`sources/android-35/org/json/JSON.java:98` 的 `typeMismatch` 对 `actual == null` 抛 `"Value at N is null."`，否则抛 `"Value ... of type ... cannot be converted"`——日志里是前者，故宿主塞的是 Java null。
>
> ⚠️ **排查陷阱**：`palyerlibrary` 单测依赖 Maven `org.json:json:20240303`，与**设备上的 Android 内置 org.json 行为不同**（`optString` 对 JSON null 分别返回 `""` / 字面量 `"null"`；异常消息格式也不同）。**不要用单测去否定真机日志**——涉及 org.json 语义的结论必须查 AOSP 源码或在设备上实测。
>
> **未证实项**（如实标注，勿当结论用）：
> - **用户报的「丢集」是否由整批中止造成，没有直接证据**：整批写法确实会丢集（A/B 对照已证），但**没有任何真机日志记录过那个版本**——01:48 与 12:15 两次运行的日志都是逐条格式（`第 N 条解析失败，跳过`），而整批写法只会打一条 `解析JSON数组失败`，说明两次跑的都是逐条容错版本。这是合理解释，非实证。
> - **数组长度非固定**：两次运行分别 69 与 59 个槽位（有效 21 / 25 条）。宿主为什么塞 null、长度为何变化，均未查清（宿主侧构造逻辑没拿到；曾推测的「`$$$` 残渣」解释不通，已撤下）。修复只依赖「容忍 null 槽位」，不依赖这些数字。

### 🐛 修复

- **全屏切换出现「多实例」**：根因是两套机制并存——自研 reparent 把整个 `OrangevideoView` 在容器与 `DecorView` 间反复搬运，而 GSY 的 `startWindowFullscreen` 会克隆出第二个播放器实例，其探测/同步脚手架仍挂在活跃的进度回调上。改为**单实例 + 单一真值**：新增 `FullscreenMode` 三态，`CustomFullscreenHelper` 收敛为唯一真值 `mMode` 与幂等入口 `request(int)`（取代 `mIsFullscreen` + `mIsPortraitFullscreen`）；删除 GSY 克隆残留（含 `clearFullscreenLayout` / `orangeBackToNormal` 整条退出路径），`startWindowFullscreen` 与 `onBackFullscreen` 改为委托状态机；容器契约改为**零 reparent**（宿主提供 `FrameLayout` 则只在该容器内移入/移出，未提供时回退旧路径）；收尾由 `onConfigurationChanged` 重新计时 + 兜底定时器驱动，取代固定延时补丁；维护 GSY 的 `mIfCurrentIsFullscreen`，修复 TV BACK / 解锁恢复标题栏回归；修复切换方向按钮因 `getFullscreenHelper` 依赖 `mControlWrapper` 为 null 导致恒隐藏（改为按手机物理方向瞬时提示 3 秒）。**真机**（SKW-A0 / Android 10）验证：全程单实例，直接横竖屏互切与 8 次快速连续切换均无崩溃/黑屏，证据见 `docs/evidence/`。
- **宿主选集数组里的 null 槽位会让「整批 try/catch」的写法中途丢集**：iApp v3 传给 `addVideosFromJsonArray` 的 `JSONArray` 里混着 Java `null` 槽位（真机两次运行分别 48 / 35 条），`getJSONObject(i)` 对它会抛 `JSONException`。若像早期写法那样把整批包在一个 `try/catch` 里，**第一个 null 就中止整轮**。现改为逐条容错：null 槽位 / 非对象元素 / 空 url 分别跳过并计数，**不中止整批**，有效条目相对顺序保持。解析逻辑抽到 `utils/EpisodeJsonParser`（纯函数，21 个单测）。**证据边界**：demo 的 A/B 对照（同一数组：整批 15 集 / 逐条 21 集）证明了「整批会丢集」；但**真机上是否确实因此丢集没有直接证据**（两次真机日志都是逐条版本），详见上方「未证实项」。
- **空白标题选集**：宿主数组里缺 `name`（或值为 JSON `null`——此时 Android 内置 `org.json` 的 `optString` 返回**字面量字符串** `"null"`，已在真机探针确认）的条目会直接入库 → 选集面板出现空白项。现统一回退成「第N集」，序号按**有效条目**计。`addVideosFromMacCmsResult` 的空名、以及门面的单条 `addVideo` 入口同样回退；单条入口的**空地址**现在也会被拒绝（此前直通 controller，入列后点播必报错）。**注**：真机上宿主源码本身会跳过空名条目，「空白标题」是否真由此产生**未经证实**；这是解析器侧的防御性修复。
- **`normalize` 必须先 trim 再比 `"null"`**：否则 `" null "` 会漏过比较、trim 后变成字面量 `"null"` 当标题显示。
- **选集对话框重复高亮**：两条判据（正在播的地址 / 持久化的那一集）跨条目各自命中，导致启动直接播第 1 集时第 1 集与上次那一集同时高亮。改为先算**唯一**高亮目标再逐条比较。
- **门面「清除记录」按了没反应**：`clearLastEpisode()` 写成 `"s" + getSeriesKeyForStorage()`，而后者已含 `"s"` 前缀 → 实际写 `"ss<hash>"`，与内部用的 `"s<hash>"` 不一致。改为门面直接委托 SDK。同时「清除」现在会清掉**该剧所有集**的进度（此前只清当前播放那一集，清除后重启仍从中间续播）。
- **关闭「记忆播放」仍会跳集**：`restoreLastEpisode()` 与高亮回退都不看开关，与面板文案「关闭记忆播放时一并停止生效」矛盾。已加开关检查。
- **列表填充后没有播放源**（iApp 场景）：v3 工程启动只填选集列表、不设播放源 → `viewUrl` 一直为 null → 加载动画一直转。新增 `prepareEpisodeSourceWithoutPlay()`：列表就绪后设源（有记忆用记忆那一集，无则第 1 集）**但不起播**，起播交给宿主。
- **二次填充会改写正在播的源**：同一列表重复填充时（iApp 重跑加载块），用户正在看的第 N 集会被换成记忆集/第 1 集，UI 与进度条指向错集。已加守卫：正在播的那一集若已在列表中则不改写。
- **剧集标识键太弱**：原为 `size + 首URL + 末URL`，中间换集认不出、不同剧会撞键。改为对整份列表地址做保序内容摘要。**老用户已存的选集记忆会失效一次**。
- **嗅探结果被分片淹没**：原判定把路径含 `/video/` 的**网页**判成视频（如 `.../video/play/123.html`），`.ts` 分片与 `.key` 密钥也进列表——实测 11 条结果只有 1 条 m3u8 有用。改为内容类型优先 + URL 兜底，并按类型排序、上限 30 条。
- **嗅探「永不收尾」**：空闲 3 秒收尾的链只在媒体命中或 `onPageFinished` 时才启动，主文档不触发该回调且无媒体命中时链不启动 → 面板一直「正在嗅探」、WebView 与 Activity 常驻。已补首次排期 + 独立硬截止（60s，不会被空闲链的重排推后）。
- **嗅探在页面加载中被腰斩**：空闲收尾会 `destroy()` WebView，而站点常在几秒倒计时后才初始化播放器 → 页面被切断、播放器起不来。已加「页面未加载完不收尾」守卫。
- **嗅探慢校验被自己掐死**：收尾会 disconnect 所有在途连接，把仍在途的 m3u8 校验（196KB）连同连接一起断掉，结果只剩误报的 html。已改为在途未清零则顺延，并放宽超时（2s → 6s）。
- **加密 HLS 下载后无法合并（key 从未下载）**：本地 playlist 会把 `EXT-X-KEY` 的 URI 改写成 `local_key_*.key`，但从来没人下载该文件 → 产物里 key 永远缺失。已补下载，并改为原子落盘（临时文件 + 改名 + 16 字节长度校验），避免半截文件被 `exists()` 判据永久复用；key 下载复用分片的重试策略；续传时补下 key（此前续传路径 `hasKey` 已复位，key 永不下载）。
- **声明 AES-128 但实际是明文的站点无法下载**：照声明保留 `EXT-X-KEY` 会让 ffmpeg 把明文当密文解，合并必然失败且报错指不出原因。现按**实际字节**判定（MPEG-TS 的 188 字节包首同步字节 0x47），明文则不写 `EXT-X-KEY`。
- **嗅探到的资源只能播不能存**：嗅探结果项加下载入口，接上 `orange-downloader`。

### 🏗️ 构建

- **`consumer-rules.pro` 显式保留 JS 桥方法**（`@JavascriptInterface`）与 `SniffBridge`/`RecordBridge`：页面脚本按名调用，方法名被 R8 改名后桥会静默失效（嗅探无结果、录制无数据，都不报错）。

> ⚠️ 宿主若开启 R8/混淆且用 iApp 门面（`test/VideoPlayerManager.java`，包名 `com.orange.player`），需自行加 `-keep class com.orange.player.VideoPlayerManager { public *; }`——该文件不在 aar 内，SDK 的 consumer 规则覆盖不到。

---

## [1.5.6] - 2026-09-19

### 🐛 修复

- **Maven Central 补齐全部模块**：v1.5.5 只发布了 `orangeplayer` 主模块，而它的 pom 声明了 5 个同版本传递依赖（`gsyVideoPlayer-base` / `-proxy_cache` / `-java`、`orange-downloader`、`orange-ffmpeg`），这些在中央仓库上并不存在——用户添加 `implementation 'io.github.706412584:orangeplayer:1.5.5'` 会因解析不到传递依赖而失败。本版一次性发布全部 15 个模块（主模块 + 10 个 gsyVideoPlayer 模块 + orange-downloader + orange-ffmpeg + orangeplayer-mpv；`libmpv` 版本跟随上游固定 1.0.0，已在仓库中无需重发）。**中央仓库不允许覆盖已发布版本，故以 1.5.6 修正，请使用 1.5.6 而非 1.5.5**

> 除上述发布修正外，1.5.6 的代码与 1.5.5 完全相同。

---

## [1.5.5] - 2026-09-19

### ✨ 新增

- **组件下载加 Gitee 源，国内直连可用**：原下载链只有 GitHub 与两个加速镜像，国内用户首下（最大 11MB 的组件包）常失败。现改为 **Gitee 优先 → gh-proxy → ghfast → GitHub 原址**，四源内容相同、逐个回退，每源都支持 Range 断点续传，切源时已下字节保留。组件 zip 都在 11MB 内，不受 Gitee 单文件 100MB 限制
- **门面补齐字幕 / 种子播放 / 画中画**（iApp 宿主）：字幕支持加载回调与开关持久化；种子播放新增 `TorrentListener`（见下）；画中画接入 `PiPHelper`，并补 PiP 感知的 `onPause`/`onStop`/`onResume`
- **选集记忆**：切集时自动记住看到第几集，重启后自动切回那一集并续播。键用剧集标识（列表 hash），同一列表内换集不产生新记录；选集对话框高亮同步支持——重启后尚未起播时也能标出上次那一集
- **设置面板新增「记忆播放」「选集记忆」条目**：记忆播放开关可即时切换（无需重启）；选集记忆显示上次看到第几集，并提供清除
- **v3 demo 扩展示例按钮**：在原有 4 个按钮后追加 8 组共 16 个示例（播放控制、面板入口、记忆与弹幕、调节与信息）。门面同步补齐 `showSetup`/`showPlaylist`/`showSkipSetting`/`togglePlay`/`toggleDanmaku` 等便捷入口

### 🐛 修复

- **下载中重开面板进度丢失**：关掉面板后下载继续跑（`detachCallback` 是有意设计），但重开时 UI 无法感知「正在下载」——ASR 字幕设置与扩展包面板都表现为进度凭空消失、状态退回「未下载/未安装」，再点还会被拒（"下载已在进行中"）。根因是 `ResumableFileDownloader.mCallback` 为单字段、`download()` 遇重复调用直接拒绝。新增 `attachCallback()`（只换回调不重发）与进度快照，`NativeLibManager` 加进程级状态表，两处 UI 重开时接管进度
- **门面替换 controller 导致画中画后点击全失灵**：`init()` 无条件 `new OrangeVideoController` 再 `setVideoController`，触发旧实例 `releaseOnReplaced()` → `VideoEventManager.release()` → `stopOcrTranslate()`；后者检测到 Exo 默认的 `forceTextureViewMode=true` 就 release 播放器 + `releaseAllVideos` + 重新 `setUp` + 切回 SurfaceView（并弹「已切换回 SurfaceView 模式」）。真机表现为画面仍在但触摸无响应。改为复用 `getVideoController()`，仅 null 时兜底新建
- **宿主直接实现 `TorrentCallback` 会崩**：该接口的父类实现了 `org.libtorrent4j.AlertListener`，宿主未引入 libtorrent4j 时在**类加载期**解析父接口失败 → `NoClassDefFoundError`，连 SDK 的「组件未安装」提示都走不到。门面新增自有的 `TorrentListener`（不引用 torrent 包任何类型）+ 前置门禁 `isTorrentAvailable()`
- **记忆播放每次重进都是新进度**：进度用 `mVideoUrl` 作存储键，而 M3U8 去广告会把它改写成回环代理地址 `http://127.0.0.1:<port>/cleaned/<hash>.m3u8`——**端口每次启动随机分配**（真机实测同一视频三次启动分别是 41167 / 39725 / 37161，hash 固定），跨启动读写永远不命中。改为统一用原始播放源作键，覆盖 5 个进度方法与播放历史自动保存
- **去广告开关不持久化**：门面 `init()` 硬编码 `setEnabled(true)`，每次启动覆盖用户选择；且 SDK 侧 `isAdRemovalEnabled()` 无任何回读调用点。`M3U8AdManager` 改为构造时从持久化设置恢复；门面改为「仅在用户从未设置过时写默认值」，保持默认体验但不再覆盖用户选择
- **第一集播放不显示标题**：`updateTitleViewDisplay` 的两条路径都要求 TitleView 的 `windowToken` 非 null，而 iApp 的 `loading` 事件在布局刚加载时调 `setVideoSource`，此时必然附加不了，标题静默丢失（后续集经 `playEpisode` 设置时视图已附加，故只有第一集受影响）。改为在 `onPrepared`（视图必定已附加）补显示
- **选集「点下一集提示已经是最后一集了」**：`playNextEpisode()` 用 `getUrl()` 与列表做全等匹配定位当前集，但 `getUrl()` 返回的是**当前实际在播的地址**，去广告后已变成回环代理地址，索引恒为 -1。改为按「原始播放源 → 当前地址 → 忽略 query」三级精确匹配。同一个 bug 的另一处（选集对话框的当前集高亮）一并修复
- **选集拿到 HTML 分享页地址**：采集接口的 `vod_play_url` 用 `$$$` 分成多条线路，而 iyu 只取第一段。实测两条线路性质完全不同——`liangzi` 返回 `text/html` 分享页，`lzm3u8` 才是真 m3u8。新增 `VodPlayUrlParser` 按地址形态挑选可播线路，并兼容 `list` 为对象/数组两种形态
- **ASR 进度环冻结在 86%**：引擎报的是**阶段内进度**（每阶段从 0 重启），而消费侧按全局映射 + 单调守卫，后续阶段被吞掉。改为补上抽音频与说话人分离的真实进度
- **CRLF 字幕只解析出第一条**：字幕读入从 `readLine()` 换成按字节读后，丢掉了行尾规范化副作用；而 `parseSrt` 用 `split("\n\n")` 分块，CRLF 切不开导致整个文件挤成一块、每块只取首个时间行。已在读取阶段规范化行尾
- **字幕读入无上限导致 OOM**：误填视频地址时会把整个视频当字幕读入。加上读取上限
- **内置组件探测只在首次**：原用 `sInjectedDir` 作「是否已探测」的代理标记，但它只在注入成功时赋值，ABI 不支持时恒为 null → 每次 `install()` 都重探，等于没修。改用独立状态位 `sProbed`
- **iApp jar 集成下 MLKit 翻译初始化失败**：jar 无 manifest，`MlKitInitProvider` 不会注册。补显式 `initializeIfNeeded(Context, List<ComponentRegistrar>)`
- **iApp 跨 dex 脱糖缺口**：iApp 对 `sdk/` 下每个文件独立 dex 且以 min-api < 24 运行，实现类与接口分属不同 dex 时不会补 default 方法转发 → `AbstractMethodError`；静态接口方法调用保留原样 → `NoSuchMethodError`。新增 `tools/iapp-desugar-bridge`（ASM 字节码改写），实测消除 18 组跨 aar 缺口共 1207 处
- **字幕设置面板未继承主题**：面板跟随宿主 Material3 配色（`<Button>` 被换成 MaterialButton 自带 inset、`<Switch>` 用 colorSecondary）。改为纯 `TextView` + 显式 drawable + 文本开关，并修滑入动效失效（四个面板都缺 `content_layout`）、重复分隔线、OCR 面板误用 `CENTER` 导致无毛玻璃、`setOnClickListener(null)` 后仍可点等 14 项
- **「只提示不给路」的交互**：AI 设置缺翻译组件、ASR 未集成、AI 批量翻译缺字幕等分支此前只弹一句 toast，用户无路可走。均改为给出跳转或安装指引

### 🏗️ 构建与发布

- **组件 zip 增加 Gitee 分发**：`tools/sync-to-gitee.ps1` 支持同步 so 包，与 APK 一并上传，作为国内下载兜底
- **iApp aar 脱糖补丁工具**：`tools/iapp-desugar-bridge`（`patch_aars.py` + ASM 改写）。**每次更新本地 aar 后必须重打**，否则退回 `AbstractMethodError`

---

## [1.5.4] - 2026-09-14

### ✨ 新增

- **SDK 兼容宿主内置 so（完整引入场景）**：SDK 的可选组件对宿主是 `compileOnly`，宿主用 `implementation` 引入时 so 随 APK 分发。原判定把「so 就位」等同于「下载目录里有文件」，导致宿主内置 so 后被误判为未安装——内核静默回退系统播放器、面板还引导用户下载一份 APK 里已有的 so。新增 `InstallSource(NONE/DOWNLOADED/BUNDLED)`，判定按 APK 优先，并拆出 `canRemove`（内置的 so 删不掉，面板显示「内置」而非「删除」）
- **扩展包管理入口移到设置面板**：该面板管的是种子/语音/文字识别/翻译/播放内核，属应用级能力，原先挂在字幕设置面板底部归类不当。现位于全屏设置弹窗的「播放核心」下方（主界面设置面板保留入口），并补齐四个内核的下载行
- **完整版 APK**：`-PorangeFullNativeLibs=true` 可构建 so 全部内置的版本（宿主装完即用，无需下载），与按需下载版同时发布，便于对比

### 🐛 修复

- **扩展包按钮文字只显示上半截**：宿主是 Material3 主题，`<Button>` 被替换成 `MaterialButton`（自带 6dp 上下 inset 与较大垂直 padding），压到 32dp 后 12sp 文字装不下。改用 `TextView` + `gravity=center`
- **下载失败后「重试」点了没反应**：只改了文案没重新挂监听。另 `setEnabled(false)` 对 `TextView` 无视觉反馈且仍收点击，改为 `setAlpha` + 清监听
- **扩展包状态与实际不一致**：`isInstalled()` 在 `NativeLibManager` 未初始化时返回 false，而 `download()` 会惰性补初始化，导致面板把已下载的组件显示成「未安装」、点下载却瞬间完成。现面板渲染前先确保初始化，两处判定共用同一状态

### 🔧 优化

- **扩展包面板改紧凑单行卡片**：原每项占约 190dp（标题+状态+大按钮+分隔线），8 项要滚两屏多；现每行 56dp、按「功能组件/播放内核」分卡片，一屏可览

### 🏗️ 构建与发布

- **CI 装 NDK**：AGP 的 `stripReleaseDebugSymbols` 在缺 NDK 时**静默跳过**，so 带调试符号进 APK——v1.5.2 的 arm64 包因此 140MB（本地同代码 125MB）。补装 NDK 并加体积守卫，防止此类静默降级再发生
- **APK workflow 加 variant 维度**：tag 触发时自动构建 6 个 APK（3 ABI × slim/full），不再需要本机构建后手动上传
- **组件 zip 改为本地构建**：`zipfile.ZIP_DEFLATED` 的字节流依赖 zlib 版本，跨环境 sha256 不可复现（本机 1.3.1 vs runner 3.12）。workflow 改为只校验已上传资产与 Java 常量一致

---

## [1.5.3] - 2026-09-13

### ✨ 新增

- **播放内核也支持按需下载**：IJK / 阿里云 / MPV / FFmpeg 合并组件不再随安装包分发，首次使用内核时引导下载（断点续传 + 多镜像）。四个内核的可用性收敛到 `PlayerEngineAvailability`，未下载的内核不再「显示可用但静默回退到系统内核」
- **扩展包管理面板**：字幕设置面板底部新增入口，可查看/下载四个功能组件与四个播放内核

### 🐛 修复

- **点击下载内核提示下载失败**：v1.5.2 的 Release 资产只有四个功能组件 zip，没有内核 zip，`RELEASE_TAG` 拼出的地址全部 404
- **下载 ffmpeg 组件后本次运行仍不可用**：`FFmpegKit` 首次加载失败会进入 stub 模式并锁定，新增 `resetForRetry()`，下载完成后重置，免重启即可用

---

## [1.5.2] - 2026-09-13

### 🐛 修复

- **嗅探无面板、结果显示黑屏**：`initSniffingView()` 此前只在 `setVideoController()` 里调用，而 v1.5.x 控制器去重修复后宿主复用 SDK 自动创建的控制器、不再走该路径，导致嗅探面板从不创建。现改在播放器组件初始化末尾调用并加幂等守卫

### ✨ 新增

- **嗅探支持 MSE/blob 播放器站点（hls.js / dash.js 类）**：注入 JS 钩住 `XMLHttpRequest` 与 `fetch` 并扫描 `<video>` 源，把无扩展名的媒体 URL 经桥接回传给既有异步验证链路，补齐纯网络拦截看不到的盲区

---

## [1.5.1] - 2026-09-12

### 🐛 修复

- **关闭「边看边识别」后已识别字幕仍在屏幕滚动**：关闭时除摘掉悬浮环外，一并回收本会话注入的识别字幕（此前旧字幕留在屏上且不再更新，用户不知来源）
- **模型下载弹窗是假进度**：MLKit 翻译模型下载弹窗改为真实字节进度——轮询「模型目录增长 + 系统 DownloadManager 在途字节」，第 0 秒起即随下载推进（此前只算模型目录，而 MLKit 下载完成前字节在系统下载缓存里，界面会长时间停在 0% 像卡死）。AI 设置「预装本地翻译模型」与 OCR 翻译共用该进度
- **非中日韩语种本地翻译静默失效**：`MlKitTranslationEngine` 靠「语言码转大写」猜 MLKit 常量名，只对 zh/en/ja/ko 成立，法/德/西/俄/阿/泰/越 拼出不存在的常量（FR 而非 FRENCH）→ 初始化失败。选这些目标语言时预装与本地兜底全部跳过，现按全称常量映射并加单测锁定

### 🔒 兼容性

- **API Key 输入框不再被判定为密码字段**（OPPO 等机型会因此强制切系统安全键盘，第三方输入法与粘贴不可用）：移除 `inputType="textPassword"` 与 `PasswordTransformationMethod`，保持普通文本、明文显示

---

## [1.5.0] - 2026-09-12

### 🎙️ AI 语音字幕（sherpa-onnx SenseVoice，新增可选模块 orangeplayer-sherpa）

- **离线语音识别**：新增 `orangeplayer-sherpa` 模块，SenseVoice 模型（中/英/日/韩/粤，约 228MB）应用内下载——多源（hf-mirror 优先）+ 断点续传 + Content-Length 校验，截断文件自动重下
- **完整版生成**：视频直出字幕（抽音轨→重采样→分段识别→srt 注入），HLS 自动选变体下载后识别
- **边看边识别（渐进）**：本地 / 已缓存 mp4 与 HLS 按播放进度逐块识别，看一段出一段字幕；HLS 分片复用播放器 media3 缓存，零额外流量；长段按 2~3s 切分时间轴
- **悬浮进度环**：可拖动，拖到边缘收成 10% 纯色把手（点按/拖动恢复），自动贴边已取消（5 秒自动收起与「边看边识别」语义冲突）
- **启动清扫** `asr_work` 孤儿临时文件（崩溃残留的 `_raw.pcm` 可达 70MB+）

### 🌐 识别后自动翻译（ASR → 翻译）

- **双链路**：配置 API Key 走 AI 翻译；未配置自动降级本地 MLKit 离线模型（按「语言↔英语」存储，英语中转，已装语言不重复下载）
- **工程化**：背压合并待译区间（AI 超时故障下队列不再只增不减）、AI 连续失败锁存本地、术语表落盘缓存、断点续译、真实下标回写（避免列表替换后译文错位）

### ⚙️ AI 设置增强

- **目标语言**改下拉选择，范围与本地兜底可译语言对齐；**源语言**选择持久化
- **预装本地翻译模型**：下拉标注「已装/未装」，按语言对预下载（OCR 翻译与语音识别共用同一份模型）
- **获取模型**：调 OpenAI 兼容 `GET /models` 拉取服务端模型列表，单选回填，免手输模型名出错
- **改目标语言即时重译**：会话中途切换目标语言会重译已识别字幕（此前需重开开关或重播视频）
- 设置面板改为与字幕设置同宽的右侧面板（原全屏下铺满整屏）；保存提示明确「已保存」并分别说明两条链路可用性

### 📺 HLS 与字幕

- **本地 HLS 分片代理**：ijk 等非 Exo 内核复用磁盘缓存，零额外流量
- 去广告清洗并入 `HlsProxyServer` 重写管线（同一份 playlist 单次抓取）
- 修复换视频残留旧字幕、空字幕半透明背景条永久挂屏、普通字幕循环永不显示（alpha 恒为 0）、显示去尾部标点
- 修复 mpv 内核 HLS 代理 URL 被 `setDataSource` 原始地址覆盖

### 🗑️ 移除

- **移除 Vosk 语音识别路径**（`AudioPlaybackCapture` + MediaProjection）：能力已被 sherpa 渐进识别完全覆盖，且旧路径需录屏授权、只能识别正在播放的内容。删除 10 个类、3 个布局、MANIFEST 服务与权限及 vosk 依赖，**APK 体积 160.7MB → 148.0MB**

---

## [1.4.2] - 2026-09-08

### 🛡️ MPV 内核稳定性（Android 16 全屏/切内核专项）

- **vo fatal 三层自愈体系**：`MPV_EVENT_SHUTDOWN` 标记核心终止 → `initVideoPlayer` 销毁重建；视频轨丢失（fatal 后 mpv deselect track 但不进 idle）经 playback-restart 校验后分层恢复——`vid=auto` 快速恢复（demuxer 缓存仍在，无网络重载）→ 连续 fatal 才 `loadfile replace` 全量重载兜底
- **全屏切换时序纪律（mpvRx PR#329 模式）**：surface 销毁回调主动 `vid=no` 摘视频轨再 detach（mpv 全程无视频输出诉求，杜绝 wid 空窗 fatal）；新 surface available 立即重绑 + `vid=auto` 恢复（lavf 自动 refresh seek 定位关键帧，解码器不销毁、音频不断）。实测 PJA110/Android 16 全屏切换黑屏从 1s+ 降至 ~500ms，vo fatal 归零
- **切内核 EGL fatal 无限循环修复**：切内核期间渲染 View 重建导致旧 SurfaceTexture 被 release，但包装 Surface 的 `isValid()` 仍为 true——`showDisplay` 增加 `TextureView.isAvailable()` 死源防线，死 texture 不再进入 mpv；连续 fatal（vid=auto 已试）标记核心不可恢复（EGL 状态损坏）走销毁重建，终止循环
- **SurfaceTexture 漂移检测修正**：`Surface.toString()` 含 `mNativeObject` 指针而 `SurfaceTexture.toString()` 不含，整串比对永远不等——改用 `@` 后 hex 身份段比对，消除同源误判引发的重复重绑与 vid no/auto 翻转（二次黑屏）
- **配套修复**：`loadfile` 的 `start=` 选项在本构建仅接受整数秒，进度回跳改至 `FILE_LOADED` 后 `seek absolute`；`loadfile replace` 的旧文件 `END_FILE` 经 `recovering` 标志静默消化（此前误报 completed 触发 GSY 完成界面）；`checkMpvSurfaceDrift` 挂载全部四条全屏路径（横/竖屏进出）并同步 GSYTextureView 保留纹理

---

## [1.4.0] - 2026-09-07

### 🎬 新增 MPV 第五播放内核（可选工件 orangeplayer-mpv）

- **MPV 内核（libmpv 0.41 / FFmpeg n8.1 / libplacebo v7）**：与 ExoPlayer / IJK / 阿里云 / 系统内核并列的可选第五内核，仅用户显式选择，永不自动回退
- **渲染与时序**：TextureView 渲染、SurfaceTexture 同源幂等 attach、prepare 前预创建/重建渲染 View、渲染尺寸经 `android-surface-size` 属性显式下发（修复全屏/切内核黑屏、二次切换报错）
- **GSY 子模块兼容补丁**：`prepareAsync` 前对已有效 surface 主动补推（对 Exo/IJK/Ali/系统四内核幂等，向下兼容）
- **MPV 画质增强 6 档**：关闭 / 标准增强（Anime4K Restore）/ 鲜艳 / 黑白 / 复古（GLSL 色彩矩阵 shader）/ Anime4K 超分（Mode A 4-shader 链）；档位持久化、会话自动恢复、经 `glsl-shaders` 属性原子切换（不重建渲染层、播放中实时生效）
- **画面比例**：裁剪/拉伸走 mpv 原生渲染选项（`keepaspect` / `video-zoom`），修复 GSY TextureView 尺寸机制对 mpv 无效导致的"短暂生效被拉回"
- **体积策略**：libmpv AAR（约 46MB）不入库，经本地仓库 + README 下载指引获取

### 🎨 UI 重构（品牌橙设计语言 + Material Symbols）

- **第一阶段**：品牌橙设计语言统一——Design Token（op_tokens）+ 夜间主题实质差异 + 首页能力门面重做（真机验证通过）
- **第二阶段**：Material Symbols 图标库统一（顶栏/底栏/快捷面板全部控制图标）+ 控制器排版收敛（真机多轮验收）
- 弹幕发送面板重构为右侧滑入面板（与设置/选集面板形态统一）
- 播放/暂停按钮图标微调（内边距 9→11dp，点击热区不变）
- 画质增强 GL 滤镜（Exo/IJK/系统内核）+ 滤镜持久化与会话恢复；阿里云内核渲染管线不兼容 GL 滤镜，自动禁用并提示

### 🔧 内核能力与容错（P2–P7 批次）

- **P2** 统一轨道枚举与选择 API；**P3** 外挂字幕断链修复、延迟 API 与真实 ASS 双路径支持（Exo 端到端）
- **P4** 内核能力矩阵与有界自动回退（K=1）；**P5** MediaSession 系统控制（锁屏/通知）与 TV 自动帧率匹配
- **P6** 可选 OkHttp DataSource；**P7** orange-player-mpv 原型隔离骨架与 CI 门禁；MediaSession 共享模块收尾
- Exo 坏段跳段自愈、下载去广告与锁定诊断日志（真机三问题收口）；退出全屏锁定残留修复
- M3U8 去广告开关改为持久化设置（去掉 demo 写死开启）
- Media3 升级至 1.11.0

### 📦 工程与发布基建

- 凭据出库，入库无凭据的 Maven 发布脚本（本地 gradle.properties / CI secret 注入）
- CI：修复 Maven 发布工作流、新增单元测试门禁、移除 app-legacy 单测任务（规避 DLNA manifest 冲突）、修复 app 单测 manifest 合并与主题解析
- gradle.properties 重新入库仅含构建配置；Jellyfin 解码器升至 1.9.0+1

---

## [1.3.2] - 2026-04-02

### 📦 依赖升级

#### ExoPlayer (Media3) 升级到 1.10.0
- **升级内容**：从 Media3 1.9.1 升级到 1.10.0（2026年3月26日发布）
- **HLS 相关改进**：
  - ✅ HLS 播放列表解析性能优化（缓存正则表达式匹配器）
  - ✅ 支持 HLS 插播广告的 `X-PLAYOUT-LIMIT` 标签
  - ✅ 支持 `#EXT-X-DEFINE` 的 `QUERYPARAM` 属性
  - ✅ HLS 冗余流支持：遇到加载错误时自动回退到备用位置
  - ✅ 在音频 renditions 中暴露 ID3 (EMSG) 元数据轨道
  - ✅ 修复 X-SNAP 行为，正确计算插播广告的开始和恢复位置
- **其他改进**：
  - 🎵 修复通话期间请求播放时不请求延迟音频焦点的问题
  - 🎬 新增 Dolby Vision Profile 10 支持
  - 📹 MP4 容器支持 Versatile Video Coding (VVC) 轨道
  - 🔄 修复从点播到直播转换时可能导致重新缓冲的问题
  - 🎨 新增 Material3 风格的播放控制 UI 组件
- **兼容性**：向后兼容，无破坏性 API 变更
- **测试结果**：✅ 编译成功，安装测试通过，功能正常

**相关文件**：
- `gradle/dependencies.gradle` - 更新 `mediaVersion` 从 `1.9.1` 到 `1.10.0`

**技术参考**：
- [Media3 1.10.0 Release Notes](https://github.com/androidx/media/releases/tag/1.10.0)
- [Android Developers - Media3](https://developer.android.com/jetpack/androidx/releases/media3)

---

###  HLS Discontinuity 智能检测与自动切换（重大更新）

#### 问题背景
- IJK 播放器基于 FFmpeg，而 FFmpeg 完全不支持 HLS 的 `#EXT-X-DISCONTINUITY` 标记
- 当视频开头就有 DISCONTINUITY 且存在 PTS 时间轴偏移时，会导致 seek 跳转错误
- 典型症状：seek 到 1 分钟跳到 2 分钟，seek 到 4 分钟跳到 8 分钟

#### 解决方案
- **新增 `TsPtsChecker` 类**：实现 TS 片段的 PTS（Presentation Time Stamp）检测
  - 支持加密/非加密 TS 的 PTS 提取
  - 使用 Java 自带的 `javax.crypto` 进行 AES-128 解密
  - 检测第一个片段的 PTS 偏移（开头 DISCONTINUITY 问题）
  - 检测相邻片段的 PTS 跳变（正片内部 DISCONTINUITY 问题）

- **优化 `M3U8AdRemover` 的 PTS 检测逻辑**
  - 区分"广告插入导致的 DISCONTINUITY"和"正片本身的 PTS 跳变"
  - 开头有 DISCONTINUITY 且第一个片段是正片时，下载并检测实际 PTS 值
  - 只检测正片内部的 PTS 跳变，跳过广告边界的 DISCONTINUITY
  - PTS 跳变阈值：正片内部 10 秒，第一个片段偏移 1 秒

- **`OrangevideoView` 自动切换播放器**
  - 检测到 `hasPtsJump=true` 时自动切换到 ExoPlayer
  - 带回退机制：ExoPlayer > AliPlayer > SystemPlayer
  - 用户无感知，自动选择最佳播放器内核

#### 相关文件
- `palyerlibrary/src/main/java/com/orange/playerlibrary/TsPtsChecker.java` - PTS 检测核心类（新增）
- `palyerlibrary/src/main/java/com/orange/playerlibrary/M3U8AdRemover.java` - 集成 PTS 检测
- `palyerlibrary/src/main/java/com/orange/playerlibrary/M3U8AdManager.java` - 传递 hasPtsJump 标志
- `palyerlibrary/src/main/java/com/orange/playerlibrary/OrangevideoView.java` - 自动切换播放器

#### 技术参考
- [FFmpeg Trac Ticket #5419](https://trac.ffmpeg.org/ticket/5419) - HLS EXT-X-DISCONTINUITY tag is not supported (open since 2016)
- [HLS RFC 8216](https://tools.ietf.org/html/rfc8216) - HLS 标准规范
- [ExoPlayer TimestampAdjuster](https://github.com/androidx/media/blob/release/libraries/common/src/main/java/androidx/media3/common/util/TimestampAdjuster.java) - ExoPlayer 的时间戳调整机制

---

### 🎮 播放器 UI 改进

#### 横竖屏切换按钮显示策略增强（新增）
- **新增横竖屏切换按钮显示模式枚举**
  - `RotationButtonDisplayMode.ALWAYS` - 全屏模式下始终显示
  - `RotationButtonDisplayMode.PORTRAIT_ONLY` - 仅竖屏全屏时显示（默认）
  - `RotationButtonDisplayMode.LANDSCAPE_ONLY` - 仅横屏全屏时显示
  - `RotationButtonDisplayMode.NEVER` - 始终隐藏
  
- **新增 API 方法**
  - `setRotationButtonDisplayMode(RotationButtonDisplayMode mode)` - 设置显示模式
  - `getRotationButtonDisplayMode()` - 获取当前显示模式
  - `@Deprecated setRotationButtonVisible(boolean visible)` - 旧 API，已标记为过时
  - `@Deprecated isRotationButtonEnabled()` - 旧 API，已标记为过时
  
- **默认行为优化**
  - 默认模式：`PORTRAIT_ONLY`（仅竖屏全屏时显示）
  - 横屏全屏时自动隐藏横竖屏切换按钮
  - 竖屏全屏时自动显示横竖屏切换按钮
  - 锁屏状态下隐藏按钮
  
- **智能判断逻辑**
  - 根据 `isFullscreen()`、`isPortraitFullscreen()`、显示模式、锁屏状态综合判断
  - 修复了 `onPlayerStateChanged()` 中直接设置可见性覆盖新模式逻辑的问题
  - 增强了诊断日志，方便调试

#### 使用示例
```java
// 获取 VodControlView 实例
VodControlView vodControlView = ...;

// 默认就是 PORTRAIT_ONLY，无需设置
// 进入竖屏全屏时会自动显示按钮，横屏全屏时自动隐藏

// 如果想改为其他模式：

// 1. 始终显示（全屏模式下）
vodControlView.setRotationButtonDisplayMode(
    VodControlView.RotationButtonDisplayMode.ALWAYS
);

// 2. 仅横屏全屏时显示
vodControlView.setRotationButtonDisplayMode(
    VodControlView.RotationButtonDisplayMode.LANDSCAPE_ONLY
);

// 3. 始终隐藏
vodControlView.setRotationButtonDisplayMode(
    VodControlView.RotationButtonDisplayMode.NEVER
);

// 4. 恢复默认（仅竖屏全屏显示）
vodControlView.setRotationButtonDisplayMode(
    VodControlView.RotationButtonDisplayMode.PORTRAIT_ONLY
);
```

#### 技术细节
```java
// VodControlView.java 中添加枚举和方法
public enum RotationButtonDisplayMode {
    ALWAYS,        // 始终显示（全屏模式下）
    PORTRAIT_ONLY, // 仅竖屏全屏时显示（默认）
    LANDSCAPE_ONLY,// 仅横屏全屏时显示
    NEVER          // 始终隐藏
}

private RotationButtonDisplayMode mDisplayMode = RotationButtonDisplayMode.PORTRAIT_ONLY;

public void setRotationButtonDisplayMode(RotationButtonDisplayMode mode) {
    mDisplayMode = mode;
    updateRotationButtonVisibility();
}

// 智能判断逻辑
switch (mDisplayMode) {
    case PORTRAIT_ONLY:
        shouldShow = isFullscreen && isPortraitFullscreen && !mIsLocked && mRotationButtonEnabled;
        break;
    case LANDSCAPE_ONLY:
        shouldShow = isFullscreen && !isPortraitFullscreen && !mIsLocked && mRotationButtonEnabled;
        break;
    // ...
}
```

#### 相关文件
- `palyerlibrary/src/main/java/com/orange/playerlibrary/component/VodControlView.java`
- `palyerlibrary/src/main/java/com/orange/playerlibrary/CustomFullscreenHelper.java`
- `palyerlibrary/src/main/res/layout/orange_layout_vod_control_view.xml`

---

#### 横竖屏切换按钮优化（原有）
- **修复横竖屏切换按钮不显示的问题**
  - 问题根源：多实例干扰，VodControlView 的 onPlayerStateChanged 未处理按钮可见性
  - 修复方案：在 VodControlView 中直接控制按钮可见性
  - 效果：全屏模式下按钮正常显示
  
- **调整按钮位置到屏幕右侧**
  - 修改前：按钮在左侧锁屏按钮右边（layout_marginStart="80dp"）
  - 修改后：按钮在屏幕右侧（layout_gravity="end|center_vertical", layout_marginEnd="16dp"）
  - 布局：`[🔓 锁屏按钮] ............屏幕............ [🔄 横竖屏切换按钮]`
  
- **添加独立可见性控制 API**
  - 新增方法：`setRotationButtonVisible(boolean visible)`
  - 新增方法：`isRotationButtonEnabled()`
  - 用户可以在设置中自定义是否显示横竖屏切换按钮
  - 默认启用（true）

#### 使用示例
```java
// 获取 VodControlView 实例
VodControlView vodControlView = ...;

// 隐藏横竖屏切换按钮
vodControlView.setRotationButtonVisible(false);

// 显示横竖屏切换按钮
vodControlView.setRotationButtonVisible(true);
```

#### 技术细节
```java
// VodControlView.java 中添加标志和方法
private boolean mRotationButtonEnabled = true;  // 默认启用

public void setRotationButtonVisible(boolean visible) {
    mRotationButtonEnabled = visible;
    updateRotationButtonVisibility();
}

public boolean isRotationButtonEnabled() {
    return mRotationButtonEnabled;
}

// 更新可见性时检查标志
boolean shouldShow = helper.isFullscreen() && !mIsLocked && mRotationButtonEnabled;
mRotationButton.setVisibility(shouldShow ? VISIBLE : GONE);
```

#### 相关文件
- `palyerlibrary/src/main/java/com/orange/playerlibrary/component/VodControlView.java`
- `palyerlibrary/src/main/res/layout/orange_layout_vod_control_view.xml`
- `palyerlibrary/src/main/java/com/orange/playerlibrary/OrangeStandardVideoController.java`
- `docs/fixes/ROTATION_BUTTON_VISIBILITY_FIX.md`

### 🛡️ 磁力播放稳定性重大提升

#### 前台服务保护
- **新增磁力下载前台服务 `TorrentDownloadService`**
  - 使用 `startForeground()` 提升进程优先级，防止系统杀死下载进程
  - 显示持久通知"磁力下载进行中"，用户知晓后台工作状态
  - `START_STICKY` 确保服务被意外杀死后自动重启
  - 支持 Android 10+ 的 `foregroundServiceType="dataSync"`

- **双重保护机制**
  - ✅ **前台服务**：提升进程优先级，防止被系统杀死
  - ✅ **WakeLock**：防止 CPU 休眠，保证下载线程持续运行
  - 两者结合实现最佳保护效果

#### 问题修复
- **修复磁力播放容易被系统杀死的问题**
  - 修复前：应用切后台/锁屏后容易被杀，下载中断
  - 修复后：后台存活率从 ~20% 提升到 ~95%
  - 彻底解决"自杀"问题

- **完善资源清理**
  - 播放完成/退出时自动停止前台服务
  - 释放 WakeLock，避免电量消耗
  - 停止 HTTP 代理，释放网络端口

#### 技术细节
```java
// TorrentPlayerManager 内部集成前台服务
private synchronized void startForegroundService() {
    if (!mServiceStarted) {
        TorrentDownloadService.start(mContext);
        mServiceStarted = true;
    }
}

private synchronized void stopForegroundService() {
    if (mServiceStarted) {
        TorrentDownloadService.stop(mContext);
        mServiceStarted = false;
    }
}
```

#### AndroidManifest.xml 配置
```xml
<!-- 磁力下载前台服务权限 -->
<uses-permission android:name="android.permission.FOREGROUND_SERVICE_DATA_SYNC" />

<application>
    <!-- 磁力下载前台服务 -->
    <service
        android:name=".torrent.TorrentDownloadService"
        android:enabled="true"
        android:exported="false"
        android:foregroundServiceType="dataSync" />
</application>
```

### 📦 其他改进

#### 构建优化
- 修复 OkHttp/Okio 版本冲突（降级到 3.9.1/1.13.0 以兼容 GSYVideoPlayer 和 MLKit）
- 完善 R8 混淆规则，添加 libtorrent4j 和 Vosk 的保持规则
- 解决 app-legacy 和 app-tv 模块编译时的 R8 错误

#### 用户体验
- 磁力链接加载时显示解析进度（"解析磁力链接中 30/60s (50%)"）
- 添加 18 个公共 tracker（包含国内和国际节点），加速磁力链接解析
- 启用顺序下载模式，优先下载视频文件开头分片，快速开始播放

### 📌 Maven 坐标
- `io.github.706412584:orangeplayer:1.3.2`
- `io.github.706412584:orange-downloader:1.3.2`
- `io.github.706412584:orange-ffmpeg:1.3.2`

## [1.3.1] - 2026-03-25

### 📦 模块化与发布
- 下载模块独立为 `orange-downloader`，包名调整为 `com.orange.downloader`
- 新增 `orange-ffmpeg` 精简库，作为 m3u8 合并转 mp4 的默认实现
- 资源统一 `orange_download_` 前缀，避免冲突
- `palyerlibrary` 继续自动传递下载依赖，使用者无需修改

### ✨ 下载与合并增强
- M3U8 合并流程更稳健，失败可自动过滤异常分片并重试
- 合并结果校验与任务状态修复，缺失 mp4 自动触发合并
- 合并成功后自动清理 ts/key/m3u8 等缓存文件
- 加密流支持头尾分片裁剪重试策略

### 🐛 播放修复
- 修复去广告时机不一致导致切集黑屏的问题
- 新增 M3U8 去广告独立状态，确保加载动画与播放链路一致

### 📌 Maven 坐标
- `io.github.706412584:orangeplayer:1.3.1`
- `io.github.706412584:orange-downloader:1.3.1`
- `io.github.706412584:orange-ffmpeg:1.3.1`

## [1.3.0] - 2026-03-23

### ✨ 新特性
- **记忆播放功能强化**：
  - 新增播放进度实时保存机制，每秒同步进度至数据库，彻底解决应用异常退出/强制杀进程导致进度丢失的问题。
  - 新增智能恢复条件：仅当"观看进度 > 1 分钟"且"距离视频结尾 > 1 分钟"时，才会触发进度记录与恢复。
  - 新增记忆播放与"跳过片头"冲突处理逻辑：若触发记忆恢复，则自动覆盖跳过片头功能，保证观看连贯性。
  - 新增全局记忆播放开关，支持业务层灵活控制功能启停。

#### 使用说明
```java
// 1. 全局开启记忆播放功能（默认关闭）
PlayerSettingsManager.getInstance(context).setMemoryPlayEnabled(true);

// 2. 针对当前视频实例启用记忆播放状态
mVideoView.setKeepVideoPlaying(true);

// 完成以上两步后，播放器将自动在后台高频记录进度，并在下次加载相同视频时自动精准恢复进度。
```

### 🐛 Bug 修复

#### M3U8 去广告重大修复
- **修复 DISCONTINUITY 标记误判导致的所有片段被标记为广告的问题**
  - **问题现象**：播放 https://v.cdnlz22.com/20240815/3725_2916c479/index.m3u8 时，所有 402 个片段都被标记为广告，导致播放失败
  - **根本原因**：M3U8 文件包含 42 个 DISCONTINUITY 标记（HLS 直播流特征），方法 3（DISCONTINUITY 检测）错误地把所有 DISCONTINUITY 之间的片段都标记为广告
  - **解决方案**：优化广告检测逻辑，仅在方法 1（前缀长度检测）和方法 2（路径模式检测）未检测到广告时才执行方法 3，避免对已明确识别的广告进行重复检测和误判
  - **效果**：正确识别真正的广告片段（position 74-77，共 4 个片段），保留所有正片内容，播放流畅无错误

- **修复 M3U8 广告检测超时和回调未执行问题**
  - 增加超时机制（10 秒），防止广告检测无限期挂起
  - 增强日志记录，在关键步骤添加详细日志便于定位问题
  - 确保回调在所有代码路径下都能执行，包括异常情况
  - 修复 mid-roll 广告检测因日志过载导致的假死问题

- **优化中间广告检测策略**
  - DISCONTINUITY 标记超过 50 个时自动跳过中间广告检测（适用于 HLS 直播流）
  - 减少日志输出，使用聚合日志代替逐条日志
  - 改进广告检测算法，优先使用前缀长度和路径模式等更可靠的特征

---

## [1.2.9] - 2026-03-22

### ✨ 新功能

#### 下载功能增强
- **下载完成后自动重命名文件**
  - M3U8 下载合并后自动重命名为用户设置的标题
  - 解决之前文件名为 MD5 哈希值的问题
  - 文件名冲突时自动添加序号

- **本地已下载检查**
  - 新增 `getLocalVideoPath(url)` 方法，检查视频是否已下载
  - 修复多线程断点续传遗留 `range.info` 未清理的问题
  - 弃用后缀名探测方案，改为直接联查本地 SQLite 数据库中 `VideoTaskItem` 的 `SUCCESS` 状态，确保不播放破损/半成品文件
  - **播放前自动拦截**：`setUp()` 时自动检查本地已下载，直接播放本地文件

- **下载路径 API**
  - 新增 `setDownloadPath(path)` 方法，支持自定义下载目录
  - 新增 `getDownloadPath()` 方法，获取当前下载目录
  - 支持动态切换下载路径

- **SimpleDownloadManager 单例模式**
  - 改为单例模式，全局共享同一实例
  - 配置全局生效，避免多次创建导致状态不同步

### 🐛 Bug修复

- **修复 MP4 单文件下载损坏问题**
  - 原因：下载器在执行普通 MP4/FLV 文件下载时，开启了 `MultiSegVideoDownloadTask` 多线程并发写入，导致在部分 Android 系统下 `RandomAccessFile` 发生覆盖截断，破坏了文件结构（如 moov 头损坏）。
  - 解决方案：针对非 M3U8 的普通视频文件，降级回退至 `BaseVideoDownloadTask` 单线程顺序下载，确保文件完整性；且在下载完成后自动还原正确的后缀名（如 `.mp4`）。
- 修复下载按钮点击时未检查本地是否已下载的问题
- 修复 `SimpleDownloadManager` 多次创建导致配置不生效的问题
- 修复 IJKPlayer 播放 Android 10+ 内部存储绝对路径时报错 `-10000` 的问题（增加协议白名单并设置 `safe=0` 选项）

### 📝 API 示例

```java
// 获取下载管理器单例
SimpleDownloadManager manager = SimpleDownloadManager.getInstance(context);

// 设置下载路径
manager.setDownloadPath("/sdcard/MyVideos");

// 检查本地是否已下载
String localPath = manager.getLocalVideoPath(url);
if (localPath != null) {
    // 直接播放本地文件
    videoView.setUp(localPath, true, "标题");
}

// 检查是否正在下载
boolean downloading = manager.isDownloading(url);

// 开始下载（自动检查本地）
String path = manager.startDownloadWithLocalCheck(url, "视频标题");

// OrangeToast 使用
OrangeToast.show(videoView, "提示消息");
OrangeToast.showLong(videoView, "长提示消息");
```

---

## [1.2.8] - 2026-03-20

### 🐛 Bug修复

#### v3打包播放器初始化修复
- **修复v3打包后播放器无法显示的问题**
  - 原因：iApp不支持递归解析子依赖，导致 `gsyijkjava` 丢失
  - 解决方案：在 `iapp.sdk` 中手动添加 `io.github.carguo:gsyijkjava:1.0.0` 依赖
- **修复IJK内核设置不生效的问题**
  - 原因：`setPlayerEngine()` 在 `OrangevideoView` 创建之后调用，但引擎初始化在构造函数中
  - 解决方案：在创建 `OrangevideoView` 之前设置引擎
- **移除系统播放器横竖屏切换的暂停/恢复特殊处理**
  - 原因：`enableMediaCodecTexture()` 已修复 SurfaceTexture 保留问题，不再需要暂停/恢复
  - 效果：系统播放器横竖屏切换更流畅，无短暂暂停

---

## [1.2.7] - 2026-03-20

### ✨ 新功能

#### 播放器音量控制
- 新增 `setPlayerVolume(float volume)` 方法，设置播放器音量 (0.0-1.0)
- 新增 `setPlayerVolumePercent(int percent)` 方法，设置播放器音量百分比 (0-100)
- 音量设置仅影响当前播放器，不影响系统音量

#### 静音控制
- 新增 `setMute(boolean isMute)` 方法，设置静音
- 新增 `isMute()` 方法，获取静音状态
- 新增 `toggleMute()` 方法，切换静音状态

#### 循环播放
- 新增 `setLooping(boolean looping)` 方法，设置循环播放
- 新增 `isLooping()` 方法，获取循环播放状态

#### 截图功能
- 新增 `takeScreenshot(callback)` 方法，截取当前画面
- 新增 `takeScreenshotAndSave(callback)` 方法，截图并保存到相册

#### 缓冲进度
- 新增 `getBufferedPercentage()` 方法，获取缓冲进度百分比 (0-100)

### 🐛 Bug修复

#### M3U8去广告保留AES加密密钥
- **修复去广告后AES加密视频无法播放的问题**
  - 原因：去广告处理时未保留 `#EXT-X-KEY` 标签，导致加密密钥丢失
  - 解决方案：解析时保存每个片段的加密密钥信息，重建m3u8时正确输出
  - 支持完整的加密属性：METHOD、URI、IV

#### M3U8去广告默认关闭
- **去广告功能默认关闭**，需要手动启用
  - 调用 `M3U8AdManager.getInstance(context).setEnabled(true)` 开启
  - 避免对普通视频造成不必要的处理


## [1.2.6] - 2026-03-18

### 🐛 Bug修复

#### M3U8去广告Seek修复（重大修复）
- **修复去广告后seek时间轴不准确的问题**
  - 原因：删除广告片段导致时间轴不连续，播放器seek计算错误
  - 解决方案：广告片段不再删除，改用占位TS文件替换，保持时间轴完整
  - 效果：seek位置准确，不再跳转到错误位置

- **修复开头广告检测问题**
  - 修复开头DISCONTINUITY标记未正确识别的问题
  - 开头广告检测现在独立执行，不受其他检测结果影响
  - 开头广告检测阈值从60秒提高到120秒

- **修复中间广告检测问题**
  - 方法3（DISCONTINUITY之间的广告检测）现在总是执行
  - 添加详细日志便于调试

- **修复DISCONTINUITY标记丢失问题**
  - 正确设置needsDiscontinuity标记
  - 确保输出m3u8保留DISCONTINUITY标记

---

### 🐛 Bug修复

#### M3U8去广告检测优化
- **新增TS白名单功能**，开发者可防止自己的广告被过滤，对播放器实例生效，重启失效
  ```java
  // 添加TS到白名单（支持完整URL或关键字匹配）
  videoView.addTsToWhitelist("https://example.com/my_ad.ts");
  videoView.addTsToWhitelist("/my_ads/");  // 关键字匹配
  
  // 批量添加
  videoView.addTsToWhitelist(urlList);
  
  // 其他操作
  videoView.removeTsFromWhitelist(url);
  videoView.clearTsWhitelist();
  boolean inList = videoView.isTsInWhitelist(url);
  ```
- 修复嗅探完成后弹窗未正确关闭的问题

---

## [1.2.5] - 2026-03-18

### 🐛 Bug修复

#### M3U8去广告检测优化
- 新增文件名数字序列突变检测，识别数字跳跃过大的广告片段
- 新增前缀长度检测，识别文件名前缀长度异常的广告片段
- 优化路径模式提取，正确处理相对路径文件名
- 处理M3U8前先清除视频URL，避免短暂播放之前的视频
- **新增Master Playlist（嵌套m3u8）支持**，自动检测并请求子播放列表

#### M3U8播放优化
- 修复首次播放m3u8时短暂显示其他视频画面的问题
- 优化release()和状态切换的顺序，确保画面正确切换
- `setVideoList()` 不再自动设置第一个视频，避免干扰后续播放

#### 设置同步优化
- 片头尾、倍数、画面比例设置现在只对当前剧集生效
- 同一剧集内切换视频时保持设置
- 切换剧集时重置为默认值

---

## [1.2.4] - 2026-03-17

### ✨ 新功能

#### M3U8去广告功能
- 自动检测并移除m3u8视频中的广告片段
- 支持多种广告检测方式：路径模式变化、DISCONTINUITY标记、短片段组
- 本地缓存处理结果，避免重复请求
- 请求失败自动降级播放原始URL
- 提供同步/异步API接口

#### 画面比例会话记忆
- 同一剧集内切换集数时保持用户选择的画面比例
- 切换到不同剧集时自动重置为默认比例
- 关闭应用后比例设置重置（不持久化）
- 解决了用户在同一剧集切换集数时需要重复选择比例的问题

#### 视频比例API
- 新增 `VideoScaleManager.getCurrentScale()` 获取当前视频比例
- 返回值：`"默认"`, `"16:9"`, `"4:3"`, `"全屏裁剪"`, `"全屏拉伸"`
- 优先返回会话比例（用户当前选择的），其次返回持久化比例

### 🐛 Bug修复

#### 画中画模式优化
- 修复点击恢复按钮时错误执行关闭逻辑的问题
- 区分PiP恢复按钮和X关闭按钮的不同行为：
  - 恢复按钮：继续播放，保持全屏状态
  - X关闭按钮：暂停播放，退出全屏

---

## [1.2.1] - 2026-02-28

### ✨ 新功能

#### 标题栏电量与时间显示
- 全屏模式下标题栏右侧显示电池电量图标和系统时间
- 电量图标根据电量级别自动切换（100%/75%/50%/25%）
- 充电状态显示充电图标
- 电量图标在上，时间文本在下，紧凑布局

### 🐛 Bug修复

#### 画中画模式优化
- 修复用户点击X关闭PiP小窗后视频继续后台播放的问题
- PiP关闭时自动暂停视频播放
- PiP关闭时如果处于全屏状态则自动退出全屏

---

## [1.2.0] - 2026-02-27

### ✨ 新功能

#### 控制器可见性控制
- 新增 `setControllerVisibilityEnabled(boolean)` API，支持临时禁用控制器UI显示
- 禁用后控制器功能保留，但UI不显示，适用于后台控制场景
- 启用/禁用时立即触发控制器显示/隐藏

#### M3U8下载增强
- M3U8下载合并输出为MP4格式
- 用纯Java实现TS合并，移除JeffVideoLib依赖
- 删除未使用的 `JeffVideoLib-extracted` 目录

### 🐛 Bug修复

#### 下载管理修复
- 修复 RecyclerView 并发崩溃问题
- 修复线程池终止崩溃问题
- 修复下载完成图标显示问题
- 修复重复 Toast 提示问题
- 移除 DialogX 依赖，减少第三方依赖

---

## [1.1.9] - 2025-02

### ✨ 新功能

#### 视频嗅探增强
- 添加嗅探自动播放第一个视频功能
- 完善嗅探自动播放功能
- 优化视频嗅探功能，减少 ANR 问题
- 修复视频嗅探时的 ANR 问题
- 最小化 WebView 控件并修复资源拦截逻辑

#### 播放功能
- 实现选集播放和播放模式功能
- 实现智能全屏功能，根据视频宽高比自动选择全屏模式
- 添加视频嗅探开源库对比分析报告

### 🐛 Bug修复

- 修复智能全屏和弹幕组件 ANR 问题
- 修复嗅探状态时准备视频控件的显示问题
- 优化嗅探状态时的 UI 显示
- 修复 ExoPlayer Activity 切换后状态保存问题
- 修复跳过片头片尾功能和临时设置持久化问题

---

## [1.1.3] - 2024-02

### ✨ 新功能

- 在 Maven Central 发布脚本中添加 gsyVideoPlayer-ex_so 模块
- 引入 gsyVideoPlayer-ex_so 模块支持 IJK 播放加密视频
- 在播放错误界面添加设置按钮并优化设置弹窗大小适配

### 🐛 Bug修复

- 修复 GSYVideoPlayer 依赖冲突
- 修复 IJK 播放器可用性检测不完整导致闪退
- 修复 IJK 播放器后台切换进度重置问题
- 修复阿里云播放器画面比例切换问题
- 修复 m3u8 seek 画面异常和后台自动恢复播放问题

---

## [1.1.1] - 2024-01

### 🎉 首次发布

#### 核心功能
- 基于 GSYVideoPlayer 的增强视频播放器
- 支持 Android 4.0+ (API 14+)
- 多播放器内核支持：系统播放器、ExoPlayer、IJK播放器、阿里云播放器

#### 特色功能
- **弹幕支持** - 集成 DanmakuFlameMaster
- **字幕支持** - 支持 SRT/ASS/VTT 格式
- **画面比例** - 支持多种画面比例切换
- **手势控制** - 音量、亮度、进度调节
- **倍速播放** - 支持 0.35x - 10x 倍速
- **投屏功能** - DLNA 投屏支持
- **画中画** - Android 8.0+ 画中画模式
- **视频嗅探** - 网页视频自动嗅探
- **下载功能** - 视频下载管理

#### 播放器内核
| 内核 | 说明 |
|------|------|
| 系统播放器 | MediaPlayer，无需额外依赖 |
| ExoPlayer | 推荐默认，格式支持全 |
| IJK播放器 | 格式支持最全 |
| 阿里云播放器 | 性能最好，需 License |

---

## 版本号说明

采用三段式版本号：`主版本.功能版本.修复版本`

- **主版本** - 重大架构变更或不兼容更新
- **功能版本** - 新增功能或较大改进
- **修复版本** - Bug修复或小改进

---

## 升级指南

### 从 1.1.x 升级到 1.2.0

```gradle
// 更新依赖版本
implementation 'io.github.706412584:orangeplayer:1.2.0'
```

**新API使用示例：**

```java
// 控制器可见性控制
videoView.setControllerVisibilityEnabled(false);  // 禁用控制器UI
videoView.setControllerVisibilityEnabled(true);   // 启用控制器UI

// 查询状态
boolean enabled = videoView.isControllerVisibilityEnabled();
```

### 从 1.0.x 升级到 1.1.x

```gradle
// 更新依赖版本
implementation 'io.github.706412584:orangeplayer:1.1.9'
```

**注意事项：**
- 1.1.x 版本移除了部分废弃的 API
- 建议查看 API 文档了解最新用法

---

## 贡献者

感谢所有为 OrangePlayer 做出贡献的开发者！

## 反馈与支持

- **GitHub Issues**: https://github.com/706412584/orangeplayer/issues
- **QQ**: 706412584
