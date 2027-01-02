package com.orange.player.compose

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.FullscreenMode.*
import com.orange.playerlibrary.PlayerConstants.*
import com.orange.playerlibrary.VideoEventManager.ControlAction.*

@Composable
internal fun Playback(p: CitrusPlayer) = with(p) {
    val portrait = mode == PORTRAIT_FULLSCREEN
    val controls = (visible || state == STATE_IDLE) && page == null && !locked && !editingScanRegion && video.isControllerVisibilityEnabled
    val error = state == STATE_ERROR
    val end = state == STATE_PLAYBACK_COMPLETED
    val warning = state == MOBILE_WARNING
    val blocking = error || end || warning
    val loading = state == STATE_PREPARING || state == STATE_BUFFERING || state == STATE_STARTSNIFFING || state == STATE_M3U8_AD_REMOVAL
    LaunchedEffect(mode, controls, page) {
        subtitles.setBottomMargin(when {
            !controls -> 20
            portrait -> 242
            fullscreen -> 122
            else -> 76
        })
    }
    if (editingScanRegion) {
        ScanRegionEditor(p)
        TaskOverlay(p)
        return@with
    }
    Box(Modifier.fillMaxSize()) {
        if (state == STATE_IDLE) {
            Box(Modifier.matchParentSize().background(Brush.linearGradient(listOf(Color(0xFF443038), Night))))
            thumbnail?.takeUnless { it.isRecycled }?.let {
                Image(it.asImageBitmap(), null, Modifier.matchParentSize(), contentScale = ContentScale.Fit)
            }
        }
        if (controls && !blocking) {
            Box(Modifier.matchParentSize().background(Brush.verticalGradient(
                0f to Color(0xB5070C1B), .27f to Color.Transparent, .55f to Color.Transparent,
                .81f to Color(0x86060A18), 1f to Color(0xEA0E0F1D))))
            TopBar(p)
            if (fullscreen) {
                Row(Modifier.align(Alignment.Center).fillMaxWidth().padding(horizontal = 18.dp),
                    horizontalArrangement = Arrangement.SpaceBetween) {
                    Box(Modifier.glass()) { Tool(Unlocked, description = "锁屏") { lock(true) } }
                    Box(Modifier.glass()) { Tool(Rotate) { request(if (portrait) LANDSCAPE_FULLSCREEN else PORTRAIT_FULLSCREEN) } }
                }
            }
            Column(Modifier.align(Alignment.BottomCenter)) {
                when {
                    portrait -> { Timeline(p); PortraitDeck(p) }
                    fullscreen -> { Timeline(p); WideBar(p) }
                    else -> CompactBar(p)
                }
            }
            if (state == STATE_IDLE) Box(Modifier.align(Alignment.Center)) { PlayButton(p, 61) }
        } else if (!blocking && bottomTrack && duration > 0 && page == null) {
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(fraction).height(2.dp).background(Orange))
        }
        if (locked) {
            Box(Modifier.matchParentSize().clickable { visible = !visible })
            if (visible) Box(Modifier.align(Alignment.CenterStart).padding(16.dp).glass()) {
                Tool(Locked, description = "解锁") { lock(false) }
            }
        }
        if (loading) {
            Column(Modifier.align(Alignment.Center).background(Night.copy(.84f), RoundedCornerShape(20.dp)).padding(15.dp),
                horizontalAlignment = Alignment.CenterHorizontally) {
                Label(loadingText ?: when (state) {
                    STATE_STARTSNIFFING -> "正在嗅探视频…"
                    STATE_M3U8_AD_REMOVAL -> "正在处理播放源…"
                    STATE_BUFFERING -> "正在缓冲…"
                    else -> "正在加载…"
                })
            }
        }
        if (blocking) {
            Column(Modifier.matchParentSize().background(Color(0xB00B0C19)),
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Glyph(if (end) Retry else if (error) Warning else Data, 34)
                Spacer(Modifier.height(8.dp))
                Label(if (end) "本集播放完毕" else if (error) "暂时无法播放" else "当前正在使用移动网络", 18, weight = Bold)
                Label(if (end) title else if (error) "请检查网络，或在设置中切换内核" else "继续播放将消耗移动数据", 13, Mist)
                Spacer(Modifier.height(15.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (error) Label("播放设置", modifier = Modifier.glass().clickable { open(Page.Settings) }.padding(16.dp, 12.dp))
                    Label(if (end) "重新播放" else if (error) "重试" else "继续播放", 14, Night, Bold,
                        Modifier.background(Orange, CircleShape).clickable { toggle() }.padding(24.dp, 12.dp))
                }
            }
            Tool(Back) { back.run() }
        }
        hint?.let { value ->
            Column(Modifier.align(if (value.fraction == null) Alignment.TopCenter else Alignment.Center)
                .padding(12.dp).background(Night.copy(.9f), RoundedCornerShape(18.dp)).padding(16.dp, 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Glyph(value.icon, 22)
                    Label("  ${value.text}", 15, Orange, Bold)
                }
                value.fraction?.let {
                    Box(Modifier.width(136.dp).padding(top = 8.dp).height(4.dp).background(Rim, CircleShape)) {
                        Box(Modifier.fillMaxHeight().fillMaxWidth(it.coerceIn(0f, 1f)).background(Orange, CircleShape))
                    }
                }
            }
        }
        if ((fullscreen || details == null) && page != null) FullPanel(p)
        asrProgress?.let { (percent, status) ->
            Label("语音字幕 $percent% · $status", 12, Orange, modifier = Modifier.align(Alignment.CenterEnd)
                .widthIn(max = 180.dp).background(Night.copy(.9f), RoundedCornerShape(12.dp))
                .clickable { open(Page.Voice) }.padding(10.dp))
        }
        TaskOverlay(p)
    }
}

@Composable
private fun TopBar(p: CitrusPlayer) = with(p) {
    Row(Modifier.fillMaxWidth().padding(horizontal = if (fullscreen) 16.dp else 6.dp, vertical = if (fullscreen) 10.dp else 0.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Tool(Back) { back.run() }
        Label(if (fullscreen) title else "", 18, weight = Bold, modifier = Modifier.weight(1f))
        Row(if (fullscreen) Modifier.glass() else Modifier) {
            if (mode == LANDSCAPE_FULLSCREEN) {
                Tool(Window) { native(SMALL_WINDOW) }
                Tool(Timer) { native(TIMER) }
            }
            if (controller.sniffingView?.resultCount ?: 0 > 0) Tool(Link, description = "嗅探结果") { controller.sniffingView.show() }
            Tool(Cast) { native(CAST) }
            Tool(More, description = "播放设置") { open(Page.Settings) }
        }
    }
}

@Composable
private fun PlayButton(p: CitrusPlayer, size: Int) {
    val key = if (p.playing) Pause else Play
    Box(Modifier.size(size.coerceAtLeast(46).dp).semantics { contentDescription = key.label }.clickable { p.toggle() },
        contentAlignment = Alignment.Center) { Transport(key, size) }
}

@Composable
private fun Seek(p: CitrusPlayer, modifier: Modifier) = with(p) {
    key(source) {
        Track("播放进度", fraction, modifier, buffered, ticks = fullscreen, enabled = duration > 0,
            onPreview = { scrub = it }, onCommit = { seek((duration * it).toLong()) })
    }
}

@Composable
private fun Timeline(p: CitrusPlayer) = with(p) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp), verticalAlignment = Alignment.CenterVertically) {
        Label(clock(displayPosition), weight = Bold)
        Seek(p, Modifier.weight(1f).padding(horizontal = 16.dp))
        Label(clock(duration), 14, Mist)
    }
}

@Composable
private fun CompactBar(p: CitrusPlayer) = with(p) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
        Row(Modifier.fillMaxWidth().height(44.dp), verticalAlignment = Alignment.CenterVertically) {
            if (state != STATE_IDLE) PlayButton(p, 34)
            Label(clock(displayPosition), 13, weight = Bold)
            Label(" / ${clock(duration)}", 13, Mist, modifier = Modifier.weight(1f))
            SpeedButton(p)
            Tool(Portrait) { request(PORTRAIT_FULLSCREEN) }
            Tool(Expand) { request(LANDSCAPE_FULLSCREEN) }
        }
        Seek(p, Modifier.fillMaxWidth().padding(horizontal = 4.dp))
    }
}

@Composable
private fun SpeedButton(p: CitrusPlayer) {
    Label("${p.speed}×", 15, weight = Bold, modifier = Modifier.semantics { contentDescription = "播放倍速" }
        .clickable { p.open(Page.Speed) }.padding(10.dp, 12.dp))
}

@Composable
internal fun DanmakuBar(p: CitrusPlayer, modifier: Modifier, light: Boolean = false) = with(p) {
    if (!controller.isDanmakuAvailable) { Spacer(modifier); return@with }
    Row(modifier.background(if (light) Sand else Cream.copy(alpha = .11f), CircleShape),
        verticalAlignment = Alignment.CenterVertically) {
        Tool(if (danmaku) Danmaku else DanmakuOff, 22, light) { native(DANMAKU) }
        Box(Modifier.width(1.dp).height(16.dp).background(Ash))
        Label("发一条弹幕…", 13, if (light) Ash else Mist, modifier = Modifier.weight(1f)
            .clickable { native(SEND_DANMAKU) }.padding(12.dp))
        Tool(Tune, 20, light) { native(DANMAKU_SETTINGS) }
    }
}

@Composable
private fun PortraitDeck(p: CitrusPlayer) = with(p) {
    Box(Modifier.fillMaxWidth().height(170.dp)) {
        Canvas(Modifier.matchParentSize()) {
            val x = center.x
            val y = 34.dp.toPx()
            val wave = Path().apply {
                moveTo(0f, 2 * y)
                quadraticTo(0f, y, y, y)
                lineTo(x - 2.8f * y, y)
                cubicTo(x - 1.3f * y, y, x - 1.5f * y, 0f, x, 0f)
                cubicTo(x + 1.5f * y, 0f, x + 1.3f * y, y, x + 2.8f * y, y)
                lineTo(size.width - y, y)
                quadraticTo(size.width, y, size.width, 2 * y)
                lineTo(size.width, size.height)
                lineTo(0f, size.height)
                close()
            }
            drawPath(wave, Brush.verticalGradient(listOf(Color(0xE733303D), Color(0xFA141522), Night)))
            drawPath(wave, Rim, style = Stroke(1.dp.toPx()))
        }
        Row(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 44.dp), horizontalArrangement = Arrangement.SpaceBetween) {
            Tool(Subtitles) { open(Page.Subtitles) }
            Tool(Rewind, 31) { seek(position - 10000) }
            Spacer(Modifier.width(68.dp))
            Tool(Forward, 31) { seek(position + 10000) }
            if (nextVisible) Tool(Next) { events.playNextEpisode() }
        }
        Box(Modifier.align(Alignment.TopCenter).padding(top = 12.dp)) { PlayButton(p, 72) }
        Row(Modifier.align(Alignment.BottomCenter).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            DanmakuBar(p, Modifier.weight(1f))
            SpeedButton(p)
            Tool(Episodes) { open(Page.Episodes) }
        }
    }
}

@Composable
private fun WideBar(p: CitrusPlayer) = with(p) {
    Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 12.dp).glass().padding(8.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        PlayButton(p, 48)
        if (nextVisible) Tool(Next) { events.playNextEpisode() }
        DanmakuBar(p, Modifier.weight(1f))
        Tool(Subtitles) { open(Page.Subtitles) }
        Tool(Trim) { events.showSkipDialog() }
        SpeedButton(p)
        Tool(Episodes) { open(Page.Episodes) }
        Tool(Collapse) { request(NORMAL) }
    }
}
