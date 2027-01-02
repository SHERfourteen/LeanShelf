// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader.ui.library

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zhongbai233.epub.reader.BuildConfig
import com.zhongbai233.epub.reader.R
import com.zhongbai233.epub.reader.i18n.I18n
import com.zhongbai233.epub.reader.ui.theme.ReaderGeometry
import com.zhongbai233.epub.reader.viewmodel.ReaderViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AboutScreen(
    onNavigateBack: () -> Unit,
    onExportLogs: () -> String?,
    onCheckUpdate: () -> Unit = {},
    updateChecking: Boolean = false,
    updateMessage: String? = null,
) {
    @Suppress("UNUSED_VARIABLE") val langVersion = I18n.version
    val uriHandler = LocalUriHandler.current
    val vm: ReaderViewModel = viewModel()
    var exportStatus by remember { mutableStateOf<String?>(null) }
    var legalAsset by remember { mutableStateOf<String?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(I18n.t("about.title"), fontWeight = FontWeight.Bold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, I18n.t("about.back"))
                    }
                },
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(padding).padding(horizontal = 24.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Spacer(Modifier.height(12.dp))
            Image(
                painter = painterResource(R.drawable.app_icon),
                contentDescription = stringResource(R.string.app_name),
                contentScale = ContentScale.Fit,
                modifier = Modifier.size(76.dp).clip(ReaderGeometry.Shape),
            )
            Spacer(Modifier.height(12.dp))
            Text(
                text = stringResource(R.string.app_name),
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "v${BuildConfig.APP_VERSION_NAME} · " + I18n.t("about.lean_tagline"),
                fontSize = 13.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = I18n.t("about.lean_based_on_short"),
                fontSize = 12.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )

            Spacer(Modifier.height(20.dp))
            Button(
                onClick = onCheckUpdate,
                enabled = !updateChecking,
                modifier = Modifier.fillMaxWidth(),
                shape = ReaderGeometry.Shape,
                contentPadding = ReaderGeometry.ButtonPadding,
            ) {
                if (updateChecking) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text(I18n.t("update.checking"))
                } else {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(I18n.t("update.check"))
                }
            }
            if (!updateMessage.isNullOrBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    updateMessage,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            val pendingUpdate = vm.updateInfo
            if (pendingUpdate != null) {
                Spacer(Modifier.height(12.dp))
                Surface(
                    shape = ReaderGeometry.Shape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(Modifier.padding(12.dp)) {
                        Text(
                            I18n.tf1("update.new_version", pendingUpdate.tagName),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(8.dp))
                        if (vm.updateDownloading) {
                            LinearProgressIndicator(
                                progress = { vm.updateDownloadProgress / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "${I18n.t("update.downloading")} ${vm.updateDownloadProgress}%",
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else {
                            Button(
                                onClick = { vm.downloadAndInstallUpdate(pendingUpdate) },
                                modifier = Modifier.fillMaxWidth(),
                                shape = ReaderGeometry.Shape,
                                contentPadding = ReaderGeometry.ButtonPadding,
                            ) {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(I18n.t("update.download_update"))
                            }
                        }
                        if (!vm.updateDownloadError.isNullOrBlank()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                vm.updateDownloadError!!,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(
                    onClick = { runCatching { uriHandler.openUri("https://github.com/SHERfourteen/LeanShelf") } },
                    modifier = Modifier.weight(1f),
                    shape = ReaderGeometry.Shape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(I18n.t("about.lean_repo"), fontSize = 12.sp, maxLines = 1)
                }
                OutlinedButton(
                    onClick = { runCatching { uriHandler.openUri("https://github.com/zhongbai2333/RustEpubReader") } },
                    modifier = Modifier.weight(1f),
                    shape = ReaderGeometry.Shape,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 10.dp),
                ) {
                    Text(I18n.t("about.upstream_short"), fontSize = 12.sp, maxLines = 1)
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                TextButton(onClick = { legalAsset = "legal/LICENSE" }) {
                    Text(I18n.t("about.full_license"), fontSize = 12.sp, maxLines = 1)
                }
                TextButton(onClick = { legalAsset = "legal/NOTICE" }) {
                    Text(I18n.t("about.view_notice"), fontSize = 12.sp, maxLines = 1)
                }
                TextButton(onClick = {
                    val path = onExportLogs()
                    exportStatus = if (path != null) I18n.tf1("feedback.export_success", path)
                    else I18n.t("feedback.export_failed_generic")
                }) {
                    Text(I18n.t("feedback.export_logs"), fontSize = 12.sp, maxLines = 1)
                }
            }
            if (!exportStatus.isNullOrBlank()) {
                Spacer(Modifier.height(6.dp))
                Text(
                    exportStatus!!,
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    legalAsset?.let { assetPath ->
        LegalNoticeDialog(assetPath, onDismiss = { legalAsset = null })
    }
}

@Composable
private fun LegalNoticeDialog(assetPath: String, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val content by produceState(initialValue = "", assetPath) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                context.assets.open(assetPath).bufferedReader(Charsets.UTF_8).use { it.readText() }
            }.getOrDefault("")
        }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(I18n.t(if (assetPath.endsWith("NOTICE")) "about.view_notice" else "about.full_license")) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                Text(
                    text = content.ifEmpty { "…" },
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    fontFamily = FontFamily.Monospace,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(I18n.t("common.close")) }
        },
    )
}
