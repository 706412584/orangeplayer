package com.orange.player.compose

import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.font.FontWeight.Companion.Bold
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.orange.downloader.VideoDownloadManager
import com.orange.player.compose.CitrusIcon.*
import com.orange.player.compose.DownloadPhase.*
import com.orange.playerlibrary.download.SimpleDownloadManager
import com.orange.playerlibrary.download.SimpleDownloadManager.formatFileSize
import com.orange.playerlibrary.download.VideoDownloaderWrapper
import kotlinx.coroutines.*

@Composable
internal fun DownloadPanel(p: CitrusPlayer, manage: Boolean) = with(p) {
    val downloads = remember { SimpleDownloadManager.getInstance(video.context) }
    val manager = remember { VideoDownloadManager.getInstance() }
    val scope = rememberCoroutineScope()
    var rows by remember { mutableStateOf<List<DownloadRow>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var revision by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(emptyList<DownloadRow>()) }

    // Observe only while the panel is mounted. Never replace the host's global listener.
    LaunchedEffect(revision) {
        failed = false
        try {
            if (manager.downloadConfig() == null) VideoDownloaderWrapper.getInstance(video.context).init()
            checkNotNull(manager.downloadConfig())
            while (isActive) {
                val next = withContext(Dispatchers.IO) { downloads.taskRows(manager) }
                rows = next
                delay(if (next.any { it.phase.canPause || !it.phase.canDelete }) 400L else 1500L)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            android.util.Log.e("OrangePlayer", "Could not read download tasks", e)
            failed = true
        }
    }
    if (failed) {
        Label("无法读取下载任务", ink = muted, modifier = Modifier.padding(18.dp))
        ActionButton("重试") { revision++ }
        return@with
    }
    val tasks = rows
    if (tasks == null) {
        Label("正在读取下载任务…", ink = muted, modifier = Modifier.padding(18.dp))
        return@with
    }

    fun perform(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                android.util.Log.e("OrangePlayer", "Download action failed", e)
                message("下载操作失败，请重试")
            } finally {
                busy = false
                revision++
            }
        }
    }

    if (!manage) {
        DownloadPicker(p, downloads, tasks, busy) { selection ->
            if (!prefs.isDownloadEnabled) return@DownloadPicker message("下载功能已被禁用")
            perform {
                val added = withContext(Dispatchers.IO) {
                    val existing = downloads.taskRows(manager).mapTo(hashSetOf()) { it.url }
                    selection.count { item ->
                        val url = downloads.getTaskUrl(item.url)
                        if (item.url in existing || url in existing || downloads.isDownloading(url) ||
                            downloads.getLocalVideoPath(url) != null) return@count false
                        downloads.startDownload(item.url, item.title, item.headers)
                        true
                    }
                }
                if (added == 0) message("所选视频已下载或已有任务")
                if (page == Page.Download) showDownloadManager()
            }
        }
        return@with
    }

    fun change(items: List<DownloadRow>, pause: Boolean) {
        if (!pause && !prefs.isDownloadEnabled) return message("下载功能已被禁用")
        perform {
            withContext(Dispatchers.IO) {
                for (row in items) {
                    if (pause) manager.pauseDownloadTask(row.url) else manager.resumeDownload(row.url)
                }
            }
        }
    }
    fun play(row: DownloadRow) = perform {
        val (file, merging) = withContext(Dispatchers.IO) {
            val task = manager.getDownloadTaskItem(row.url)
            val local = task?.localFile()
            local to (local == null && task != null && manager.ensureMergedForCompletedTask(task))
        }
        when {
            merging -> message("正在合并视频，请稍候")
            file == null -> message("文件已被移动或删除，请移除任务后重新下载")
            page == Page.Downloads -> {
                closePanels()
                video.release()
                controller.setVideoTitle(row.title)
                video.setUrl(Uri.fromFile(file).toString())
                video.startPlayLogic()
            }
        }
    }
    val active = tasks.filter { it.phase.canPause }
    val paused = tasks.filter { it.phase.canResume }
    val done = tasks.count { it.phase == Done }
    val summary = buildList {
        add("进行中 ${tasks.size - done - paused.size}")
        if (paused.isNotEmpty()) add("待继续 ${paused.size}")
        add("已完成 $done")
    }.joinToString("   ·   ")
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp, 0.dp, 16.dp, 20.dp)) {
        item {
            DownloadBanner("共 ${tasks.size} 个任务", summary, null)
            if (tasks.isEmpty()) {
                Column(Modifier.fillMaxWidth().padding(vertical = 36.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Glyph(Folder, 42, ink, accent)
                    Label("暂无下载任务", 17, ink, Bold, Modifier.padding(top = 12.dp))
                    Label("从播放页选择视频或剧集下载", 13, muted, modifier = Modifier.padding(top = 6.dp))
                }
            } else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                BatchButton("全部继续", paused.isNotEmpty() && !busy) { change(paused, false) }
                BatchButton("全部暂停", active.isNotEmpty() && !busy) { change(active, true) }
                BatchButton("清空任务", tasks.all { it.phase.canDelete } && !busy) { deleting = tasks }
            }
        }
        items(tasks, key = { it.url }) { row ->
            TaskCard(row, onRemove = { deleting = listOf(row) }) {
                if (row.phase == Done) play(row) else change(listOf(row), row.phase.canPause)
            }
        }
    }
    if (deleting.isNotEmpty()) {
        val targets = deleting
        Dialog(onDismissRequest = { deleting = emptyList() }) {
            Column(Modifier.background(if (fullscreen) Night else Paper, RoundedCornerShape(24.dp))
                .verticalScroll(rememberScrollState()).padding(22.dp)) {
                Label(if (targets.size == 1) "删除下载任务？" else "清空 ${targets.size} 个任务？", 20, ink, Bold)
                val name = if (targets.size == 1) "「${targets.first().title}」" else "这些任务"
                Label("$name 的本地视频和未完成的文件也会删除，无法恢复。", 14, muted,
                    modifier = Modifier.padding(vertical = 14.dp), lines = 4)
                ActionButton("确认删除") {
                    deleting = emptyList()
                    perform {
                        withContext(Dispatchers.IO) {
                            // Only remove the confirmed URLs. A new task may have arrived since the prompt.
                            val remove = targets.mapTo(hashSetOf()) { it.url }
                            for (task in downloads.taskRows(manager)) {
                                if (task.url in remove && task.phase.canDelete) manager.deleteVideoTask(task.url, true)
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().clickable { deleting = emptyList() }.height(44.dp), Alignment.Center) {
                    Label("取消", 15, ink, Bold)
                }
            }
        }
    }
}

@Composable
private fun DownloadPicker(p: CitrusPlayer, downloads: SimpleDownloadManager, tasks: List<DownloadRow>,
                           busy: Boolean, start: (List<DownloadSource>) -> Unit) = with(p) {
    val sources = remember(source, title, episodes) {
        val list = controller.videoList.orEmpty()
        val playlist = episodes.map { episode ->
            @Suppress("UNCHECKED_CAST")
            val headers = list.getOrNull(episode.index)?.get("headers") as? Map<String, String>
            DownloadSource(episode.url, episode.title, headers?.toMap())
        }
        downloadSources(DownloadSource(source, title, video.videoHeaders?.toMap()), playlist)
    }
    val byUrl = tasks.associateBy { it.url }
    fun phase(url: String) = (byUrl[url] ?: byUrl[downloads.getTaskUrl(url)])?.phase
    val available = sources.filter { phase(it.url) == null }
    var selected by remember(sources) { mutableStateOf(setOf(source)) }
    val picked = available.filter { it.url in selected }
    val all = picked.size == available.size
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        LazyColumn(Modifier.weight(1f)) {
            item {
                val done = tasks.count { it.phase == Done }
                DownloadBanner("下载管理", "${tasks.size} 个任务   ·   已完成 $done", ::showDownloadManager)
                Row(Modifier.fillMaxWidth().height(54.dp), verticalAlignment = Alignment.CenterVertically) {
                    Label(if (sources.size > 1) "选集下载" else "当前视频", 17, ink, Bold, Modifier.weight(1f))
                    if (available.isNotEmpty()) BatchButton(if (all) "取消全选" else "全选", true) {
                        selected = if (all) emptySet() else available.mapTo(hashSetOf()) { it.url }
                    }
                }
            }
            if (sources.isEmpty()) item { Label("当前没有可下载的网络视频", ink = muted) }
            items(sources, key = { it.url }) { item ->
                val status = phase(item.url)
                val checked = status == null && item.url in selected
                val current = item.url == source
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).clip(RoundedCornerShape(16.dp))
                    .background(if (checked) accent.copy(.1f) else Color.Transparent)
                    .semantics { this.selected = checked }
                    .clickable(enabled = status == null && !busy) {
                        selected = if (checked) selected - item.url else selected + item.url
                    }.padding(horizontal = 12.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(36.dp).background(if (checked) Orange else if (fullscreen) Rim else Sand, CircleShape),
                        contentAlignment = Alignment.Center) {
                        Glyph(if (checked || status == Done) Tick else Download, 20, if (checked) Night else ink, if (checked) Night else accent)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Label(item.title, 15, ink, Bold)
                        Label(if (current) "当前播放源" else Uri.parse(item.url).host.orEmpty(), 12, if (current) accent else muted)
                    }
                    if (status != null) Label(status.label, 12, muted)
                }
            }
        }
        val text = when {
            busy -> "正在添加任务…"
            available.isEmpty() -> "查看下载管理"
            picked.isEmpty() -> "请选择视频"
            picked.size == 1 && picked.first().url == source -> "下载当前视频"
            else -> "下载所选  ·  ${picked.size} 集"
        }
        ActionButton(text, enabled = !busy && (available.isEmpty() || picked.isNotEmpty())) {
            if (available.isEmpty()) showDownloadManager() else start(picked)
        }
    }
}

@Composable
private fun DownloadBanner(title: String, detail: String, action: (() -> Unit)?) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
        .background(Brush.linearGradient(listOf(Night, Color(0xFF422C39))))
        .then(if (action == null) Modifier else Modifier.clickable(onClick = action))
        .padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(Orange.copy(.16f), CircleShape), contentAlignment = Alignment.Center) {
            Glyph(Download, 26, Cream, Orange)
        }
        Column(Modifier.weight(1f).padding(horizontal = 13.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Label(title, 18, Cream, Bold)
            Label(detail, 13, Mist)
        }
        if (action != null) Glyph(Chevron, 20)
    }
}

@Composable
private fun CitrusPlayer.BatchButton(text: String, enabled: Boolean, action: () -> Unit) {
    Label(text, 14, if (enabled) accent else muted.copy(.65f), Bold,
        Modifier.clickable(enabled = enabled, role = Role.Button, onClick = action).padding(8.dp, 15.dp))
}

@Composable
private fun CitrusPlayer.TaskCard(row: DownloadRow, onRemove: () -> Unit, onAction: () -> Unit) {
    val phase = row.phase
    val detail = buildList {
        add(phase.label)
        if (phase == Failed && row.error != 0) add("错误 ${row.error}")
        if (phase == Running || phase == Paused) add("${(row.progress * 100).toInt()}%")
        if (row.bytes > 0 || row.total > 0) add(formatFileSize(if (phase == Done) maxOf(row.bytes, row.total) else row.bytes))
        if (phase == Running && row.speed > 0) add("${formatFileSize(row.speed)}/s")
    }.joinToString("  ·  ")
    Row(Modifier.fillMaxWidth().padding(bottom = 10.dp).clip(RoundedCornerShape(18.dp))
        .background(if (fullscreen) Rim else Sand).padding(start = 14.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).clickable(enabled = phase.canDelete, onClick = onAction).padding(vertical = 5.dp)) {
            Label(row.title, 16, ink, Bold)
            Label(detail, 12, if (phase == Failed || phase == NoSpace) accent else muted,
                modifier = Modifier.padding(top = 5.dp), lines = 2)
            if (phase != Done) Box(Modifier.fillMaxWidth().padding(top = 9.dp).height(4.dp).clip(CircleShape)
                .background(ink.copy(.13f)).semantics { progressBarRangeInfo = ProgressBarRangeInfo(row.progress, 0f..1f) }) {
                Box(Modifier.fillMaxWidth(row.progress).fillMaxHeight().background(Orange))
            }
        }
        if (phase.canDelete) {
            val icon = when {
                phase == Done || phase == Paused -> Play
                phase.canPause -> Pause
                else -> Retry
            }
            Tool(icon, 21, !fullscreen, if (phase == Paused) "继续下载" else icon.label, onAction)
            Tool(Trash, 21, !fullscreen, "删除 ${row.title}", onRemove)
        } else Glyph(SaveFile, 22, ink, accent)
    }
}
