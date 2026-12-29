package com.olaph.xdm.browser

import com.olaph.xdm.engine.FileCategory
import com.olaph.xdm.engine.FilenameUtils
import com.olaph.xdm.engine.UrlUtils
import com.olaph.xdm.media.MediaClassifier

enum class GrabbedKind(val label: String) {
    DOWNLOADABLE("Files"),
    MEDIA("Video & Audio"),
    IMAGES("Images"),
    LINKS("All links"),
}

data class GrabbedLink(
    val url: String,
    val label: String,
    val fileName: String,
    val category: FileCategory,
    val fromImageTag: Boolean,
    val isDownloadable: Boolean,
)

/**
 * Extracts links, images and media sources from the active browser page so the user can batch-queue
 * multiple files in one go ("Grab page links"), carrying along the page's cookies and Referer.
 */
object PageLinkGrabber {
    private const val MAX_LINKS = 250

    /**
     * Read-only JS evaluated in the active WebView. Returns newline-separated records (`tag\turl\tlabel`),
     * encoded automatically by WebView's `evaluateJavascript` as a JSON string literal.
     */
    const val SCRIPT: String = """(function(){
      var out=[], seen=Object.create(null);
      function push(tag, raw, text){
        if(!raw || out.length>=250) return;
        try{
          var u=new URL(raw, location.href);
          if(u.protocol!=='http:' && u.protocol!=='https:') return;
          u.hash='';
          var href=u.href;
          if(seen[href]) return;
          seen[href]=1;
          var lbl=(text||'').replace(/[\t\r\n]+/g,' ').trim().slice(0,90);
          out.push(tag+'\t'+href+'\t'+lbl);
        }catch(e){}
      }
      var vids=document.querySelectorAll('video,audio,source');
      for(var i=0;i<vids.length;i++){
        var el=vids[i];
        push('M', el.currentSrc || el.src || el.getAttribute('src'), el.title || el.getAttribute('aria-label') || '');
      }
      var links=document.querySelectorAll('a[href]');
      for(var j=0;j<links.length;j++){
        var a=links[j];
        push('A', a.href, a.getAttribute('download') || a.textContent || a.title || '');
      }
      var imgs=document.querySelectorAll('img[src]');
      for(var k=0;k<imgs.length;k++){
        var im=imgs[k];
        if((im.naturalWidth||0)>=120 || (im.naturalHeight||0)>=120 || (!im.naturalWidth && im.src)){
          push('I', im.currentSrc || im.src, im.alt || im.title || '');
        }
      }
      return out.join('\n');
    })()"""

    /** Decodes the JSON string literal returned by `WebView.evaluateJavascript`. */
    fun decodeJsString(raw: String?): String {
        if (raw.isNullOrEmpty() || raw == "null") return ""
        val s = if (raw.length >= 2 && raw.first() == '"' && raw.last() == '"') raw.substring(1, raw.length - 1) else raw
        val sb = StringBuilder(s.length)
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\\' && i + 1 < s.length) {
                when (val next = s[++i]) {
                    'n' -> sb.append('\n')
                    'r' -> sb.append('\r')
                    't' -> sb.append('\t')
                    '"' -> sb.append('"')
                    '\\' -> sb.append('\\')
                    '/' -> sb.append('/')
                    'u' -> if (i + 4 < s.length) {
                        val hex = s.substring(i + 1, i + 5).toIntOrNull(16)
                        if (hex != null) {
                            sb.append(hex.toChar())
                            i += 4
                        } else {
                            sb.append("\\u")
                        }
                    }
                    else -> sb.append(next)
                }
            } else {
                sb.append(c)
            }
            i++
        }
        return sb.toString()
    }

    /** Parses the decoded payload into categorized, deduplicated [GrabbedLink] items. */
    fun parse(rawJsResult: String?, isBlocked: (String) -> Boolean = { false }): List<GrabbedLink> {
        val text = decodeJsString(rawJsResult)
        if (text.isBlank()) return emptyList()
        val seen = LinkedHashSet<String>()
        val out = ArrayList<GrabbedLink>()
        for (line in text.lineSequence()) {
            if (out.size >= MAX_LINKS) break
            val parts = line.split('\t')
            if (parts.size < 2) continue
            val tag = parts[0]
            val url = parts[1].trim()
            val label = parts.getOrNull(2).orEmpty().trim()
            if (!UrlUtils.isHttpUrl(url)) continue
            if (isBlocked(url)) continue
            val key = MediaClassifier.normalize(url)
            if (!seen.add(key)) continue

            val fileName = FilenameUtils.resolve(null, url, null)
            val category = FileCategory.of(fileName, null)
            val fromMedia = tag == "M" || MediaClassifier.isHlsUrl(url)
            val fromImage = tag == "I"
            val downloadable = fromMedia || UrlUtils.looksDownloadable(url) ||
                category == FileCategory.ARCHIVES || category == FileCategory.APPS ||
                category == FileCategory.VIDEO || category == FileCategory.AUDIO ||
                category == FileCategory.DOCUMENTS || (fromImage && category == FileCategory.IMAGES)

            out += GrabbedLink(
                url = url,
                label = label.ifBlank { fileName },
                fileName = fileName,
                category = category,
                fromImageTag = fromImage,
                isDownloadable = downloadable,
            )
        }
        return out
    }

    fun filter(links: List<GrabbedLink>, kind: GrabbedKind): List<GrabbedLink> = when (kind) {
        GrabbedKind.DOWNLOADABLE -> links.filter { it.isDownloadable && !it.fromImageTag }
        GrabbedKind.MEDIA -> links.filter { it.category == FileCategory.VIDEO || it.category == FileCategory.AUDIO || MediaClassifier.isHlsUrl(it.url) }
        GrabbedKind.IMAGES -> links.filter { it.fromImageTag || it.category == FileCategory.IMAGES }
        GrabbedKind.LINKS -> links
    }
}
