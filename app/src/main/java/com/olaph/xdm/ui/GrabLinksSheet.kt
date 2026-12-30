package com.olaph.xdm.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olaph.xdm.browser.BrowserTab
import com.olaph.xdm.browser.BrowserViewModel
import com.olaph.xdm.browser.GrabbedKind
import com.olaph.xdm.browser.GrabbedLink
import com.olaph.xdm.browser.PageLinkGrabber

/** Bottom sheet listing all links/images/media grabbed from the active browser page for batch download. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GrabLinksSheet(
    vm: BrowserViewModel,
    tab: BrowserTab,
    links: List<GrabbedLink>,
    onDismiss: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val initialKind = remember(links) {
        when {
            PageLinkGrabber.filter(links, GrabbedKind.DOWNLOADABLE).isNotEmpty() -> GrabbedKind.DOWNLOADABLE
            PageLinkGrabber.filter(links, GrabbedKind.MEDIA).isNotEmpty() -> GrabbedKind.MEDIA
            PageLinkGrabber.filter(links, GrabbedKind.IMAGES).isNotEmpty() -> GrabbedKind.IMAGES
            else -> GrabbedKind.LINKS
        }
    }
    var kind by remember(links) { mutableStateOf(initialKind) }
    val filtered = remember(links, kind) { PageLinkGrabber.filter(links, kind) }
    var selectedUrls by remember(links, initialKind) {
        mutableStateOf(PageLinkGrabber.filter(links, initialKind).map { it.url }.toSet())
    }
    val vaultReady by vm.vaultReady.collectAsStateWithLifecycle()
    var savePrivate by remember { mutableStateOf(vm.settings.savePrivateByDefault) }
    val chosen = filtered.filter { it.url in selectedUrls }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Grab links on page", style = MaterialTheme.typography.titleLarge)
                    Text(
                        "${links.size} link${if (links.size == 1) "" else "s"} found · cookies & Referer forwarded",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                TextButton(
                    onClick = {
                        val allVisible = filtered.map { it.url }.toSet()
                        selectedUrls = if (chosen.size == filtered.size) selectedUrls - allVisible else selectedUrls + allVisible
                    },
                    enabled = filtered.isNotEmpty(),
                ) {
                    Text(if (chosen.size == filtered.size && filtered.isNotEmpty()) "Clear" else "Select all")
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyRow(
                contentPadding = PaddingValues(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(GrabbedKind.entries) { k ->
                    val count = PageLinkGrabber.filter(links, k).size
                    FilterChip(
                        selected = kind == k,
                        onClick = { kind = k },
                        label = { Text("${k.label} ($count)", maxLines = 1, softWrap = false) },
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            HorizontalDivider()
            if (filtered.isEmpty()) {
                Text(
                    "No items in this category.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(20.dp),
                )
            } else {
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 320.dp)) {
                    items(filtered, key = { it.url }) { link ->
                        val checked = link.url in selectedUrls
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedUrls = if (checked) selectedUrls - link.url else selectedUrls + link.url
                                }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = checked,
                                onCheckedChange = {
                                    selectedUrls = if (checked) selectedUrls - link.url else selectedUrls + link.url
                                },
                            )
                            Spacer(Modifier.width(4.dp))
                            FileTypeIcon(link.fileName, null, compact = true)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(link.fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    link.url,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        HorizontalDivider(Modifier.padding(start = 56.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            PrivateCheckbox(
                checked = savePrivate && vaultReady,
                available = vaultReady,
                onChange = { savePrivate = it },
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                OutlinedButton(
                    onClick = { vm.downloadGrabbedLinks(tab, chosen, startNow = false, isPrivate = savePrivate) },
                    enabled = chosen.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("Queue (${chosen.size})") }
                Button(
                    onClick = { vm.downloadGrabbedLinks(tab, chosen, startNow = true, isPrivate = savePrivate) },
                    enabled = chosen.isNotEmpty(),
                    modifier = Modifier.weight(1f),
                ) { Text("Start (${chosen.size})") }
            }
        }
    }
}
