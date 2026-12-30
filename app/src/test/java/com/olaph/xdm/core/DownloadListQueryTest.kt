package com.olaph.xdm.core

import com.olaph.xdm.data.DownloadEntity
import com.olaph.xdm.data.DownloadStatus
import org.junit.Assert.assertEquals
import org.junit.Test

class DownloadListQueryTest {
    private val sample = listOf(
        DownloadEntity(id = 1, url = "https://a.test/movie.mp4", fileName = "beta_movie.mp4", mimeType = "video/mp4", totalBytes = 500, status = DownloadStatus.COMPLETED),
        DownloadEntity(id = 2, url = "https://b.test/song.mp3", fileName = "alpha_song.mp3", mimeType = "audio/mpeg", totalBytes = 100, status = DownloadStatus.RUNNING),
        DownloadEntity(id = 3, url = "https://c.test/app.apk", fileName = "gamma.apk", mimeType = "application/vnd.android.package-archive", totalBytes = 900, status = DownloadStatus.FAILED),
        DownloadEntity(id = 4, url = "https://d.test/pack.zip", fileName = "delta.zip", mimeType = "application/zip", totalBytes = 300, status = DownloadStatus.PAUSED),
    )

    @Test fun searchesFiltersByCategoryAndSortsCleanly() {
        val byName = DownloadListQuery.filterAndSort(sample, { it }, { true }, "", CategoryFilter.ALL, DownloadSort.NAME_AZ)
        assertEquals(listOf(2L, 1L, 4L, 3L), byName.map { it.id })

        val bySize = DownloadListQuery.filterAndSort(sample, { it }, { true }, "", CategoryFilter.ALL, DownloadSort.SIZE_DESC)
        assertEquals(listOf(3L, 1L, 4L, 2L), bySize.map { it.id })

        val activeFirst = DownloadListQuery.filterAndSort(sample, { it }, { true }, "", CategoryFilter.ALL, DownloadSort.ACTIVE_FIRST)
        assertEquals(listOf(2L, 4L, 3L, 1L), activeFirst.map { it.id })

        val videos = DownloadListQuery.filterAndSort(sample, { it }, { true }, "", CategoryFilter.VIDEO, DownloadSort.NEWEST)
        assertEquals(listOf(1L), videos.map { it.id })

        val searched = DownloadListQuery.filterAndSort(sample, { it }, { true }, "b.test", CategoryFilter.ALL, DownloadSort.NEWEST)
        assertEquals(listOf(2L), searched.map { it.id })
    }

    @Test fun computesStatsAndExportsDistinctLinks() {
        val stats = DownloadListQuery.computeStats(sample) { id -> if (id == 2L) 4096L else 0L }
        assertEquals(4, stats.totalCount)
        assertEquals(1, stats.runningCount)
        assertEquals(1, stats.pausedCount)
        assertEquals(1, stats.completedCount)
        assertEquals(1, stats.failedCount)
        assertEquals(500L, stats.totalCompletedBytes)
        assertEquals(4096L, stats.activeSpeedBytesPerSec)

        val dupList = sample + sample[0]
        assertEquals(4, DownloadListQuery.exportLinks(dupList).lines().size)
    }
}
