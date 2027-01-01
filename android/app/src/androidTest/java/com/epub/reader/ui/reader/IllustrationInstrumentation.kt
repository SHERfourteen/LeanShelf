package com.zhongbai233.epub.reader.ui.reader

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.requiredWidth
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.ui.layout.onGloballyPositioned
import android.app.Activity
import android.app.Instrumentation
import android.graphics.BitmapFactory
import android.graphics.Color
import android.os.Bundle
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import com.zhongbai233.epub.reader.RustBridge
import com.zhongbai233.epub.reader.model.*
import kotlinx.serialization.json.Json
import org.json.JSONObject

/** Verifies the actual JNI bridge and Android bitmap decoder on a device. */
class IllustrationInstrumentation : Instrumentation() {
    private var requested: String? = null

    override fun onCreate(arguments: Bundle?) {
        requested = arguments?.getString("check")
        super.onCreate(arguments)
        start()
    }

    override fun onStart() {
        when (val check = requested) {
            "floating-preview", "floating-close" -> FloatingPreviewCheck.run(this, check == "floating-preview")
            "floating" -> FloatingRuntimeChecks.run(this)
            "parity" -> PlatformParityRuntimeChecks.run(this)
            "selection", "selection-reduced" -> ReaderSelectionRuntimeChecks.run(this, check == "selection-reduced")
            "book-opening" -> BookOpeningRuntimeChecks.run(this)
            "navigation" -> ReaderNavigationRuntimeChecks.run(this)
            "large-publication" -> LargePublicationRuntimeChecks.run(this)
            "font-library" -> FontLibraryRuntimeChecks.run(this)
            "first-reader" -> ReaderIntroductionRuntimeChecks.run(this)
            else -> runOnboardedCheck(check)
        }
    }

    private fun runOnboardedCheck(name: String?) {
        val run: () -> Unit = when (name) {
            "punctuation" -> { { PunctuationRuntimeChecks.run(this) } }
            "appearance-linkage" -> { { AppearanceLinkageRuntimeChecks.run(this) } }
            "appearance", "appearance-ambient" -> { { ReadingAppearanceRuntimeChecks.run(this, name == "appearance-ambient") } }
            "book-share" -> { { BookShareRuntimeChecks.run(this) } }
            "i18n" -> { { com.zhongbai233.epub.reader.i18n.I18nRuntimeChecks.run(this) } }
            null, "illustration", "illustrations" -> ::verifyIllustrations
            else -> {
                finish(Activity.RESULT_CANCELED, Bundle().apply { putString("stream", "Unknown reader check: $name") })
                return
            }
        }
        if (targetContext.packageName.startsWith("local.reader.")) {
            targetContext.getSharedPreferences("reader_settings", 0).edit()
                .putBoolean("reader.introduction.v1", true).commit()
        }
        run()
    }

    private fun verifyIllustrations() {
        val report = JSONObject()
        try {
            val path = java.io.File(targetContext.cacheDir, "illustration-fixture.epub")
            context.assets.open("illustrations.epub").use { input -> path.outputStream().use { input.copyTo(it) } }
            check(RustBridge.openBook(path.path) != null)
            val decoder = Json { ignoreUnknownKeys = true }
            var checked = 0
            for (chapterIndex in 0 until 8) {
                val dto = decoder.decodeFromString<ChapterDto>(checkNotNull(RustBridge.getChapter(path.path, chapterIndex)))
                val images = dto.blocks.filterIsInstance<ContentBlock.Image>() + dto.images.map { it.content() }
                check(images.size == 1) { "Chapter $chapterIndex image count ${images.size}" }
                val bytes = android.util.Base64.decode(images.single().data, android.util.Base64.DEFAULT)
                val bitmap = checkNotNull(BitmapFactory.decodeByteArray(bytes, 0, bytes.size))
                val top = bitmap.getPixel(bitmap.width / 2, bitmap.height / 6)
                val middle = bitmap.getPixel(bitmap.width / 2, bitmap.height / 2)
                val bottom = bitmap.getPixel(bitmap.width / 2, bitmap.height * 5 / 6)
                check(Color.red(top) > Color.green(top) + 40)
                check(Color.green(middle) > Color.red(middle) + 30)
                check(Color.blue(bottom) > Color.red(bottom) + 40)
                bitmap.recycle()
                checked++
            }
            report.put("passed", true).put("decoded_images", checked)
        } catch (failure: Throwable) {
            report.put("passed", false).put("error", failure.toString())
        }
        java.io.File(targetContext.cacheDir, "illustration-verification.json").writeText(report.toString(2))
        finish(if (report.optBoolean("passed")) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply { putString("stream", report.toString(2)) })
    }

}
