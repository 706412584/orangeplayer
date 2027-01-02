package com.orange.player.compose

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Bitmap
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.Toast
import androidx.compose.runtime.*
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import com.orange.playerlibrary.FullscreenMode.*
import com.orange.playerlibrary.OrangevideoView
import com.orange.playerlibrary.PlayerConstants.*
import com.orange.playerlibrary.PlayerSettingsManager
import com.orange.playerlibrary.VideoEventManager.ControlAction
import com.orange.playerlibrary.interfaces.OnStateChangeListener
import com.orange.playerlibrary.utils.EpisodeUrlMatcher

internal enum class Page(val title: String) {
    Open("打开视频"), Settings("播放设置"), Preferences("播放偏好"), Episodes("播放列表"),
    Speed("播放倍速"), Boost("长按倍速"), Engine("内核与解码"), Display("画面设置"),
    Extensions("扩展包管理"), Subtitles("字幕设置"), Network("加载网络字幕"), Voice("语音生成字幕"),
    Download("下载视频"), Downloads("下载管理"), Timer("定时关闭"), Skip("片头片尾"),
    DanmakuInput("发送弹幕"), DanmakuSettings("弹幕设置"), Ai("翻译与模型设置"),
    Ocr("画面字幕识别"), Languages("OCR 语言包"), Sniffing("网页视频嗅探"),
    History("播放历史"), Diagnostics("更多测试"), Cast("投屏设备")
}

internal data class Episode(val index: Int, val title: String, val url: String)

internal data class Gesture(val icon: CitrusIcon, val text: String, val fraction: Float?)

/** One attachment per player. Fullscreen reparents the existing player, not its playback session. */
class CitrusPlayer @JvmOverloads constructor(
    internal val video: OrangevideoView,
    internal var details: FrameLayout? = null,
    private var tools: View? = null,
    internal var pickFile: Runnable = Runnable { },
    internal var history: Runnable = Runnable { },
    internal var back: Runnable = Runnable { defaultBack(video) },
    internal var openUrl: OpenUrl = OpenUrl { url -> defaultOpen(video, url) },
) : OnStateChangeListener {
    fun interface OpenUrl { fun play(url: String) }

    internal val controller get() = checkNotNull(video.videoController)
    internal val events get() = checkNotNull(controller.videoEventManager)
    internal val prefs = PlayerSettingsManager.getInstance(video.context)
    internal val subtitles get() = controller.subtitleManager
    internal var state by mutableIntStateOf(video.playState)
    /** 加载层自定义文案（磁力解析/种子下载进度等）；null 时回退到按状态的内置文案 */
    internal var loadingText by mutableStateOf<String?>(null)
    internal var mode by mutableIntStateOf(video.fullscreenHelper.mode)
    internal var visible by mutableStateOf(true)
    internal var locked by mutableStateOf(false)
    internal var hint by mutableStateOf<Gesture?>(null)
    internal var scrub by mutableStateOf<Float?>(null)
    internal var duration by mutableLongStateOf(0)
    internal var position by mutableLongStateOf(0)
    internal var buffered by mutableFloatStateOf(0f)
    internal var speed by mutableFloatStateOf(1f)
    internal var title by mutableStateOf("")
    internal var source by mutableStateOf("")
    internal var episodes by mutableStateOf(emptyList<Episode>())
    internal var index by mutableIntStateOf(-1)
    internal var thumbnail by mutableStateOf<Bitmap?>(null)
    internal var danmaku by mutableStateOf(prefs.isDanmakuEnabled)
    internal var playMode by mutableStateOf(prefs.playMode)
    internal var bottomTrack by mutableStateOf(prefs.isBottomProgressEnabled)
    internal var nextVisible by mutableStateOf(true)
    internal val hasTools get() = tools != null
    internal var returnToTools by mutableStateOf(false)
        private set
    internal val tasks = mutableStateListOf<CitrusTaskProgress>()
    internal var asrProgress by mutableStateOf<Pair<Int, String>?>(null)
    internal var editingScanRegion by mutableStateOf(false)
    internal var inPip by mutableStateOf(false)
    internal val languageDownloads = mutableStateMapOf<String, String>()
    private val languageManagerDelegate = lazy { com.orange.playerlibrary.ocr.LanguagePackManager(video.context) }
    internal val languageManager by languageManagerDelegate
    private val castSessionDelegate = lazy { CitrusCastSession(this) }
    internal val castSession by castSessionDelegate
    internal var confirmation by mutableStateOf<CitrusConfirmation?>(null)
    internal var disposed = false
        private set
    internal val pages = mutableStateListOf<Page>()
    internal val page get() = pages.lastOrNull()
    internal val playing get() = state == STATE_PLAYING || state == STATE_BUFFERED
    internal val fraction get() = scrub ?: progressFraction(position, duration)
    internal val displayPosition get() = scrub?.let { (duration * it).toLong() } ?: position
    internal val fullscreen get() = mode != NORMAL
    private val overlay = ComposeView(video.context)
    private val below = ComposeView(video.context)

    init {
        check(video.composeUi == null) { "OrangevideoView already has a control layer" }
        video.composeUi = this
        video.addOnStateChangeListener(this)
        overlay.setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
        overlay.setContent { Playback(this) }
        below.setContent { if (!fullscreen) StandardPanel(this) }
        video.addView(overlay, FrameLayout.LayoutParams(-1, -1))
        details?.addView(below, FrameLayout.LayoutParams(-1, -1))
        // OrangevideoView is still inside its super constructor here; its fields are
        // initialized after super returns. Read source/play state on the next message.
        video.post { refresh() }
    }

    /** Optional host chrome. A plain OrangevideoView works without it. */
    fun setHost(
        details: FrameLayout?,
        tools: View?,
        pickFile: Runnable?,
        history: Runnable?,
        back: Runnable?,
        openUrl: OpenUrl?,
    ) {
        if (this.details !== details) {
            (below.parent as? ViewGroup)?.removeView(below)
            this.details = details
            if (details != null) details.addView(below, FrameLayout.LayoutParams(-1, -1))
        }
        this.tools = tools
        if (pickFile != null) this.pickFile = pickFile
        if (history != null) this.history = history
        if (back != null) this.back = back
        if (openUrl != null) this.openUrl = openUrl
        refresh()
    }

    /** Called from OrangevideoView after the host layout is inflated. */
    fun requestRefresh() = refresh()
    fun onHostSizeChanged() = syncMode()
    fun setControlsVisible(value: Boolean) { visible = value }
    fun controlsVisible() = visible
    fun isScrubbing() = scrub != null
    fun setFrame(videoUrl: String?, bitmap: Bitmap?) {
        if (videoUrl == video.url || videoUrl == video.sourceUrl) thumbnail = bitmap
    }
    fun showSeekHint(positionMs: Long, durationMs: Long) {
        hint = Gesture(CitrusIcon.Play, clock(positionMs), positionMs.toFloat() / durationMs.coerceAtLeast(1))
    }
    fun showBrightnessHint(percent: Float) {
        hint = Gesture(CitrusIcon.Brightness, "亮度  ${(percent * 100).toInt()}%", percent)
    }
    fun showVolumeHint(percent: Int) {
        hint = Gesture(CitrusIcon.Volume, "音量  $percent%", percent / 100f)
    }
    fun showSpeedHint(speed: Float, isLongPress: Boolean) {
        hint = if (isLongPress) Gesture(CitrusIcon.Speed, "$speed×  长按加速中", null) else null
    }
    fun clearGestureHint() { hint = null }
    fun setPlayNextVisible(value: Boolean) { nextVisible = value }

    internal fun refresh() {
        val url = video.sourceUrl?.takeIf { it.isNotBlank() } ?: video.url.orEmpty()
        if (source != url) {
            source = url
            position = 0
            duration = 0
            buffered = 0f
            thumbnail = null
            scrub = null
        }
        episodes = controller.videoList.orEmpty().mapIndexedNotNull { i, item ->
            val address = item["url"]?.toString()?.takeIf { it.isNotBlank() } ?: return@mapIndexedNotNull null
            Episode(i, item["name"]?.toString().orEmpty().ifBlank { "第 ${i + 1} 集" }, address)
        }
        index = episodes.firstOrNull { EpisodeUrlMatcher.matches(it.url, source, video.url) }?.index ?: -1
        title = episodes.firstOrNull { it.index == index }?.title ?: controller.videoTitle.orEmpty().ifBlank { "OrangePlayer" }
        playMode = prefs.playMode
        danmaku = prefs.isDanmakuEnabled
        bottomTrack = prefs.isBottomProgressEnabled
        speed = video.speed
        syncMode()
    }

    internal fun syncMode() {
        val target = video.fullscreenHelper.mode
        if (mode == target) return
        mode = target
        if (!fullscreen && locked) lock(false)
        video.showController()
    }

    fun progress(total: Long, elapsed: Long) {
        if (total > 0) duration = total
        position = elapsed.coerceAtLeast(0)
        buffered = video.bufferedPercentage / 100f
    }

    override fun onPlayerStateChanged(playerState: Int) = syncMode()
    override fun onPlayStateChanged(playState: Int) {
        state = playState
        refresh()
        if (playState == STATE_PLAYBACK_COMPLETED && duration > 0) position = duration
        if (playState == STATE_PLAYBACK_COMPLETED || playState == STATE_ERROR) lock(false)
        if (playState == STATE_PLAYING || playState == STATE_PAUSED) progress(video.duration, video.currentPositionWhenPlaying)
        if (playState == STATE_STARTSNIFFING || playState == STATE_ENDSNIFFING) controller.sniffingView?.bringToFront()
    }

    internal fun toggle() {
        when (state) {
            STATE_PLAYING, STATE_BUFFERED -> video.pause()
            STATE_PAUSED -> video.resume()
            STATE_PREPARING, STATE_BUFFERING -> return
            else -> {
                if (state == STATE_PLAYBACK_COMPLETED) video.seekTo(0)
                video.startPlayLogic()
            }
        }
    }

    internal fun seek(ms: Long) {
        if (duration <= 0) return
        position = ms.coerceIn(0, duration)
        video.seekTo(position)
        video.showController()
    }

    internal fun lock(value: Boolean) {
        if (locked == value) return
        locked = value
        video.onLockStateChanged(value)
        video.setGestureAndRotationLocked(value)
        video.showController()
    }

    internal fun request(target: Int) {
        closePanels()
        video.fullscreenHelper.request(target)
        syncMode()
    }

    internal fun open(page: Page) {
        if (tools?.visibility == View.VISIBLE) returnToTools = true
        closeTools()
        if (this.page != page) pages.add(page)
        video.hideController()
    }

    internal fun closePanels() {
        returnToTools = false
        pages.clear()
        video.showController()
    }

    // Java and demo entry points share the same panel stack as the playback controls.
    fun showDownloadPanel() {
        if (prefs.isDownloadEnabled) open(Page.Download) else message("下载功能已被禁用")
    }
    fun showDownloadManager() = open(Page.Downloads)
    fun showExtensionsPanel() = open(Page.Extensions)
    fun showSettingsPanel() = open(Page.Settings)
    fun showSpeedPanel() = open(Page.Speed)
    fun showEnginePanel() = open(Page.Engine)
    fun showDisplayPanel() = open(Page.Display)
    fun showSubtitlesPanel() = open(Page.Subtitles)
    fun showPreferencesPanel() = open(Page.Preferences)
    fun showEpisodesPanel() = open(Page.Episodes)
    fun showTimerPanel() = open(Page.Timer)
    fun showSkipPanel() = open(Page.Skip)
    fun showDanmakuInputPanel() = open(Page.DanmakuInput)
    fun showDanmakuSettingsPanel() = open(Page.DanmakuSettings)
    fun showAiPanel() = open(Page.Ai)
    fun showOcrPanel() = open(Page.Ocr)
    fun showVoicePanel() = open(Page.Voice)
    fun showNetworkSubtitlePanel() = open(Page.Network)
    fun showSniffingPanel() = open(Page.Sniffing)
    fun hideSniffingPanel() { if (page == Page.Sniffing) handleBack() }
    fun isSniffingPanelShowing() = page == Page.Sniffing
    internal var playHistory: ((com.orange.playerlibrary.history.PlayHistory) -> Unit)? = null
    fun showHistoryPanel(play: java.util.function.Consumer<com.orange.playerlibrary.history.PlayHistory>) {
        playHistory = { play.accept(it) }; open(Page.History)
    }
    fun showDiagnosticsPanel() = open(Page.Diagnostics)
    fun showCastPanel() = open(Page.Cast)
    fun showNotice(title: String, text: String) = showConfirmation(title, text, "知道了", Runnable { })
    fun showScanRegionEditor() { closePanels(); editingScanRegion = true }
    fun updateAsrProgress(percent: Int, hint: String) { if (!disposed) asrProgress = percent.coerceIn(0, 100) to hint }
    fun updateLoadingText(text: String?) { if (!disposed) loadingText = text }
    fun hideAsrProgress() { asrProgress = null }

    internal fun downloadLanguage(pack: com.orange.playerlibrary.ocr.LanguagePackManager.LanguagePack) {
        if (languageDownloads[pack.code]?.endsWith("下载中") == true) return
        languageDownloads[pack.code] = "下载中"
        languageManager.downloadLanguage(pack.code, object : com.orange.playerlibrary.ocr.LanguagePackManager.DownloadCallback {
            override fun onProgress(progress: Int, downloaded: Long, total: Long) {
                if (!disposed) languageDownloads[pack.code] = "$progress% · 下载中"
            }
            override fun onSuccess() { if (!disposed) languageDownloads.remove(pack.code) }
            override fun onError(error: String?) {
                if (!disposed) languageDownloads[pack.code] = "失败：${error.orEmpty()}，可重试"
            }
        })
    }

    fun showConfirmation(title: String, text: String, confirm: String, action: Runnable) {
        if (!disposed) confirmation = CitrusConfirmation(title, text, confirm, action)
    }

    fun createTaskProgress(): CitrusTaskProgress = CitrusTaskProgress(this)

    internal fun native(action: ControlAction) {
        if (action in listOf(ControlAction.PICK_SUBTITLE, ControlAction.SMALL_WINDOW, ControlAction.CAST)) closePanels()
        events.performControlAction(action)
        refresh()
    }

    internal fun message(text: String) = Toast.makeText(video.context, text, Toast.LENGTH_SHORT).show()

    internal fun showTools() {
        val hostTools = tools ?: run { message("当前页面没有调试工具"); return }
        if (fullscreen) request(NORMAL) else closePanels()
        details?.visibility = View.GONE
        hostTools.visibility = View.VISIBLE
    }

    fun closeTools() {
        tools?.visibility = View.GONE
        details?.visibility = View.VISIBLE
        refresh()
    }

    fun handleBack(): Boolean {
        when {
            confirmation != null -> confirmation = null
            editingScanRegion -> editingScanRegion = false
            tasks.isNotEmpty() -> tasks.last().requestClose()
            locked -> lock(false)
            pages.isNotEmpty() -> {
                pages.removeAt(pages.lastIndex)
                if (pages.isEmpty()) {
                    if (returnToTools) showTools() else video.showController()
                }
            }
            video.isFullScreen -> request(NORMAL)
            tools?.visibility == View.VISIBLE -> closeTools()
            else -> return false
        }
        return true
    }

    fun setInPip(active: Boolean) {
        inPip = active
        overlay.visibility = if (active) View.GONE else View.VISIBLE
        if (active) closePanels() else refresh()
    }

    fun dispose() {
        disposed = true
        confirmation = null
        playHistory = null
        asrProgress = null
        if (languageManagerDelegate.isInitialized()) languageManager.shutdown()
        if (castSessionDelegate.isInitialized()) castSession.dispose()
        tasks.toList().forEach { it.dismiss() }
        video.removeOnStateChangeListener(this)
        video.composeUi = null
        overlay.disposeComposition()
        below.disposeComposition()
        video.removeView(overlay)
        details?.removeView(below)
    }
}

internal fun findActivity(context: Context): Activity? {
    var current: Context? = context
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return current as? Activity
}

private fun defaultBack(video: OrangevideoView) {
    val activity = findActivity(video.context) as? androidx.activity.ComponentActivity
    if (activity != null && !activity.isFinishing) activity.onBackPressedDispatcher.onBackPressed()
}

private fun defaultOpen(video: OrangevideoView, url: String) {
    video.release()
    video.videoController?.setVideoTitle("自定义视频")
    video.setUrl(url)
    video.post { video.startPlayLogic() }
}

internal fun progressFraction(position: Long, duration: Long) =
    if (duration <= 0) 0f else (position.toFloat() / duration).coerceIn(0f, 1f)

internal fun clock(ms: Long): String {
    val s = ms.coerceAtLeast(0) / 1000
    val mmss = String.format(java.util.Locale.ROOT, "%02d:%02d", s / 60 % 60, s % 60)
    return if (s >= 3600) "${s / 3600}:$mmss" else mmss
}

// GSY's legacy prepare view used state 8 for mobile data confirmation.
internal const val MOBILE_WARNING = 8
