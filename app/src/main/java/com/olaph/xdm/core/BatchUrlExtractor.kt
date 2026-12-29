package com.olaph.xdm.core

import com.olaph.xdm.engine.FilenameUtils
import com.olaph.xdm.engine.UrlUtils
import com.olaph.xdm.media.MediaClassifier
import com.olaph.xdm.youtube.YoutubeLink
import com.olaph.xdm.youtube.YoutubeUrls

enum class BatchUrlKind { HTTP, HLS, YOUTUBE_VIDEO, YOUTUBE_PLAYLIST }

data class BatchUrlItem(
    val url: String,
    val suggestedName: String,
    val kind: BatchUrlKind,
    val youtubeLink: YoutubeLink? = null,
)

/**
 * Extracts and classifies multiple `http(s)` URLs from pasted text (plain URL lists, chat logs, markdown, HTML),
 * and parses optional custom `Header: Value` lines for authenticated direct downloads.
 */
object BatchUrlExtractor {
    private val URL_REGEX = Regex("""https?://[^\s<>"'`]+""", RegexOption.IGNORE_CASE)
    private const val TRAILING_PUNCTUATION = ".,;:!?)]}>"
    private const val MAX_BATCH_ITEMS = 200

    /** Extracts distinct valid `http(s)` URLs in order of appearance, capped at [MAX_BATCH_ITEMS]. */
    fun extract(text: CharSequence?, limit: Int = MAX_BATCH_ITEMS): List<BatchUrlItem> {
        if (text.isNullOrBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        val out = ArrayList<BatchUrlItem>()
        for (m in URL_REGEX.findAll(text)) {
            if (out.size >= limit) break
            val url = m.value.trimEnd { it in TRAILING_PUNCTUATION }
            if (!UrlUtils.isHttpUrl(url)) continue
            val key = MediaClassifier.normalize(url)
            if (!seen.add(key)) continue
            out += classify(url)
        }
        return out
    }

    fun classify(url: String): BatchUrlItem {
        val yt = YoutubeUrls.parse(url)
        return when {
            yt is YoutubeLink.Playlist -> BatchUrlItem(url, "YouTube playlist (${yt.id})", BatchUrlKind.YOUTUBE_PLAYLIST, yt)
            yt is YoutubeLink.Video -> BatchUrlItem(url, "YouTube video (${yt.id})", BatchUrlKind.YOUTUBE_VIDEO, yt)
            MediaClassifier.isHlsUrl(url) -> BatchUrlItem(url, FilenameUtils.resolve(null, url, null), BatchUrlKind.HLS)
            else -> BatchUrlItem(url, FilenameUtils.resolve(null, url, null), BatchUrlKind.HTTP)
        }
    }

    /**
     * Parses `Header-Name: value` lines into a sanitized map. Ignores blank lines, comments (`#`), and entries with
     * malformed names or CR/LF control characters.
     */
    fun parseHeaders(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        val out = LinkedHashMap<String, String>()
        for (line in raw.lineSequence()) {
            val trimmed = line.trim()
            if (trimmed.isEmpty() || trimmed.startsWith("#")) continue
            val colon = trimmed.indexOf(':')
            if (colon <= 0) continue
            val name = trimmed.substring(0, colon).trim()
            val value = trimmed.substring(colon + 1).trim()
            if (name.isEmpty() || value.isEmpty()) continue
            if (!isValidHeaderName(name) || !isValidHeaderValue(value)) continue
            out[name] = value
        }
        return out
    }

    private fun isValidHeaderName(name: String): Boolean =
        name.all { it in '!'..'~' && it != ':' }

    private fun isValidHeaderValue(value: String): Boolean =
        value.all { it == '\t' || it.code in 0x20..0x7E }
}
