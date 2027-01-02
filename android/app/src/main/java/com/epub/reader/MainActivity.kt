// Modified from RustEpubReader (Apache-2.0): https://github.com/zhongbai2333/RustEpubReader -- LeanShelf enhancements
package com.zhongbai233.epub.reader

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.zhongbai233.epub.reader.ui.theme.EpubReaderTheme
import com.zhongbai233.epub.reader.viewmodel.ReaderViewModel
import com.zhongbai233.epub.reader.viewmodel.isExternalEpubView

class MainActivity : ComponentActivity() {
    private data class ExternalEpubViewRequest(val uri: String, val sequence: Long)

    private var pendingShareLink by mutableStateOf<String?>(null)
    private var pendingExternalEpubView by mutableStateOf<ExternalEpubViewRequest?>(null)
    private var externalEpubSequence = 0L

    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        pendingShareLink = intent.data?.takeIf { it.scheme == "rustepubreader" }?.toString()
        queueExternalEpubView(intent)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        pendingShareLink = intent?.data?.takeIf { it.scheme == "rustepubreader" }?.toString()
        // Only consume launch intents on initial creation; config changes (rotation) must not re-import.
        if (savedInstanceState == null) queueExternalEpubView(intent)
        enableEdgeToEdge()

        setContent {
            val vm: ReaderViewModel = viewModel()
            LaunchedEffect(vm) {
                // Isolated debug preview uses synthetic text; never opens a user's book.
                if (BuildConfig.DEBUG && packageName.startsWith("local.reader.") && intent.getBooleanExtra("txt_import_preview", false)) {
                    vm.settings.updateLanguage("zh_cn")
                    vm.settings.markReaderIntroductionShown()
                    val sample = java.io.File(cacheDir, "TXT preview.txt")
                    assets.open("txt-preview.txt").use { input -> sample.outputStream().use { input.copyTo(it) } }
                    vm.textImport.open(sample)
                }
                if (BuildConfig.READER_PERFORMANCE_CHECKS && intent.getBooleanExtra("shelf_performance", false)) {
                    Class.forName("com.zhongbai233.epub.reader.ui.reader.ShelfPerformanceHooks")
                        .getMethod("attach", MainActivity::class.java, ReaderViewModel::class.java).invoke(null, this@MainActivity, vm)
                }
            }
            LaunchedEffect(pendingExternalEpubView, vm) {
                pendingExternalEpubView?.let { request ->
                    vm.openExternalEpub(Uri.parse(request.uri))
                    pendingExternalEpubView = null
                }
            }
            val systemDark = androidx.compose.foundation.isSystemInDarkTheme()
            val ambient = com.zhongbai233.epub.reader.ui.reader.automaticReadingAppearance(vm.settings.appearanceLinkage.usesAmbient)
            SideEffect { vm.settings.updateAppearanceSignals(systemDark,ambient.dark,ambient.available) }

            EpubReaderTheme(darkTheme = vm.settings.appearanceLinkage.appDark(systemDark,ambient.dark)) {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    ReaderApp(vm, pendingShareLink) { pendingShareLink = null }
                }
            }
        }
    }

    private fun queueExternalEpubView(intent: android.content.Intent?) {
        val data = intent?.data ?: return
        if (isExternalEpubView(intent.action, data.scheme, intent.type, data.toString())) {
            externalEpubSequence++
            pendingExternalEpubView = ExternalEpubViewRequest(data.toString(), externalEpubSequence)
        }
    }
}
