package com.olaph.xdm.core

import com.olaph.xdm.data.DownloadEntity
import com.olaph.xdm.data.DownloadKind
import com.olaph.xdm.data.DownloadStatus
import com.olaph.xdm.engine.FatalDownloadException
import com.olaph.xdm.engine.HeaderCodec
import com.olaph.xdm.engine.HlsEngine
import com.olaph.xdm.engine.M3u8
import com.olaph.xdm.engine.M3u8Exception
import com.olaph.xdm.engine.MasterPlaylist
import com.olaph.xdm.engine.MediaPlaylist
import com.olaph.xdm.engine.ProbeResult
import com.olaph.xdm.engine.UrlUtils
import com.olaph.xdm.media.MediaClassifier
import kotlinx.coroutines.CancellationException
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean

/** When "Refresh link" / "Change URL..." make sense for a download. */
object LinkRefresh {
    /** The server refused the link as expired or gone: the failure text the manager stores for HTTP 403 / 410. */
    fun isExpiredFailure(error: String?): Boolean = error != null && EXPIRED.containsMatchIn(error)

    /** Plain files only: manual "Change URL…" probes a single file URL; YouTube and HLS do not use it. */
    fun canChangeLink(d: DownloadEntity): Boolean =
        d.kind == DownloadKind.HTTP && !d.isPrivate &&
            d.status != DownloadStatus.COMPLETED && d.status != DownloadStatus.CANCELLED

    /** The page to open for a new link: where the download came from, else the Referer it was started with. */
    fun refreshPage(d: DownloadEntity): String? =
        d.sourcePage?.takeIf { UrlUtils.isHttpUrl(it) }
            ?: HeaderCodec.decode(d.headers).entries.firstOrNull { it.key.equals("Referer", ignoreCase = true) }?.value
                ?.takeIf { UrlUtils.isHttpUrl(it) }

    /** The page the link came from can be opened to capture a fresh file link or HLS playlist. */
    fun canRefreshFromPage(d: DownloadEntity): Boolean =
        (d.kind == DownloadKind.HTTP || d.kind == DownloadKind.HLS) && !d.isPrivate &&
            refreshPage(d) != null &&
            (d.status == DownloadStatus.FAILED || d.status == DownloadStatus.PAUSED)

    /** A failed download whose link looks expired and that can be refreshed from its page. */
    fun offerRefresh(d: DownloadEntity): Boolean =
        d.status == DownloadStatus.FAILED && isExpiredFailure(d.error) && canRefreshFromPage(d)

    /** The round button on a failed row: with an expired link a plain retry would only fail again. */
    fun retryRefreshesLink(d: DownloadEntity): Boolean = offerRefresh(d)

    private val EXPIRED = Regex("""HTTP (403|410)\b""")
}

/**
 * The download the browser is waiting a new link for ("refresh mode"). For plain HTTP files a candidate is applied
 * automatically only when its size equals [totalBytes] exactly; for HLS streams only when the playlist's segment-path
 * signature equals [hlsSignature] exactly. [claim] / [claimHls] allow that once, and never after [close].
 */
class RefreshTarget(
    val downloadId: Long,
    val fileName: String,
    val totalBytes: Long,
    val isHls: Boolean = false,
    val hlsSignature: String? = null,
) {
    private val open = AtomicBoolean(true)
    private val tried = HashSet<String>()

    /** The size (HTTP) or segment-path signature (HLS) is known, so a candidate can be recognised without asking. */
    val canAutoMatch: Boolean get() = if (isHls) !hlsSignature.isNullOrBlank() else totalBytes > 0

    val isOpen: Boolean get() = open.get()

    /** True for the first candidate of exactly [totalBytes]; any later call, and any call after [close], gets false. */
    fun claim(size: Long): Boolean = !isHls && canAutoMatch && size == totalBytes && open.compareAndSet(true, false)

    /** True for the first HLS playlist whose segment-path signature equals [hlsSignature]. */
    fun claimHls(signature: String): Boolean = isHls && canAutoMatch && signature == hlsSignature && open.compareAndSet(true, false)

    /** Refresh mode ended (matched, cancelled, replaced by another): nothing is accepted any more. */
    fun close() {
        open.set(false)
    }

    /** True the first time [key] is seen in this refresh, so a URL is not probed twice. */
    fun firstSighting(key: String): Boolean = synchronized(tried) { tried.add(key) }

    /** The probe failed for a passing reason: let the URL be tried again if it shows up again. */
    fun forget(key: String) {
        synchronized(tried) { tried.remove(key) }
    }
}

/** A freshly captured HLS playlist that matched the download being refreshed. */
data class HlsRefreshMatch(
    val url: String,
    val inlineManifest: String?,
    val signature: String,
)

/**
 * Checks HLS playlists (in-memory `blob:` manifests or remote `.m3u8` URLs) during a refresh: parses the playlist,
 * resolves master variants when needed, and claims [target] only when [HlsEngine.signatureOf] matches exactly.
 */
class HlsRefreshMatcher(
    private val target: RefreshTarget,
    private val fetchText: suspend (url: String, headers: Map<String, String>) -> String?,
) {
    /** Checks an in-memory (`blob:`) `#EXTM3U` captured from [baseUrl]. */
    suspend fun checkInline(text: String, baseUrl: String, headers: Map<String, String>): HlsRefreshMatch? {
        if (!target.isHls || !target.canAutoMatch || !target.isOpen) return null
        val key = "inline:" + sha256Prefix(text)
        if (!target.firstSighting(key)) return null
        return matchText(text, baseUrl, headers, inline = true)
    }

    /** Checks a remote HLS URL (media or master playlist) sniffed from the page. */
    suspend fun checkUrl(url: String, headers: Map<String, String>): HlsRefreshMatch? {
        if (!target.isHls || !target.canAutoMatch || !target.isOpen) return null
        val key = MediaClassifier.normalize(url)
        if (!target.firstSighting(key)) return null
        val text = try {
            fetchText(url, headers)
        } catch (e: CancellationException) {
            throw e
        } catch (_: FatalDownloadException) {
            return null
        } catch (_: Exception) {
            target.forget(key)
            return null
        } ?: return null
        return matchText(text, url, headers, inline = false)
    }

    private suspend fun matchText(text: String, baseUrl: String, headers: Map<String, String>, inline: Boolean): HlsRefreshMatch? {
        if (!text.trimStart(M3u8.BOM, ' ', '\n', '\r', '\t').startsWith("#EXTM3U")) return null
        val parsed = try {
            M3u8.parse(text, baseUrl)
        } catch (_: M3u8Exception) {
            return null
        }
        return when (parsed) {
            is MediaPlaylist -> {
                if (!parsed.endList || parsed.segments.isEmpty()) return null
                if (inline && !hasOnlyHttpUris(parsed)) return null
                val sig = HlsEngine.signatureOf(parsed)
                if (target.claimHls(sig)) HlsRefreshMatch(baseUrl, if (inline) text else null, sig) else null
            }
            is MasterPlaylist -> {
                for (v in parsed.variants) {
                    if (!target.isOpen) return null
                    if (inline && !UrlUtils.isHttpUrl(v.uri)) continue
                    val variantHeaders = HeaderCodec.scopeToHost(headers, baseUrl, v.uri)
                    val variantText = try {
                        fetchText(v.uri, variantHeaders)
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        null
                    } ?: continue
                    val media = try {
                        M3u8.parse(variantText, v.uri) as? MediaPlaylist
                    } catch (_: M3u8Exception) {
                        null
                    } ?: continue
                    if (!media.endList || media.segments.isEmpty()) continue
                    val sig = HlsEngine.signatureOf(media)
                    if (target.claimHls(sig)) return HlsRefreshMatch(v.uri, null, sig)
                }
                null
            }
        }
    }

    private fun hasOnlyHttpUris(p: MediaPlaylist): Boolean = p.segments.all { s ->
        UrlUtils.isHttpUrl(s.uri) &&
            (s.key?.uri == null || UrlUtils.isHttpUrl(s.key.uri)) &&
            (s.map == null || UrlUtils.isHttpUrl(s.map.uri))
    }

    private fun sha256Prefix(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
            .take(12).joinToString("") { "%02x".format(it) }
}

/**
 * Checks the files a page requests while a link is being refreshed (the visible browser and the background refresh
 * alike): each URL is asked about once, and the first whose size is exactly [RefreshTarget.totalBytes] wins.
 */
class RefreshMatcher(
    private val target: RefreshTarget,
    private val probe: suspend (url: String, headers: Map<String, String>) -> ProbeResult,
) {
    /** The server's answer for [url] if it is the file, null for anything else (also for a URL seen before). */
    suspend fun check(url: String, headers: Map<String, String>): ProbeResult? {
        if (!target.canAutoMatch || !target.isOpen) return null
        val key = MediaClassifier.normalize(url)
        if (!target.firstSighting(key)) return null
        val result = try {
            probe(url, headers)
        } catch (e: CancellationException) {
            throw e
        } catch (_: FatalDownloadException) {
            return null // refused (403, 404...): the same URL will not do better
        } catch (_: Exception) {
            target.forget(key) // timeout, 5xx: a later request for the URL may try again
            return null
        }
        return result.takeIf { target.claim(it.contentLength) }
    }
}
