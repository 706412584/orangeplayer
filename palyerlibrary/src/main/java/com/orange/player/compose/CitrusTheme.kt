package com.orange.player.compose

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag

internal val Paper = Color(0xFFFFFCF6)
internal val Sand = Color(0xFFF3EFE8)
internal val Ash = Color(0xFF716E73)
internal val Tangerine = Color(0xFFC64410)
internal val Mist = Color(0xFFCBC9D2)
internal val Rim = Cream.copy(alpha = .16f)
internal fun Modifier.glass() = background(Color(0xA0101321), CircleShape).border(1.dp, Rim, CircleShape)

@Composable
internal fun Label(text: String, size: Int = 14, ink: Color = Cream, weight: FontWeight = FontWeight.Normal,
                   modifier: Modifier = Modifier, lines: Int = 1) {
    BasicText(text, modifier, maxLines = lines, overflow = TextOverflow.Ellipsis,
        style = TextStyle(color = ink, fontSize = size.sp, fontWeight = weight))
}

@Composable
internal fun Tool(icon: CitrusIcon, size: Int = 24, light: Boolean = false, description: String = icon.label,
                  action: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).semantics { contentDescription = description }
        .clickable(role = Role.Button, onClick = action), contentAlignment = Alignment.Center) {
        Glyph(icon, size, if (light) Night else Cream, if (light) Tangerine else Orange)
    }
}

// Only commit a seek on release. A parent scroll or a source change can cancel the gesture.
@Composable
internal fun Track(name: String, fraction: Float, modifier: Modifier, buffered: Float = 0f,
                   light: Boolean = false, ticks: Boolean = false, enabled: Boolean = true,
                   onPreview: (Float?) -> Unit = {}, onCommit: (Float) -> Unit) {
    val preview by rememberUpdatedState(onPreview)
    val commit by rememberUpdatedState(onCommit)
    var dragValue by remember { mutableStateOf<Float?>(null) }
    val progress = dragValue ?: fraction.coerceIn(0f, 1f)
    val input = if (!enabled) Modifier else Modifier.pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown()
            fun move(x: Float) {
                dragValue = (x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                preview(dragValue)
            }
            down.consume()
            try {
                move(down.position.x)
                if (drag(down.id) { move(it.position.x); it.consume() }) dragValue?.let(commit)
            } finally {
                dragValue = null
                preview(null)
            }
        }
    }
    Canvas(modifier.height(if (ticks) 40.dp else 32.dp).semantics {
        contentDescription = name
        progressBarRangeInfo = ProgressBarRangeInfo(progress, 0f..1f)
        if (enabled) setProgress { commit(it.coerceIn(0f, 1f)); true }
    }.then(input)) {
        val ink = if (light) Night else Cream
        val y = if (ticks) center.y - 4.dp.toPx() else center.y
        val x = progress * size.width
        val start = Offset(0f, y)
        val stroke = 3.5.dp.toPx()
        drawLine(ink.copy(alpha = if (light) .12f else .25f), start, Offset(size.width, y), stroke, StrokeCap.Round)
        if (buffered > 0f) drawLine(ink.copy(alpha = .48f), start, Offset(size.width * buffered.coerceAtMost(1f), y), stroke, StrokeCap.Round)
        if (x > 0) drawLine(Brush.horizontalGradient(listOf(Color(0xFFFF592D), Color(0xFFFFB060)), endX = x),
            start, Offset(x, y), stroke, StrokeCap.Round)
        if (ticks) {
            val n = (size.width / 60.dp.toPx()).toInt().coerceAtLeast(1) * 5
            for (i in 0..n) {
                val top = Offset(size.width * i / n, y + 9.dp.toPx())
                drawLine(if (top.x <= x) Orange else Cream.copy(alpha = .44f), top,
                    top.copy(y = top.y + (if (i % 5 == 0) 5 else 2).dp.toPx()), 1.3.dp.toPx(), StrokeCap.Round)
            }
        }
        if (enabled) translate(x, y) {
            scale(stroke / 4, pivot = Offset.Zero) {
                drawCircle(Color(0x32FF762C), 11f, Offset.Zero)
                drawCircle(Color(0xFFFF742F), 7.5f, Offset.Zero)
                drawCircle(Cream, 4.5f, Offset.Zero)
                translate(0f, -7.5f) { scale(.68f, pivot = Offset.Zero) { drawPath(Leaf, Orange) } }
            }
        }
    }
}
