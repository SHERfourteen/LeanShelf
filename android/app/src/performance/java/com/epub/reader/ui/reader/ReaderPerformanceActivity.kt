package com.zhongbai233.epub.reader.ui.reader

import android.os.Bundle
import android.view.FrameMetrics
import android.os.Handler
import android.os.HandlerThread
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.lifecycle.lifecycleScope
import com.zhongbai233.epub.reader.RustBridge
import com.zhongbai233.epub.reader.model.*
import kotlinx.coroutines.*
import kotlinx.serialization.json.Json
import org.json.JSONObject
import org.json.JSONArray
import java.io.File
import kotlin.coroutines.resume

/** Compiled only with -PREADER_PERFORMANCE_CHECKS. Uses production scroll rendering. */
class ReaderPerformanceActivity: ComponentActivity() {
    private val decoder=Json {ignoreUnknownKeys=true}
    private val frames=java.util.Collections.synchronizedList(mutableListOf<Double>())
    @Volatile private var measuring=false
    private var baseBook:EpubBook?=null
    private var publication by mutableStateOf<EpubBook?>(null)
    private var current by mutableIntStateOf(0)
    private var revision by mutableIntStateOf(0)
    private var ready=false
    private val report=JSONObject()
    private val layouts=JSONArray()
    private lateinit var path:File
    private fun memory():JSONObject {
        val info=android.os.Debug.MemoryInfo();android.os.Debug.getMemoryInfo(info)
        val status=File("/proc/self/status").readLines()
        fun value(key:String)=status.firstOrNull {it.startsWith("$key:")}?.split(Regex("\\s+"))?.getOrNull(1)?.toLongOrNull()?.times(1024)
        return JSONObject().put("rss_bytes",value("VmRSS") ?: JSONObject.NULL).put("peak_rss_bytes",value("VmHWM") ?: JSONObject.NULL).put("pss_bytes",info.totalPss.toLong()*1024)
    }
    private suspend fun styledWindow(index:Int, neighbours:Boolean):NativeChapterList = withContext(Dispatchers.IO) {
        val source=baseBook!!
        val indices=if(neighbours) (maxOf(0,index-2)..minOf(source.chapters.lastIndex,index+2)).toList() else listOf(index)
        val styles=indices.associateWith { at ->
            source.chapters[at]
            decoder.decodeFromString<NativePresentation>(checkNotNull(RustBridge.nativePresentation(path.path,at,"mixed",true,"[]"))).also {check(it.errors.isEmpty())}
        }
        NativeChapterList(source.chapters,styles)
    }
    private suspend fun prepare(index:Int) {
        val source=baseBook!!
        val styled=styledWindow(index, intent.getBooleanExtra("performance_endurance",false))
        ready=false;current=index;revision++;publication=source.copy(chapters=styled)
        withTimeout(30_000) {while(!ready)delay(10)}
        frame();frame()
    }
    private suspend fun frame() = suspendCancellableCoroutine<Unit> { continuation -> android.view.Choreographer.getInstance().postFrameCallback {if(continuation.isActive)continuation.resume(Unit)} }
    override fun onCreate(savedInstanceState:Bundle?) {
        super.onCreate(savedInstanceState)
        check(!com.zhongbai233.epub.reader.BuildConfig.DEBUG) {"Release build required"}
        com.zhongbai233.epub.reader.i18n.I18n.initialize(this)
        path=File(checkNotNull(getExternalFilesDir(null)),"large-publication.epub")
        val thread=HandlerThread("ReaderFrameMetrics").apply {start()}
        window.addOnFrameMetricsAvailableListener({_,metrics,_->if(measuring)frames.add(metrics.getMetric(FrameMetrics.TOTAL_DURATION)/1_000_000.0)},Handler(thread.looper))
        setContent {MaterialTheme {
            val book=publication
            val renderRevision=revision
            val renderChapter=current
            if(book==null)Text("Preparing local reading benchmark") else key(revision) {
                ScrollModeContent(chapter=book.chapters[current],allChapters=book.chapters,initialChapter=current,fontSize=18f,textColor=Color.Black,linkColor=Color.Blue,bgColor=Color(0xfff5f0e8),fontFamily=FontFamily.Default,onLinkClick={},onTextTapped={},onContentPrepared={if(revision==renderRevision && current==renderChapter)ready=true})
            }
        }}
        lifecycleScope.launch {
            try {
                report.put("baseline_memory",memory());val start=System.nanoTime()
                val loaded=withContext(Dispatchers.IO) {
                    val json=checkNotNull(RustBridge.openBook(path.path));val meta=decoder.decodeFromString<BookMetadataDto>(json)
                    val source=LazyChapterList(meta.chapterCount) {index ->val dto=decoder.decodeFromString<ChapterDto>(checkNotNull(RustBridge.getChapter(path.path,index)));Chapter(dto.title,dto.blocks,dto.sourceHref,dto.images)}
                    source[0];EpubBook(meta.title,source,meta.toc.map {it.title to it.chapterIndex},chapterTitles=meta.chapterTitles)
                }
                report.put("core_and_first_body_ms",(System.nanoTime()-start)/1_000_000.0)
                baseBook=loaded;publication=loaded
                prepare(0)
                report.put("first_content_draw_ms",(System.nanoTime()-start)/1_000_000.0).put("first_content_memory",memory())
                val endurance=intent.getBooleanExtra("performance_endurance",false)
                report.put("scenario",if(endurance) "visible-endurance" else "reader")
                report.put("before_walk_memory",memory())
                val walkStart=minOf(3,loaded.chapters.lastIndex);val walkEnd=minOf(walkStart+200,loaded.chapters.size)
                val walkSamples=JSONArray()
                for(chunk in (walkStart until walkEnd).chunked(25)) {
                    withContext(Dispatchers.IO) {for(index in chunk){loaded.chapters[index];RustBridge.nativePresentation(path.path,index,"mixed",true,"[]")}}
                    walkSamples.put(JSONObject().put("chapters",chunk.last()-walkStart+1).put("memory",memory()))
                }
                report.put("walk_chapters",walkEnd-walkStart).put("walk_memory_samples",walkSamples)
                report.put("after_walk_memory",memory()).put("cache_stats",JSONObject(checkNotNull(RustBridge.chapterCacheStats(path.path)))).put("chapter_count",loaded.chapters.size).put("passed",true)
                val scrollCases=JSONArray()
                for(index in (if(endurance) emptyList() else listOf(minOf(3,loaded.chapters.lastIndex),loaded.chapters.size/2,loaded.chapters.lastIndex).distinct().sorted())) {
                    val before=JSONObject(checkNotNull(RustBridge.chapterCacheStats(path.path))).getInt("body_loads")
                    val begin=System.nanoTime();prepare(index);delay(150)
                    val stats=JSONObject(checkNotNull(RustBridge.chapterCacheStats(path.path)))
                    val extra=stats.getInt("body_loads")-before
                    check(extra<=8) {"Scroll keys eagerly loaded $extra chapter bodies"}
                    scrollCases.put(JSONObject().put("chapter",index).put("ready_ms",(System.nanoTime()-begin)/1_000_000.0).put("extra_body_loads",extra).put("resident",stats.getInt("resident")))
                }
                report.put("scroll_cases",scrollCases)
                delay(750);val steady=JSONArray();repeat(5) {steady.put(memory());delay(150)}
                report.put("steady_memory_samples",steady)
            } catch(error:Throwable) {report.put("passed",false).put("error",error.stackTraceToString())}
            report.put("harness_schema",3).put("run_id",intent.getStringExtra("performance_run")).put("book_sha256",RustBridge.fileHash(path.path)).put("viewport",JSONObject().put("width_pixels",resources.displayMetrics.widthPixels).put("height_pixels",resources.displayMetrics.heightPixels).put("density_dpi",resources.displayMetrics.densityDpi).put("font_scale",resources.configuration.fontScale).put("refresh_rate_hz",window.decorView.display.refreshRate)).put("process_id",android.os.Process.myPid()).put("profile","release").put("layouts",layouts).put("environment","Android emulator; hardware-accelerated production ScrollModeContent")
            File(checkNotNull(getExternalFilesDir(null)),"release-performance.json").writeText(report.toString(2))
            thread.quitSafely()
        }
    }
}
