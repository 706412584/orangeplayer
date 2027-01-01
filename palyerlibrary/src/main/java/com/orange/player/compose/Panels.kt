package com.orange.player.compose

import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.FullscreenMode.LANDSCAPE_FULLSCREEN
import com.orange.playerlibrary.PlayerConstants.*
import com.orange.playerlibrary.VideoEventManager.ControlAction.*

internal val playModes = linkedMapOf("sequential" to "顺序播放", "single_loop" to "单集循环", "play_pause" to "播完暂停")

@Composable
internal fun StandardPanel(p: CitrusPlayer) = with(p) {
    if (editingScanRegion) {
        Column(Modifier.fillMaxSize().background(Paper).padding(18.dp)) {
            Label("调整字幕扫描区域", 21, Night, Bold)
            Label("拖动视频中的边框调整范围，在顶部保存或取消。", ink = Ash, lines = 3,
                modifier = Modifier.padding(vertical = 12.dp))
        }
        return@with
    }
    if (page != null) {
        Panel(p)
    } else {
        LazyColumn(Modifier.fillMaxSize().background(Paper), contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                Row(Modifier.fillMaxWidth().height(82.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Label(title, 24, Night, Bold)
                        Label(when (state) {
                            STATE_PLAYING, STATE_BUFFERED -> "正在播放"
                            STATE_PAUSED -> "已暂停"
                            STATE_ERROR -> "播放失败"
                            STATE_PREPARING, STATE_BUFFERING -> "加载中"
                            STATE_PLAYBACK_COMPLETED -> "播放完毕"
                            else -> "点按播放"
                        } + "  ·  " + engineName(video.currentPlayerEngine), 13, Ash)
                    }
                    if (hasTools) {
                        Label("测试台", 13, Night, Bold, Modifier.padding(end = 8.dp).clip(CircleShape)
                            .background(Sand).clickable { showTools() }.padding(13.dp, 12.dp))
                    }
                    Row(Modifier.clip(CircleShape).background(Color(0xFFFFE8D8)).clickable { open(Page.Open) }
                        .padding(14.dp, 11.dp), verticalAlignment = Alignment.CenterVertically) {
                        Glyph(Folder, 20, Night, Tangerine)
                        Label("  打开视频", 13, Night, Bold)
                    }
                }
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) {
                    listOf(Subtitles, Window, Download, History, Settings).forEach { icon ->
                        Column(Modifier.weight(1f).clickable {
                            when (icon) {
                                Subtitles -> open(Page.Subtitles)
                                Window -> native(SMALL_WINDOW)
                                Download -> native(DOWNLOAD)
                                History -> history.run()
                                else -> open(Page.Settings)
                            }
                        }.padding(vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Glyph(icon, 25, Night, Tangerine)
                            Label(icon.label, 12, Night)
                        }
                    }
                }
                DanmakuBar(p, Modifier.fillMaxWidth().padding(16.dp, 12.dp), true)
                Box(Modifier.fillMaxWidth().height(6.dp).background(Sand))
                Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 18.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label("播放列表", 19, Night, Bold)
                    Label("  ${episodes.size}", 16, Tangerine, Bold, Modifier.weight(1f))
                    Glyph(Order, 20, Night, Tangerine)
                    Label("  ${playModes[playMode].orEmpty()}", 13, Night, modifier = Modifier.clickable { open(Page.Preferences) }.padding(vertical = 12.dp))
                }
            }
            items(episodes) { EpisodeRow(p, it) }
            if (episodes.isEmpty()) item { Label("暂无选集", ink = Ash, modifier = Modifier.padding(18.dp)) }
        }
    }
}

@Composable
private fun EpisodeRow(p: CitrusPlayer, episode: Episode) = with(p) {
    val current = episode.index == index
    val ink = if (current || fullscreen) Cream else Night
    val muted = if (current) Orange else if (fullscreen) Mist else Ash
    Row(Modifier.fillMaxWidth().padding(10.dp, 2.dp).clip(RoundedCornerShape(18.dp))
        .background(if (current) Night else Color.Transparent).clickable {
            closePanels()
            if (!current || state == STATE_IDLE || state == STATE_ERROR || state == STATE_PLAYBACK_COMPLETED) events.playEpisode(episode.index)
            else if (state == STATE_PAUSED) video.resume()
        }.padding(12.dp, 9.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(32.dp)) {
            if (current) Glyph(Playing, 21, Orange, Orange)
            else Label((episode.index + 1).toString().padStart(2, '0'), 14, muted)
        }
        Box(Modifier.width(92.dp).aspectRatio(16f / 9).clip(RoundedCornerShape(10.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF674238), Color(0xFF232537)))), contentAlignment = Alignment.Center) {
            val frame = if (current) thumbnail else null
            if (frame != null && !frame.isRecycled) Image(frame.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            else Glyph(Play, 21)
            if (current) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(3.dp).background(Orange))
        }
        Column(Modifier.weight(1f).padding(start = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(episode.title, 16, ink, Bold)
            val source = Uri.parse(episode.url).host ?: "本地视频"
            Label(if (current && duration > 0) "${clock(position)} / ${clock(duration)}" else source, 12, muted)
        }
    }
}

@Composable
internal fun FullPanel(p: CitrusPlayer) {
    val wide = p.mode == LANDSCAPE_FULLSCREEN
    Box(Modifier.fillMaxSize().background(Color.Black.copy(.30f))
        .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { p.closePanels() },
        contentAlignment = if (wide) Alignment.CenterEnd else Alignment.BottomCenter) {
        val size = when {
            !p.fullscreen -> Modifier.fillMaxSize() // Standalone player without a details container.
            wide -> Modifier.fillMaxHeight().width(390.dp)
            else -> Modifier.fillMaxWidth().fillMaxHeight(.68f)
        }
        Box(size.background(Color(0xF8181927), RoundedCornerShape(topStart = 24.dp, topEnd = if (wide) 0.dp else 24.dp))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}) { Panel(p) }
    }
}

@Composable
private fun Panel(p: CitrusPlayer) = with(p) {
    val current = page ?: return@with
    val ink = if (fullscreen) Cream else Night
    Column(Modifier.fillMaxSize().background(if (fullscreen) Color.Transparent else Paper).imePadding()) {
        Row(Modifier.fillMaxWidth().padding(6.dp, 4.dp), verticalAlignment = Alignment.CenterVertically) {
            if (pages.size > 1 || returnToTools) Tool(Back, light = !fullscreen) { handleBack() } else Spacer(Modifier.width(12.dp))
            Label(current.title, 21, ink, Bold, Modifier.weight(1f))
            Tool(Close, light = !fullscreen) { closePanels() }
        }
        if (current == Page.Download || current == Page.Downloads) {
            DownloadPanel(p, current == Page.Downloads)
        } else key(current) {
            if (current == Page.Episodes) {
                LazyColumn { items(episodes) { EpisodeRow(p, it) } }
                if (episodes.isEmpty()) Label("暂无选集", ink = ink, modifier = Modifier.padding(18.dp))
            } else Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 18.dp)) {
                when (current) {
                    Page.Open, Page.Network -> Address(p, current == Page.Network)
                    Page.Speed, Page.Boost -> {
                        val boost = current == Page.Boost
                        val selected = if (boost) prefs.longPressSpeed else speed
                        val max = if (video.isIjkPlayerEngine) 2f else if (boost) 3f else 5f
                        val rates = if (boost) listOf(1.25f, 1.5f, 2f, 2.5f, 3f) else listOf(.5f, .75f, 1f, 1.25f, 1.5f, 2f, 2.5f, 3f, 4f, 5f)
                        rates.filter { it <= max }.chunked(3).forEach { row ->
                            Choices(row.map { "$it×" }, row.indexOf(selected), fullscreen) { i ->
                                if (boost) events.setLongPressSpeed(row[i]) else { video.speed = row[i]; speed = row[i] }
                                handleBack()
                            }
                        }
                    }
                    Page.Settings, Page.Preferences, Page.Engine, Page.Display -> SettingsPanel(p, current)
                    Page.Subtitles, Page.Voice -> SubtitlePanel(p, current)
                    Page.Extensions -> ExtensionPanel(p)
                    Page.Timer -> TimerPanel(p)
                    Page.Skip -> SkipPanel(p)
                    Page.DanmakuInput, Page.DanmakuSettings -> DanmakuPanel(p, current == Page.DanmakuInput)
                    Page.Ai -> AiPanel(p)
                    Page.Ocr -> OcrPanel(p)
                    Page.Languages -> LanguagePanel(p)
                    Page.Sniffing -> SniffingPanel(p)
                    Page.History -> HistoryPanel(p)
                    Page.Diagnostics -> DiagnosticsPanel(p)
                    Page.Cast -> CastPanel(p)
                    Page.Episodes, Page.Download, Page.Downloads -> Unit
                }
                Spacer(Modifier.height(22.dp))
            }
        }
    }
}

@Composable
internal fun Choices(options: List<String>, selected: Int, dark: Boolean, select: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(if (dark) Rim else Sand, CircleShape).padding(3.dp)) {
        options.forEachIndexed { i, text ->
            val on = i == selected
            val accent = if (dark) Orange else Night
            Box(Modifier.weight(1f).heightIn(min = 42.dp).clip(CircleShape).background(if (on) accent else Color.Transparent)
                .semantics { this.selected = on }.clickable { select(i) }, contentAlignment = Alignment.Center) {
                Label(text, 13, if (on == dark) Night else Cream, if (on) Bold else androidx.compose.ui.text.font.FontWeight.Normal)
            }
        }
    }
}

@Composable
internal fun ActionButton(text: String, enabled: Boolean = true, action: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp).height(48.dp).clip(CircleShape).background(if (enabled) Orange else Mist)
        .clickable(enabled = enabled, role = Role.Button, onClick = action), contentAlignment = Alignment.Center) { Label(text, 15, Night, Bold) }
}

@Composable
private fun Address(p: CitrusPlayer, subtitle: Boolean) = with(p) {
    val ink = if (fullscreen) Cream else Night
    var input by remember { mutableStateOf("") }
    val hint = if (subtitle) "输入 SRT / VTT 字幕直链" else "输入视频链接"
    BasicTextField(input, { input = it }, Modifier.fillMaxWidth().padding(vertical = 12.dp)
        .background(if (fullscreen) Rim else Sand, RoundedCornerShape(14.dp)).padding(16.dp)
        .semantics { contentDescription = hint }, textStyle = TextStyle(color = ink, fontSize = 15.sp),
        cursorBrush = SolidColor(Orange), singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        decorationBox = { field -> Box { if (input.isEmpty()) Label(hint, 14, if (fullscreen) Mist else Ash); field() } })
    ActionButton(if (subtitle) "加载字幕" else "播放链接") {
        val url = input.trim()
        val uri = Uri.parse(url)
        if (uri.scheme !in listOf("https", "http") || uri.host.isNullOrBlank()) message("请输入完整的 HTTP 或 HTTPS 地址")
        else {
            closePanels()
            if (subtitle) events.loadSubtitleFromUrl(url) else openUrl.play(url)
        }
    }
    if (!subtitle) {
        ActionButton("选择本地视频") { closePanels(); pickFile.run() }
        if (hasTools) Label("嗅探与测试台", ink = ink, modifier = Modifier.fillMaxWidth().clickable { showTools() }.padding(12.dp))
    }
}
