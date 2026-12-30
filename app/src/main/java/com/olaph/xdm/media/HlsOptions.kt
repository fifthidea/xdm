package com.olaph.xdm.media

import com.olaph.xdm.engine.HlsVariant
import com.olaph.xdm.engine.MasterPlaylist
import com.olaph.xdm.engine.MediaPlaylist
import java.util.Locale

/** Byte-size measurement for one probed HLS media playlist (from `#EXT-X-BYTERANGE` or sampled segment lengths). */
data class HlsSizeMeasurement(
    val playlistUrl: String,
    val totalBytes: Long,
    val exact: Boolean = false,
    /** Measured average bitrate in bits/sec; used to display real bitrate and calibrate sibling variants. */
    val measuredBitrateBps: Long = 0,
)

/** Turns parsed HLS playlists into the choices shown to the user. Pure, so it is unit tested. */
object HlsOptions {
    const val LIVE = "Live stream — not supported"
    private const val MIN_CALIBRATION_DECLARED_BPS = 50_000L
    private const val MIN_CALIBRATION_RATIO = 0.15
    private const val MAX_CALIBRATION_RATIO = 10.0

    /** Why this media playlist cannot be downloaded, or null. */
    fun problem(media: MediaPlaylist?): String? = when {
        media == null -> null
        !media.endList -> LIVE
        media.segments.isEmpty() -> "Empty playlist"
        else -> media.unsupportedEncryption()
    }

    /** Subtitle playlists (WebVTT chunks) are not media the user wants. */
    fun isSubtitles(media: MediaPlaylist): Boolean {
        val ext = media.segments.firstOrNull()?.uri?.substringBefore('?')?.substringAfterLast('.', "")?.lowercase()
        return ext == "vtt" || ext == "webvtt" || ext == "srt" || ext == "ttml" || ext == "dfxp"
    }

    /**
     * Up to 3 representative segment indices to probe, middle first (50%, then 20% and 80%).
     * Starting in the middle avoids low-bitrate intros and lets callers bail after 1 request when a CDN refuses HEAD.
     */
    fun sampleIndices(segmentCount: Int): List<Int> = when {
        segmentCount <= 0 -> emptyList()
        segmentCount == 1 -> listOf(0)
        segmentCount == 2 -> listOf(0, 1)
        segmentCount == 3 -> listOf(1, 0, 2)
        else -> listOf(
            segmentCount / 2,
            (segmentCount * 0.20).toInt().coerceIn(0, segmentCount - 1),
            (segmentCount * 0.80).toInt().coerceIn(0, segmentCount - 1),
        ).distinct()
    }

    /** Exact size measurement when every segment in [media] carries `#EXT-X-BYTERANGE`, or null otherwise. */
    fun byteRangeMeasurement(media: MediaPlaylist): HlsSizeMeasurement? {
        val exact = media.exactByteRangeSize()
        if (exact <= 0L) return null
        val bps = if (media.duration > 0) (exact.toDouble() * 8.0 / media.duration).toLong() else 0L
        return HlsSizeMeasurement(
            playlistUrl = media.url,
            totalBytes = exact,
            exact = media.allMapsHaveByteRange(),
            measuredBitrateBps = bps,
        )
    }

    /** Extrapolates total stream size and bitrate from `(segmentIndex, contentLengthBytes)` samples. */
    fun estimateFromSamples(media: MediaPlaylist, samples: List<Pair<Int, Long>>): HlsSizeMeasurement? {
        val valid = samples.filter { (idx, bytes) -> idx in media.segments.indices && bytes > 0L }
        if (valid.isEmpty()) return null
        val sampleBytes = valid.sumOf { it.second }
        val sampleDuration = valid.sumOf { media.segments[it.first].duration }
        val totalDuration = media.duration
        val totalBytes: Long
        val bps: Long
        if (totalDuration > 0 && sampleDuration > 0) {
            totalBytes = (sampleBytes.toDouble() * totalDuration / sampleDuration).toLong()
            bps = (sampleBytes.toDouble() * 8.0 / sampleDuration).toLong()
        } else {
            totalBytes = (sampleBytes.toDouble() * media.segments.size / valid.size).toLong()
            bps = 0L
        }
        if (totalBytes <= 0L) return null
        return HlsSizeMeasurement(media.url, totalBytes, exact = false, measuredBitrateBps = bps)
    }

    /**
     * One option per video variant (best first, variants with audio before "video only" ones at equal
     * quality), then the audio-only renditions. [probed] is the media playlist of one variant: it supplies
     * the duration (for the size estimate), live/encryption status and the container. When [measurement] is
     * available (from `#EXT-X-BYTERANGE` or sampled segment lengths), it overrides inaccurate server-declared
     * `BANDWIDTH` tags and calibrates sibling variants proportionally.
     */
    fun forMaster(
        master: MasterPlaylist,
        probed: MediaPlaylist?,
        measurement: HlsSizeMeasurement? = null,
    ): List<MediaOption> {
        val duration = probed?.duration?.takeIf { it > 0 } ?: -1.0
        val problem = problem(probed)
        val ext = probed?.outputExtension ?: "ts"
        val effective = measurement ?: probed?.let(::byteRangeMeasurement)
        val probedVariant = effective?.let { m -> master.variants.firstOrNull { it.uri == m.playlistUrl } }
        val calibrationRatio = if (
            effective != null &&
            probedVariant != null &&
            effective.measuredBitrateBps > 0 &&
            probedVariant.estimateBandwidth >= MIN_CALIBRATION_DECLARED_BPS
        ) {
            (effective.measuredBitrateBps.toDouble() / probedVariant.estimateBandwidth.toDouble())
                .takeIf { it in MIN_CALIBRATION_RATIO..MAX_CALIBRATION_RATIO }
        } else {
            null
        }
        val out = ArrayList<MediaOption>()

        val order = compareByDescending<HlsVariant> { it.height }
            .thenByDescending { master.hasMuxedAudio(it) }
            .thenByDescending { it.bandwidth }
        val seen = HashSet<String>()
        for (v in master.variants.sortedWith(order)) {
            if (!seen.add(v.uri)) continue
            val audioOnly = master.isAudioOnly(v)
            val videoOnly = !audioOnly && !master.hasMuxedAudio(v)
            val declaredBw = v.estimateBandwidth
            val displayBw: Long
            val size: Long
            val estimated: Boolean
            when {
                effective != null && v.uri == effective.playlistUrl && effective.totalBytes > 0 -> {
                    size = effective.totalBytes
                    estimated = !effective.exact
                    displayBw = effective.measuredBitrateBps.takeIf { it > 0 } ?: declaredBw
                }
                calibrationRatio != null &&
                    probedVariant != null &&
                    declaredBw > 0 &&
                    duration > 0 &&
                    (v.height == probedVariant.height || declaredBw != probedVariant.estimateBandwidth) -> {
                    displayBw = (declaredBw * calibrationRatio).toLong()
                    size = (displayBw * duration / 8).toLong()
                    estimated = true
                }
                duration > 0 && declaredBw > 0 -> {
                    displayBw = declaredBw
                    size = (declaredBw * duration / 8).toLong()
                    estimated = true
                }
                else -> {
                    displayBw = declaredBw
                    size = -1L
                    estimated = false
                }
            }
            out += MediaOption(
                url = v.uri,
                label = if (audioOnly) "Audio" else qualityLabel(v),
                detail = listOfNotNull(
                    bitrate(displayBw),
                    codecName(v.codecs),
                    if (videoOnly) "video only" else null,
                ).joinToString(" · ").ifEmpty { null },
                sizeBytes = size,
                sizeEstimated = estimated,
                durationSec = duration,
                extension = ext,
                hls = true,
                audioOnly = audioOnly,
                videoOnly = videoOnly,
                unsupportedReason = problem,
            )
        }

        val variantUrls = master.variants.map { it.uri }.toSet()
        val audioSeen = HashSet<String>()
        for (r in master.renditions) {
            val uri = r.uri ?: continue
            if (r.type != "AUDIO" || uri in variantUrls || !audioSeen.add(uri)) continue
            out += MediaOption(
                url = uri,
                label = "Audio · " + (r.name ?: r.language ?: r.groupId ?: "track"),
                detail = r.language?.takeIf { it != r.name },
                durationSec = duration,
                extension = "m4a",
                hls = true,
                audioOnly = true,
                unsupportedReason = problem,
            )
        }
        return out
    }

    /** A bare media playlist: a single stream of unknown quality. Null for subtitle playlists. */
    fun forMedia(media: MediaPlaylist, measurement: HlsSizeMeasurement? = null): MediaOption? {
        if (isSubtitles(media)) return null
        val problem = problem(media)
        val duration = media.duration
        val effective = measurement ?: byteRangeMeasurement(media)
        val details = listOfNotNull(
            effective?.measuredBitrateBps?.takeIf { it > 0 }?.let(::bitrate),
            if (duration > 0) duration(duration) else null,
            "${media.segments.size} segments",
            if (media.segments.any { it.key?.isAes128 == true }) "AES-128" else null,
        )
        val size = effective?.totalBytes?.takeIf { it > 0 } ?: -1L
        return MediaOption(
            url = media.url,
            label = "Stream",
            detail = details.joinToString(" · "),
            sizeBytes = size,
            sizeEstimated = size > 0 && effective?.exact != true,
            durationSec = if (duration > 0) duration else -1.0,
            extension = media.outputExtension,
            hls = true,
            audioOnly = media.outputExtension == "aac" || media.outputExtension == "mp3",
            unsupportedReason = problem,
        )
    }

    fun qualityLabel(v: HlsVariant): String {
        val fps = v.frameRate?.takeIf { it >= 49 }?.let { Math.round(it).toInt() }
        return when {
            v.height > 0 -> "${v.height}p" + (fps?.toString() ?: "")
            v.width > 0 -> "${v.width}w"
            v.bandwidth > 0 -> bitrate(v.estimateBandwidth).orEmpty()
            else -> "Stream"
        }
    }

    fun bitrate(bps: Long): String? = when {
        bps <= 0 -> null
        bps >= 1_000_000 -> String.format(Locale.US, "%.1f Mbps", bps / 1_000_000.0)
        else -> "${bps / 1000} kbps"
    }

    /** A readable name for the first video/audio codec in an RFC 6381 list. */
    fun codecName(codecs: String?): String? {
        if (codecs.isNullOrBlank()) return null
        val parts = codecs.lowercase().split(',').map { it.trim() }
        parts.firstOrNull { it.startsWith("avc") }?.let { return "H.264" }
        parts.firstOrNull { it.startsWith("hvc") || it.startsWith("hev") }?.let { return "H.265" }
        parts.firstOrNull { it.startsWith("vp09") || it.startsWith("vp9") }?.let { return "VP9" }
        parts.firstOrNull { it.startsWith("av01") }?.let { return "AV1" }
        parts.firstOrNull { it.startsWith("mp4a") }?.let { return "AAC" }
        return null
    }

    fun duration(sec: Double): String {
        val total = sec.toLong()
        val h = total / 3600
        val m = total % 3600 / 60
        val s = total % 60
        return if (h > 0) String.format(Locale.US, "%d:%02d:%02d", h, m, s) else String.format(Locale.US, "%d:%02d", m, s)
    }
}
