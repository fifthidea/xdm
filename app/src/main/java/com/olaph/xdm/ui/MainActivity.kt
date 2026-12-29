package com.olaph.xdm.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.olaph.xdm.XdmApp
import com.olaph.xdm.browser.BrowserPage
import com.olaph.xdm.browser.BrowserViewModel
import com.olaph.xdm.service.DownloadService

// A FragmentActivity because BiometricPrompt (private folder unlock) needs one.
class MainActivity : FragmentActivity() {
    private val vm: MainViewModel by viewModels()
    private val browserVm: BrowserViewModel by viewModels()
    private val permissions =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null) {
            requestRuntimePermissions(this, permissions::launch)
            handle(intent)
        }
        setContent { XdmRoot(vm, browserVm) }
    }

    // Opening the app (also from the "ready to resume" notification) lets queued downloads run and carries on what
    // Android's background time limit paused; coming back from the background counts as well.
    override fun onStart() {
        super.onStart()
        (application as XdmApp).container.onAppVisible()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        when (intent?.action) {
            ACTION_OPEN_PRIVATE -> vm.openPrivateRequest.value = true
            ACTION_OPEN_DOWNLOAD -> intent.getLongExtra(DownloadService.EXTRA_ID, -1).takeIf { it > 0 }?.let { vm.openDownload(it) }
            ACTION_REFRESH_LINK -> intent.getLongExtra(DownloadService.EXTRA_ID, -1).takeIf { it > 0 }?.let { vm.requestLinkRefresh(it) }
        }
    }

    companion object {
        /** From a private download's notification: show the private folder (which asks for the PIN). */
        const val ACTION_OPEN_PRIVATE = "com.olaph.xdm.OPEN_PRIVATE"

        /** From the share sheet's duplicate dialog: show the details of the download that is already in the list. */
        const val ACTION_OPEN_DOWNLOAD = "com.olaph.xdm.OPEN_DOWNLOAD"

        /** From a failed download's notification: open its page in the browser to capture a fresh link. */
        const val ACTION_REFRESH_LINK = "com.olaph.xdm.REFRESH_LINK"
    }

    // Clipboard reads are only allowed once the window has focus (Android 10+).
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) vm.checkClipboard(this)
    }
}

/**
 * Asks for what XDM needs at runtime: notifications on API 33+, and on API 26-28 write access to the
 * public Download folder (MediaStore on 29+ needs no permission).
 */
internal fun requestRuntimePermissions(activity: ComponentActivity, launch: (Array<String>) -> Unit) {
    val wanted = buildList {
        if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
        if (Build.VERSION.SDK_INT < 29) add(Manifest.permission.WRITE_EXTERNAL_STORAGE)
    }.filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }
    if (wanted.isNotEmpty()) launch(wanted.toTypedArray())
}

private const val ROUTE_LIST = "list"
private const val ROUTE_DETAIL = "detail"
private const val ROUTE_SETTINGS = "settings"
private const val ROUTE_BROWSER = "browser"
private const val ROUTE_PRIVATE = "private"

@Composable
fun XdmRoot(vm: MainViewModel, browser: BrowserViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val stats by vm.stats.collectAsStateWithLifecycle()
    val showSheet by vm.showAddSheet.collectAsStateWithLifecycle()
    val sheetPrefill by vm.addSheetPrefill.collectAsStateWithLifecycle()
    val vaultReady by vm.vaultReady.collectAsStateWithLifecycle()
    val openPrivate by vm.openPrivateRequest.collectAsStateWithLifecycle()

    XdmTheme(settings.theme, useDynamicColor = settings.useDynamicColor) {
        var route by rememberSaveable { mutableStateOf(ROUTE_LIST) }
        // Where detail/settings return to (they can be opened from either bottom tab).
        var backRoute by rememberSaveable { mutableStateOf(ROUTE_LIST) }
        var detailId by rememberSaveable { mutableLongStateOf(-1L) }
        var filter by rememberSaveable { mutableStateOf(Filter.ALL) }
        var initialBatchMode by rememberSaveable { mutableStateOf(false) }
        val snackbar = remember { SnackbarHostState() }
        val stateHolder = rememberSaveableStateHolder()

        // Files the app may not delete itself (e.g. left over from a previous install): one system dialog for all.
        val systemDelete = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
            vm.onSystemDeleteResult(it.resultCode == Activity.RESULT_OK)
        }
        LaunchedEffect(vm) {
            vm.events.collect { e ->
                when (e) {
                    is MainViewModel.Event.Message -> snackbar.showSnackbar(e.text, duration = SnackbarDuration.Long)
                    is MainViewModel.Event.SystemDelete -> systemDelete.launch(IntentSenderRequest.Builder(e.request).build())
                }
            }
        }

        LaunchedEffect(openPrivate) {
            if (openPrivate) {
                vm.openPrivateRequest.value = false
                route = ROUTE_PRIVATE
            }
        }

        val openDownload by vm.openDownloadRequest.collectAsStateWithLifecycle()
        LaunchedEffect(openDownload) {
            val id = openDownload ?: return@LaunchedEffect
            vm.openDownloadRequest.value = null
            detailId = id
            backRoute = ROUTE_LIST
            route = ROUTE_DETAIL
        }

        // Start loading adblock filter lists only when the user enters the Browser tab.
        LaunchedEffect(route) {
            if (route == ROUTE_BROWSER) vm.container.ensureFilterListsLoaded()
        }

        // Downloads started in the browser open the same add sheet as every other entry point.
        DisposableEffect(browser) {
            browser.downloadHandler = {
                initialBatchMode = false
                vm.openAddSheet(it)
            }
            onDispose { browser.downloadHandler = null }
        }

        // "Refresh link": the browser opens the download's page; a matching file or HLS stream becomes the new link
        // automatically, and anything the user picks is offered as one.
        DisposableEffect(browser) {
            browser.refreshHandler = { id, capture ->
                vm.offerReplacement(id, capture.url, capture.headers, capture.pageUrl)
                route = ROUTE_LIST
            }
            browser.autoRefreshHandler = { id, capture, probe ->
                vm.applyRefreshedLink(id, capture.url, capture.headers, capture.pageUrl, probe)
                route = ROUTE_LIST
            }
            browser.hlsRefreshHandler = { id, capture ->
                vm.applyRefreshedHlsLink(id, capture)
                route = ROUTE_LIST
            }
            onDispose { browser.refreshHandler = null; browser.autoRefreshHandler = null; browser.hlsRefreshHandler = null }
        }
        val refreshRequest by vm.linkRefreshRequest.collectAsStateWithLifecycle()
        LaunchedEffect(refreshRequest) {
            val req = refreshRequest ?: return@LaunchedEffect
            vm.linkRefreshRequest.value = null
            browser.startRefresh(req.download, req.hlsSignature)
            route = ROUTE_BROWSER
        }
        val changeUrlFor by vm.changeUrlFor.collectAsStateWithLifecycle()
        changeUrlFor?.let { d ->
            ChangeUrlDialog(
                d,
                onDismiss = { vm.changeUrlFor.value = null },
                onCheck = { url -> vm.changeUrlFor.value = null; vm.offerReplacement(d.id, url) },
            )
        }
        val replacement by vm.replacement.collectAsStateWithLifecycle()
        replacement?.let { ReplacementDialog(it, onConfirm = vm::confirmReplacement, onDismiss = vm::dismissReplacement) }

        // Route group: bottom-tab shell (Downloads / Browser) vs pushed sub-screens (Detail / Settings / Private).
        val topShell = route == ROUTE_LIST || route == ROUTE_BROWSER
        AnimatedContent(
            targetState = if (topShell) "shell" else route,
            transitionSpec = {
                val pushing = targetState != "shell"
                if (initialState == "shell" || targetState == "shell") XdmMotion.screenSlide(forward = pushing)
                else XdmMotion.crossfade()
            },
            label = "rootRoute",
        ) { current ->
            when (current) {
                ROUTE_DETAIL -> {
                    BackHandler { route = backRoute }
                    DetailScreen(vm, detailId, snackbar = snackbar, onBack = { route = backRoute })
                }
                ROUTE_SETTINGS -> {
                    BackHandler { route = backRoute }
                    SettingsScreen(vm, snackbar = snackbar, onBack = { route = backRoute })
                }
                ROUTE_PRIVATE -> {
                    BackHandler { route = ROUTE_LIST }
                    PrivateScreen(onBack = { route = ROUTE_LIST })
                }
                else -> {
                    val inBrowser = route == ROUTE_BROWSER
                    // The browser walks its own history first; only when that is exhausted does back leave it.
                    BackHandler(enabled = inBrowser) { if (!browser.handleBack()) route = ROUTE_LIST }
                    val showNav = !inBrowser || browser.page == BrowserPage.TAB
                    val activeCount = stats.runningCount + stats.queuedCount
                    Scaffold(
                        snackbarHost = { if (inBrowser) SnackbarHost(snackbar) },
                        bottomBar = {
                            AnimatedVisibility(
                                visible = showNav,
                                enter = fadeIn(XdmMotion.fastTween) + slideInVertically(XdmMotion.offsetTween) { it },
                                exit = fadeOut(XdmMotion.fastTween) + slideOutVertically(XdmMotion.offsetTween) { it },
                            ) {
                                NavigationBar(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                                    tonalElevation = 0.dp,
                                ) {
                                    NavigationBarItem(
                                        selected = !inBrowser,
                                        onClick = { route = ROUTE_LIST },
                                        icon = {
                                            BadgedBox(badge = {
                                                if (activeCount > 0) {
                                                    Badge { Text(if (activeCount > 99) "99+" else activeCount.toString()) }
                                                }
                                            }) {
                                                Icon(XdmIcons.Download, null)
                                            }
                                        },
                                        label = { Text("Downloads") },
                                    )
                                    NavigationBarItem(
                                        selected = inBrowser,
                                        onClick = { route = ROUTE_BROWSER },
                                        icon = { Icon(XdmIcons.Public, null) },
                                        label = { Text("Browser") },
                                    )
                                }
                            }
                        },
                    ) { padding ->
                        Box(Modifier.padding(padding).consumeWindowInsets(padding)) {
                            AnimatedContent(
                                targetState = inBrowser,
                                transitionSpec = { XdmMotion.crossfade() },
                                label = "bottomTab",
                            ) { browserTab ->
                                if (browserTab) {
                                    stateHolder.SaveableStateProvider(ROUTE_BROWSER) {
                                        BrowserScreen(browser, onOpenSettings = { backRoute = ROUTE_BROWSER; route = ROUTE_SETTINGS })
                                    }
                                } else {
                                    stateHolder.SaveableStateProvider(ROUTE_LIST) {
                                        ListScreen(
                                            vm,
                                            filter = filter,
                                            onFilterChange = { filter = it },
                                            snackbar = snackbar,
                                            sessionBlockedAds = browser.sessionBlocked,
                                            onOpenDetail = { detailId = it; backRoute = ROUTE_LIST; route = ROUTE_DETAIL },
                                            onOpenSettings = { backRoute = ROUTE_LIST; route = ROUTE_SETTINGS },
                                            onOpenPrivate = { route = ROUTE_PRIVATE },
                                            onOpenBatchImport = {
                                                initialBatchMode = true
                                                vm.openAddSheet()
                                            },
                                            onOpenBrowser = { route = ROUTE_BROWSER },
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        if (showSheet) {
            AddDownloadSheet(
                container = vm.container,
                prefill = sheetPrefill,
                defaultConnections = settings.connections,
                privateAvailable = vaultReady,
                defaultPrivate = settings.savePrivateByDefault,
                startInBatchMode = initialBatchMode && sheetPrefill == null,
                onDismiss = {
                    initialBatchMode = false
                    vm.closeAddSheet()
                },
                onAdded = {
                    initialBatchMode = false
                    vm.closeAddSheet()
                },
                onBatchAdded = { count ->
                    initialBatchMode = false
                    vm.closeAddSheet()
                    vm.emitMessage("Added $count download${if (count == 1) "" else "s"}")
                },
                onYoutube = {
                    initialBatchMode = false
                    vm.openYoutube(it)
                },
                onOpenExisting = vm::openDownload,
            )
        }

        // The browser's download button on a YouTube page asks for the same sheet.
        DisposableEffect(browser) {
            browser.youtubeHandler = { vm.openYoutube(it) }
            onDispose { browser.youtubeHandler = null }
        }
        val youtubeLink by vm.youtubeLink.collectAsStateWithLifecycle()
        val context = LocalContext.current
        youtubeLink?.let { link ->
            YoutubeSheet(
                container = vm.container,
                link = link,
                defaultQuality = settings.youtubeQuality,
                connections = settings.connections,
                privateAvailable = vaultReady,
                defaultPrivate = settings.savePrivateByDefault,
                onDismiss = vm::closeYoutube,
                onDone = {
                    vm.closeYoutube()
                    Toast.makeText(context, it, Toast.LENGTH_SHORT).show()
                },
                onOpenExisting = vm::openDownload,
            )
        }
    }
}
