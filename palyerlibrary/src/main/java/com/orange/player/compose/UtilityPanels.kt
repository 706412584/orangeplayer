package com.orange.player.compose

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.VideoEventManager.ControlAction
import com.orange.playerlibrary.VideoSniffing
import com.orange.playerlibrary.history.PlayHistoryManager
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun SniffingPanel(p: CitrusPlayer) = with(p) {
    val view = controller.sniffingView
    var results by remember { mutableStateOf(view?.results.orEmpty()) }
    var recording by remember { mutableStateOf(VideoSniffing.isRecording()) }
    var bytes by remember { mutableLongStateOf(VideoSniffing.getRecordedBytes()) }
    LaunchedEffect(view) {
        while (true) {
            results = view?.results.orEmpty()
            recording = VideoSniffing.isRecording()
            bytes = VideoSniffing.getRecordedBytes()
            delay(500)
        }
    }
    Label(if (state == com.orange.playerlibrary.PlayerConstants.STATE_STARTSNIFFING) "正在嗅探…" else "发现 ${results.size} 个视频", ink = ink)
    Label(if (recording) "已录制 ${bytes / 1024} KB" else "blob / MSE 视频可开启录制，开启后需重新加载页面。", ink = muted, lines = 3)
    ActionButton(if (recording) "停止录制" else "开启录制模式") { view?.toggleRecording() }
    if (results.isNotEmpty()) ActionButton("清空嗅探结果") {
        showConfirmation("清空嗅探结果", "仅清除本次发现的列表，不删除下载文件。", "清空", Runnable { view?.clearAllResults() })
    }
    results.forEachIndexed { index, info ->
        Section(info.title?.takeIf { it.isNotBlank() && it != "null" } ?: "视频 ${index + 1}")
        Label(info.contentType.orEmpty(), ink = accent)
        Label(info.url.orEmpty(), ink = muted, lines = 2)
        ActionButton("播放") { closePanels(); view?.selectResult(info) }
        ActionButton("下载") { view?.startDownload(info) }
        Label("移除此项", ink = muted, modifier = Modifier.fillMaxWidth().clickable { view?.deleteResult(info) }.padding(12.dp))
    }
}

@Composable
internal fun HistoryPanel(p: CitrusPlayer) = with(p) {
    val manager = remember { PlayHistoryManager.getInstance(video.context) }
    var entries by remember { mutableStateOf(emptyList<com.orange.playerlibrary.history.PlayHistory>()) }
    var version by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(version) { entries = withContext(Dispatchers.IO) { manager.getHistoryList(50) } }
    if (entries.isEmpty()) Label("暂无播放历史", ink = muted)
    else ActionButton("清空播放历史") {
        showConfirmation("清空播放历史", "删除所有续播记录，不删除视频文件。", "清空", Runnable {
            scope.launch { withContext(Dispatchers.IO) { manager.clearAll() }; version++ }
        })
    }
    entries.forEach { entry ->
        Section(entry.videoTitle.orEmpty().ifBlank { "未命名视频" })
        Label("${entry.formattedPosition} / ${entry.formattedDuration}", ink = accent)
        ActionButton("继续播放") { closePanels(); playHistory?.invoke(entry) }
        Label("删除记录", ink = muted, modifier = Modifier.fillMaxWidth().clickable {
            scope.launch { withContext(Dispatchers.IO) { manager.deleteHistory(entry.videoUrl) }; version++ }
        }.padding(12.dp))
    }
}

@Composable
internal fun DiagnosticsPanel(p: CitrusPlayer) = with(p) {
    var loop by remember { mutableStateOf(video.isLooping) }
    Option("循环播放", "测试当前播放器循环", loop) { loop = it; video.isLooping = it }
    val audio = remember { video.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
    val maximum = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
    Section("音量  $volume / $maximum")
    Track("测试音量", volume.toFloat() / maximum, Modifier.fillMaxWidth(), light = !fullscreen) {
        volume = (it * maximum).toInt(); audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
    }
    var restoreVolume by remember { mutableIntStateOf(volume.takeIf { it > 0 } ?: (maximum / 2).coerceAtLeast(1)) }
    ActionButton(if (volume == 0) "恢复音量" else "静音") {
        if (volume > 0) { restoreVolume = volume; volume = 0 } else volume = restoreVolume
        audio.setStreamVolume(AudioManager.STREAM_MUSIC, volume, 0)
    }
    val activity = findActivity(video.context)
    var brightness by remember { mutableFloatStateOf(activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0 } ?: .5f) }
    Section("亮度  ${(brightness * 100).toInt()}%")
    Track("测试亮度", brightness, Modifier.fillMaxWidth(), light = !fullscreen) {
        brightness = it
        activity?.window?.let { window -> val attributes = window.attributes; attributes.screenBrightness = it; window.attributes = attributes }
    }
    ActionButton("保存视频截图") { events.performControlAction(ControlAction.SCREENSHOT) }
    Section("实时播放信息")
    var information by remember { mutableStateOf("") }
    LaunchedEffect(video) {
        while (true) {
            information = "标题：$title\n位置：${clock(video.currentPositionWhenPlaying)} / ${clock(video.duration)}\n内核：${engineName(video.currentPlayerEngine)}\n缓冲：${video.bufferedPercentage}%\n状态：${if (video.isPlaying) "播放中" else "暂停 / 未起播"}"
            delay(500)
        }
    }
    Label(information, ink = ink, lines = 10)
}
