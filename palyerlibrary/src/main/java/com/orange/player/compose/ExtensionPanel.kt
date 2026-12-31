package com.orange.player.compose

import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.orange.player.compose.CitrusIcon.*
import com.orange.playerlibrary.tool.NativeLibManager as Libs
import kotlinx.coroutines.delay

private val engines = setOf(Libs.BUNDLE_IJK, Libs.BUNDLE_ALI, Libs.BUNDLE_MPV)
private class Extension(val info: Libs.BundleInfo) {
    val source = Libs.installSource(info.id)
    val progress = Libs.getDownloadState(info.id)
}

private fun snapshot() = Libs.getBundles().filter { Libs.isSupported(it.id) }.map { Extension(it) }

// A download outlives the panel. Retain only its outcome, never the Activity or its player.
private val failures = mutableStateMapOf<String, String>()
private val restart = mutableStateMapOf<String, Boolean>()
private class InstallResult(private val id: String) : Libs.InstallCallback {
    private val main = Handler(Looper.getMainLooper())
    override fun onProgress(percent: Int, downloaded: Long, total: Long, stage: String) = Unit
    override fun onSuccess(loaded: Boolean) { main.post { restart[id] = !loaded } }
    override fun onError(error: String) { main.post { failures[id] = error } }
}

@Composable
internal fun ExtensionPanel(p: CitrusPlayer, bannerOnly: Boolean = false) = with(p) {
    var extensions by remember { mutableStateOf(snapshot()) }
    val active = extensions.count { it.progress != null }
    // Read the SDK snapshot instead of replacing the callback of a pending engine switch.
    LaunchedEffect(active) {
        while (extensions.any { it.progress != null }) {
            delay(200)
            extensions = snapshot()
        }
    }
    val installed = extensions.count { it.source != Libs.InstallSource.NONE }
    val summary = "已安装 $installed / ${extensions.size}"
    val abi = Libs.currentAbi()
    Row(Modifier.fillMaxWidth().height(if (bannerOnly) 76.dp else 112.dp).clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(Night, Color(0xFF302335))))
        .then(if (bannerOnly) Modifier.clickable { open(Page.Extensions) } else Modifier).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (bannerOnly) {
                Label("扩展包管理", 17, Cream, Bold)
                Label(if (active > 0) "$summary  ·  $active 项下载中" else summary, 13, Mist)
            } else {
                Label("可用扩展  /  ${abi ?: "架构不支持"}", 12, Mist)
                Label(summary, 23, Cream, Bold)
                Label(if (active > 0) "$active 项下载中" else "按需下载，支持断点续传", 13, Mist)
            }
        }
        PackageArt(if (bannerOnly) 88 else 116)
        if (bannerOnly) Glyph(Chevron, 18)
    }
    if (bannerOnly) return@with
    var confirm by remember { mutableStateOf<Libs.BundleInfo?>(null) }
    for ((engine, group) in extensions.groupBy { it.info.id in engines }) {
        Section(if (engine) "播放内核" else "功能扩展")
        for (ext in group) {
            val info = ext.info
            val id = info.id
            val progress = ext.progress
            val installedHere = ext.source == Libs.InstallSource.DOWNLOADED
            val error = failures[id]
            val status = when {
                progress != null -> "${progress.stage}  ·  ${Libs.formatSize(progress.downloaded)} / ${Libs.formatSize(progress.total)}"
                ext.source == Libs.InstallSource.BUNDLED -> "随应用内置"
                installedHere -> (if (restart[id] == true) "重启后生效" else "已安装") + "  ·  ${Libs.formatSize(info.rawSize())}"
                abi == null -> "当前架构不支持"
                error != null -> "下载失败：$error"
                else -> "下载 ${Libs.formatSize(info.size())}  ·  占用 ${Libs.formatSize(info.rawSize())}"
            }
            Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                Glyph(when (id) {
                    Libs.BUNDLE_ASR -> Voice
                    Libs.BUNDLE_OCR -> Scan
                    Libs.BUNDLE_TRANSLATE -> Translate
                    Libs.BUNDLE_TORRENT -> Link
                    Libs.BUNDLE_FFMPEG -> SaveFile
                    else -> Core
                }, 24, ink, accent)
                Column(Modifier.weight(1f).padding(horizontal = 10.dp)) {
                    Label(info.displayName, 15, ink, Bold)
                    Label(status, 12, if (error != null) accent else muted, lines = 2)
                }
                when {
                    progress != null -> Label("${progress.percent}%", 14, accent, Bold)
                    ext.source == Libs.InstallSource.BUNDLED -> Label("内置", ink = muted)
                    installedHere -> Label("删除", 13, muted, modifier = Modifier.clickable { confirm = info }.padding(16.dp, 12.dp))
                    abi != null -> Label(if (error != null) "重试" else "下载", 13, Night, Bold,
                        Modifier.clip(CircleShape).background(Orange).clickable {
                            if (!Libs.isDownloading(id) && !Libs.isInstalled(id)) {
                                failures.remove(id)
                                Libs.download(video.context.applicationContext, id, InstallResult(id))
                            }
                            extensions = snapshot()
                        }.padding(16.dp, 11.dp))
                }
            }
            if (progress != null) Box(Modifier.fillMaxWidth().height(4.dp).background(ink.copy(.1f))) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(progress.percent / 100f).background(Orange))
            }
        }
    }
    confirm?.let { info ->
        Dialog(onDismissRequest = { confirm = null }) {
            Column(Modifier.background(Paper, RoundedCornerShape(24.dp)).padding(22.dp)) {
                Label("删除${info.displayName}？", 18, Night, Bold)
                Label("重启应用后将不可用，需要时可重新下载。", 14, Ash, modifier = Modifier.padding(vertical = 12.dp), lines = 2)
                ActionButton("确认删除") {
                    if (Libs.canRemove(info.id) && !Libs.isDownloading(info.id)) {
                        Libs.remove(video.context, info.id)
                        message(if (Libs.isInstalled(info.id)) "删除失败" else "已删除，重启应用后生效")
                        extensions = snapshot()
                    }
                    confirm = null
                }
                Label("取消", ink = Night, modifier = Modifier.align(Alignment.CenterHorizontally).clickable { confirm = null }.padding(12.dp))
            }
        }
    }
}

@Composable
private fun PackageArt(width: Int) {
    Canvas(Modifier.width(width.dp).aspectRatio(1.32f)) {
        scale(size.width / 132f, pivot = Offset.Zero) {
            drawCircle(Brush.radialGradient(listOf(Color(0x4AFF8D56), Color.Transparent), Offset(68f, 50f), 58f),
                58f, Offset(68f, 50f))
            val tile = Path().apply {
                moveTo(30f, 2f); quadraticTo(26f, 0f, 30f, -2f)
                lineTo(61f, -18f); quadraticTo(66f, -20.5f, 71f, -18f)
                lineTo(102f, -2f); quadraticTo(106f, 0f, 102f, 2f)
                lineTo(71f, 18f); quadraticTo(66f, 20.5f, 61f, 18f); close()
            }
            for ((i, y) in listOf(70f, 52f, 30f).withIndex()) {
                translate(0f, y) {
                    val surface = when (i) {
                        0 -> listOf(Color(0xFF797280), Color(0xFF353445))
                        1 -> listOf(Color(0xFFFFFCF2), Color(0xFFFFBC84))
                        else -> listOf(Color(0xFFFFBE61), Color(0xFFFF5D26))
                    }
                    for (depth in 6 downTo 1) translate(0f, depth.toFloat()) {
                        drawPath(tile, if (i == 2) Color(0xFFDB4619) else if (i == 1) Color(0xFFD9875C) else Night)
                    }
                    drawPath(tile, Brush.linearGradient(surface, Offset(46f, -15f), Offset(85f, 16f)))
                    drawPath(tile, Cream.copy(alpha = .4f), style = Stroke(1f))
                }
            }
            drawPath(Path().apply { moveTo(55f, 26f); lineTo(80f, 30f); lineTo(59f, 37f); close() }, Night)
            translate(78f, 15f) { drawPath(Leaf, Color(0xFFFFC05C)) }
            for ((x, y) in listOf(14f to 44f, 107f to 14f, 116f to 71f)) {
                drawLine(Orange, Offset(x - 3f, y), Offset(x + 3f, y), 1.7f, StrokeCap.Round)
                drawLine(Orange, Offset(x, y - 3f), Offset(x, y + 3f), 1.7f, StrokeCap.Round)
            }
        }
    }
}
