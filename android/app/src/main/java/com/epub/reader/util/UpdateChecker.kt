package com.zhongbai233.epub.reader.util

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.Signature
import android.os.Build
import android.util.Log
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import java.util.Locale

/**
 * GitHub Release 更新检查与校验安装器。
 * 通过 GitHub API 获取最新 release，下载 APK 及 SHA256SUMS.txt / SIGNING-CERT.txt，
 * 双重校验 APK 摘要与签名证书指纹后才交给系统安装器。
 */
object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val OWNER = "SHERfourteen"
    private const val REPO = "LeanShelf"
    private const val API_URL = "https://api.github.com/repos/$OWNER/$REPO/releases/latest"
    private const val USER_AGENT = "LeanShelf-Android"
    private const val TIMEOUT_MS = 10_000
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    private const val SUMS_ASSET = "SHA256SUMS.txt"
    private const val CERT_ASSET = "SIGNING-CERT.txt"

    /** CN=LeanShelf official release key (defense-in-depth pinned fingerprint). */
    const val expectedSignerSha256 = "896016ed5c431936a9562151aa572a0eece334720ca3056252a036346692cc97"

    data class UpdateInfo(
        val tagName: String,
        val releaseName: String,
        val githubDownloadUrl: String,
        val sha256SumsUrl: String? = null,
        val signingCertUrl: String? = null,
    )

    data class Outcome(val info: UpdateInfo?, val failed: Boolean)

    /**
     * 检查是否有新版本，区分「已是最新」与「检查失败」。
     */
    suspend fun check(currentVersion: String): Outcome = withContext(Dispatchers.IO) {
        try {
            val conn = URL(API_URL).openConnection() as HttpURLConnection
            conn.requestMethod = "GET"
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            conn.setRequestProperty("User-Agent", USER_AGENT)
            conn.connectTimeout = TIMEOUT_MS
            conn.readTimeout = TIMEOUT_MS

            if (conn.responseCode != 200) {
                Log.w(TAG, "GitHub API returned ${conn.responseCode}")
                conn.disconnect()
                return@withContext Outcome(null, failed = true)
            }

            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            val json = JSONObject(body)
            val tagName = json.optString("tag_name", "")
            val releaseName = json.optString("name", "")

            if (json.optBoolean("draft") || json.optBoolean("prerelease") || !isNewerRelease(tagName, currentVersion)) {
                return@withContext Outcome(null, failed = false)
            }

            val releasePageUrl = "https://github.com/$OWNER/$REPO/releases/tag/$tagName"
            val assets = json.optJSONArray("assets")
            val candidates = if (assets == null) emptyList() else (0 until assets.length()).map { i ->
                val asset = assets.getJSONObject(i)
                asset.optString("name", "") to asset.optString("browser_download_url", "")
            }
            val githubDownloadUrl = matchingApk(candidates, Build.SUPPORTED_ABIS.toList())
            val resolvedGithubUrl = githubDownloadUrl?.takeIf { it.isNotBlank() } ?: releasePageUrl
            val sha256SumsUrl = assetUrl(candidates, SUMS_ASSET)
            val signingCertUrl = assetUrl(candidates, CERT_ASSET)

            Outcome(
                UpdateInfo(
                    tagName = tagName,
                    releaseName = releaseName,
                    githubDownloadUrl = resolvedGithubUrl,
                    sha256SumsUrl = sha256SumsUrl,
                    signingCertUrl = signingCertUrl,
                ),
                failed = false
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to check for updates", e)
            Outcome(null, failed = true)
        }
    }

    /**
     * 检查是否有新版本。
     * @param currentVersion 当前版本号，如 "1.0.0"
     * @return UpdateInfo if a new version is available, null otherwise
     */
    suspend fun checkForUpdate(currentVersion: String): UpdateInfo? = check(currentVersion).info

    /** Parse sha256sum -c compatible "<hex>  <filename>" lines. */
    fun parseSha256Sums(content: String): Map<String, String> {
        val entry = Regex("^\\\\?([0-9a-fA-F]{64})[ \\t]+\\*?(.+)$")
        val result = LinkedHashMap<String, String>()
        content.lineSequence().forEach { raw ->
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) return@forEach
            val match = entry.matchEntire(line) ?: return@forEach
            val fileName = match.groupValues[2].trim()
            if (fileName.isNotEmpty()) {
                result[fileName] = match.groupValues[1].lowercase(Locale.ROOT)
            }
        }
        return result
    }

    /** Extract the SHA-256 certificate digest printed by apksigner verify --print-certs. */
    fun parseCertFingerprint(content: String): String? {
        val digest = Regex("SHA-256\\s+digest\\s*:\\s*([0-9a-fA-F: ]+)", RegexOption.IGNORE_CASE)
        content.lineSequence().forEach { line ->
            val match = digest.find(line) ?: return@forEach
            val normalized = normalizeFingerprint(match.groupValues[1])
            if (normalized.length == 64 && normalized.all { it in '0'..'9' || it in 'a'..'f' }) {
                return normalized
            }
        }
        return null
    }

    internal fun normalizeFingerprint(raw: String): String =
        raw.trim().lowercase(Locale.ROOT).replace(":", "").replace(" ", "")

    /** Defense-in-depth: both SIGNING-CERT.txt and the APK certificate must match this key. */
    internal fun expectedSignerMatches(fingerprint: String?): Boolean =
        fingerprint != null && normalizeFingerprint(fingerprint) == expectedSignerSha256

    internal fun apkFileName(url: String): String =
        url.substringBefore('?').substringBefore('#').substringAfterLast('/')

    private fun assetUrl(assets: List<Pair<String, String>>, name: String): String? =
        assets.firstOrNull { it.first == name }?.second
            ?.takeIf { it.startsWith("https://") && it.isNotBlank() }

    /**
     * Download the ABI-matched APK plus its checksum and signing certificate, verify both,
     * and return the verified APK. Any mismatch or IO error deletes the APK and throws.
     */
    suspend fun downloadAndVerify(
        context: Context,
        info: UpdateInfo,
        onProgress: (Int) -> Unit,
    ): File = withContext(Dispatchers.IO) {
        val apkUrl = info.githubDownloadUrl
        val sumsUrl = info.sha256SumsUrl
        val certUrl = info.signingCertUrl
        require(apkUrl.startsWith("https://") && apkUrl.substringBefore('?').endsWith(".apk", ignoreCase = true)) {
            "Missing verified HTTPS APK asset URL"
        }
        requireNotNull(sumsUrl) { "Missing verified $SUMS_ASSET asset URL" }
        requireNotNull(certUrl) { "Missing verified $CERT_ASSET asset URL" }
        require(sumsUrl.startsWith("https://") && certUrl.startsWith("https://")) {
            "Verification assets must be downloaded over HTTPS"
        }

        val apkName = apkFileName(apkUrl)
        val sums = parseSha256Sums(fetchText(sumsUrl))
        val expectedSum = sums[apkName]
            ?: throw SecurityException("$SUMS_ASSET has no entry for $apkName")
        val certFingerprint = parseCertFingerprint(fetchText(certUrl))
            ?: throw SecurityException("$CERT_ASSET has no SHA-256 digest")
        if (!expectedSignerMatches(certFingerprint)) {
            throw SecurityException("$CERT_ASSET signer fingerprint does not match the official release key")
        }

        val outDir = File(context.cacheDir, "updates").apply { mkdirs() }
        val apkFile = File(outDir, "update-${System.currentTimeMillis()}.apk")
        try {
            downloadToFile(apkUrl, apkFile, onProgress)
            val actualSum = sha256OfFile(apkFile)
            if (!actualSum.equals(expectedSum, ignoreCase = true)) {
                throw SecurityException("APK SHA-256 mismatch: expected $expectedSum, got $actualSum")
            }
            val apkSigner = apkSigningCertSha256(context, apkFile)
                ?: throw SecurityException("APK has no readable signing certificate")
            if (!expectedSignerMatches(apkSigner)) {
                throw SecurityException("APK signer SHA-256 $apkSigner does not match the official release key")
            }
            apkFile
        } catch (e: Exception) {
            apkFile.delete()
            throw e
        }
    }

    /** Launch the system installer for an APK already verified by downloadAndVerify. */
    fun installVerifiedApk(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.exports", file)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, APK_MIME_TYPE)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    private fun openHttps(url: String): HttpURLConnection {
        require(url.startsWith("https://")) { "Refusing non-HTTPS download: $url" }
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.connectTimeout = TIMEOUT_MS
        conn.readTimeout = TIMEOUT_MS
        conn.instanceFollowRedirects = true
        conn.connect()
        check(conn.url.protocol == "https") { "Redirect left HTTPS: ${conn.url}" }
        return conn
    }

    private fun fetchText(url: String): String {
        val conn = openHttps(url)
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $url")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadToFile(url: String, target: File, onProgress: (Int) -> Unit) {
        val conn = openHttps(url)
        try {
            if (conn.responseCode != 200) throw IOException("HTTP ${conn.responseCode} for $url")
            val total = conn.contentLengthLong
            var downloaded = 0L
            var lastPercent = -1
            conn.inputStream.use { input ->
                target.outputStream().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (total > 0) {
                            val percent = (downloaded * 100 / total).toInt().coerceIn(0, 100)
                            if (percent != lastPercent) {
                                lastPercent = percent
                                onProgress(percent)
                            }
                        }
                    }
                }
            }
            if (total <= 0) onProgress(100)
        } catch (e: Exception) {
            target.delete()
            throw e
        } finally {
            conn.disconnect()
        }
    }

    private fun sha256OfFile(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHex()
    }

    private fun ByteArray.toHex(): String =
        joinToString("") { (it.toInt() and 0xff).toString(16).padStart(2, '0') }

    @Suppress("DEPRECATION")
    private fun apkSigningCertSha256(context: Context, file: File): String? {
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = context.packageManager.getPackageArchiveInfo(file.absolutePath, flags) ?: return null
        val signatures: Array<Signature> = when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.P -> {
                val info = archive.signingInfo
                when {
                    info == null -> emptyArray()
                    info.hasMultipleSigners() -> info.apkContentsSigners
                    else -> info.signingCertificateHistory
                }
            }
            else -> archive.signatures ?: emptyArray()
        }
        if (signatures.size != 1) return null
        return MessageDigest.getInstance("SHA-256").digest(signatures[0].toByteArray()).toHex()
    }
}
