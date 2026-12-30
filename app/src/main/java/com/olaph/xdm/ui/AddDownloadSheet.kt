package com.olaph.xdm.ui

import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.olaph.xdm.AppContainer
import com.olaph.xdm.core.BatchCheck
import com.olaph.xdm.core.BatchUrlExtractor
import com.olaph.xdm.core.BatchUrlItem
import com.olaph.xdm.core.BatchUrlKind
import com.olaph.xdm.core.DuplicateCandidate
import com.olaph.xdm.core.DuplicateMatch
import com.olaph.xdm.core.Formatters
import com.olaph.xdm.core.PendingDownload
import com.olaph.xdm.data.DownloadKind
import com.olaph.xdm.engine.DownloadHeaders
import com.olaph.xdm.engine.FilenameUtils
import com.olaph.xdm.engine.ProbeResult
import com.olaph.xdm.engine.SegmentPlanner
import com.olaph.xdm.engine.UrlUtils
import com.olaph.xdm.media.MediaClassifier
import com.olaph.xdm.youtube.YoutubeLink
import com.olaph.xdm.youtube.YoutubeQuality
import com.olaph.xdm.youtube.YoutubeUrls
import com.olaph.xdm.youtube.YtPlan
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private sealed interface ProbeState {
    data object Idle : ProbeState
    data object Loading : ProbeState
    data class Done(val result: ProbeResult) : ProbeState
    data class Failed(val message: String) : ProbeState
}

private val CONNECTION_PRESETS = listOf(1, 4, 8, 16)

/** "Add download" sheet shared by the main screen and the transparent share receiver (supports Single & Batch URL modes). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddDownloadSheet(
    container: AppContainer,
    prefill: PendingDownload?,
    defaultConnections: Int,
    /** A PIN exists, so the private folder can take downloads. */
    privateAvailable: Boolean,
    defaultPrivate: Boolean,
    startInBatchMode: Boolean = false,
    onDismiss: () -> Unit,
    onAdded: () -> Unit,
    onBatchAdded: (Int) -> Unit = { onAdded() },
    /** A pasted or typed YouTube link is handed over instead of being probed as a file. */
    onYoutube: (YoutubeLink) -> Unit = {},
    /** "Open existing" in the duplicate dialog: show download [id] (the caller closes the sheet afterwards). */
    onOpenExisting: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var batchMode by rememberSaveable { mutableStateOf(startInBatchMode && prefill == null) }

    // Headers from the browser (Cookie, Referer, User-Agent) apply to the probe and to the whole download.
    val baseHeaders = prefill?.headers.orEmpty()
    val origin = DownloadHeaders.origin(prefill?.pageUrl)
    var url by rememberSaveable { mutableStateOf(prefill?.url.orEmpty()) }
    var fileName by rememberSaveable { mutableStateOf(prefill?.fileName.orEmpty()) }
    var nameEdited by rememberSaveable { mutableStateOf(false) }
    var connections by rememberSaveable { mutableIntStateOf(defaultConnections) }
    var probe by remember { mutableStateOf<ProbeState>(ProbeState.Idle) }
    var adding by remember { mutableStateOf(false) }
    var savePrivate by rememberSaveable { mutableStateOf(prefill?.isPrivate ?: defaultPrivate) }
    var advancedOpen by rememberSaveable { mutableStateOf(false) }
    var customHeadersText by rememberSaveable { mutableStateOf("") }

    // Batch mode state
    var batchInput by rememberSaveable { mutableStateOf("") }
    val extractedBatch = remember(batchInput) { BatchUrlExtractor.extract(batchInput) }
    var batchDeselected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var batchDuplicate by remember { mutableStateOf<Pair<BatchCheck<BatchUrlItem>, Boolean>?>(null) }

    val mergedHeaders = remember(baseHeaders, customHeadersText) {
        val custom = BatchUrlExtractor.parseHeaders(customHeadersText)
        if (custom.isEmpty()) baseHeaders else baseHeaders + custom
    }

    val trimmed = url.trim()
    val validUrl = UrlUtils.isHttpUrl(trimmed)
    // A playlist is downloaded segment by segment; there is no byte-range probe for it.
    val hls = validUrl && ((prefill?.kind == DownloadKind.HLS && trimmed == prefill.url) || MediaClassifier.isHlsUrl(trimmed))

    LaunchedEffect(trimmed, batchMode) {
        if (batchMode) return@LaunchedEffect
        YoutubeUrls.parse(trimmed)?.let {
            onYoutube(it)
            return@LaunchedEffect
        }
        if (!validUrl || hls) {
            probe = ProbeState.Idle
            if (hls && !nameEdited && fileName.isBlank()) fileName = FilenameUtils.resolve(null, trimmed, null)
            return@LaunchedEffect
        }
        probe = ProbeState.Loading
        delay(500) // debounce typing
        try {
            val result = container.manager.probe(trimmed, mergedHeaders)
            probe = ProbeState.Done(result)
            if (!nameEdited) fileName = result.fileName
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            probe = ProbeState.Failed(e.message ?: "Could not reach the server")
            // Keep the browser-provided name (from Content-Disposition) when the probe can't improve on it.
            if (!nameEdited && (trimmed != prefill?.url || fileName.isBlank())) {
                fileName = FilenameUtils.resolve(null, trimmed, null)
            }
        }
    }

    // A download that looks like one already in the list waits here for the user's answer.
    var duplicate by remember { mutableStateOf<Pair<DuplicateMatch, Boolean>?>(null) }

    suspend fun addNow(startNow: Boolean) {
        val result = (probe as? ProbeState.Done)?.result
        val name = fileName.ifBlank { result?.fileName ?: FilenameUtils.resolve(null, trimmed, null) }
        container.manager.add(
            trimmed, name, connections, startNow, result, mergedHeaders,
            kind = if (hls) DownloadKind.HLS else DownloadKind.HTTP,
            isPrivate = savePrivate && privateAvailable,
            sourcePage = prefill?.pageUrl,
            inlineManifest = prefill?.inlineManifest?.takeIf { trimmed == prefill.url },
        )
        onAdded()
    }

    fun submit(startNow: Boolean) {
        if (adding || !validUrl) return
        adding = true
        scope.launch {
            val result = (probe as? ProbeState.Done)?.result
            val name = fileName.ifBlank { result?.fileName ?: FilenameUtils.resolve(null, trimmed, null) }
            // A playlist's size is only an estimate: it says nothing about which file it is.
            val size = if (hls) -1L else result?.contentLength ?: prefill?.contentLength?.takeIf { trimmed == prefill.url } ?: -1L
            val match = container.manager.findDuplicate(DuplicateCandidate(trimmed, name, size, isPrivate = savePrivate && privateAvailable))
            if (match == null) {
                addNow(startNow)
            } else {
                duplicate = match to startNow
                adding = false
            }
        }
    }

    suspend fun enqueueBatchItems(items: List<BatchUrlItem>, startNow: Boolean) {
        val priv = savePrivate && privateAvailable
        val ytQuality = container.settings.current().youtubeQuality.takeIf { it != YoutubeQuality.ASK } ?: YoutubeQuality.P720
        var added = 0
        for (item in items) {
            when (item.kind) {
                BatchUrlKind.HTTP -> {
                    container.manager.add(item.url, item.suggestedName, connections, startNow, headers = mergedHeaders, kind = DownloadKind.HTTP, isPrivate = priv)
                    added++
                }
                BatchUrlKind.HLS -> {
                    container.manager.add(item.url, item.suggestedName, connections, startNow, headers = mergedHeaders, kind = DownloadKind.HLS, isPrivate = priv)
                    added++
                }
                BatchUrlKind.YOUTUBE_VIDEO -> {
                    val v = item.youtubeLink as? YoutubeLink.Video ?: continue
                    container.manager.addYoutube(YtPlan.deferred(v.id, ytQuality), item.suggestedName, startNow, connections, isPrivate = priv)
                    added++
                }
                BatchUrlKind.YOUTUBE_PLAYLIST -> Unit
            }
        }
        onBatchAdded(added)
    }

    fun submitBatch(startNow: Boolean) {
        val picked = extractedBatch.filter { it.url !in batchDeselected && it.kind != BatchUrlKind.YOUTUBE_PLAYLIST }
        if (adding || picked.isEmpty()) return
        adding = true
        scope.launch {
            val priv = savePrivate && privateAvailable
            val candidates = picked.map { item ->
                DuplicateCandidate(item.url, item.suggestedName, -1L, isPrivate = priv)
            }
            val matches = container.manager.findDuplicates(candidates)
            val check = BatchCheck(picked, matches)
            if (check.duplicates == 0) {
                enqueueBatchItems(picked, startNow)
            } else {
                batchDuplicate = check to startNow
                adding = false
            }
        }
    }

    duplicate?.let { (match, startNow) ->
        val appContext = context.applicationContext
        DuplicateDialog(
            match = match,
            onResume = {
                duplicate = null
                container.manager.resume(match.existing.id)
                Toast.makeText(appContext, "Resuming ${match.existing.fileName}", Toast.LENGTH_SHORT).show()
                onDismiss()
            },
            onOpen = { duplicate = null; onOpenExisting(match.existing.id); onDismiss() },
            onAddAgain = {
                duplicate = null
                adding = true
                scope.launch { addNow(startNow) }
            },
            onCancel = { duplicate = null },
        )
    }

    batchDuplicate?.let { (check, startNow) ->
        BatchDuplicateDialog(
            check = check,
            onSkip = {
                batchDuplicate = null
                val remaining = check.withoutDuplicates()
                if (remaining.isEmpty()) {
                    onDismiss()
                } else {
                    adding = true
                    scope.launch { enqueueBatchItems(remaining, startNow) }
                }
            },
            onAddAll = {
                batchDuplicate = null
                adding = true
                scope.launch { enqueueBatchItems(check.items, startNow) }
            },
            onCancel = { batchDuplicate = null },
        )
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 16.dp)
                .navigationBarsPadding(),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Add download", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            }

            // Show Single / Batch switcher whenever opened without a specific browser/share prefill.
            if (prefill == null) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = !batchMode,
                        onClick = { batchMode = false },
                        shape = SegmentedButtonDefaults.itemShape(0, 2),
                    ) { Text("Single URL") }
                    SegmentedButton(
                        selected = batchMode,
                        onClick = { batchMode = true },
                        shape = SegmentedButtonDefaults.itemShape(1, 2),
                    ) { Text("Batch URLs") }
                }
            }

            if (batchMode) {
                val chosenBatch = extractedBatch.filter { it.url !in batchDeselected && it.kind != BatchUrlKind.YOUTUBE_PLAYLIST }
                OutlinedTextField(
                    value = batchInput,
                    onValueChange = { batchInput = it },
                    label = { Text("Paste multiple links (one per line or raw text)") },
                    minLines = 3,
                    maxLines = 6,
                    trailingIcon = {
                        IconButton(onClick = {
                            val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                            val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                            if (text.isNotBlank()) batchInput = text
                        }) { Icon(XdmIcons.ContentPaste, "Paste") }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (extractedBatch.isNotEmpty()) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "${chosenBatch.size} of ${extractedBatch.size} link${if (extractedBatch.size == 1) "" else "s"} selected",
                            style = MaterialTheme.typography.labelLarge.tabular(),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = {
                            batchDeselected = if (batchDeselected.isEmpty()) extractedBatch.map { it.url }.toSet() else emptySet()
                        }) {
                            Text(if (batchDeselected.isEmpty()) "Clear" else "Select all")
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 180.dp),
                    ) {
                        LazyColumn {
                            items(extractedBatch, key = { it.url }) { item ->
                                val isPlaylist = item.kind == BatchUrlKind.YOUTUBE_PLAYLIST
                                val checked = !isPlaylist && item.url !in batchDeselected
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = !isPlaylist) {
                                            batchDeselected = if (checked) batchDeselected + item.url else batchDeselected - item.url
                                        }
                                        .padding(horizontal = 8.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        enabled = !isPlaylist,
                                        onCheckedChange = {
                                            batchDeselected = if (checked) batchDeselected + item.url else batchDeselected - item.url
                                        },
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            if (item.kind != BatchUrlKind.HTTP) {
                                                HlsChip(
                                                    when (item.kind) {
                                                        BatchUrlKind.HLS -> "HLS"
                                                        BatchUrlKind.YOUTUBE_VIDEO -> "YouTube"
                                                        BatchUrlKind.YOUTUBE_PLAYLIST -> "Open single"
                                                        BatchUrlKind.HTTP -> ""
                                                    },
                                                )
                                            }
                                            Text(item.suggestedName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                        Text(
                                            item.url,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
                ConnectionPicker(connections = connections, enabled = true, isHls = false, onChange = { connections = it })
                PrivateCheckbox(checked = savePrivate && privateAvailable, available = privateAvailable, onChange = { savePrivate = it })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { submitBatch(false) },
                        enabled = chosenBatch.isNotEmpty() && !adding,
                        modifier = Modifier.weight(1f),
                    ) { Text("Queue (${chosenBatch.size})") }
                    Button(
                        onClick = { submitBatch(true) },
                        enabled = chosenBatch.isNotEmpty() && !adding,
                        modifier = Modifier.weight(1f),
                    ) { Text("Start (${chosenBatch.size})") }
                }
            } else {
                if (origin != null) {
                    Text(
                        "From: $origin" + if (baseHeaders.containsKey("Cookie")) " · signed-in session is forwarded" else "",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                OutlinedTextField(
                    value = url,
                    onValueChange = { url = it },
                    label = { Text("URL") },
                    singleLine = false,
                    maxLines = 3,
                    isError = url.isNotBlank() && !validUrl,
                    supportingText = { if (url.isNotBlank() && !validUrl) Text("Enter a valid http(s) link") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    trailingIcon = {
                        IconButton(onClick = { pasteInto(context) { url = it } }) {
                            Icon(XdmIcons.ContentPaste, contentDescription = "Paste")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )

                if (hls) {
                    val estimate = prefill?.contentLength?.takeIf { it > 0 && trimmed == prefill.url }
                    Surface(shape = RoundedCornerShape(10.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(
                            "HLS stream · segments fetched in parallel" +
                                (estimate?.let { " · " + (if (prefill?.lengthEstimated == true) "~" else "") + Formatters.bytes(it) } ?: ""),
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                        )
                    }
                }
                when (val p = probe) {
                    ProbeState.Idle -> Unit
                    ProbeState.Loading -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        val hint = prefill?.contentLength?.takeIf { it > 0 && trimmed == prefill.url }
                        Text(
                            "  Checking link…" + if (hint != null) " (${Formatters.bytes(hint)})" else "",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                    }
                    is ProbeState.Done -> {
                        val r = p.result
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (r.resumable) MaterialTheme.colorScheme.surfaceContainerHigh else MaterialTheme.colorScheme.tertiaryContainer,
                        ) {
                            Text(
                                buildString {
                                    append("Size: ").append(if (r.contentLength > 0) Formatters.bytes(r.contentLength) else "unknown")
                                    append(" · ").append(
                                        when {
                                            !r.resumable -> "no resume support, single connection"
                                            r.contentLength < SegmentPlanner.SPLIT_THRESHOLD -> "small file, single connection"
                                            else -> "resumable"
                                        },
                                    )
                                },
                                style = MaterialTheme.typography.bodySmall.tabular(),
                                color = if (r.resumable) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
                            )
                        }
                    }
                    is ProbeState.Failed -> Text(
                        "Could not check the link (${p.message}). You can still add it." +
                            (prefill?.contentLength?.takeIf { it > 0 && trimmed == prefill.url }?.let { " Size: ${Formatters.bytes(it)}." } ?: ""),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                OutlinedTextField(
                    value = fileName,
                    onValueChange = { fileName = it; nameEdited = true },
                    label = { Text("File name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                val resumable = hls || (probe as? ProbeState.Done)?.result?.resumable != false
                ConnectionPicker(connections = connections, enabled = resumable, isHls = hls, onChange = { connections = it })

                // Collapsible custom headers section (Referer, Cookie, Authorization)
                Row(
                    Modifier.fillMaxWidth().clickable { advancedOpen = !advancedOpen }.padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(XdmIcons.Tune, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Custom headers (optional)",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f),
                    )
                    Icon(
                        if (advancedOpen) XdmIcons.KeyboardArrowUp else XdmIcons.KeyboardArrowDown,
                        null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                AnimatedVisibility(visible = advancedOpen, enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                    OutlinedTextField(
                        value = customHeadersText,
                        onValueChange = { customHeadersText = it },
                        label = { Text("Headers (Name: Value, one per line)") },
                        placeholder = { Text("Referer: https://example.com/\nAuthorization: Bearer ...") },
                        minLines = 2,
                        maxLines = 4,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                PrivateCheckbox(checked = savePrivate && privateAvailable, available = privateAvailable, onChange = { savePrivate = it })

                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedButton(
                        onClick = { submit(false) },
                        enabled = validUrl && !adding,
                        modifier = Modifier.weight(1f),
                    ) { Text("Add to queue") }
                    Button(
                        onClick = { submit(true) },
                        enabled = validUrl && !adding,
                        modifier = Modifier.weight(1f),
                    ) { Text("Start now") }
                }
            }
        }
    }
}

@Composable
private fun ConnectionPicker(connections: Int, enabled: Boolean, isHls: Boolean, onChange: (Int) -> Unit) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                when {
                    isHls -> "Parallel segments: $connections"
                    enabled -> "Connections: $connections"
                    else -> "Connections: 1 (server does not allow more)"
                },
                style = MaterialTheme.typography.bodyMedium.tabular(),
                modifier = Modifier.weight(1f),
            )
            if (enabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    CONNECTION_PRESETS.forEach { preset ->
                        FilterChip(
                            selected = connections == preset,
                            onClick = { onChange(preset) },
                            label = { Text("${preset}×", style = MaterialTheme.typography.labelSmall.tabular()) },
                        )
                    }
                }
            }
        }
        Slider(
            value = connections.toFloat(),
            onValueChange = { onChange(it.toInt()) },
            valueRange = 1f..16f,
            steps = 14,
            enabled = enabled,
        )
    }
}

/** "Save to private folder", shared by the add, browser video and YouTube sheets. */
@Composable
fun PrivateCheckbox(checked: Boolean, available: Boolean, onChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier.fillMaxWidth().clickable(enabled = available) { onChange(!checked) },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = onChange, enabled = available)
        Column {
            Text("Save to private folder", style = MaterialTheme.typography.bodyMedium)
            Text(
                if (available) "Hidden from the gallery and other apps, behind your PIN"
                else "Set up the private folder first (lock icon in Downloads)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun pasteInto(context: Context, set: (String) -> Unit) {
    val clip = context.getSystemService(ClipboardManager::class.java).primaryClip ?: return
    if (clip.itemCount == 0) return
    val text = clip.getItemAt(0).coerceToText(context)?.toString().orEmpty()
    set(UrlUtils.extractFirstUrl(text) ?: text.trim())
}
