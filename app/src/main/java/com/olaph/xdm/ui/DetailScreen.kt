package com.olaph.xdm.ui

import android.content.ClipboardManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olaph.xdm.core.ChecksumCalculator
import com.olaph.xdm.core.Formatters
import com.olaph.xdm.core.HashAlgorithm
import com.olaph.xdm.core.LinkRefresh
import com.olaph.xdm.data.DownloadEntity
import com.olaph.xdm.data.DownloadStatus
import com.olaph.xdm.data.SegmentEntity
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(vm: MainViewModel, id: Long, snackbar: SnackbarHostState, onBack: () -> Unit) {
    val context = LocalContext.current
    val items by vm.items.collectAsStateWithLifecycle()
    val queue by vm.queueStatus.collectAsStateWithLifecycle()
    val speedHistoryMap by vm.speedHistory.collectAsStateWithLifecycle()
    val segmentsFlow = remember(id) { vm.segments(id) }
    val segments by segmentsFlow.collectAsStateWithLifecycle(emptyList())
    val item = items?.firstOrNull { it.entity.id == id }
    var confirmDelete by remember { mutableStateOf(false) }
    var renameOpen by remember { mutableStateOf(false) }

    // The item disappears after deletion: go back instead of showing an empty screen.
    val gone = item == null && items != null
    LaunchedEffect(gone) { if (gone) onBack() }
    if (item == null) return
    val d = item.entity
    val speeds = speedHistoryMap[id].orEmpty()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Download details") },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(XdmIcons.ArrowBack, "Back") }
                },
                actions = {
                    RowActions(
                        d = d,
                        vm = vm,
                        onDelete = { confirmDelete = true },
                        onRename = if (d.status == DownloadStatus.COMPLETED) ({ renameOpen = true }) else null,
                    )
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // Hero summary card
            DetailCard {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    FileTypeIcon(d.fileName, d.mimeType)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        if (d.isHls || d.isYoutube) {
                            HlsChip(if (d.isYoutube) "YouTube" else "HLS")
                            Spacer(Modifier.height(4.dp))
                        }
                        Text(d.fileName, style = MaterialTheme.typography.titleMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(14.dp))

                val fraction = item.fraction
                AnimatedVisibility(visible = d.status != DownloadStatus.COMPLETED, enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                    Column {
                        if (fraction != null) {
                            SmoothProgressBar(
                                progress = fraction,
                                color = if (d.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.fillMaxWidth().height(7.dp),
                            )
                        } else if (d.status == DownloadStatus.RUNNING) {
                            LinearProgressIndicator(Modifier.fillMaxWidth().height(7.dp))
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                }
                Text(sizeLine(item), style = MaterialTheme.typography.titleSmall.tabular())
                Text(
                    statusLine(item, queue),
                    style = MaterialTheme.typography.bodyMedium.tabular(),
                    color = if (d.status == DownloadStatus.FAILED) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )

                AnimatedVisibility(visible = LinkRefresh.offerRefresh(d), enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                    Column(Modifier.padding(top = 10.dp)) {
                        Text(
                            "The server refused the link, which usually means it expired. XDM can open the page it came from and pick up a fresh one.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Spacer(Modifier.height(6.dp))
                        Button(onClick = { vm.requestLinkRefresh(d.id) }) {
                            Icon(XdmIcons.Refresh, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Refresh link")
                        }
                    }
                }
            }

            // Quick actions strip
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(horizontal = 2.dp),
            ) {
                if (d.status == DownloadStatus.QUEUED || d.status == DownloadStatus.PAUSED || d.status == DownloadStatus.FAILED) {
                    item {
                        FilledTonalButton(onClick = { vm.startNow(d.id) }) {
                            Icon(XdmIcons.Bolt, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start now")
                        }
                    }
                }
                if (d.status == DownloadStatus.COMPLETED) {
                    item {
                        FilledTonalButton(onClick = { vm.open(context, d) }) {
                            Icon(XdmIcons.OpenInNew, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Open")
                        }
                    }
                    item {
                        OutlinedButton(onClick = { FileActions.share(context, vm.container, d) }) {
                            Icon(XdmIcons.Share, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Share")
                        }
                    }
                    item {
                        OutlinedButton(onClick = { renameOpen = true }) {
                            Icon(XdmIcons.Edit, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Rename")
                        }
                    }
                    if (d.fileName.endsWith(".ts", ignoreCase = true)) {
                        item {
                            FilledTonalButton(onClick = { vm.convertTsToMp4(d) }) {
                                Icon(XdmIcons.Transform, null, Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Convert to MP4")
                            }
                        }
                    }
                }
                item {
                    OutlinedButton(onClick = { FileActions.copyLink(context, d.url) }) {
                        Icon(XdmIcons.ContentCopy, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Copy link")
                    }
                }
            }

            // Live throughput sparkline (only while running and samples exist)
            AnimatedVisibility(visible = d.status == DownloadStatus.RUNNING && speeds.size >= 2) {
                DetailCard {
                    val peak = speeds.maxOrNull() ?: 0L
                    val current = speeds.lastOrNull() ?: 0L
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Transfer speed", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            "Now ${Formatters.speed(current)} · Peak ${Formatters.speed(peak)}",
                            style = MaterialTheme.typography.labelMedium.tabular(),
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    SpeedSparkline(speeds, Modifier.fillMaxWidth().height(56.dp))
                }
            }

            // Connections / Segments card
            DetailCard {
                if (d.isHls) {
                    Text("Segments", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    val total = item.segmentsTotal
                    val done = if (d.status == DownloadStatus.COMPLETED) total else item.segmentsDone
                    Text(
                        if (total > 0) "$done of $total segments downloaded" else "Reading playlist…",
                        style = MaterialTheme.typography.bodyMedium.tabular(),
                    )
                } else if (d.isYoutube) {
                    Text("Parts", style = MaterialTheme.typography.titleSmall)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Video and audio are fetched in chunks of up to 10 MB, one part after the other, then merged into one file. " +
                            "Pausing keeps the bytes already fetched.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Connections", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        val label = if (segments.size > 1) "${segments.size} ranges" else "${effectiveConnections(d)} conn"
                        Text(label, style = MaterialTheme.typography.labelMedium.tabular(), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Spacer(Modifier.height(10.dp))
                    SegmentBar(d.status, d.totalBytes, effectiveConnections(d), segments)
                }
            }

            // File integrity / Checksum verification card for completed files
            if (d.status == DownloadStatus.COMPLETED) {
                ChecksumCard(d = d, vm = vm)
            }

            // Metadata card
            DetailCard {
                Text("Information", style = MaterialTheme.typography.titleSmall)
                Spacer(Modifier.height(6.dp))
                InfoRow("URL", d.url, selectable = true)
                d.sourcePage?.let { InfoRow("Source page", it, selectable = true) }
                InfoRow("Saved to", d.savedPath ?: "${d.fileName} in your save location (when finished)")
                InfoRow("Size", if (d.totalBytes > 0) "${Formatters.bytes(d.totalBytes)} (${d.totalBytes} bytes)" else "Unknown")
                InfoRow("Downloaded", Formatters.bytes(item.downloaded))
                InfoRow("Resume support", when {
                    d.isHls -> "Yes — finished segments are kept"
                    d.isYoutube -> "Yes — the link is looked up again, the bytes already fetched are kept"
                    d.acceptRanges == true -> if (d.totalBytes > 0) "Yes" else "No (unknown size)"
                    d.acceptRanges == false -> "No — single connection, pausing restarts the file"
                    else -> "Not checked yet"
                })
                InfoRow(if (d.isHls) "Parallel segments" else "Connections", effectiveConnections(d).toString())
                d.mimeType?.let { InfoRow("Type", it) }
                InfoRow("Added", Formatters.dateTime(d.createdAt))
                d.completedAt?.let { InfoRow("Completed", Formatters.dateTime(it)) }
                d.error?.let { InfoRow(if (d.status == DownloadStatus.COMPLETED) "Note" else "Error", it) }
            }
        }
    }

    if (confirmDelete) {
        DeleteDialog(d, onDismiss = { confirmDelete = false }) { alsoFile ->
            confirmDelete = false
            vm.delete(d.id, alsoFile)
        }
    }

    if (renameOpen) {
        PublicRenameDialog(d.fileName, onDismiss = { renameOpen = false }) { newName ->
            renameOpen = false
            vm.renameDownload(d, newName)
        }
    }
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) { content() }
    }
}

@Composable
private fun ChecksumCard(d: DownloadEntity, vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var algorithm by remember(d.id) { mutableStateOf(HashAlgorithm.SHA_256) }
    var computing by remember(d.id) { mutableStateOf(false) }
    var progress by remember(d.id) { mutableFloatStateOf(0f) }
    var computedHash by remember(d.id, algorithm) { mutableStateOf<String?>(null) }
    var error by remember(d.id, algorithm) { mutableStateOf<String?>(null) }
    var expected by remember(d.id) { mutableStateOf("") }
    var hashJob by remember { mutableStateOf<Job?>(null) }

    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(XdmIcons.VerifiedUser, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(8.dp))
            Text("File checksum", style = MaterialTheme.typography.titleSmall)
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            HashAlgorithm.entries.forEach { alg ->
                FilterChip(
                    selected = algorithm == alg,
                    onClick = {
                        hashJob?.cancel()
                        computing = false
                        algorithm = alg
                    },
                    label = { Text(alg.label, maxLines = 1, softWrap = false) },
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        if (computing) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                SmoothProgressBar(progress = progress, modifier = Modifier.weight(1f).height(5.dp))
                TextButton(onClick = { hashJob?.cancel(); computing = false }) { Text("Cancel") }
            }
        } else {
            FilledTonalButton(
                onClick = {
                    error = null
                    computedHash = null
                    progress = 0f
                    computing = true
                    hashJob = scope.launch {
                        val res = vm.computeChecksum(d, algorithm) { read, total ->
                            if (total > 0) progress = (read.toFloat() / total).coerceIn(0f, 1f)
                        }
                        computing = false
                        res.onSuccess { computedHash = it }.onFailure { error = it.message ?: "Could not read file" }
                    }
                },
            ) {
                Text(if (computedHash == null) "Calculate ${algorithm.label}" else "Recalculate")
            }
        }
        error?.let {
            Spacer(Modifier.height(6.dp))
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
        computedHash?.let { hash ->
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(start = 12.dp, end = 4.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    SelectionContainer(Modifier.weight(1f)) {
                        Text(hash, style = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace))
                    }
                    IconButton(onClick = { FileActions.copyLink(context, hash) }) {
                        Icon(XdmIcons.ContentCopy, "Copy hash", Modifier.size(18.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = expected,
                onValueChange = { expected = it },
                label = { Text("Compare with expected ${algorithm.label}") },
                singleLine = true,
                trailingIcon = {
                    IconButton(onClick = {
                        val clip = context.getSystemService(ClipboardManager::class.java).primaryClip
                        val text = clip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                        expected = text.trim()
                    }) { Icon(XdmIcons.ContentPaste, "Paste hash") }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (expected.isNotBlank()) {
                val matched = ChecksumCalculator.matches(hash, expected)
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (matched) MaterialTheme.colorScheme.tertiaryContainer else MaterialTheme.colorScheme.errorContainer,
                ) {
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (matched) XdmIcons.CheckCircle else XdmIcons.Warning,
                            null,
                            Modifier.size(18.dp),
                            tint = if (matched) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (matched) "Checksum matches" else "Checksum does not match",
                            style = MaterialTheme.typography.labelLarge,
                            color = if (matched) MaterialTheme.colorScheme.onTertiaryContainer else MaterialTheme.colorScheme.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeedSparkline(samples: List<Long>, modifier: Modifier = Modifier) {
    val lineColor = MaterialTheme.colorScheme.primary
    val fillTop = lineColor.copy(alpha = 0.25f)
    val fillBottom = lineColor.copy(alpha = 0.0f)
    val baseline = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
    Canvas(modifier) {
        if (samples.size < 2) return@Canvas
        val maxVal = samples.maxOrNull()?.coerceAtLeast(1L) ?: 1L
        val stepX = size.width / (samples.size - 1).coerceAtLeast(1)
        val topPad = 4.dp.toPx()
        val usableH = (size.height - topPad * 2).coerceAtLeast(1f)
        drawLine(baseline, Offset(0f, size.height - 1f), Offset(size.width, size.height - 1f), strokeWidth = 1.dp.toPx())

        val strokePath = Path()
        val fillPath = Path()
        samples.forEachIndexed { idx, value ->
            val x = idx * stepX
            val y = topPad + usableH * (1f - (value.toFloat() / maxVal).coerceIn(0f, 1f))
            if (idx == 0) {
                strokePath.moveTo(x, y)
                fillPath.moveTo(x, size.height)
                fillPath.lineTo(x, y)
            } else {
                strokePath.lineTo(x, y)
                fillPath.lineTo(x, y)
            }
        }
        fillPath.lineTo(size.width, size.height)
        fillPath.close()
        drawPath(fillPath, Brush.verticalGradient(listOf(fillTop, fillBottom)))
        drawPath(strokePath, color = lineColor, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round))
    }
}

@Composable
private fun InfoRow(label: String, value: String, selectable: Boolean = false) {
    Column(Modifier.padding(vertical = 6.dp)) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (selectable) SelectionContainer { Text(value, style = MaterialTheme.typography.bodyMedium.tabular()) }
        else Text(value, style = MaterialTheme.typography.bodyMedium.tabular())
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.3f))
}

/**
 * One cell per byte range in file order, filled according to how much of it has been written. Ranges split while
 * downloading add cells, so their number changes as the download goes on.
 */
@Composable
private fun SegmentBar(status: DownloadStatus, total: Long, connections: Int, segments: List<SegmentEntity>) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = MaterialTheme.colorScheme.primary
    Canvas(Modifier.fillMaxWidth().height(16.dp)) {
        // [fraction of the whole file, fraction filled] for each cell
        val cells: List<Pair<Float, Float>> = when {
            status == DownloadStatus.COMPLETED -> List(connections.coerceAtLeast(1)) { 1f / connections.coerceAtLeast(1) to 1f }
            segments.isNotEmpty() && total > 0 && segments.all { it.end >= 0 } ->
                segments.sortedBy { it.start }.map { s ->
                    val len = (s.end - s.start + 1).coerceAtLeast(1)
                    (len.toFloat() / total) to (s.downloaded.toFloat() / len).coerceIn(0f, 1f)
                }
            else -> listOf(1f to 0f)
        }
        // Narrower gaps once there are many cells, so small ranges stay visible.
        val gap = (if (cells.size > 24) 1.dp else 3.dp).toPx()
        val radius = CornerRadius((if (cells.size > 24) 2.dp else 4.dp).toPx())
        val usable = (size.width - gap * (cells.size - 1)).coerceAtLeast(0f)
        var x = 0f
        for ((share, done) in cells) {
            val w = usable * share
            drawRoundRect(track, Offset(x, 0f), Size(w, size.height), radius)
            if (done > 0f) drawRoundRect(fill, Offset(x, 0f), Size(w * done, size.height), radius)
            x += w + gap
        }
    }
}
