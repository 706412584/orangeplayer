package com.orange.player.compose

import com.orange.downloader.VideoDownloadManager
import com.orange.downloader.model.VideoTaskItem
import com.orange.downloader.model.VideoTaskState.*
import com.orange.playerlibrary.download.SimpleDownloadManager
import java.io.File
import java.net.URI

internal data class DownloadSource(val url: String, val title: String, val headers: Map<String, String>?)

/** Use the original source, not a playback proxy or the local copy substituted by setUp. */
internal fun downloadSources(current: DownloadSource, episodes: List<DownloadSource>): List<DownloadSource> =
    (listOf(current) + episodes).distinctBy { it.url }.filter {
        val uri = runCatching { URI(it.url) }.getOrNull()
        uri != null && uri.scheme?.lowercase() in setOf("http", "https") && !uri.host.isNullOrBlank()
    }

internal enum class DownloadPhase(val label: String) {
    Resolving("解析地址"), Waiting("等待下载"), Running("下载中"), Merging("合并中"),
    Paused("已暂停"), Failed("下载失败"), NoSpace("空间不足"), Done("已完成");

    val canPause get() = this == Running || this == Waiting
    val canResume get() = this == Paused || this == Failed || this == NoSpace
    val canDelete get() = this != Resolving && this != Merging
}

internal fun downloadPhase(state: Int, percent: Float) = when (state) {
    SUCCESS -> DownloadPhase.Done
    ERROR -> DownloadPhase.Failed
    ENOSPC -> DownloadPhase.NoSpace
    PENDING -> DownloadPhase.Waiting
    PREPARE -> if (percent >= 99.9f) DownloadPhase.Merging else DownloadPhase.Waiting
    START, DOWNLOADING, PROXYREADY -> DownloadPhase.Running
    else -> DownloadPhase.Paused
}

// Do not hold mutable VideoTaskItem objects in Compose state: progress is updated in place.
internal data class DownloadRow(
    val url: String, val title: String, val phase: DownloadPhase, val progress: Float = 0f,
    val bytes: Long = 0, val total: Long = 0, val speed: Long = 0, val error: Int = 0,
)

internal fun SimpleDownloadManager.taskRows(manager: VideoDownloadManager): List<DownloadRow> {
    val resolving = preparingDownloads
    val rows = manager.currentDownloadItems.sortedByDescending { it.downloadCreateTime }.map { task ->
        val percent = task.percent.takeIf { it.isFinite() }?.coerceIn(0f, 100f) ?: 0f
        val phase = downloadPhase(task.taskState, percent)
        DownloadRow(task.url, task.title.orEmpty().ifBlank { "未命名视频" }, phase,
            if (phase == DownloadPhase.Done) 1f else percent / 100f,
            task.downloadSize, task.totalSize, task.speed.toLong(), task.errorCode)
    }
    val known = rows.mapTo(hashSetOf()) { it.url }
    return resolving.filterKeys { getTaskUrl(it) !in known }.map { (url, title) ->
        DownloadRow(url, title, DownloadPhase.Resolving)
    } + rows.sortedBy { it.phase == DownloadPhase.Done }
}

/** An HLS playlist is not the merged video. Fall back to the MP4 in its task directory. */
internal fun playableFile(path: String?, directory: String?): File? {
    fun File.valid() = isFile && length() > 0L
    val file = path?.let(::File)
    if (file != null && file.valid() && !file.extension.equals("m3u8", ignoreCase = true)) return file
    if (directory.isNullOrBlank()) return null
    return File(directory).listFiles()?.firstOrNull { it.extension.equals("mp4", true) && it.valid() }
}

internal fun VideoTaskItem.localFile(): File? = if (isSuccessState) playableFile(filePath, saveDir) else null
