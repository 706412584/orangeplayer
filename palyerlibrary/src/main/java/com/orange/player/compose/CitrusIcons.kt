package com.orange.player.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

internal val Cream = Color(0xFFFFFAF2)
internal val Orange = Color(0xFFFF8B50)
internal val Night = Color(0xFF10111B)

// 24 × 24 光学网格。轮廓、实心、橘色笔画和橘色块分层，路径仅解析一次。
private fun path(data: String) = PathParser().parsePathString(data).toPath()
private val pen = Stroke(width = 1.9f, cap = StrokeCap.Round, join = StrokeJoin.Round)
private const val Ten = "M7.5 11.3 L9.3 10 V16 M15 10 C12 10 12 16 15 16 C18 16 18 10 15 10 Z"
private const val Corners = "M2.5 10 V7.8 Q2.5 4 6.5 4 H10 M14 20 H17.5 Q21.5 20 21.5 16.2 V14"
private const val Clasp = "M6.6 10.4 L17.5 9.7 Q21 9.5 20.6 13.2 L20.1 17.7 Q19.7 21.5 16 21.5 H8 Q4.3 21.5 3.9 17.7 L3.5 14.5 Q3 10.6 6.6 10.4 Z"
private const val Bubble = "M7.5 4 H17 Q22.4 4 21.5 9.5 L20.8 14 Q20 18.3 16 18.3 H10.5 L6 21 V18.3 Q3.4 18.3 3.6 15.6 M1.8 8.2 H9 M2.8 12 H6"

internal enum class CitrusIcon(
    val label: String,
    val line: Path? = null,
    val solid: Path? = null,
    val accent: Path? = null,
    val slice: Path? = null,
) {
    Play("播放",
        solid = path("M5.7 5.1 Q6 1.6 9.2 3.3 L20 9.7 Q22.7 11.4 19.6 13.1 L5 20.5 Q4 20 4.2 18 Z"),
        slice = path("M7 22 Q8.6 18.3 16 17.4 Q12.7 22.2 7 22 Z")),
    Pause("暂停",
        solid = path("M5.3 5.6 C5.9 2.2 11.8 1.6 11.3 5.7 L9.4 18.4 C8.8 21.9 2.9 22.4 3.5 18.3 Z"),
        slice = path("M14.6 5.6 C15.2 2.2 21.1 1.6 20.5 5.7 L18.7 18.4 C18.1 21.9 12.2 22.4 12.7 18.3 Z")),
    Rewind("后退 10 秒",
        line = path("M6.5 5.2 A9 9 0 1 1 3.5 10 $Ten"),
        accent = path("M10.3 1.6 L6 5.6 L11.4 7")),
    Forward("快进 10 秒",
        line = path("M17.5 5.2 A9 9 0 1 0 20.5 10 $Ten"),
        accent = path("M13.7 1.6 L18 5.6 L12.6 7")),
    Next("下一集",
        solid = path("M4.4 5.8 Q4.6 2.8 7.2 4.4 L16 10.3 Q18.3 11.8 15.7 13.6 L5.1 20 Q2.3 21.4 2.7 18.2 Z"),
        slice = path("M19.5 5.5 C19.9 3.1 23.3 2.8 23 5.3 L20.9 18.5 C20.5 20.9 17.1 21.2 17.5 18.7 Z")),
    Playing("播放中",
        line = path("M3.5 10 L2.7 15.4 M13.8 7.8 L12.4 17.2 M21.2 9.4 L20.4 14.8"),
        accent = path("M9.3 4 L7 20 M18.2 5.8 L16.4 18.8")),

    Back("返回",
        line = path("M12.3 4.1 L4.3 10 Q1.7 12 4 14 L10.6 19.8 M4 12 H14"),
        accent = path("M18 12 H21")),
    Portrait("竖屏全屏",
        line = path("M16 2.5 H8.8 Q5 2.5 5 6.3 V17.5 Q5 21.5 9 21.5 H15 Q19 21.5 19 17.5 V8.6 M10.6 18.3 H13.4"),
        accent = path("M11.6 13.3 L12.5 6.8 M9.5 9.2 L12.5 6.6 L15 9.2")),
    Expand("横屏全屏",
        line = path("$Corners M8 13.5 L2.5 20 H8 M2.5 20 V15"),
        accent = path("M15.6 10.5 L21.5 4 H16 M21.5 4 V9")),
    Collapse("退出全屏",
        line = path("$Corners M2.5 20 L8 13.9 V19 M8 13.9 H2.5"),
        accent = path("M21.5 4 L16 10 V5 M16 10 H21.5")),
    Rotate("旋转",
        line = path("M3.4 13 L9 18.6 Q10.2 19.8 11.6 18.4 L20 10 Q21.5 8.5 20 7 L15.8 2.8 Q14.3 1.3 12.8 2.8 L3.4 12.2 Z M8 13.1 L9.8 14.9"),
        accent = path("M2.3 7 Q3 3.7 7 2.5 M21.7 15.4 Q20.6 20.6 15 21.3 L16.7 18.4")),
    Window("小窗",
        line = path("M21.6 9 V7.7 Q21.6 4 17.6 4 H6.4 Q2.4 4 2.4 8 V15.6 Q2.4 19.5 6.4 19.5 H8 M6.6 7.8 L10 11.1 M7 11.1 H10 V8.1"),
        slice = path("M14 12 H20 Q22.7 12 22.3 14.6 L21.7 18.8 Q21.4 21 19 21 H13 Q10.3 21 10.7 18.5 L11.3 14.3 Q11.6 12 14 12 Z")),

    Cast("投屏",
        line = path("M6 17.2 Q2.2 17.2 2.2 13.2 V7.5 Q2.2 3.7 6 3.7 H18 Q21.8 3.7 21.8 7.5 V13.2 Q21.8 17.2 18 17.2"),
        slice = path("M6.4 20.1 L11.5 11.2 Q12.4 9.8 13.2 11.2 L17.7 20.1 Q18.3 21.6 16.6 21.2 L12 19.7 L7.4 21.2 Q5.6 21.7 6.4 20.1 Z")),
    Subtitles("字幕",
        line = path("M15 20 H6.6 Q2.3 20 2.3 15.7 V8.3 Q2.3 4 6.6 4 H17.4 Q21.7 4 21.7 8.3 V14.3 Q21.7 19 18.3 20 M6.2 10.8 H8 M12 10.8 H17.7 M6.2 15 H12"),
        accent = path("M15.7 15 H18")),
    Danmaku("弹幕开启",
        line = path(Bubble), accent = path("M10.4 11.3 L12.7 13.6 L17.4 8.6")),
    Send("发送",
        solid = path("M2.7 9.4 L20.3 2.7 Q22.5 2.1 21.3 5 L15.3 20 Q14.6 22.2 13.1 20.5 L9 15.4 L17 7.1 L7.2 13.2 L2.6 11.6 Q.2 10.8 2.7 9.4 Z"),
        slice = path("M8 17 Q3.5 16.8 2.4 21.5 Q7.4 21 8 17 Z")),
    Tune("弹幕设置",
        line = path("M2.5 7.5 H11 M19.5 7.5 H21.5 M2.5 16.5 H4.5 M13 16.5 H21.5"),
        slice = path("M12.7 8.3 C12.6 4.4 15 3.5 17.9 4 C17.9 8 16.7 11.4 12.3 10.9 Z M6.1 17.6 C6.1 13.7 8.5 12.5 11.6 13 C11.6 17.1 10.3 20.8 5.8 20 Z")),
    Speed("倍速",
        line = path("M5.6 7.6 A9.2 9.2 0 0 1 21 17.1 Q20 19.8 17.7 19.8 H7 M1.6 11.3 H7 M3 15.4 H6"),
        slice = path("M9.7 14 C9.1 17 12.8 18 14 15.6 L18 7.7 Q18.3 7 17.5 7.5 Z")),

    Folder("打开视频",
        line = path("M20.5 8.2 V7.5 Q20.5 5.6 18 5.6 H11.7 L9.4 3.5 H5.7 Q2.5 3.5 2.5 7 V17.3 Q2.5 19.5 4.7 20 H15"),
        slice = path("M7.2 11 Q7.7 9.4 10 9.4 H21 Q23.6 9.4 22.9 11.9 L20.6 18.6 Q20 20.9 17.5 20.9 H4 Q5 20.6 5.5 18.4 Z")),
    Download("下载",
        line = path("M3 11.9 V16 Q3 20.7 7.7 20.7 H16.3 Q21 20.7 21 16 V11.9"),
        accent = path("M12.8 2.4 L11.5 15.1 M7.2 10.4 L11.5 15.2 L17 10.4")),
    History("历史",
        line = path("M3.1 8.9 C4.7 3 12 .6 17.3 4.1 A9.5 9.5 0 1 1 3.3 15 M2.5 4 L3 9.3 L8.2 8.1"),
        accent = path("M12.4 7.4 L11.8 12.4 L15.5 14.5")),
    Timer("定时",
        line = path("M9 2 H15 M12 2 V5 M18.8 7.8 L21 5.6 M20.6 13.3 A8.6 8.6 0 1 1 3.4 13.3 A8.6 8.6 0 1 1 20.6 13.3 Z"),
        slice = path("M12 8 C10.2 12.3 13.5 16 17 14.7 A5.1 5.1 0 1 1 12 8 Z")),
    Settings("设置",
        line = path("M10 2.8 Q12 1.4 14 2.8 L19.5 6 Q21 6.9 21 9 V15 Q21 17.1 19.2 18.2 L14 21.2 Q12 22.6 10 21.2 L4.6 18 Q3 17 3 15 V9 Q3 6.9 4.7 5.9 L6.5 4.8"),
        accent = path("M15.8 12 A3.8 3.8 0 1 1 8.2 12 A3.8 3.8 0 1 1 15.8 12 Z")),
    More("更多",
        solid = path("M5.9 12 A2 2 0 1 1 1.9 12 A2 2 0 1 1 5.9 12 M22.1 12 A2 2 0 1 1 18.1 12 A2 2 0 1 1 22.1 12"),
        slice = path("M9.4 14.4 Q9.3 9.1 14.7 9.5 Q14.6 14.8 9.4 14.4 Z")),

    Order("顺序播放",
        line = path("M2.8 5 H20 M2.8 11.8 H10.7 M2.8 18.5 H9"),
        slice = path("M14 10.8 Q14.2 9.3 15.6 10.1 L21.8 14.4 Q23 15.3 21.6 16.3 L14.2 20.6 Q12.7 21.4 12.9 19.9 Z")),
    Episodes("选集",
        line = path("M3 7 Q3 3 7 3 H10 V7 Q10 10 7 10 H3 Z M3 17 Q3 14 6 14 H10 V17 Q10 21 6 21 H3 Z M14 17 Q14 14 17 14 H21 V17 Q21 21 17 21 H14 Z"),
        slice = path("M13 10.8 Q12.8 1.5 22 2 Q22 11.1 13 10.8 Z")),
    Trim("片头片尾",
        line = path("M7.7 4.3 H5 Q2.5 4.3 2.5 7 V17 Q2.5 19.7 5 19.7 H7.7 M16.3 4.3 H19 Q21.5 4.3 21.5 7 V17 Q21.5 19.7 19 19.7 H16.3"),
        accent = path("M11.3 8 L8.6 16 M15.4 8 L12.7 16")),
    Unlocked("未锁定",
        line = path("$Clasp M7 10.3 V7.4 C7 1.6 14 0 16.8 4.5"),
        accent = path("M12.2 14 L11.8 17.5")),
    Locked("已锁定",
        line = path("$Clasp M7 10.3 V7.4 A5 5 0 1 1 17 7.4 V9.6"),
        accent = path("M12.2 14 L11.8 17.5")),
    DanmakuOff("弹幕关闭",
        line = path(Bubble), accent = path("M11.6 9 L16.3 13.7 M11.6 13.7 L16.3 9")),

    // 二级面板与状态浮层。
    Trash("删除", line = path("M3 6 H21 M6 6 L7 19 Q7.2 21 9 21 H15 Q17 21 17 19 L18 6 M9 6 V3 H15 V6"),
        accent = path("M10 10 L10.5 17 M14 10 L13.5 17")),
    Close("关闭", line = path("M6 6 L18 18 M6 18 L18 6")),
    Chevron("进入", line = path("M9 5 L15.6 11.1 Q16.6 12 15.6 12.9 L9 19")),
    Tick("已完成", line = path("M4 12.2 L9.4 17.5 L20 6.5")),
    Aspect("画面比例", line = path("$Corners M14 4 H18 Q21.5 4 21.5 7 V10 M2.5 14 V17 Q2.5 20 6 20 H10"),
        accent = path("M10 9 H7 V12 M14 15 H17 V12")),
    Camera("截图", line = path("M4 7 H6 L8.5 4 H14 L16.5 7 H19 Q22 7 22 10 V17 Q22 20 19 20 H5 Q2 20 2 17 V10 Q2 7 4 7 Z"),
        accent = path("M15.3 13 A3.3 3.3 0 1 1 8.7 13 A3.3 3.3 0 1 1 15.3 13")),
    Enhance("画质增强", line = path("M12 4 H6 Q2.5 4 2.5 7.5 V17 Q2.5 20 6 20 H18 Q21.5 20 21.5 17 V12 M3 17 L8 11 L12 15 L15 12 L21 18"),
        slice = path("M18 1 Q18.6 6 23.5 6.5 Q18.6 7.4 18 12 Q17 7.4 12.5 6.5 Q17 6 18 1 Z")),
    Volume("音量", line = path("M3 8 H6 L11 4 Q13 2 13 5 V19 Q13 22 11 20 L6 16 H3 Q2 16 2 15 V9 Q2 8 3 8 Z"),
        accent = path("M16.2 9 Q18.3 12 16.2 15 M19.6 6 Q24 12 19.6 18")),
    Bundle("扩展包", line = path("M2.9 7 L12 11.8 L21.1 7 V16.6 L12 21.5 L2.9 16.6 Z M12 12 V21"),
        slice = path("M3 4.9 L11.3 .8 Q12 .4 12.7 .8 L21 4.9 L12 9.5 Z")),
    Core("播放内核", line = path("M5 8 Q5 5 8 5 H16 Q19 5 19 8 V16 Q19 19 16 19 H8 Q5 19 5 16 Z M9 2 V5 M15 2 V5 M9 19 V22 M15 19 V22 M2 9 H5 M2 15 H5 M19 9 H22 M19 15 H22"),
        slice = path("M9.7 8 L16.7 12 L9 16 Z")),
    Link("网络字幕", line = path("M5 10 L3.7 11.3 C-2 17 6.8 26 12.6 20.1 L15 17.7 M19 14 L20.3 12.7 C26 7 17.2 -2 11.4 3.9 L9 6.3"),
        accent = path("M8.6 15.4 L15.4 8.6")),
    Voice("语音识别", line = path("M8 7 Q8 2 12 2 Q16 2 16 7 V10 Q16 15 12 15 Q8 15 8 10 Z M12 19 V22"),
        accent = path("M4 10 C4 22 20 22 20 10")),
    Scan("文字识别", line = path("M2.5 8 V6 Q2.5 3 5.5 3 H8 M16 3 H18.5 Q21.5 3 21.5 6 V8 M21.5 16 V18 Q21.5 21 18.5 21 H16 M8 21 H5.5 Q2.5 21 2.5 18 V16 M8 8 H16 M8 16 H13"),
        accent = path("M2 12 H22")),
    Translate("翻译", line = path("M2 6 H13 M7 3 V6 M10.5 6 Q9.8 13 2 16.5 M4.3 9 Q6.8 13.5 10.8 15"),
        accent = path("M12 21 L16.8 9 H17.4 L22 21 M14 17 H20")),
    SaveFile("合并文件", line = path("M3 11 V5 Q3 2 6 2 H12 M8 19 V10 Q8 7 11 7 H16 L21 12 V19 Q21 22 18 22 H11 Q8 22 8 19 Z M16 7 V12 H21"),
        accent = path("M2 16 H14 M11 13 L14 16 L11 19")),
    Warning("提醒", line = path("M9.7 4 Q12 0 14.3 4 L22 17 Q23.5 20.7 19 20.7 H5 Q.5 20.7 2 17 Z"),
        accent = path("M12 8.5 V12.8 M12 16.5 V16.6")),
    Retry("重试", line = path("M3.3 9 C6.3 -1 21.5 .9 21.5 12 C21.5 23 6.3 25 3.3 15 M2.6 4 L3 9.5 L8.5 8.8"),
        slice = path("M10.2 8.1 L17 12 L9.3 16 Z")),
    Data("移动网络", line = path("M6 4 V20 M2 8 L6 4 L10 8"),
        accent = path("M18 4 V20 M14 16 L18 20 L22 16")),
    Brightness("亮度", line = path("M12 2 V4 M12 20 V22 M2 12 H4 M20 12 H22 M5 5 L6.3 6.3 M17.7 17.7 L19 19 M19 5 L17.7 6.3 M6.3 17.7 L5 19"),
        slice = path("M17 12 A5 5 0 1 1 7 12 A5 5 0 1 1 17 12 Z")),
}

@Composable
internal fun Glyph(icon: CitrusIcon, dpSize: Int = 24, ink: Color = Cream, zest: Color = Orange) {
    Canvas(Modifier.size(dpSize.dp)) {
        scale(size.minDimension / 24f, pivot = Offset.Zero) {
            icon.line?.let { drawPath(it, ink, style = pen) }
            icon.solid?.let { drawPath(it, ink) }
            icon.accent?.let { drawPath(it, zest, style = pen) }
            icon.slice?.let { drawPath(it, zest) }
        }
    }
}

// 叶尖和时间轴的游标沿用同一轮廓。
internal val Leaf = path("M0 0 C0 -5 4 -8 11 -7 C10 -1 6 1 0 0 Z")
private val fruit = path("M31 6 C48 2 63 14 63 31 C63 51 48 63 30 63 C13 63 1 52 1 35 C1 17 13 5 31 6 Z")
private val peel = path("M7 40 Q10 56 29 58 Q13 54 7 40 Z")

@Composable
internal fun Transport(key: CitrusIcon, dpSize: Int) {
    Box(Modifier.size(dpSize.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.matchParentSize()) {
            scale(size.width / 64f, pivot = Offset.Zero) {
                drawCircle(Brush.radialGradient(listOf(Color(0x6BFF6B35), Color.Transparent),
                    center = Offset(32f, 38f), radius = 46f), 46f, Offset(32f, 38f))
                drawPath(fruit, Brush.linearGradient(
                    listOf(Color(0xFFFFC16D), Color(0xFFFF8042), Color(0xFFFF5535)),
                    Offset(14f, 4f), Offset(49f, 61f),
                ))
                drawPath(peel, Cream.copy(alpha = .68f))
                translate(33f, 4f) {
                    scale(1.24f, pivot = Offset.Zero) { drawPath(Leaf, Color(0xFFFFC676)) }
                }
            }
        }
        Box(Modifier.offset(y = (dpSize * .04f).dp)) {
            Glyph(key, (dpSize * .51f).toInt(), Night, Night)
        }
    }
}
