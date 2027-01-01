package com.orange.player.compose

import com.orange.downloader.model.VideoTaskState.*
import com.orange.player.compose.DownloadPhase.*
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DownloadTasksTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun currentSourceWinsAndHeadersStayWithTheirOwnEpisode() {
        val first = DownloadSource("https://one.example/a.m3u8?q=1", "当前", mapOf("Referer" to "one"))
        val other = first.copy(url = "https://two.example/b.mp4", headers = mapOf("Referer" to "two"))
        val list = downloadSources(first, listOf(other, first.copy(headers = null), other))
        assertEquals(listOf(first, other), list)
    }

    @Test fun excludeLocalFilesAndMalformedSourcesWithoutHidingOtherEpisodes() {
        val local = DownloadSource("file:///a.mp4", "本地", null)
        val remote = local.copy(url = "http://127.0.0.1:18371/demo.mp4")
        val others = listOf("", "content://provider/42", "http:///invalid", "rtsp://example/a", "/sdcard/a.mp4")
        assertEquals(listOf(remote), downloadSources(local, others.map { local.copy(url = it) } + remote))
    }

    @Test fun mergingIsNeitherPlayableNorPausableEvenAtOneHundredPercent() {
        assertEquals(Waiting, downloadPhase(PREPARE, 0f))
        assertEquals(Merging, downloadPhase(PREPARE, 99.9f))
        assertFalse(downloadPhase(PREPARE, 100f).canPause)
        assertFalse(Merging.canDelete)
        assertEquals(Failed, downloadPhase(ERROR, 100f))
        assertEquals(Done, downloadPhase(SUCCESS, 0f))
    }

    @Test fun batchActionsOnlyIncludeEligibleTasks() {
        for (state in listOf(PENDING, PREPARE, START, DOWNLOADING, PROXYREADY)) {
            assertTrue(downloadPhase(state, 24f).canPause)
            assertFalse(downloadPhase(state, 24f).canResume)
        }
        for (state in listOf(PAUSE, ERROR, ENOSPC)) {
            assertTrue(downloadPhase(state, 24f).canResume)
            assertFalse(downloadPhase(state, 24f).canPause)
        }
        assertFalse(Done.canResume || Done.canPause || Resolving.canDelete)
    }

    @Test fun localPlaybackIgnoresEmptyFilesAndHlsManifests() {
        val manifest = folder.newFile("part_local.m3u8").apply { writeText("#EXTM3U") }
        val mp4 = folder.newFile("已合并.MP4")
        assertNull(playableFile(manifest.path, folder.root.path))
        assertNull(playableFile(mp4.path, null))
        mp4.writeBytes(byteArrayOf(1))
        assertEquals(mp4, playableFile(manifest.path, folder.root.path))
        assertEquals(mp4, playableFile(null, folder.root.path))
        assertEquals(mp4, playableFile(mp4.path, null))
    }
}
