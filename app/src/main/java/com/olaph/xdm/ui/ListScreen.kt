package com.olaph.xdm.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olaph.xdm.core.BackgroundHelp
import com.olaph.xdm.core.BatteryAdvice
import com.olaph.xdm.core.CategoryFilter
import com.olaph.xdm.core.DownloadListQuery
import com.olaph.xdm.core.DownloadSort
import com.olaph.xdm.core.DownloadStats
import com.olaph.xdm.core.Formatters
import com.olaph.xdm.core.Hold
import com.olaph.xdm.core.LinkRefresh
import com.olaph.xdm.core.RunGate
import com.olaph.xdm.data.AppSettings
import com.olaph.xdm.data.DownloadEntity
import com.olaph.xdm.data.DownloadStatus
import com.olaph.xdm.engine.FileCategory
import com.olaph.xdm.engine.MimeTypes
import com.olaph.xdm.engine.SegmentPlanner
import com.olaph.xdm.media.MediaFiles

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ListScreen(
    vm: MainViewModel,
    filter: Filter,
    onFilterChange: (Filter) -> Unit,
    snackbar: SnackbarHostState,
    sessionBlockedAds: Int = 0,
    onOpenDetail: (Long) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenPrivate: () -> Unit,
    onOpenBatchImport: () -> Unit = { vm.openAddSheet() },
    onOpenBrowser: () -> Unit = {},
) {
    val context = LocalContext.current
    val items by vm.items.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val queue by vm.queueStatus.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val clipboardOffer by vm.clipboardOffer.collectAsStateWithLifecycle()
    val searchQuery by vm.searchQuery.collectAsStateWithLifecycle()
    val categoryFilter by vm.categoryFilter.collectAsStateWithLifecycle()
    val sort = remember(settings.downloadSort) { DownloadSort.fromName(settings.downloadSort) }

    // The exemption is granted in a system screen: look again every time we are back.
    var batteryExempt by remember { mutableStateOf(BackgroundHelp.isExempt(context)) }
    LifecycleResumeEffect(Unit) {
        batteryExempt = BackgroundHelp.isExempt(context)
        onPauseOrDispose {}
    }

    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var categoryBarOpen by rememberSaveable { mutableStateOf(false) }
    var sortMenuOpen by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<DownloadEntity?>(null) }
    var pendingRename by remember { mutableStateOf<DownloadEntity?>(null) }
    var bulkDelete by remember { mutableStateOf<List<DownloadEntity>?>(null) }
    var statsOpen by remember { mutableStateOf(false) }
    var overflow by remember { mutableStateOf(false) }

    val selected by vm.selected.collectAsStateWithLifecycle()
    val deleteProgress by vm.deleteProgress.collectAsStateWithLifecycle()
    val selecting = selected.isNotEmpty()
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f

    val visibleItems = remember(items, filter, searchQuery, categoryFilter, sort) {
        items?.let { list ->
            DownloadListQuery.filterAndSort(
                items = list,
                entityOf = { it.entity },
                statusMatches = { filter.matches(it) },
                searchQuery = searchQuery,
                category = categoryFilter,
                sort = sort,
            )
        }
    }
    val scoped = remember(visibleItems, filter) {
        DeleteScope.inFilter(visibleItems.orEmpty().map { it.entity }, filter)
    }

    BackHandler(enabled = selecting || searchOpen) {
        when {
            selecting -> vm.clearSelection()
            searchOpen -> {
                searchOpen = false
                vm.setSearchQuery("")
            }
        }
    }

    LaunchedEffect(clipboardOffer) {
        val offer = clipboardOffer ?: return@LaunchedEffect
        val result = snackbar.showSnackbar(
            message = "Link in clipboard: ${offer.take(60)}",
            actionLabel = "Download",
            withDismissAction = true,
            duration = SnackbarDuration.Long,
        )
        if (result == SnackbarResult.ActionPerformed) vm.openAddSheet(offer) else vm.dismissClipboardOffer()
    }

    Scaffold(
        topBar = {
            AnimatedContent(
                targetState = selecting,
                transitionSpec = { XdmMotion.crossfade() },
                label = "listTopBar",
            ) { isSelecting ->
                if (isSelecting) {
                    val chosen = items.orEmpty().map { it.entity }.filter { it.id in selected }
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                        title = { Text("${selected.size} selected", style = MaterialTheme.typography.titleMedium.tabular()) },
                        navigationIcon = {
                            IconButton(onClick = { vm.clearSelection() }) { Icon(XdmIcons.Close, "Clear selection") }
                        },
                        actions = {
                            IconButton(onClick = { vm.selectAll(scoped.map { it.id }) }) { Icon(XdmIcons.SelectAll, "Select all") }
                            IconButton(onClick = {
                                val exported = DownloadListQuery.exportLinks(chosen)
                                if (exported.isNotEmpty()) {
                                    FileActions.copyLink(context, exported)
                                    vm.emitMessage("Copied ${chosen.size} link${if (chosen.size == 1) "" else "s"}")
                                }
                            }) { Icon(XdmIcons.ContentCopy, "Copy links") }
                            val completed = chosen.filter { it.status == DownloadStatus.COMPLETED }
                            if (completed.isNotEmpty()) {
                                IconButton(onClick = { FileActions.shareMany(context, vm.container, completed) }) {
                                    Icon(XdmIcons.Share, "Share")
                                }
                            }
                            IconButton(onClick = { bulkDelete = chosen }) { Icon(XdmIcons.Delete, "Delete") }
                        },
                    )
                } else {
                    TopAppBar(
                        colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                        title = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("XDM", style = MaterialTheme.typography.titleLarge)
                                AnimatedVisibility(visible = stats.activeSpeedBytesPerSec > 0L) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = MaterialTheme.colorScheme.primaryContainer,
                                    ) {
                                        Text(
                                            "↓ ${Formatters.speed(stats.activeSpeedBytesPerSec)}",
                                            style = MaterialTheme.typography.labelMedium.tabular(),
                                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        },
                        actions = {
                            IconButton(onClick = {
                                if (searchOpen) {
                                    searchOpen = false
                                    vm.setSearchQuery("")
                                } else {
                                    searchOpen = true
                                }
                            }) {
                                Icon(
                                    if (searchOpen) XdmIcons.Close else XdmIcons.Search,
                                    contentDescription = if (searchOpen) "Close search" else "Search downloads",
                                )
                            }
                            IconButton(onClick = onOpenPrivate) { Icon(XdmIcons.Lock, "Private folder") }
                            IconButton(onClick = onOpenSettings) { Icon(XdmIcons.Settings, "Settings") }
                            Box {
                                IconButton(onClick = { overflow = true }) { Icon(XdmIcons.MoreVert, "More") }
                                DropdownMenu(expanded = overflow, onDismissRequest = { overflow = false }) {
                                    DropdownMenuItem(
                                        text = { Text("Batch import URLs") },
                                        leadingIcon = { Icon(XdmIcons.PlaylistAdd, null) },
                                        onClick = { overflow = false; onOpenBatchImport() },
                                    )
                                    if (stats.runningCount + stats.queuedCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text("Pause all") },
                                            leadingIcon = { Icon(XdmIcons.PauseCircle, null) },
                                            onClick = { overflow = false; vm.pauseAll() },
                                        )
                                    }
                                    if (stats.pausedCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text("Resume all") },
                                            leadingIcon = { Icon(XdmIcons.PlayCircle, null) },
                                            onClick = { overflow = false; vm.resumeAll() },
                                        )
                                    }
                                    if (stats.failedCount > 0) {
                                        DropdownMenuItem(
                                            text = { Text("Retry all failed (${stats.failedCount})") },
                                            leadingIcon = { Icon(XdmIcons.Refresh, null) },
                                            onClick = { overflow = false; vm.retryAllFailed() },
                                        )
                                    }
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Export links (${visibleItems.orEmpty().size})") },
                                        leadingIcon = { Icon(XdmIcons.FileUpload, null) },
                                        enabled = visibleItems.orEmpty().isNotEmpty(),
                                        onClick = {
                                            overflow = false
                                            val exported = DownloadListQuery.exportLinks(visibleItems.orEmpty().map { it.entity })
                                            if (exported.isNotEmpty()) shareText(context, exported)
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("Statistics") },
                                        leadingIcon = { Icon(XdmIcons.BarChart, null) },
                                        onClick = { overflow = false; statsOpen = true },
                                    )
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        text = { Text("Delete all (${filter.label}: ${scoped.size})") },
                                        leadingIcon = { Icon(XdmIcons.DeleteSweep, null) },
                                        enabled = scoped.isNotEmpty() && deleteProgress == null,
                                        onClick = { overflow = false; bulkDelete = scoped },
                                    )
                                }
                            }
                        },
                    )
                }
            }
        },
        floatingActionButton = {
            AnimatedVisibility(visible = !selecting, enter = XdmMotion.fabEnter, exit = XdmMotion.fabExit) {
                FloatingActionButton(
                    onClick = { vm.openAddSheet() },
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = RoundedCornerShape(16.dp),
                ) {
                    Icon(XdmIcons.Add, "Add download")
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
                .fillMaxSize(),
        ) {
            // Expandable inline search field
            AnimatedVisibility(visible = searchOpen, enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                SearchDownloadsBar(
                    query = searchQuery,
                    onQueryChange = vm::setSearchQuery,
                    onClear = { vm.setSearchQuery("") },
                )
            }

            // Single-line compact filter pills + Sort & Category triggers (fits cleanly on 360dp+ without clipping)
            Row(
                Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 6.dp, end = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                LazyRow(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 12.dp, end = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(Filter.entries) { f ->
                        val count = items?.count { f.matches(it.entity.status) } ?: 0
                        val selectedTab = f == filter
                        Surface(
                            onClick = { onFilterChange(f) },
                            shape = RoundedCornerShape(999.dp),
                            color = if (selectedTab) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surface,
                            border = if (selectedTab) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Text(
                                    f.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selectedTab) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    softWrap = false,
                                )
                                if (count > 0) {
                                    Surface(
                                        shape = RoundedCornerShape(999.dp),
                                        color = if (selectedTab) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                                    ) {
                                        Text(
                                            count.toString(),
                                            style = MaterialTheme.typography.labelSmall.tabular(),
                                            color = if (selectedTab) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            softWrap = false,
                                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                IconButton(
                    onClick = { categoryBarOpen = !categoryBarOpen },
                    modifier = Modifier.size(38.dp),
                ) {
                    Icon(
                        XdmIcons.FilterList,
                        contentDescription = "Filter by file type",
                        modifier = Modifier.size(20.dp),
                        tint = if (categoryFilter != CategoryFilter.ALL || categoryBarOpen) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
                Box {
                    IconButton(
                        onClick = { sortMenuOpen = true },
                        modifier = Modifier.size(38.dp),
                    ) {
                        Icon(
                            XdmIcons.Sort,
                            contentDescription = "Sort downloads",
                            modifier = Modifier.size(20.dp),
                            tint = if (sort != DownloadSort.NEWEST) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    DropdownMenu(expanded = sortMenuOpen, onDismissRequest = { sortMenuOpen = false }) {
                        DownloadSort.entries.forEach { option ->
                            DropdownMenuItem(
                                text = { Text(option.label) },
                                trailingIcon = if (sort == option) ({ Icon(XdmIcons.Check, null) }) else null,
                                onClick = { sortMenuOpen = false; vm.setDownloadSort(option) },
                            )
                        }
                    }
                }
            }

            // Expandable file-type filter chips
            AnimatedVisibility(
                visible = categoryBarOpen || categoryFilter != CategoryFilter.ALL,
                enter = XdmMotion.bannerEnter,
                exit = XdmMotion.bannerExit,
            ) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    items(CategoryFilter.entries) { cat ->
                        FilterChip(
                            selected = categoryFilter == cat,
                            onClick = { vm.setCategoryFilter(cat) },
                            label = { Text(cat.label, maxLines = 1, softWrap = false) },
                            shape = RoundedCornerShape(10.dp),
                        )
                    }
                }
            }

            // Contextual active queue & limits strip (compact quick Pause/Resume right under filters)
            val limits = limitsLine(settings, queue)
            val hasQueueControls = stats.runningCount + stats.queuedCount + stats.pausedCount > 0
            AnimatedVisibility(
                visible = hasQueueControls || limits != null,
                enter = XdmMotion.bannerEnter,
                exit = XdmMotion.bannerExit,
            ) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = if (dark) BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)) else null,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                ) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 6.dp, top = 4.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            if (hasQueueControls) {
                                val parts = buildList {
                                    if (stats.runningCount > 0) add("${stats.runningCount} active")
                                    if (stats.queuedCount > 0) add("${stats.queuedCount} queued")
                                    if (stats.pausedCount > 0) add("${stats.pausedCount} paused")
                                }
                                Text(
                                    parts.joinToString(" · "),
                                    style = MaterialTheme.typography.labelMedium.tabular(),
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            if (limits != null) {
                                Text(
                                    limits,
                                    style = MaterialTheme.typography.labelSmall.tabular(),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        if (stats.runningCount + stats.queuedCount > 0) {
                            TextButton(onClick = vm::pauseAll, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Icon(XdmIcons.Pause, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Pause all", maxLines = 1, softWrap = false)
                            }
                        } else if (stats.pausedCount > 0) {
                            TextButton(onClick = vm::resumeAll, contentPadding = PaddingValues(horizontal = 10.dp)) {
                                Icon(XdmIcons.PlayArrow, null, Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Resume all", maxLines = 1, softWrap = false)
                            }
                        }
                    }
                }
            }

            AnimatedVisibility(visible = deleteProgress != null, enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                deleteProgress?.let { p ->
                    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                        Text("Deleting ${p.done} / ${p.total}…", style = MaterialTheme.typography.bodySmall.tabular())
                        Spacer(Modifier.height(4.dp))
                        SmoothProgressBar(
                            progress = if (p.total > 0) p.done.toFloat() / p.total else 0f,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                        )
                    }
                }
            }
            AnimatedVisibility(visible = settings.saveFolderWarning, enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                InfoCard(
                    "The folder you chose for downloads isn't available, so new files go to Download/XDM. Pick another folder in Settings.",
                    actionLabel = "Settings", onAction = onOpenSettings, onDismiss = vm::dismissFolderWarning,
                )
            }
            val showBatteryCard = BatteryAdvice.shouldShowCard(batteryExempt, settings.batteryCardDismissed, items.orEmpty().map { it.entity })
            AnimatedVisibility(visible = showBatteryCard, enter = XdmMotion.bannerEnter, exit = XdmMotion.bannerExit) {
                InfoCard(
                    "Battery saving can stop long downloads in the background; allowing XDM to ignore it keeps them going.",
                    actionLabel = "Allow", onAction = { BackgroundHelp.openBatterySettings(context) }, onDismiss = vm::dismissBatteryCard,
                )
            }

            AnimatedContent(
                targetState = filter,
                transitionSpec = { XdmMotion.tabSlide(forward = targetState.ordinal >= initialState.ordinal) },
                modifier = Modifier.weight(1f).fillMaxWidth(),
                label = "filterTab",
            ) { activeFilter ->
                val tabItems = remember(items, activeFilter, searchQuery, categoryFilter, sort) {
                    items?.let { list ->
                        DownloadListQuery.filterAndSort(
                            items = list,
                            entityOf = { it.entity },
                            statusMatches = { activeFilter.matches(it) },
                            searchQuery = searchQuery,
                            category = categoryFilter,
                            sort = sort,
                        )
                    }
                }
                when {
                    tabItems == null -> Box(Modifier.fillMaxSize())
                    tabItems.isEmpty() -> EmptyState(
                        filter = activeFilter,
                        filtering = searchQuery.isNotBlank() || categoryFilter != CategoryFilter.ALL,
                        onClearFilters = {
                            vm.setSearchQuery("")
                            vm.setCategoryFilter(CategoryFilter.ALL)
                        },
                        onAdd = { vm.openAddSheet() },
                        onOpenBrowser = onOpenBrowser,
                    )
                    else -> LazyColumn(
                        state = rememberLazyListState(),
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(tabItems, key = { it.entity.id }) { item ->
                            DownloadRow(
                                item = item,
                                queue = queue,
                                vm = vm,
                                dark = dark,
                                selecting = selecting,
                                checked = item.entity.id in selected,
                                onClick = {
                                    val d = item.entity
                                    when {
                                        selecting -> vm.toggleSelected(d.id)
                                        // A finished file opens in another app; everything else shows its details.
                                        d.status == DownloadStatus.COMPLETED -> vm.open(context, d)
                                        else -> onOpenDetail(d.id)
                                    }
                                },
                                onLongClick = { if (!selecting) vm.toggleSelected(item.entity.id) },
                                onDelete = { pendingDelete = item.entity },
                                onRename = { pendingRename = item.entity },
                                onDetails = { onOpenDetail(item.entity.id) },
                                modifier = Modifier.animateItem(
                                    fadeInSpec = XdmMotion.fastTween,
                                    placementSpec = XdmMotion.listSpring,
                                    fadeOutSpec = XdmMotion.fastTween,
                                ),
                            )
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { d ->
        DeleteDialog(d, onDismiss = { pendingDelete = null }) { alsoFile ->
            vm.delete(d.id, alsoFile)
            pendingDelete = null
        }
    }

    pendingRename?.let { d ->
        PublicRenameDialog(d.fileName, onDismiss = { pendingRename = null }) { newName ->
            vm.renameDownload(d, newName)
            pendingRename = null
        }
    }

    bulkDelete?.let { list ->
        BulkDeleteDialog(DeleteScope.summarize(list), onDismiss = { bulkDelete = null }) { alsoFiles ->
            vm.deleteDownloads(list.map { it.id }, alsoFiles)
            bulkDelete = null
        }
    }

    if (statsOpen) {
        StatsDialog(stats = stats, sessionBlockedAds = sessionBlockedAds, onDismiss = { statsOpen = false })
    }
}

@Composable
private fun SearchDownloadsBar(query: String, onQueryChange: (String) -> Unit, onClear: () -> Unit) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(XdmIcons.Search, null, Modifier.size(18.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.width(10.dp))
            BasicTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.weight(1f).padding(vertical = 11.dp).focusRequester(focus),
                decorationBox = { inner ->
                    if (query.isEmpty()) Text("Search by file name, URL or type…", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inner()
                },
            )
            if (query.isNotEmpty()) {
                IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                    Icon(XdmIcons.Close, "Clear search", Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun StatsDialog(stats: DownloadStats, sessionBlockedAds: Int, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Download statistics") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StatLine("Total items", stats.totalCount.toString())
                StatLine("Completed", "${stats.completedCount} (${Formatters.bytes(stats.totalCompletedBytes)})")
                StatLine("Active / Queued", "${stats.runningCount} active · ${stats.queuedCount} queued")
                StatLine("Paused / Failed", "${stats.pausedCount} paused · ${stats.failedCount} failed")
                if (stats.activeSpeedBytesPerSec > 0) {
                    StatLine("Current speed", Formatters.speed(stats.activeSpeedBytesPerSec))
                }
                StatLine("Ads blocked (this session)", sessionBlockedAds.toString())
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun StatLine(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.titleSmall.tabular())
    }
}

@Composable
fun PublicRenameDialog(current: String, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var name by remember(current) { mutableStateOf(current) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Rename file") },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                label = { Text("File name") },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(name.trim()) }, enabled = name.isNotBlank() && name.trim() != current) {
                Text("Rename")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Delete all / delete selected. The files really go: there is no undo. */
@Composable
fun BulkDeleteDialog(summary: DeleteSummary, onDismiss: () -> Unit, onConfirm: (alsoFiles: Boolean) -> Unit) {
    var alsoFiles by rememberSaveable { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (summary.count == 1) "Delete 1 download?" else "Delete ${summary.count} downloads?") },
        text = {
            Column {
                if (summary.completedCount > 0) {
                    Text("${summary.completedCount} finished · ${Formatters.bytes(summary.bytesOnDisk)} on disk")
                }
                if (summary.activeCount > 0) {
                    Text("${summary.activeCount} unfinished will be cancelled and their partial data removed.")
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = alsoFiles, onCheckedChange = { alsoFiles = it })
                    Text("Also delete files from storage")
                }
                Text(
                    if (alsoFiles) "The files are deleted permanently. This cannot be undone."
                    else "Only the entries are removed; the files stay in Downloads/XDM.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (alsoFiles) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(alsoFiles) }) { Text("Delete", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep") } },
    )
}

@Composable
private fun EmptyState(
    filter: Filter,
    filtering: Boolean,
    onClearFilters: () -> Unit,
    onAdd: () -> Unit,
    onOpenBrowser: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f),
                modifier = Modifier.size(64.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        if (filtering) XdmIcons.Search else XdmIcons.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(30.dp),
                    )
                }
            }
            Text(
                when {
                    filtering -> "No matching downloads"
                    filter == Filter.ALL -> "No downloads yet"
                    else -> "No ${filter.label.lowercase()} downloads"
                },
                style = MaterialTheme.typography.titleMedium,
            )
            Text(
                when {
                    filtering -> "Try a different search keyword or reset the file type filter."
                    filter == Filter.ALL -> "Paste a link, share from any app, or capture videos with the built-in ad-free browser."
                    else -> "Items in this status will appear here."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            when {
                filtering -> OutlinedButton(onClick = onClearFilters) { Text("Clear filters") }
                filter == Filter.ALL -> Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalButton(onClick = onAdd) {
                        Icon(XdmIcons.Add, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Add link")
                    }
                    OutlinedButton(onClick = onOpenBrowser) {
                        Icon(XdmIcons.Public, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Browser")
                    }
                }
            }
        }
    }
}

@Composable
fun DeleteDialog(d: DownloadEntity, onDismiss: () -> Unit, onConfirm: (deleteFile: Boolean) -> Unit) {
    var alsoFile by rememberSaveable { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Delete download?") },
        text = {
            Column {
                Text(d.fileName, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (d.status == DownloadStatus.COMPLETED) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = alsoFile, onCheckedChange = { alsoFile = it })
                        Text("Also delete the file")
                    }
                } else {
                    Text("Partially downloaded data will be removed.", style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(alsoFile) }) { Text("Delete") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Keep") } },
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DownloadRow(
    item: DownloadItem,
    queue: QueueStatus,
    vm: MainViewModel,
    dark: Boolean,
    selecting: Boolean,
    checked: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onDetails: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val d = item.entity
    val containerColor by animateColorAsState(
        targetValue = if (checked) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerLow,
        animationSpec = androidx.compose.animation.core.tween(XdmMotion.FAST_MS),
        label = "rowColor",
    )
    val border = when {
        checked -> BorderStroke(1.5.dp, MaterialTheme.colorScheme.primary)
        dark -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
        else -> BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
    }
    Card(
        modifier = modifier.fillMaxWidth().combinedClickable(onClick = onClick, onLongClick = onLongClick),
        shape = RoundedCornerShape(16.dp),
        border = border,
        colors = CardDefaults.cardColors(containerColor = containerColor),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
    ) {
        Row(Modifier.padding(start = 12.dp, end = 6.dp, top = 12.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            AnimatedVisibility(
                visible = selecting,
                enter = fadeIn(XdmMotion.fastTween) + expandHorizontally(),
                exit = fadeOut(XdmMotion.fastTween) + shrinkHorizontally(),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = checked, onCheckedChange = { onClick() })
                    Spacer(Modifier.width(2.dp))
                }
            }
            DownloadIcon(d)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (d.isHls || d.isYoutube) {
                        HlsChip(if (d.isYoutube) "YouTube" else "HLS")
                        Spacer(Modifier.width(6.dp))
                    }
                    Text(
                        d.fileName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                }
                if (d.status != DownloadStatus.COMPLETED) {
                    Spacer(Modifier.height(7.dp))
                    val fraction = item.fraction
                    val barColor = when {
                        item.live?.converting == true -> MaterialTheme.colorScheme.tertiary
                        d.status == DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                        d.status == DownloadStatus.PAUSED -> MaterialTheme.colorScheme.secondary
                        else -> MaterialTheme.colorScheme.primary
                    }
                    val trackColor = MaterialTheme.colorScheme.surfaceVariant
                    when {
                        fraction != null -> SmoothProgressBar(
                            progress = fraction,
                            color = barColor,
                            trackColor = trackColor,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                        )
                        d.status == DownloadStatus.RUNNING -> LinearProgressIndicator(
                            color = barColor,
                            trackColor = trackColor,
                            modifier = Modifier.fillMaxWidth().height(5.dp),
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                } else {
                    Spacer(Modifier.height(3.dp))
                }
                Text(
                    sizeLine(item),
                    style = MaterialTheme.typography.bodySmall.tabular().copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    statusLine(item, queue),
                    style = MaterialTheme.typography.bodySmall.tabular(),
                    color = when {
                        d.status == DownloadStatus.FAILED -> MaterialTheme.colorScheme.error
                        d.status == DownloadStatus.RUNNING && (item.live?.bytesPerSecond ?: 0) > 0 -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            AnimatedVisibility(visible = !selecting, enter = fadeIn(XdmMotion.fastTween), exit = fadeOut(XdmMotion.fastTween)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    RowActions(d, vm, onDelete = onDelete, onRename = onRename, onDetails = onDetails)
                }
            }
        }
    }
}

/** A finished video gets its thumbnail, everything else the color-coded file type icon. */
@Composable
private fun DownloadIcon(d: DownloadEntity) {
    if (d.status == DownloadStatus.COMPLETED && MediaFiles.isMedia(d)) {
        MediaThumbnail(d, Modifier.size(width = 72.dp, height = 46.dp)) {
            FileTypeIcon(d.fileName, d.mimeType)
        }
    } else {
        FileTypeIcon(d.fileName, d.mimeType)
    }
}

@Composable
fun RowActions(
    d: DownloadEntity,
    vm: MainViewModel,
    onDelete: () -> Unit,
    onRename: (() -> Unit)? = null,
    onDetails: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    var menu by remember { mutableStateOf(false) }

    AnimatedContent(
        targetState = d.status to LinkRefresh.retryRefreshesLink(d),
        transitionSpec = { XdmMotion.iconSwap() },
        label = "rowActionIcon",
    ) { (status, refreshOnRetry) ->
        val tonalColors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.primary,
        )
        when (status) {
            DownloadStatus.RUNNING, DownloadStatus.QUEUED ->
                FilledTonalIconButton(onClick = { vm.pause(d.id) }, colors = tonalColors, modifier = Modifier.size(38.dp)) {
                    Icon(XdmIcons.Pause, "Pause", Modifier.size(20.dp))
                }
            DownloadStatus.PAUSED ->
                FilledTonalIconButton(onClick = { vm.resume(d.id) }, colors = tonalColors, modifier = Modifier.size(38.dp)) {
                    Icon(XdmIcons.PlayArrow, "Resume", Modifier.size(20.dp))
                }
            DownloadStatus.FAILED, DownloadStatus.CANCELLED ->
                if (refreshOnRetry) {
                    FilledTonalIconButton(onClick = { vm.requestLinkRefresh(d.id) }, colors = tonalColors, modifier = Modifier.size(38.dp)) {
                        Icon(XdmIcons.Refresh, "Refresh link", Modifier.size(20.dp))
                    }
                } else {
                    FilledTonalIconButton(onClick = { vm.retry(d.id) }, colors = tonalColors, modifier = Modifier.size(38.dp)) {
                        Icon(XdmIcons.Refresh, "Retry", Modifier.size(20.dp))
                    }
                }
            DownloadStatus.COMPLETED ->
                FilledTonalIconButton(onClick = { vm.open(context, d) }, colors = tonalColors, modifier = Modifier.size(38.dp)) {
                    Icon(XdmIcons.OpenInNew, "Open", Modifier.size(19.dp))
                }
        }
    }
    Box {
        IconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
            Icon(XdmIcons.MoreVert, "More", Modifier.size(20.dp))
        }
        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
            when (d.status) {
                DownloadStatus.QUEUED, DownloadStatus.PAUSED, DownloadStatus.FAILED -> {
                    DropdownMenuItem(
                        text = { Text("Start now") },
                        leadingIcon = { Icon(XdmIcons.Bolt, null) },
                        onClick = { menu = false; vm.startNow(d.id) },
                    )
                    DropdownMenuItem(
                        text = { Text("Cancel") },
                        leadingIcon = { Icon(XdmIcons.Close, null) },
                        onClick = { menu = false; vm.cancel(d.id) },
                    )
                }
                DownloadStatus.RUNNING -> {
                    DropdownMenuItem(
                        text = { Text("Cancel") },
                        leadingIcon = { Icon(XdmIcons.Close, null) },
                        onClick = { menu = false; vm.cancel(d.id) },
                    )
                }
                DownloadStatus.COMPLETED -> {
                    DropdownMenuItem(
                        text = { Text("Open") },
                        leadingIcon = { Icon(XdmIcons.OpenInNew, null) },
                        onClick = { menu = false; vm.open(context, d) },
                    )
                    DropdownMenuItem(
                        text = { Text("Open with…") },
                        leadingIcon = { Icon(XdmIcons.Apps, null) },
                        onClick = { menu = false; FileActions.openWith(context, vm.container, d) },
                    )
                    DropdownMenuItem(
                        text = { Text("Share file") },
                        leadingIcon = { Icon(XdmIcons.Share, null) },
                        onClick = { menu = false; FileActions.share(context, vm.container, d) },
                    )
                    onRename?.let { rename ->
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(XdmIcons.Edit, null) },
                            onClick = { menu = false; rename() },
                        )
                    }
                    if (d.fileName.endsWith(".ts", ignoreCase = true)) {
                        DropdownMenuItem(
                            text = { Text("Convert to MP4") },
                            leadingIcon = { Icon(XdmIcons.Transform, null) },
                            onClick = { menu = false; vm.convertTsToMp4(d) },
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Move to private folder") },
                        leadingIcon = { Icon(XdmIcons.Lock, null) },
                        onClick = { menu = false; vm.moveToPrivate(d) },
                    )
                }
                else -> Unit
            }
            onDetails?.let { open ->
                DropdownMenuItem(
                    text = { Text("Details & checksum") },
                    leadingIcon = { Icon(XdmIcons.Info, null) },
                    onClick = { menu = false; open() },
                )
            }
            DropdownMenuItem(
                text = { Text("Copy link") },
                leadingIcon = { Icon(XdmIcons.ContentCopy, null) },
                onClick = { menu = false; FileActions.copyLink(context, d.url) },
            )
            if (LinkRefresh.retryRefreshesLink(d)) {
                DropdownMenuItem(
                    text = { Text("Retry with the same link") },
                    leadingIcon = { Icon(XdmIcons.PlayArrow, null) },
                    onClick = { menu = false; vm.retry(d.id) },
                )
            }
            if (LinkRefresh.canRefreshFromPage(d)) {
                DropdownMenuItem(
                    text = { Text("Refresh link") },
                    leadingIcon = { Icon(XdmIcons.Refresh, null) },
                    onClick = { menu = false; vm.requestLinkRefresh(d.id) },
                )
            }
            if (LinkRefresh.canChangeLink(d)) {
                DropdownMenuItem(
                    text = { Text("Change URL…") },
                    leadingIcon = { Icon(XdmIcons.Link, null) },
                    onClick = { menu = false; vm.changeUrlFor.value = d },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                leadingIcon = { Icon(XdmIcons.Delete, null, tint = MaterialTheme.colorScheme.error) },
                onClick = { menu = false; onDelete() },
            )
        }
    }
}

@Composable
fun HlsChip(label: String = "HLS") {
    Surface(shape = RoundedCornerShape(6.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(
            label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onTertiaryContainer,
            maxLines = 1,
            softWrap = false,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
fun FileTypeIcon(name: String, mime: String?, compact: Boolean = false) {
    val category = remember(name, mime) { FileCategory.of(name, mime) }
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val colors = categoryColors(category, dark)
    val icon = iconFor(name, mime)
    val boxSize = if (compact) 36.dp else 46.dp
    val iconSize = if (compact) 19.dp else 22.dp
    Surface(
        shape = RoundedCornerShape(if (compact) 10.dp else 13.dp),
        color = colors.container,
        modifier = Modifier.size(boxSize),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = colors.content, modifier = Modifier.size(iconSize))
        }
    }
}

private fun iconFor(name: String, mime: String?): ImageVector {
    val ext = name.substringAfterLast('.', "").lowercase()
    val type = MimeTypes.forFileName(name) ?: mime.orEmpty()
    return when {
        ext == "apk" -> XdmIcons.Android
        type.startsWith("video/") -> XdmIcons.Movie
        type.startsWith("audio/") -> XdmIcons.MusicNote
        type.startsWith("image/") -> XdmIcons.Image
        ext == "pdf" -> XdmIcons.PictureAsPdf
        ext in setOf("zip", "rar", "7z", "tar", "gz", "bz2", "xz", "iso") -> XdmIcons.FolderZip
        ext in setOf("doc", "docx", "xls", "xlsx", "ppt", "pptx", "txt", "epub", "csv") -> XdmIcons.Description
        else -> XdmIcons.InsertDriveFile
    }
}

// ---- text helpers shared with the detail screen ----

fun sizeLine(item: DownloadItem): String {
    val d = item.entity
    return when {
        d.status == DownloadStatus.COMPLETED -> Formatters.bytes(d.totalBytes)
        d.isHls -> buildString {
            if (item.segmentsTotal > 0) append("${item.segmentsDone} / ${item.segmentsTotal} segments") else append("Reading playlist…")
            if (item.downloaded > 0) append(" · ").append(Formatters.bytes(item.downloaded))
            if (item.total > 0) append(" (~").append(Formatters.bytes(item.total)).append(")")
        }
        item.total > 0 -> "${Formatters.bytes(item.downloaded)} / ${Formatters.bytes(item.total)}" +
            " (${(item.downloaded * 100 / item.total)}%)"
        else -> "${Formatters.bytes(item.downloaded)} / unknown size"
    }
}

fun effectiveConnections(d: DownloadEntity): Int =
    if (d.isHls) d.connections
    else if (d.notResumable || (d.totalBytes in 1 until SegmentPlanner.SPLIT_THRESHOLD)) 1 else d.connections

/** The active speed cap and the schedule in one compact line; null when neither is set. */
fun limitsLine(settings: AppSettings, queue: QueueStatus): String? {
    val parts = buildList {
        if (settings.speedLimitBytesPerSec > 0) add("Speed limit ${Formatters.speed(settings.speedLimitBytesPerSec)}")
        if (settings.scheduleEnabled) {
            when {
                queue.hold == Hold.SCHEDULE -> add("Scheduled: starts at ${queue.startsAt ?: RunGate.clock(settings.scheduleStartMinute)}")
                settings.scheduleStartMinute != settings.scheduleEndMinute ->
                    add("Schedule ${RunGate.clock(settings.scheduleStartMinute)}–${RunGate.clock(settings.scheduleEndMinute)}")
                settings.scheduleOnlyCharging -> add("Only while charging")
            }
        }
    }
    return parts.takeIf { it.isNotEmpty() }?.joinToString(" · ")
}

@Composable
private fun InfoCard(text: String, actionLabel: String, onAction: () -> Unit, onDismiss: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 4.dp)) {
            Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onTertiaryContainer)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onDismiss) { Text("Dismiss") }
                TextButton(onClick = onAction) { Text(actionLabel) }
            }
        }
    }
}

fun statusLine(item: DownloadItem, queue: QueueStatus): String {
    val d = item.entity
    val conn = effectiveConnections(d)
    val connText = when {
        d.isHls -> if (conn == 1) "1 segment at a time" else "$conn parallel segments"
        conn == 1 -> "1 connection"
        else -> "$conn connections"
    }
    val resumeNote = if (d.notResumable && d.status != DownloadStatus.COMPLETED) " · not resumable" else ""
    return when (d.status) {
        DownloadStatus.RUNNING -> {
            val live = item.live
            val speed = live?.bytesPerSecond ?: 0
            if (live?.converting == true) return "${live.convertLabel} ${live.convertPercent}%"
            buildString {
                append(live?.statusText ?: "Downloading")
                if (speed > 0) append(" · ").append(Formatters.speed(speed))
                if (live != null && live.etaSeconds >= 0) append(" · ETA ").append(Formatters.eta(live.etaSeconds))
                append(" · ").append(connText).append(resumeNote)
            }
        }
        DownloadStatus.QUEUED -> when (queue.hold) {
            Hold.WIFI -> "Waiting for Wi-Fi"
            Hold.SCHEDULE -> "Scheduled" + (queue.startsAt?.let { " · starts at $it" } ?: "")
            Hold.CHARGING -> "Waiting for the charger"
            null -> "Queued"
        } + resumeNote
        // A pause by the user has no note; Android's time limit leaves its reason there.
        DownloadStatus.PAUSED -> (d.error ?: "Paused") + resumeNote
        DownloadStatus.COMPLETED -> "Completed" + (d.completedAt?.let { " · ${Formatters.dateTime(it)}" } ?: "") +
            (d.error?.let { "\n$it" } ?: "") // a completed item only carries a non-fatal note
        DownloadStatus.FAILED -> "Failed" + (d.error?.let { ": $it" } ?: "")
        DownloadStatus.CANCELLED -> "Cancelled"
    }
}
