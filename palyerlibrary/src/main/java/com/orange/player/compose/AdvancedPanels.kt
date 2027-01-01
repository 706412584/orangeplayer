package com.orange.player.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import com.orange.playerlibrary.ocr.OcrScanRegionView.ScanRegion
import com.orange.playerlibrary.ocr.OcrSubtitleManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.PlayerSettingsManager
import com.orange.playerlibrary.ai.OpenAiCompatibleProvider
import com.orange.playerlibrary.ai.ProgressiveTranslator
import com.orange.playerlibrary.ai.TranslatorSettings
import com.orange.playerlibrary.ocr.LanguagePackManager
import com.orange.playerlibrary.speech.AsrModelDownloader
import com.orange.playerlibrary.speech.AsrSubtitleGenerator
import com.orange.playerlibrary.speech.SherpaAvailabilityChecker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

@Composable
internal fun CitrusField(p: CitrusPlayer, label: String, value: String, secret: Boolean = false, change: (String) -> Unit) {
    Label(label, ink = p.muted, modifier = Modifier.padding(top = 12.dp))
    BasicTextField(value, change, Modifier.fillMaxWidth().padding(vertical = 8.dp)
        .background(if (p.fullscreen) Rim else Sand, RoundedCornerShape(14.dp)).padding(16.dp)
        .semantics { contentDescription = label }, textStyle = TextStyle(color = p.ink, fontSize = 15.sp),
        cursorBrush = SolidColor(Orange), singleLine = true,
        visualTransformation = if (secret) androidx.compose.ui.text.input.PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None)
}

@Composable
private fun SelectValues(p: CitrusPlayer, title: String, values: List<String>, selected: String, select: (String) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    p.Setting(Tune, title, selected) { expanded = !expanded }
    if (expanded) values.forEach { value ->
        Label((if (value == selected) "●  " else "○  ") + value, 14, p.ink,
            modifier = Modifier.fillMaxWidth().clickable { select(value); expanded = false }.padding(14.dp))
    }
}

@Composable
internal fun DanmakuPanel(p: CitrusPlayer, input: Boolean) = with(p) {
    if (input) {
        var text by remember { mutableStateOf("") }
        var color by remember { mutableIntStateOf(android.graphics.Color.WHITE) }
        CitrusField(p, "弹幕内容", text) { text = it }
        val colors = linkedMapOf("白色" to -1, "橙色" to 0xFFFF8B50.toInt(), "红色" to 0xFFFF5252.toInt(),
            "绿色" to 0xFF66BB6A.toInt(), "蓝色" to 0xFF42A5F5.toInt(), "粉色" to 0xFFEC80AB.toInt())
        colors.entries.chunked(3).forEach { row ->
            Choices(row.map { it.key }, row.indexOfFirst { it.value == color }, fullscreen) { color = row[it].value }
        }
        ActionButton("发送弹幕", text.isNotBlank()) {
            if (events.sendDanmaku(text, color)) handleBack()
        }
    } else {
        var size by remember { mutableFloatStateOf(prefs.danmakuTextSize) }
        var speed by remember { mutableFloatStateOf(prefs.danmakuSpeed) }
        var alpha by remember { mutableFloatStateOf(prefs.danmakuAlpha) }
        Section("实时显示效果")
        Label("文字大小  ${size.roundToInt()} sp", ink = ink)
        Track("弹幕文字大小", (size - 10) / 20, Modifier.fillMaxWidth(), light = !fullscreen) {
            size = 10 + it * 20; events.setDanmakuTextSize(size)
        }
        Label("播放速度  ${String.format(java.util.Locale.ROOT, "%.1f", speed)}×", ink = ink)
        Track("弹幕播放速度", (speed - .5f) / 2.5f, Modifier.fillMaxWidth(), light = !fullscreen) {
            speed = .5f + it * 2.5f; events.setDanmakuSpeed(speed)
        }
        Label("不透明度  ${(alpha * 100).roundToInt()}%", ink = ink)
        Track("弹幕不透明度", alpha, Modifier.fillMaxWidth(), light = !fullscreen) {
            alpha = it; events.setDanmakuAlpha(alpha)
        }
    }
}

@Composable
internal fun VoicePanel(p: CitrusPlayer) = with(p) {
    val available = SherpaAvailabilityChecker.isSherpaAvailable()
    val downloader = remember { events.asrModelDownloader }
    var ready by remember { mutableStateOf(available && AsrSubtitleGenerator.isModelReady(video.context)) }
    var downloading by remember { mutableStateOf(downloader.isDownloading) }
    var status by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(events.isAsrGenerating) }
    val callback = remember(downloader) { object : AsrModelDownloader.DownloadCallback {
        override fun onProgress(percent: Int, downloaded: Long, total: Long, stage: String?) {
            status = "${percent}% · ${downloaded / 1048576}/${total / 1048576} MB · ${stage.orEmpty()}"
            downloading = true
        }
        override fun onSuccess() { ready = true; downloading = false; status = "模型已就绪" }
        override fun onError(error: String?) { downloading = false; status = "下载未完成：${error.orEmpty()}，可续传重试" }
    } }
    DisposableEffect(downloader) {
        downloader.attachCallback(callback)
        onDispose { downloader.detachCallback() }
    }
    LaunchedEffect(downloader) {
        while (true) {
            running = events.isAsrGenerating
            downloading = downloader.isDownloading
            downloader.lastProgress?.let {
                status = "${it[0]}% · ${downloader.lastDownloadedBytes / 1048576}/${AsrModelDownloader.getTotalBytes() / 1048576} MB"
            }
            if (available && !downloading) ready = AsrSubtitleGenerator.isModelReady(video.context)
            delay(1000)
        }
    }
    Section("离线语音识别")
    Label(if (available) "SenseVoice · 中 / 英 / 日 / 韩 / 粤\n模型约 ${AsrModelDownloader.getTotalBytes() / 1048576} MB，下载后离线使用。"
        else "请先安装语音识别组件。", ink = muted, lines = 3)
    if (!available) {
        ActionButton("扩展包管理") { open(Page.Extensions) }
        return@with
    }
    Label(status.ifBlank { if (ready) "模型已就绪" else "尚未下载模型" }, ink = accent, lines = 4)
    if (!ready) ActionButton(if (downloading) "暂停模型下载" else "下载 / 续传模型") {
        if (downloading) downloader.cancel() else { downloading = true; downloader.download(callback) }
    }
    var live by remember { mutableStateOf(prefs.isAsrLiveEnabled) }
    var auto by remember { mutableStateOf(prefs.isAsrAutoEnabled) }
    var translate by remember { mutableStateOf(prefs.isAsrAutoTranslateEnabled) }
    Option("边看边识别", "按播放进度生成字幕", live) { live = it; events.setAsrLiveEnabled(it) }
    Option("自动生成字幕", "对当前及后续视频自动启动", auto) { auto = it; events.setAsrAutoEnabled(it) }
    Option("识别后自动翻译", prefs.aiTargetLang, translate) { translate = it; events.setAsrAutoTranslateEnabled(it) }
    Setting(Translate, "翻译与模型设置", prefs.aiTargetLang) { open(Page.Ai) }
    ActionButton(if (running) "字幕生成中…" else "为当前视频生成字幕", ready && !running) {
        closePanels(); events.generateAsrSubtitles()
    }
}

@Composable
internal fun AiPanel(p: CitrusPlayer) = with(p) {
    var key by remember { mutableStateOf(prefs.aiApiKey.orEmpty()) }
    var base by remember { mutableStateOf(prefs.aiBaseUrl.orEmpty()) }
    var model by remember { mutableStateOf(prefs.aiModel.orEmpty()) }
    var engine by remember { mutableStateOf(prefs.translateEngine) }
    var source by remember { mutableStateOf(prefs.aiSourceLang.orEmpty()) }
    var target by remember { mutableStateOf(prefs.aiTargetLang.orEmpty()) }
    var models by remember { mutableStateOf(emptyList<String>()) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val engines = linkedMapOf(PlayerSettingsManager.ENGINE_AUTO to "自动：优先在线", PlayerSettingsManager.ENGINE_LOCAL to "仅本地离线", PlayerSettingsManager.ENGINE_REMOTE to "仅在线大模型")
    SelectValues(p, "翻译引擎", engines.values.toList(), engines[engine].orEmpty()) { name -> engine = engines.entries.first { it.value == name }.key }
    Label("在线翻译会把字幕文本发送给所配置的服务，并可能消耗 API 额度；仅本地不使用 API Key。", ink = muted, lines = 4)
    CitrusField(p, "API 地址", base) { base = it; models = emptyList() }
    CitrusField(p, "API Key", key, secret = true) { key = it; models = emptyList() }
    CitrusField(p, "模型名称", model) { model = it }
    ActionButton(if (busy) "正在获取模型…" else "获取可用模型", !busy) {
        val uri = android.net.Uri.parse(base.trim())
        if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank() || key.isBlank()) {
            error = "请填写完整的 HTTP(S) API 地址和 API Key"
        } else {
            busy = true; error = ""
            val settings = TranslatorSettings.builder().baseUrl(base.trim()).apiKey(key.trim()).model(model.trim()).build()
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { OpenAiCompatibleProvider().listModels(settings) }
                    if (base.trim() == settings.baseUrl && key.trim() == settings.apiKey) models = result
                } catch (cancel: kotlinx.coroutines.CancellationException) { throw cancel }
                catch (_: Exception) {
                    if (base.trim() == settings.baseUrl && key.trim() == settings.apiKey)
                        error = "获取模型失败，请检查地址、Key 和网络；也可手动填写模型名称。"
                } finally { busy = false }
            }
        }
    }
    if (error.isNotBlank()) Label(error, ink = accent, lines = 4)
    if (models.isNotEmpty()) SelectValues(p, "服务模型", models, model) { model = it }
    val languages = ProgressiveTranslator.TARGET_LANGUAGES.toList()
    SelectValues(p, "源语言", (languages + source).filter { it.isNotBlank() }.distinct(), source) { source = it }
    SelectValues(p, "目标语言", (languages + target).filter { it.isNotBlank() }.distinct(), target) { target = it }
    ActionButton("预装本地翻译模型") { events.preinstallTranslationModels(source, target) }
    ActionButton("保存设置", source.isNotBlank() && target.isNotBlank()) {
        events.saveTranslationSettings(key.trim(), base.trim(), model.trim(), engine, source, target)
        handleBack()
    }
}

@Composable
internal fun OcrPanel(p: CitrusPlayer) = with(p) {
    val manager = remember { LanguagePackManager(video.context) }
    DisposableEffect(manager) { onDispose { manager.shutdown() } }
    val languages = remember { manager.installedLanguages.sorted() }
    var source by remember { mutableStateOf(languages.firstOrNull().orEmpty()) }
    var target by remember { mutableStateOf("en") }
    Section("识别画面中的硬字幕")
    if (!com.orange.playerlibrary.ocr.OcrAvailabilityChecker.isOcrTranslateAvailable()) {
        Label("开始识别前需要安装文字识别与翻译组件；扫描区域和语言包可先设置。", ink = muted, lines = 3)
        ActionButton("安装所需组件") { open(Page.Extensions) }
    }
    Setting(Bundle, "OCR 语言包", "已安装 ${languages.size} 个") { open(Page.Languages) }
    SelectValues(p, "识别语言", languages.map { LanguagePackManager.getLanguageDisplayName(it) }, LanguagePackManager.getLanguageDisplayName(source)) { name ->
        source = languages.first { LanguagePackManager.getLanguageDisplayName(it) == name }
    }
    val targets = ProgressiveTranslator.TARGET_LANGUAGES.toList()
    SelectValues(p, "翻译目标", targets, targets.firstOrNull { ProgressiveTranslator.mapToMlKitCode(it) == target } ?: target) {
        target = ProgressiveTranslator.mapToMlKitCode(it) ?: target
    }
    Setting(Scan, "调整扫描区域", "在视频画面拖动边框，完成后保存") { closePanels(); events.showOcrScanRegionEditor() }
    ActionButton("开始识别与翻译", source.isNotBlank()) { closePanels(); events.startOcrTranslate(source, target) }
    if (events.isOcrRunning) ActionButton("停止 OCR") { events.stopOcrTranslate(); handleBack() }
}

internal fun normalizeScanRegion(region: ScanRegion): ScanRegion {
    if (!region.isValid) return ScanRegion.getDefault()
    val left = region.left.coerceAtMost(.95f)
    val top = region.top.coerceAtMost(.95f)
    return ScanRegion(left, top, region.right.coerceAtLeast(left + .05f), region.bottom.coerceAtLeast(top + .05f))
}

@Composable
internal fun ScanRegionEditor(p: CitrusPlayer) {
    val manager = remember { OcrSubtitleManager(p.video.context) }
    var region by remember { mutableStateOf(normalizeScanRegion(manager.scanRegion)) }
    var horizontal by remember { mutableIntStateOf(0) }
    var vertical by remember { mutableIntStateOf(0) }
    var dragging by remember { mutableStateOf(false) }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize().semantics { contentDescription = "拖动扫描框内部移动，拖动边缘调整范围" }
            .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) {}
            .pointerInput(Unit) {
                detectDragGestures(onDragStart = { point ->
                    val x = point.x / size.width
                    val y = point.y / size.height
                    val toleranceX = 24.dp.toPx() / size.width
                    val toleranceY = 24.dp.toPx() / size.height
                    dragging = x in (region.left - toleranceX)..(region.right + toleranceX) &&
                        y in (region.top - toleranceY)..(region.bottom + toleranceY)
                    horizontal = when { kotlin.math.abs(x - region.left) < toleranceX -> -1; kotlin.math.abs(x - region.right) < toleranceX -> 1; else -> 0 }
                    vertical = when { kotlin.math.abs(y - region.top) < toleranceY -> -1; kotlin.math.abs(y - region.bottom) < toleranceY -> 1; else -> 0 }
                }) { change, drag ->
                    change.consume()
                    if (!dragging) return@detectDragGestures
                    val dx = drag.x / size.width
                    val dy = drag.y / size.height
                    val r = region
                    region = if (horizontal == 0 && vertical == 0) {
                        val x = dx.coerceIn(-r.left, 1f - r.right)
                        val y = dy.coerceIn(-r.top, 1f - r.bottom)
                        ScanRegion(r.left + x, r.top + y, r.right + x, r.bottom + y)
                    } else ScanRegion(
                        if (horizontal < 0) (r.left + dx).coerceIn(0f, r.right - .05f) else r.left,
                        if (vertical < 0) (r.top + dy).coerceIn(0f, r.bottom - .05f) else r.top,
                        if (horizontal > 0) (r.right + dx).coerceIn(r.left + .05f, 1f) else r.right,
                        if (vertical > 0) (r.bottom + dy).coerceIn(r.top + .05f, 1f) else r.bottom)
                }
            }) {
            val left = region.left * size.width
            val top = region.top * size.height
            val right = region.right * size.width
            val bottom = region.bottom * size.height
            val mask = Color.Black.copy(.55f)
            drawRect(mask, size = Size(size.width, top))
            drawRect(mask, Offset(0f, bottom), Size(size.width, size.height - bottom))
            drawRect(mask, Offset(0f, top), Size(left, bottom - top))
            drawRect(mask, Offset(right, top), Size(size.width - right, bottom - top))
            drawRect(Orange, Offset(left, top), Size(right - left, bottom - top), style = Stroke(3.dp.toPx()))
            listOf(Offset(left, top), Offset(right, top), Offset(left, bottom), Offset(right, bottom)).forEach {
                drawCircle(Orange, 7.dp.toPx(), it)
            }
        }
        Row(Modifier.align(Alignment.TopCenter).background(Night).padding(horizontal = 8.dp)) {
            Label("取消", modifier = Modifier.clickable { p.editingScanRegion = false }.padding(12.dp))
            Label("重置", modifier = Modifier.clickable { region = ScanRegion.getDefault() }.padding(12.dp))
            Label("保存区域", ink = Orange, modifier = Modifier.clickable {
                manager.scanRegion = region
                p.editingScanRegion = false
                p.message("扫描区域已保存")
            }.padding(12.dp))
        }
    }
}

@Composable
internal fun LanguagePanel(p: CitrusPlayer) = with(p) {
    val manager = languageManager
    val jobs = languageDownloads
    var revision by remember { mutableIntStateOf(0) }
    val packs = remember(jobs.toMap(), revision) { manager.availableLanguages }
    var deleting by remember { mutableStateOf<LanguagePackManager.LanguagePack?>(null) }
    deleting?.let { pack ->
        Label("删除「${pack.name}」语言包？", ink = ink)
        ActionButton("确认删除") {
            if (!manager.deleteLanguage(pack.code)) message("删除失败")
            revision++; deleting = null
        }
        ActionButton("取消") { deleting = null }
    }
    packs.forEach { pack ->
        Section(pack.name)
        Label(jobs[pack.code] ?: if (pack.installed) "已安装 · ${pack.sizeText}" else pack.sizeText, ink = muted, lines = 3)
        if (pack.installed) {
            if (manager.isLanguageInAssets(pack.code)) Label("内置语言包", ink = muted)
            else ActionButton("删除") { deleting = pack }
        } else ActionButton("下载 ${pack.name}", jobs[pack.code]?.endsWith("下载中") != true) {
            downloadLanguage(pack)
        }
    }
}
