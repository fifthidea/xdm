package com.olaph.xdm.media

import com.olaph.xdm.engine.FilenameUtils
import com.olaph.xdm.engine.HeaderCodec
import com.olaph.xdm.engine.M3u8
import com.olaph.xdm.engine.M3u8Exception
import com.olaph.xdm.engine.MasterPlaylist
import com.olaph.xdm.engine.MediaPlaylist
import com.olaph.xdm.engine.MimeTypes
import com.olaph.xdm.engine.UrlUtils
import com.olaph.xdm.engine.buildRequest
import com.olaph.xdm.engine.checkStatus
import com.olaph.xdm.engine.executeAndUse
import com.olaph.xdm.engine.withScopedCookies
import kotlinx.coroutines.CancellationException
import okhttp3.OkHttpClient
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Verifies a [MediaCandidate] with a light request: HEAD (or `Range: bytes=0-0`) for files, a playlist
 * GET for HLS/DASH. Uses the tab's Cookie / User-Agent / Referer so protected media answers like it does
 * for the page. Transient failures (timeouts, 5xx) are thrown as [IOException]; "not media" is [MediaAnalysis.Rejected].
 */
class MediaProbe(client: OkHttpClient) {
    private val http: OkHttpClient = client.withScopedCookies().newBuilder()
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    // Reuses http's connection pool with a short timeout so HLS segment size sampling never stalls detection.
    private val segmentHttp: OkHttpClient = http.newBuilder()
        .callTimeout(4, TimeUnit.SECONDS)
        .build()

    suspend fun analyze(
        url: String,
        kind: MediaClassifier.Kind,
        userAgent: String,
        headers: Map<String, String>,
    ): MediaAnalysis = try {
        when (kind) {
            MediaClassifier.Kind.HLS -> analyzeHls(url, userAgent, headers)
            MediaClassifier.Kind.DASH -> analyzeDash(url, userAgent, headers)
            MediaClassifier.Kind.SEGMENT, MediaClassifier.Kind.IGNORE -> MediaAnalysis.Rejected
            else -> analyzeFile(url, kind, userAgent, headers)
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: com.olaph.xdm.engine.FatalDownloadException) {
        MediaAnalysis.Rejected // 4xx and friends: nothing XDM could fetch either
    }

    // ---- plain files ----

    private class Head(val contentType: String?, val length: Long)

    private suspend fun head(url: String, ua: String, headers: Map<String, String>): Head? {
        try {
            val r = http.newCall(buildRequest(url, ua, head = true, headers = headers)).executeAndUse { r ->
                if (!r.isSuccessful) null
                else Head(r.header("Content-Type")?.let { MimeTypes.normalize(it) }, r.header("Content-Length")?.toLongOrNull() ?: -1)
            }
            if (r != null && r.contentType != null && r.length >= 0) return r
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            // HEAD is rejected or broken on some servers; the ranged GET below decides.
        }
        return null
    }

    private suspend fun analyzeFile(url: String, kind: MediaClassifier.Kind, ua: String, headers: Map<String, String>): MediaAnalysis {
        val h = head(url, ua, headers) ?: http.newCall(buildRequest(url, ua, range = "bytes=0-0", headers = headers)).executeAndUse { r ->
            checkStatus(r.code)
            val total = if (r.code == 206) r.header("Content-Range")?.substringAfter('/', "")?.trim()?.toLongOrNull() ?: -1
            else r.header("Content-Length")?.toLongOrNull() ?: -1
            Head(r.header("Content-Type")?.let { MimeTypes.normalize(it) }, total)
        }
        val mime = h.contentType.orEmpty()
        val urlExt = MediaClassifier.extensionOf(url.substringBefore('?').substringBefore('#'))

        // The response may reveal a manifest behind a bare URL (`/hls/abc`).
        if (mime in HLS_TYPES) return analyzeHls(url, ua, headers)
        if (mime == "application/dash+xml") return analyzeDash(url, ua, headers)

        val isMedia = mime.startsWith("video/") || mime.startsWith("audio/") ||
            (mime in GENERIC_TYPES && kind != MediaClassifier.Kind.UNKNOWN_MEDIA) ||
            ((mime in GENERIC_TYPES || mime.isEmpty()) && urlExt in MEDIA_EXT)
        if (!isMedia || mime == "video/mp2t" || mime == "video/mp4-fragment") return MediaAnalysis.Rejected
        if (h.length in 0 until MIN_BYTES) return MediaAnalysis.Rejected // tracking stubs, empty placeholders

        val audio = mime.startsWith("audio/") || kind == MediaClassifier.Kind.AUDIO_FILE
        val ext = urlExt.takeIf { it in MEDIA_EXT } ?: MimeTypes.extensionFor(mime) ?: if (audio) "mp3" else "mp4"
        val typeLabel = if (audio) "Audio" else typeLabelFor(ext)
        return MediaAnalysis.Found(
            MediaKind.FILE, typeLabel,
            listOf(
                MediaOption(
                    url = url,
                    label = typeLabel,
                    sizeBytes = h.length,
                    extension = ext,
                    mimeType = mime.takeIf { it.contains('/') && it !in GENERIC_TYPES },
                    audioOnly = audio,
                ),
            ),
        )
    }

    // ---- HLS ----

    private suspend fun analyzeHls(url: String, ua: String, headers: Map<String, String>): MediaAnalysis {
        val text = fetchText(url, ua, headers) ?: return MediaAnalysis.Rejected
        return analyzeHlsText(text, url, ua, headers, inline = false)
    }

    /**
     * Parses an already-fetched (or in-memory `blob:`) HLS playlist. When [inline] is true, every resolved
     * URI must be an http(s) URL (blocking `file://` or `blob:` references from untrusted frames), and a bare
     * media playlist carries [MediaOption.inlineManifest] so the downloader does not need to re-fetch it.
     */
    suspend fun analyzeHlsText(
        text: String,
        baseUrl: String,
        ua: String,
        headers: Map<String, String>,
        inline: Boolean = true,
    ): MediaAnalysis {
        if (!text.trimStart(M3u8.BOM, ' ', '\n', '\r', '\t').startsWith("#EXTM3U")) return MediaAnalysis.Rejected
        val playlist = try {
            M3u8.parse(text, baseUrl)
        } catch (_: M3u8Exception) {
            return MediaAnalysis.Rejected
        }
        return when (playlist) {
            is MediaPlaylist -> {
                if (inline && !hasOnlyHttpUris(playlist)) return MediaAnalysis.Rejected
                val measurement = if (inline) null else sampleHlsSize(playlist, ua, headers)
                val option = HlsOptions.forMedia(playlist, measurement)?.let {
                    if (inline) it.copy(inlineManifest = text) else it
                } ?: return MediaAnalysis.Rejected
                MediaAnalysis.Found(MediaKind.HLS, "HLS", listOf(option))
            }
            is MasterPlaylist -> {
                if (playlist.variants.isEmpty()) return MediaAnalysis.Rejected
                if (inline && !hasOnlyHttpUris(playlist)) return MediaAnalysis.Rejected
                // One variant's media playlist gives duration, live/VOD and the container for the whole master.
                val best = playlist.bestVariant()
                val probed = best?.let {
                    try {
                        fetchText(it.uri, ua, HeaderCodec.scopeToHost(headers, baseUrl, it.uri))?.let { t -> M3u8.parse(t, it.uri) as? MediaPlaylist }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null // sizes just stay unknown
                    }
                }
                val measurement = probed?.let {
                    sampleHlsSize(it, ua, HeaderCodec.scopeToHost(headers, baseUrl, it.url))
                }
                MediaAnalysis.Found(MediaKind.HLS, "HLS", HlsOptions.forMaster(playlist, probed, measurement))
            }
        }
    }

    /**
     * Measures a VOD playlist's real size: exact from `#EXT-X-BYTERANGE` when present, otherwise by probing up to
     * 3 distributed segments (middle first) via `HEAD` (falling back to `Range: bytes=0-0` on 405/501 or missing
     * `Content-Length`). Best-effort: any error or refused probe returns null so detection falls back to `BANDWIDTH`.
     */
    private suspend fun sampleHlsSize(
        playlist: MediaPlaylist,
        ua: String,
        headers: Map<String, String>,
    ): HlsSizeMeasurement? {
        if (HlsOptions.problem(playlist) != null || HlsOptions.isSubtitles(playlist)) return null
        HlsOptions.byteRangeMeasurement(playlist)?.let { return it }
        val indices = HlsOptions.sampleIndices(playlist.segments.size)
        if (indices.isEmpty()) return null

        val samples = ArrayList<Pair<Int, Long>>(indices.size)
        var preferRange = false
        for (idx in indices) {
            val seg = playlist.segments[idx]
            val segHeaders = HeaderCodec.scopeToHost(headers, playlist.url, seg.uri)
            val (len, usedRange) = probeSegmentLength(seg.uri, ua, segHeaders, preferRange)
            if (usedRange) preferRange = true
            if (len > 0L) {
                samples += idx to len
            } else if (samples.isEmpty()) {
                // First sample (middle of the stream) couldn't provide a size: stop immediately to avoid hammering the CDN.
                return null
            }
        }
        return HlsOptions.estimateFromSamples(playlist, samples)
    }

    private suspend fun probeSegmentLength(
        url: String,
        ua: String,
        headers: Map<String, String>,
        preferRange: Boolean,
    ): Pair<Long, Boolean> {
        if (!preferRange) {
            val headOutcome = try {
                segmentHttp.newCall(buildRequest(url, ua, head = true, headers = headers)).executeAndUse { r ->
                    val mime = r.header("Content-Type")?.let { MimeTypes.normalize(it) }.orEmpty()
                    val len = r.header("Content-Length")?.toLongOrNull() ?: -1L
                    when {
                        r.isSuccessful && !mime.startsWith("text/html") && len > 0L -> len
                        r.code == 405 || r.code == 501 || (r.isSuccessful && len <= 0L && !mime.startsWith("text/html")) -> -2L // try Range
                        else -> -1L
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                -1L
            }
            if (headOutcome > 0L) return headOutcome to false
            if (headOutcome != -2L) return -1L to false
        }
        val rangeLen = try {
            segmentHttp.newCall(buildRequest(url, ua, range = "bytes=0-0", headers = headers)).executeAndUse { r ->
                val mime = r.header("Content-Type")?.let { MimeTypes.normalize(it) }.orEmpty()
                if (mime.startsWith("text/html")) return@executeAndUse -1L
                when (r.code) {
                    206 -> r.header("Content-Range")?.substringAfter('/', "")?.trim()?.toLongOrNull() ?: -1L
                    200 -> r.header("Content-Length")?.toLongOrNull() ?: -1L
                    else -> -1L
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            -1L
        }
        return rangeLen to true
    }

    private fun hasOnlyHttpUris(p: MediaPlaylist): Boolean = p.segments.all { s ->
        UrlUtils.isHttpUrl(s.uri) &&
            (s.key?.uri == null || UrlUtils.isHttpUrl(s.key.uri)) &&
            (s.map == null || UrlUtils.isHttpUrl(s.map.uri))
    }

    private fun hasOnlyHttpUris(p: MasterPlaylist): Boolean =
        p.variants.all { UrlUtils.isHttpUrl(it.uri) } &&
            p.renditions.all { it.uri == null || UrlUtils.isHttpUrl(it.uri) }

    // ---- DASH ----

    private suspend fun analyzeDash(url: String, ua: String, headers: Map<String, String>): MediaAnalysis {
        val text = fetchText(url, ua, headers) ?: return MediaAnalysis.Rejected
        if (!text.contains("<MPD")) return MediaAnalysis.Rejected
        val reason = when {
            text.contains("ContentProtection", ignoreCase = true) && text.contains("urn:uuid", ignoreCase = true) ->
                "DRM-protected stream"
            text.contains("type=\"dynamic\"") -> HlsOptions.LIVE
            else -> "DASH not supported yet"
        }
        return MediaAnalysis.Found(
            MediaKind.DASH, "DASH",
            listOf(MediaOption(url = url, label = "DASH", extension = "mp4", unsupportedReason = reason)),
        )
    }

    /** Fetches a UTF-8 playlist body up to [MAX_TEXT_BYTES] using scoped cookies and browser headers. */
    suspend fun fetchPlaylistText(url: String, ua: String, headers: Map<String, String>): String? =
        fetchText(url, ua, headers)

    private suspend fun fetchText(url: String, ua: String, headers: Map<String, String>): String? =
        http.newCall(buildRequest(url, ua, headers = headers)).executeAndUse { r ->
            checkStatus(r.code)
            val body = r.body ?: return@executeAndUse null
            val out = ByteArrayOutputStream()
            val buf = ByteArray(8192)
            body.byteStream().use { input ->
                while (out.size() <= MAX_TEXT_BYTES) {
                    val n = input.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            if (out.size() > MAX_TEXT_BYTES) null else out.toString(Charsets.UTF_8.name())
        }

    private fun typeLabelFor(ext: String) = when (ext) {
        "mp4", "m4v" -> "MP4"
        "webm" -> "WEBM"
        "mkv" -> "MKV"
        "mov" -> "MOV"
        "3gp" -> "3GP"
        "flv" -> "FLV"
        else -> FilenameUtils.sanitize(ext).uppercase()
    }

    private companion object {
        val HLS_TYPES = setOf("application/vnd.apple.mpegurl", "application/x-mpegurl", "audio/mpegurl", "audio/x-mpegurl", "application/mpegurl")
        val GENERIC_TYPES = setOf("application/octet-stream", "binary/octet-stream", "application/mp4", "application/ogg", "application/x-download")
        val MEDIA_EXT = setOf("mp4", "m4v", "webm", "mkv", "mov", "3gp", "flv", "mp3", "m4a", "aac", "ogg", "oga", "opus", "wav", "flac")
        const val MIN_BYTES = 8L * 1024
        const val MAX_TEXT_BYTES = 2 * 1024 * 1024
    }
}
