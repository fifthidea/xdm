package com.olaph.xdm.core

import com.olaph.xdm.data.DownloadEntity
import com.olaph.xdm.data.DownloadStatus
import com.olaph.xdm.engine.FileCategory

enum class DownloadSort(val label: String) {
    NEWEST("Newest first"),
    OLDEST("Oldest first"),
    NAME_AZ("Name A–Z"),
    SIZE_DESC("Largest first"),
    ACTIVE_FIRST("Active first");

    companion object {
        fun fromName(name: String?): DownloadSort =
            entries.firstOrNull { it.name == name } ?: NEWEST
    }
}

enum class CategoryFilter(val label: String, val category: FileCategory?) {
    ALL("All types", null),
    VIDEO("Video", FileCategory.VIDEO),
    AUDIO("Audio", FileCategory.AUDIO),
    IMAGES("Images", FileCategory.IMAGES),
    DOCUMENTS("Docs", FileCategory.DOCUMENTS),
    ARCHIVES("Archives", FileCategory.ARCHIVES),
    APPS("Apps", FileCategory.APPS),
    OTHER("Other", FileCategory.OTHER),
}

data class DownloadStats(
    val totalCount: Int = 0,
    val runningCount: Int = 0,
    val queuedCount: Int = 0,
    val pausedCount: Int = 0,
    val completedCount: Int = 0,
    val failedCount: Int = 0,
    val totalCompletedBytes: Long = 0L,
    val activeSpeedBytesPerSec: Long = 0L,
)

/**
 * Pure filtering, searching, sorting, summary statistics and link export helpers for the Downloads list.
 */
object DownloadListQuery {
    fun matchesSearch(d: DownloadEntity, query: String): Boolean {
        val q = query.trim()
        if (q.isEmpty()) return true
        return d.fileName.contains(q, ignoreCase = true) ||
            d.url.contains(q, ignoreCase = true) ||
            (d.mimeType?.contains(q, ignoreCase = true) == true) ||
            (d.savedPath?.contains(q, ignoreCase = true) == true)
    }

    fun matchesCategory(d: DownloadEntity, filter: CategoryFilter): Boolean {
        val want = filter.category ?: return true
        return FileCategory.of(d.fileName, d.mimeType) == want
    }

    fun <T> filterAndSort(
        items: List<T>,
        entityOf: (T) -> DownloadEntity,
        statusMatches: (DownloadStatus) -> Boolean,
        searchQuery: String,
        category: CategoryFilter,
        sort: DownloadSort,
    ): List<T> {
        val q = searchQuery.trim()
        val filtered = items.filter { item ->
            val d = entityOf(item)
            statusMatches(d.status) &&
                (q.isEmpty() || matchesSearch(d, q)) &&
                matchesCategory(d, category)
        }
        return when (sort) {
            DownloadSort.NEWEST -> filtered.sortedByDescending { entityOf(it).id }
            DownloadSort.OLDEST -> filtered.sortedBy { entityOf(it).id }
            DownloadSort.NAME_AZ -> filtered.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { entityOf(it).fileName })
            DownloadSort.SIZE_DESC -> filtered.sortedWith(
                compareByDescending<T> { entityOf(it).totalBytes.coerceAtLeast(entityOf(it).downloadedBytes) }
                    .thenByDescending { entityOf(it).id },
            )
            DownloadSort.ACTIVE_FIRST -> filtered.sortedWith(
                compareBy<T> { statusPriority(entityOf(it).status) }
                    .thenByDescending { entityOf(it).id },
            )
        }
    }

    private fun statusPriority(status: DownloadStatus): Int = when (status) {
        DownloadStatus.RUNNING -> 0
        DownloadStatus.QUEUED -> 1
        DownloadStatus.PAUSED -> 2
        DownloadStatus.FAILED -> 3
        DownloadStatus.COMPLETED -> 4
        DownloadStatus.CANCELLED -> 5
    }

    fun computeStats(
        entities: List<DownloadEntity>,
        speedOf: (Long) -> Long = { 0L },
    ): DownloadStats {
        var running = 0
        var queued = 0
        var paused = 0
        var completed = 0
        var failed = 0
        var completedBytes = 0L
        var speed = 0L
        for (d in entities) {
            when (d.status) {
                DownloadStatus.RUNNING -> {
                    running++
                    speed += speedOf(d.id).coerceAtLeast(0L)
                }
                DownloadStatus.QUEUED -> queued++
                DownloadStatus.PAUSED -> paused++
                DownloadStatus.COMPLETED -> {
                    completed++
                    if (d.totalBytes > 0) completedBytes += d.totalBytes
                }
                DownloadStatus.FAILED, DownloadStatus.CANCELLED -> failed++
            }
        }
        return DownloadStats(
            totalCount = entities.size,
            runningCount = running,
            queuedCount = queued,
            pausedCount = paused,
            completedCount = completed,
            failedCount = failed,
            totalCompletedBytes = completedBytes,
            activeSpeedBytesPerSec = speed,
        )
    }

    /** Formats URLs as newline-separated text for clipboard/share export. */
    fun exportLinks(entities: List<DownloadEntity>): String =
        entities.map { it.url.trim() }.filter { it.isNotEmpty() }.distinct().joinToString("\n")
}
