package com.orange.player.compose

import android.content.Context
import android.media.AudioManager
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.M3U8AdManager
import com.orange.playerlibrary.PlayerConstants.*
import com.orange.playerlibrary.PlayerSettingsManager.*
import com.orange.playerlibrary.VideoEventManager.ControlAction.*
import com.orange.playerlibrary.utils.PlayerEngineAvailability
import kotlin.math.roundToInt

internal fun engineName(id: String?) = when (id) {
    ENGINE_EXO -> "Exo"
    ENGINE_IJK -> "IJK"
    ENGINE_MPV -> "MPV"
    ENGINE_ALI -> "阿里云"
    ENGINE_DEFAULT -> "系统"
    else -> "自动"
}

internal val CitrusPlayer.ink get() = if (fullscreen) Cream else Night
internal val CitrusPlayer.muted get() = if (fullscreen) Mist else Ash
internal val CitrusPlayer.accent get() = if (fullscreen) Orange else Tangerine

@Composable
internal fun CitrusPlayer.Setting(icon: CitrusIcon, text: String, value: String = "", action: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = action).heightIn(min = 51.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(icon, 22, ink, accent)
        Label(text, 15, ink, modifier = Modifier.weight(1f).padding(horizontal = 10.dp))
        if (value.isNotEmpty()) Label(value, 12, muted, modifier = Modifier.widthIn(max = 144.dp))
        Glyph(Chevron, 18, muted)
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(ink.copy(.06f)))
}

@Composable
internal fun CitrusPlayer.Option(text: String, detail: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().semantics { toggleableState = ToggleableState(checked) }
        .clickable(role = Role.Switch) { change(!checked) }.padding(vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Label(text, 15, ink, Bold)
            Label(detail, 12, muted, lines = 2)
        }
        Box(Modifier.size(44.dp, 26.dp).background(if (checked) Color(0xFFFF763D) else Ash, CircleShape).padding(3.dp)) {
            Box(Modifier.align(if (checked) Alignment.CenterEnd else Alignment.CenterStart).size(20.dp)
                .background(Cream, CircleShape), contentAlignment = Alignment.Center) { if (checked) Glyph(Tick, 13, Tangerine) }
        }
    }
}

@Composable
internal fun CitrusPlayer.Section(text: String) = Label(text, 17, ink, Bold, Modifier.padding(top = 16.dp, bottom = 8.dp))

@Composable
internal fun SettingsPanel(p: CitrusPlayer, page: Page) = with(p) {
    when (page) {
        Page.Settings -> {
            Row(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                listOf(Aspect, Enhance, Camera, Window, Download).forEach { icon ->
                    Column(Modifier.weight(1f).clickable {
                        when (icon) {
                            Aspect, Enhance -> open(Page.Display)
                            Camera -> native(SCREENSHOT)
                            Window -> native(SMALL_WINDOW)
                            else -> native(DOWNLOAD)
                        }
                    }.padding(vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Box(Modifier.size(44.dp).background(if (fullscreen) Rim else Sand, CircleShape), contentAlignment = Alignment.Center) {
                            Glyph(icon, 23, ink, accent)
                        }
                        Label(icon.label, 12, ink, modifier = Modifier.padding(top = 5.dp))
                    }
                }
            }
            ExtensionPanel(p, bannerOnly = true)
            Setting(Core, "内核与解码", "${engineName(video.currentPlayerEngine)} · ${if (prefs.isHardwareDecode) "硬件解码" else "软件解码"}") { open(Page.Engine) }
            Setting(Order, "播放偏好", playModes[playMode].orEmpty()) { open(Page.Preferences) }
            Setting(Subtitles, "字幕设置", if (events.areSubtitlesVisible()) "已开启" else "已关闭") { open(Page.Subtitles) }
            Setting(Speed, "长按倍速", "${prefs.longPressSpeed}×") { open(Page.Boost) }
            Setting(Timer, "定时关闭") { native(TIMER) }
            Setting(Trim, "片头片尾") { open(Page.Skip) }
            Setting(Download, "下载管理") { showDownloadManager() }
            val audio = remember { video.context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
            val max = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
            var volume by remember { mutableIntStateOf(audio.getStreamVolume(AudioManager.STREAM_MUSIC)) }
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(Volume, 22, ink, accent)
                Label("播放音量", 15, ink, modifier = Modifier.weight(1f).padding(start = 10.dp))
                Label("${volume * 100 / max}%", ink = accent, weight = Bold)
            }
            Track("媒体音量", volume.toFloat() / max, Modifier.fillMaxWidth().padding(horizontal = 8.dp), light = !fullscreen) {
                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (max * it).roundToInt(), 0)
                volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC)
            }
        }
        Page.Preferences -> {
            Section("播放方式")
            Choices(playModes.values.toList(), playModes.keys.indexOf(playMode), fullscreen) {
                prefs.playMode = playModes.keys.elementAt(it)
                playMode = prefs.playMode
            }
            var memory by remember { mutableStateOf(prefs.isMemoryPlayEnabled) }
            Option("记忆播放", "下次打开视频时从上次的位置继续", memory) {
                prefs.isMemoryPlayEnabled = it
                video.isKeepVideoPlaying = it
                memory = prefs.isMemoryPlayEnabled
            }
            var last by remember { mutableIntStateOf(events.lastEpisodeIndex) }
            if (last >= 0) Setting(History, "清除选集记忆", "第 ${last + 1} 集") {
                events.clearEpisodeMemory(); last = events.lastEpisodeIndex
            }
            DisplayOptions(p)
            val manager = remember { M3U8AdManager.getInstance(video.context) }
            var ads by remember { mutableStateOf(manager.isEnabled) }
            Option("去广告", "过滤 M3U8 视频中的广告片段", ads) {
                manager.isEnabled = it
                prefs.isAdRemovalEnabled = it
                ads = manager.isEnabled
            }
            Setting(Episodes, "播放列表", "共 ${episodes.size} 集") { open(Page.Episodes) }
        }
        Page.Engine -> {
            Section("播放内核")
            listOf(ENGINE_EXO, ENGINE_DEFAULT, ENGINE_IJK, ENGINE_MPV, ENGINE_ALI).forEach { engine ->
                val usable = PlayerEngineAvailability.isUsable(engine)
                val get = PlayerEngineAvailability.needsDownload(engine)
                val active = engine == video.currentPlayerEngine
                val label = when {
                    active -> "使用中"
                    get -> "下载并切换"
                    !usable -> "不可用"
                    else -> "切换"
                }
                Setting(if (active) Tick else if (get) Download else Core, engineName(engine), label) {
                    when {
                        active -> message("正在使用 ${engineName(engine)}")
                        get -> events.selectEngine(engine) // SDK confirms, downloads and switches only after load succeeds.
                        !usable -> message("当前设备或版本不支持此内核")
                        else -> { closePanels(); events.selectEngine(engine) }
                    }
                }
            }
            Setting(Bundle, "扩展包管理") { open(Page.Extensions) }
            Section("解码方式")
            Choices(listOf("硬件解码", "软件解码"), if (prefs.isHardwareDecode) 0 else 1, fullscreen) {
                closePanels()
                events.selectDecodeMode(if (it == 0) DECODE_HARDWARE else DECODE_SOFTWARE)
            }
        }
        Page.Display -> {
            Section("画面比例")
            val scales = listOf("默认", "16:9", "4:3", "全屏裁剪", "全屏拉伸")
            val scale = video.videoScaleManager
            var current by remember { mutableStateOf(scale.currentScale) }
            Choices(listOf("默认", "16:9", "4:3", "裁剪", "拉伸"), scales.indexOf(current), fullscreen) {
                scale.applySessionScale(scales[it]); current = scale.currentScale
            }
            Section("画质增强")
            when (video.currentPlayerEngine) {
                ENGINE_ALI -> Label("阿里云内核暂不支持画质增强", ink = muted)
                else -> {
                    val mpv = video.currentPlayerEngine == ENGINE_MPV
                    val filters = listOf(FILTER_OFF, FILTER_SHARPEN, FILTER_VIVID, FILTER_BLACK_WHITE, FILTER_SEPIA)
                    var filter by remember(mpv) { mutableStateOf(if (mpv) prefs.mpvVideoFilter else prefs.videoFilter) }
                    Choices(filters, filters.indexOf(filter), fullscreen) {
                        if (mpv) {
                            video.applyMpvEnhancement(filters[it]); filter = prefs.mpvVideoFilter
                        } else {
                            filter = filters[it]; prefs.videoFilter = filter; video.applyVideoFilter(filter)
                        }
                    }
                    if (mpv) Option(FILTER_ANIME4K_SUPER, "使用 MPV 着色器增强画面", filter == FILTER_ANIME4K_SUPER) {
                        video.applyMpvEnhancement(if (it) FILTER_ANIME4K_SUPER else FILTER_OFF)
                        filter = prefs.mpvVideoFilter
                    }
                }
            }
            DisplayOptions(p)
        }
        else -> Unit
    }
}

@Composable
internal fun TimerPanel(p: CitrusPlayer) = with(p) {
    var remaining by remember { mutableLongStateOf(events.timerRemainingMs) }
    LaunchedEffect(events) {
        while (remaining > 0) {
            kotlinx.coroutines.delay(500)
            remaining = events.timerRemainingMs
        }
    }
    if (remaining > 0) {
        Section("距离关闭还有")
        Label(clock(remaining), 34, accent, Bold)
        ActionButton("取消定时") { events.cancelTimer(); handleBack() }
    } else {
        Section("到时暂停播放并关闭当前页面")
        for (minutes in listOf(30, 60, 90, 120)) {
            Setting(Timer, "$minutes 分钟") {
                events.startTimer(minutes * 60_000L)
                message("将在 $minutes 分钟后关闭")
                handleBack()
            }
        }
    }
}

@Composable
internal fun SkipPanel(p: CitrusPlayer) = with(p) {
    for (intro in listOf(true, false)) {
        val name = if (intro) "跳过片头" else "跳过片尾"
        var seconds by remember(events, source) { mutableIntStateOf(events.getSkipTimeMs(intro) / 1000) }
        var preview by remember { mutableStateOf<Int?>(null) }
        val shown = preview ?: seconds
        Section("$name  ·  " + if (shown == 0) "关闭" else clock(shown * 1000L))
        Track(name, seconds / 180f, Modifier.fillMaxWidth().padding(horizontal = 10.dp), light = !fullscreen,
            onPreview = { preview = it?.let { f -> (f * 180).roundToInt() } }) {
            seconds = (it * 180).roundToInt()
            events.setSkipTimeMs(intro, seconds * 1000)
        }
        val options = listOf(0, 30, 60, 90, 120, 180)
        Choices(options.map { if (it == 0) "关" else "${it}s" }, options.indexOf(seconds), fullscreen) {
            seconds = options[it]
            events.setSkipTimeMs(intro, seconds * 1000)
        }
    }
}

@Composable
private fun DisplayOptions(p: CitrusPlayer) = with(p) {
    var rotate by remember { mutableStateOf(prefs.isAutoRotateEnabled) }
    Option("全屏自动旋转", "跟随设备方向切换横竖屏", rotate) {
        video.setAutoRotateOnFullscreen(it); rotate = prefs.isAutoRotateEnabled
    }
    Option("底部进度条", "隐藏控制栏后仍显示细进度条", bottomTrack) {
        prefs.isBottomProgressEnabled = it; bottomTrack = prefs.isBottomProgressEnabled
    }
}
