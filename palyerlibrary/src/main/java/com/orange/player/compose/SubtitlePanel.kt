package com.orange.player.compose

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.PlayerConstants.ENGINE_MPV
import com.orange.playerlibrary.VideoEventManager.ControlAction.*
import com.orange.playerlibrary.ocr.OcrAvailabilityChecker
import com.orange.playerlibrary.speech.AsrSubtitleGenerator
import com.orange.playerlibrary.speech.SherpaAvailabilityChecker
import com.orange.playerlibrary.tool.NativeLibManager as Libs
import kotlin.math.roundToInt

@Composable
internal fun SubtitlePanel(p: CitrusPlayer, page: Page) = with(p) {
    if (page == Page.Voice) {
        val supported = Libs.isSupported(Libs.BUNDLE_ASR)
        val available = supported && SherpaAvailabilityChecker.isSherpaAvailable()
        val ready = available && AsrSubtitleGenerator.isModelReady(video.context)
        Section("离线语音识别")
        Label(when {
            !supported -> "当前版本未集成语音识别"
            !available -> "请先安装语音识别组件，再按需下载离线模型。"
            !ready -> "语音识别组件已就绪，还需下载离线模型。"
            else -> "组件与模型已就绪，可识别当前视频的音轨。"
        }, ink = muted, lines = 3)
        if (supported && !available) Setting(Bundle, "扩展包管理", "语音识别组件") { open(Page.Extensions) }
        if (available) ActionButton(if (ready) "打开识别与生成设置" else "打开模型下载设置") { native(ASR_SETTINGS) }
        return@with
    }
    key(source) {
        val url = video.url.orEmpty()
        val network = prefs.getSubtitleUrlForVideo(url)
        val path = subtitles.currentSubtitlePath ?: network ?: prefs.getSubtitleLocalForVideo(url)
        val detail = when {
            path != null -> (Uri.parse(path).lastPathSegment ?: "字幕") + if (network != null) "  ·  网络字幕" else "  ·  本地字幕"
            subtitles.isLoaded -> "已加载 ${subtitles.subtitleCount} 条字幕"
            else -> "尚未加载字幕"
        }
        var enabled by remember { mutableStateOf(events.areSubtitlesVisible()) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Glyph(Subtitles, 23, ink, accent)
            Box(Modifier.padding(start = 10.dp)) {
                Option("显示字幕", detail, enabled) {
                    events.setSubtitlesVisible(it)
                    enabled = events.areSubtitlesVisible()
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            for (local in listOf(true, false)) {
                Row(Modifier.weight(1f).clip(CircleShape).background(if (fullscreen) Rim else Sand)
                    .clickable { if (local) native(PICK_SUBTITLE) else open(Page.Network) }.height(46.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Glyph(if (local) Folder else Link, 20, ink, accent)
                    Label(if (local) "  从本地加载" else "  从网络加载", 14, ink, Bold)
                }
            }
        }
        var size by remember { mutableFloatStateOf(prefs.subtitleSize) }
        var preview by remember { mutableStateOf<Float?>(null) }
        Row(Modifier.padding(top = 18.dp)) {
            Label("字幕大小", 15, ink, modifier = Modifier.weight(1f))
            Label("${(preview ?: size).roundToInt()} sp", ink = accent, weight = Bold)
        }
        Track("字幕大小", (size - 12) / 24, Modifier.fillMaxWidth().padding(horizontal = 8.dp), light = !fullscreen,
            onPreview = { preview = it?.let { value -> 12 + 24 * value } }) {
            size = (12 + 24 * it).roundToInt().toFloat()
            subtitles.setTextSize(size)
            prefs.subtitleSize = size
        }
        var delay by remember { mutableLongStateOf(subtitles.subtitleDelayMs) }
        Delay(p, "字幕延迟", delay, 500) {
            events.applySubtitleDelay(it)
            delay = subtitles.subtitleDelayMs
        }
        if (video.currentPlayerEngine == ENGINE_MPV) {
            var audio by remember { mutableLongStateOf(prefs.getAudioDelayForVideo(url)) }
            Delay(p, "音频延迟", audio, 100) {
                if (events.applyAudioDelay(it)) audio = it else message("当前音频延迟调整未生效")
            }
        } else Setting(Volume, "音频延迟", "切换到 MPV 后可调") { open(Page.Engine) }
    }
    Section("字幕工具")
    Setting(Voice, "语音生成字幕", "识别视频音轨") { open(Page.Voice) }
    val ocr = OcrAvailabilityChecker.isOcrTranslateAvailable()
    Setting(Scan, "画面字幕识别", if (ocr) "OCR 翻译" else "需要识别与翻译组件") {
        if (ocr) native(OCR_SETTINGS) else open(Page.Extensions)
    }
    Setting(Translate, "AI 批量翻译", prefs.aiTargetLang.orEmpty()) { native(TRANSLATE) }
    Setting(Tune, "翻译与模型设置") { native(AI_SETTINGS) }
}

@Composable
private fun Delay(p: CitrusPlayer, name: String, ms: Long, step: Long, apply: (Long) -> Unit) = with(p) {
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Label(name, 15, ink)
            Label((if (ms > 0) "+" else "") + "${ms / 1000.0} 秒", ink = accent, weight = Bold)
        }
        Row(Modifier.clip(CircleShape).background(if (fullscreen) Rim else Sand)) {
            for (i in -1..1) {
                val text = if (i == 0) "重置" else (if (i < 0) "−" else "+") + "${step / 1000.0} s"
                Label(text, 13, if (i == 0) muted else ink, modifier = Modifier.clickable {
                    apply(if (i == 0) 0L else ms + i * step)
                }.padding(12.dp, 14.dp))
            }
        }
    }
}
