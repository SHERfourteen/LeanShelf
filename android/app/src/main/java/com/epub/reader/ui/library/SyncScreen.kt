package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.ui.reader.GithubAccountContent
import com.zhongbai233.epub.reader.ui.theme.ReaderGeometry
import com.zhongbai233.epub.reader.viewmodel.ReaderViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SyncScreen(vm: ReaderViewModel, onLibrary: () -> Unit = {}, onBack: (() -> Unit)? = null, onSearch: () -> Unit = {}) {
    var tab by rememberSaveable { mutableStateOf(0) }
    val uriHandler = LocalUriHandler.current
    val nearby = vm.nearby
    val githubScroll = rememberScrollState()
    val nearbyScroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(tab) {
        if (tab == 1) {
            if (!nearby.serverRunning && nearby.pin.isEmpty()) nearby.generatePin()
            nearby.discovery.reloadPaired()
        }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                expandedHeight = if (LocalDensity.current.fontScale > 1.3f) 72.dp else 56.dp,
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background),
                title = { Text(I18n.t("sync.multiplatform")) },
                navigationIcon = {
                    onBack?.let {
                        IconButton(onClick = it) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, I18n.t("settings.close"))
                        }
                    }
                },
            )
        },
        bottomBar = { if (onBack == null) HomeNavigation(true, onLibrary, {}, onSearch = onSearch) },
    ) { padding ->
        val layoutDirection = LocalLayoutDirection.current
        // Keep the tab view behind the floating controls, with clearance only
        // at the end of each tab's scrollable content.
        val contentPadding = PaddingValues(
            start = ReaderGeometry.PageInset,
            top = ReaderGeometry.PageInset,
            end = ReaderGeometry.PageInset,
            bottom = ReaderGeometry.PageInset + padding.calculateBottomPadding(),
        )
        Column(Modifier.fillMaxSize().padding(
            start = padding.calculateStartPadding(layoutDirection),
            top = padding.calculateTopPadding(),
            end = padding.calculateEndPadding(layoutDirection),
        )) {
            TabRow(selectedTabIndex = tab) {
                listOf("ui.github_sync", "ui.local_sync").forEachIndexed { index, key ->
                    Tab(selected = tab == index, onClick = { tab = index }, text = { Text(I18n.t(key)) })
                }
            }
            if (tab == 0) Column(Modifier.weight(1f).verticalScroll(githubScroll).padding(contentPadding), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                GithubAccountContent(vm.github, embedded = true)
            }
            else {
                    SharingContent(
                        listState = nearbyScroll,
                        contentPadding = contentPadding,
                        serverRunning = nearby.serverRunning,
                        serverAddr = nearby.serverAddr,
                        pin = nearby.pin,
                        connectAddr = nearby.connectAddr,
                        connectPin = nearby.connectPin,
                        sharingStatus = nearby.status,
                        autoStartSharing = vm.autoStartSharing,
                        pairedDevices = nearby.discovery.paired,
                        discoveredPeers = nearby.discovery.peers,
                        onPinChange = { nearby.pin = it },
                        onConnectAddrChange = { nearby.connectAddr = it },
                        onConnectPinChange = { nearby.connectPin = it },
                        onAutoStartChange = { vm.updateAutoStartSharing(it) },
                        onStartServer = { nearby.startServer() },
                        onStopServer = { nearby.stopServer() },
                        onManualSync = { nearby.manualSync() },
                        onConnectToPeer = { addr, pin, id -> nearby.connect(addr, pin, id) },
                        onStartDiscovery = { nearby.discovery.start() },
                        onRefreshPeers = { nearby.discovery.refresh() },
                        onRemovePaired = { nearby.discovery.remove(it) },
                        onOpenGithubFeedback = {
                            uriHandler.openUri(
                                "https://github.com/SHERfourteen/LeanShelf/issues/new/choose"
                            )
                        },
                    )
            }
        }
    }
}

@Composable
fun SyncMeterContent(meter: org.json.JSONObject?, compact: Boolean = false) {
    if (meter == null || meter.optString("phase").isBlank()) return
    val label = I18n.t(when (meter.optString("phase")) {
        "progress" -> "cloud.phase_progress"
        "uploading" -> "cloud.phase_uploading"
        "downloading" -> "cloud.phase_downloading"
        "deleting" -> "cloud.phase_deleting"
        "saving" -> "cloud.phase_saving"
        else -> "cloud.phase_preparing"
    })
    val completed = meter.optInt("completed")
    val total = meter.optInt("total")
    val context = androidx.compose.ui.platform.LocalContext.current
    val amount = if (meter.optBoolean("bytes")) android.text.format.Formatter.formatShortFileSize(context, completed.toLong()) + " / " + android.text.format.Formatter.formatShortFileSize(context, total.toLong()) else I18n.tf("cloud.processed", completed.toString(), total.toString())
    Column(Modifier.widthIn(max = if (compact) 160.dp else 600.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (total > 0) {
            LinearProgressIndicator(progress = { completed.toFloat() / total }, modifier = Modifier.fillMaxWidth())
            Text(amount, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (!compact && meter.optString("title").isNotBlank()) Text(meter.optString("title"), style = MaterialTheme.typography.bodySmall, maxLines = 2)
    }
}
