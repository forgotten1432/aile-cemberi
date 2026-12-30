package com.ailecemberi.app.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import com.ailecemberi.app.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL

data class AppReleaseInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val changelogUg: String,
    val publishedAt: String
)

enum class UpdateStatus {
    IDLE,
    CHECKING,
    UP_TO_DATE,
    AVAILABLE,
    DOWNLOADING,
    READY_TO_INSTALL,
    NEEDS_INSTALL_PERMISSION,
    ERROR
}

data class AppUpdateState(
    val status: UpdateStatus = UpdateStatus.IDLE,
    val currentVersionName: String = BuildConfig.VERSION_NAME,
    val currentVersionCode: Int = BuildConfig.VERSION_CODE,
    val availableRelease: AppReleaseInfo? = null,
    val downloadProgress: Float = 0f,
    val downloadedFilePath: String? = null,
    val statusMessageUg: String = "",
    val dismissedBannerVersion: Int = 0
)

/**
 * Automatic over-the-air APK update checker and in-app installer powered by GitHub Releases.
 * Primary: https://github.com/forgotten1432/aile-cemberi/releases/latest/download/version.json (no API rate limits)
 * Fallback: https://api.github.com/repos/forgotten1432/aile-cemberi/releases/latest (works even without version.json)
 */
object AppUpdateManager {
    const val GITHUB_OWNER = "forgotten1432"
    const val GITHUB_REPO = "aile-cemberi"

    private const val GITHUB_LATEST_MANIFEST_URL =
        "https://github.com/$GITHUB_OWNER/$GITHUB_REPO/releases/latest/download/version.json"
    private const val GITHUB_UPDATES_BRANCH_MANIFEST_URL =
        "https://raw.githubusercontent.com/$GITHUB_OWNER/$GITHUB_REPO/updates/version.json"
    private const val GITHUB_RELEASES_API_URL =
        "https://api.github.com/repos/$GITHUB_OWNER/$GITHUB_REPO/releases/latest"

    private val _state = MutableStateFlow(AppUpdateState())
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()

    @Volatile
    private var lastAutoCheckMs: Long = 0L

    fun dismissBanner() {
        val ver = _state.value.availableRelease?.versionCode ?: return
        _state.value = _state.value.copy(dismissedBannerVersion = ver)
    }

    suspend fun checkForUpdates(silent: Boolean = true) {
        val now = System.currentTimeMillis()
        if (silent && now - lastAutoCheckMs < 15 * 60_000L && _state.value.status != UpdateStatus.IDLE) {
            return
        }
        lastAutoCheckMs = now

        if (!silent) {
            _state.value = _state.value.copy(
                status = UpdateStatus.CHECKING,
                statusMessageUg = "يېڭى نەشرى تەكشۈرۈلۈۋاتىدۇ..."
            )
        }

        val release = withContext(Dispatchers.IO) {
            fetchManifestFromUrl(GITHUB_LATEST_MANIFEST_URL)
                ?: fetchManifestFromUrl(GITHUB_UPDATES_BRANCH_MANIFEST_URL)
                ?: fetchReleaseFromGitHubApi()
        }
        if (release == null) {
            if (!silent) {
                _state.value = _state.value.copy(
                    status = UpdateStatus.ERROR,
                    statusMessageUg = "GitHub يېڭىلاش مۇلازىمېتىرىغا ئۇلانمىدى"
                )
            }
            return
        }

        val hasNewerVersion = isReleaseNewer(
            remoteVersionCode = release.versionCode,
            remoteVersionName = release.versionName,
            currentVersionCode = BuildConfig.VERSION_CODE,
            currentVersionName = BuildConfig.VERSION_NAME
        )

        if (hasNewerVersion && release.apkUrl.startsWith("https://")) {
            _state.value = _state.value.copy(
                status = UpdateStatus.AVAILABLE,
                availableRelease = release,
                statusMessageUg = "يېڭى نەشرى تەييار: v${release.versionName}"
            )
        } else {
            _state.value = _state.value.copy(
                status = UpdateStatus.UP_TO_DATE,
                availableRelease = release,
                statusMessageUg = "ئەپ ئەڭ يېڭى ھالەتتە (v${BuildConfig.VERSION_NAME})"
            )
        }
    }

    suspend fun downloadAndInstall(context: Context) {
        val release = _state.value.availableRelease ?: return
        val existingPath = _state.value.downloadedFilePath
        if (existingPath != null) {
            val f = File(existingPath)
            if (f.exists() && isValidZipApk(f)) {
                launchInstallerOrRequestPermission(context, f)
                return
            }
        }

        _state.value = _state.value.copy(
            status = UpdateStatus.DOWNLOADING,
            downloadProgress = 0f,
            statusMessageUg = "يېڭى نەشرى چۈشۈرۈلۈۋاتىدۇ..."
        )

        val targetFile = withContext(Dispatchers.IO) {
            downloadApkToCache(context, release.apkUrl) { progress ->
                _state.value = _state.value.copy(
                    status = UpdateStatus.DOWNLOADING,
                    downloadProgress = progress,
                    statusMessageUg = "چۈشۈرۈلۈۋاتىدۇ... %${(progress * 100).toInt()}"
                )
            }
        }

        if (targetFile == null) {
            _state.value = _state.value.copy(
                status = UpdateStatus.ERROR,
                statusMessageUg = "چۈشۈرۈش مەغلۇپ بولدى؛ تورنى تەكشۈرۈپ قايتا سىناڭ"
            )
            return
        }

        _state.value = _state.value.copy(
            status = UpdateStatus.READY_TO_INSTALL,
            downloadedFilePath = targetFile.absolutePath,
            downloadProgress = 1f,
            statusMessageUg = "قاچىلاشقا تەييار"
        )
        launchInstallerOrRequestPermission(context, targetFile)
    }

    fun resumePendingInstallIfPermitted(context: Context) {
        val st = _state.value
        if (st.status != UpdateStatus.NEEDS_INSTALL_PERMISSION) return
        val path = st.downloadedFilePath ?: return
        val file = File(path)
        if (!file.exists()) return
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || context.packageManager.canRequestPackageInstalls()) {
            launchInstallerOrRequestPermission(context, file)
        }
    }

    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    internal fun isReleaseNewer(
        remoteVersionCode: Int,
        remoteVersionName: String,
        currentVersionCode: Int,
        currentVersionName: String
    ): Boolean {
        if (remoteVersionCode > currentVersionCode) return true
        if (remoteVersionCode in 1..currentVersionCode) return false
        return compareSemver(remoteVersionName, currentVersionName) > 0
    }

    internal fun compareSemver(a: String, b: String): Int {
        val partsA = a.trim().removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val partsB = b.trim().removePrefix("v").removePrefix("V").split(".").map { it.toIntOrNull() ?: 0 }
        val maxLen = maxOf(partsA.size, partsB.size)
        for (i in 0 until maxLen) {
            val va = partsA.getOrElse(i) { 0 }
            val vb = partsB.getOrElse(i) { 0 }
            if (va != vb) return va.compareTo(vb)
        }
        return 0
    }

    private fun launchInstallerOrRequestPermission(context: Context, apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            _state.value = _state.value.copy(
                status = UpdateStatus.NEEDS_INSTALL_PERMISSION,
                statusMessageUg = "ئاپتوماتىك قاچىلاش ئۈچۈن «ئەپ قاچىلاش رۇخسىتى» نى بىر قېتىم ئېچىڭ"
            )
            openInstallPermissionSettings(context)
            return
        }

        val apkUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile
        )
        val installIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(apkUri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        runCatching {
            context.startActivity(installIntent)
            _state.value = _state.value.copy(
                status = UpdateStatus.READY_TO_INSTALL,
                statusMessageUg = "قاچىلاش كۆزنىكى ئېچىلدى"
            )
        }.onFailure {
            _state.value = _state.value.copy(
                status = UpdateStatus.ERROR,
                statusMessageUg = "قاچىلاش ئېچىلمىدى؛ قايتا سىناڭ"
            )
        }
    }

    /**
     * Opens an HTTPS URL following up to 6 cross-host redirects safely (required for GitHub Release CDN).
     */
    private fun openHttpsWithRedirects(
        startUrl: String,
        connectTimeoutMs: Int,
        readTimeoutMs: Int,
        acceptHeader: String? = null
    ): HttpURLConnection? {
        var currentUrl = startUrl
        repeat(6) {
            if (!currentUrl.startsWith("https://")) return null
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = connectTimeoutMs
                readTimeout = readTimeoutMs
                useCaches = false
                instanceFollowRedirects = false
                setRequestProperty("Cache-Control", "no-cache")
                setRequestProperty("User-Agent", "AileCemberiAndroid/${BuildConfig.VERSION_NAME}")
                if (acceptHeader != null) setRequestProperty("Accept", acceptHeader)
            }
            val code = conn.responseCode
            if (code == HttpURLConnection.HTTP_MOVED_PERM ||
                code == HttpURLConnection.HTTP_MOVED_TEMP ||
                code == HttpURLConnection.HTTP_SEE_OTHER ||
                code == 307 ||
                code == 308
            ) {
                val nextLocation = conn.getHeaderField("Location")
                conn.disconnect()
                if (nextLocation.isNullOrBlank()) return null
                currentUrl = URL(URL(currentUrl), nextLocation).toString()
            } else {
                return conn
            }
        }
        return null
    }

    private fun fetchManifestFromUrl(manifestUrl: String): AppReleaseInfo? {
        return try {
            val conn = openHttpsWithRedirects(
                startUrl = "$manifestUrl?t=${System.currentTimeMillis()}",
                connectTimeoutMs = 6_000,
                readTimeoutMs = 6_000,
                acceptHeader = "application/json"
            ) ?: return null
            try {
                if (conn.responseCode != 200) return null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val code = json.optInt("versionCode", 0)
                val name = json.optString("versionName", "").trim().removePrefix("v")
                val apkUrl = json.optString("apkUrl", "").trim()
                val changelog = json.optString("changelogUg", "").trim()
                val publishedAt = json.optString("publishedAt", "").trim()
                if (name.isBlank() || !apkUrl.startsWith("https://")) return null
                AppReleaseInfo(
                    versionCode = code,
                    versionName = name,
                    apkUrl = apkUrl,
                    changelogUg = changelog,
                    publishedAt = publishedAt
                )
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun fetchReleaseFromGitHubApi(): AppReleaseInfo? {
        return try {
            val conn = openHttpsWithRedirects(
                startUrl = GITHUB_RELEASES_API_URL,
                connectTimeoutMs = 6_000,
                readTimeoutMs = 6_000,
                acceptHeader = "application/vnd.github+json"
            ) ?: return null
            try {
                if (conn.responseCode != 200) return null
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val json = JSONObject(body)
                val tag = json.optString("tag_name", "").trim().removePrefix("v").removePrefix("V")
                if (tag.isBlank()) return null
                val notes = json.optString("body", "").trim()
                val publishedAt = json.optString("published_at", "").trim()
                val assets = json.optJSONArray("assets") ?: return null
                var apkUrl = ""
                for (i in 0 until assets.length()) {
                    val asset = assets.optJSONObject(i) ?: continue
                    val name = asset.optString("name", "")
                    val url = asset.optString("browser_download_url", "")
                    if (name.endsWith(".apk", ignoreCase = true) && url.startsWith("https://")) {
                        apkUrl = url
                        break
                    }
                }
                if (apkUrl.isBlank()) return null
                AppReleaseInfo(
                    versionCode = 0, // Fallback compares semantic versionName
                    versionName = tag,
                    apkUrl = apkUrl,
                    changelogUg = notes,
                    publishedAt = publishedAt
                )
            } finally {
                conn.disconnect()
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun downloadApkToCache(
        context: Context,
        apkUrl: String,
        onProgress: (Float) -> Unit
    ): File? {
        return try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            updatesDir.listFiles()?.forEach { runCatching { it.delete() } }

            val tempFile = File(updatesDir, "aile-cemberi-update.apk.part")
            val finalFile = File(updatesDir, "aile-cemberi-update.apk")

            val conn = openHttpsWithRedirects(
                startUrl = apkUrl,
                connectTimeoutMs = 10_000,
                readTimeoutMs = 30_000
            ) ?: return null
            try {
                if (conn.responseCode != 200) return null
                val totalBytes = conn.contentLengthLong.coerceAtLeast(1L)
                var downloaded = 0L
                var lastPct = -1

                conn.inputStream.use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            val pct = ((downloaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
                            if (pct != lastPct) {
                                lastPct = pct
                                onProgress(pct / 100f)
                            }
                        }
                        output.flush()
                    }
                }
            } finally {
                conn.disconnect()
            }

            if (!isValidZipApk(tempFile)) {
                runCatching { tempFile.delete() }
                return null
            }
            if (!tempFile.renameTo(finalFile)) {
                tempFile.copyTo(finalFile, overwrite = true)
                runCatching { tempFile.delete() }
            }
            finalFile
        } catch (_: Exception) {
            null
        }
    }

    private fun isValidZipApk(file: File): Boolean {
        if (!file.exists() || file.length() < 100_000L) return false
        return try {
            file.inputStream().use { ins ->
                val header = ByteArray(4)
                ins.read(header) == 4 &&
                    header[0] == 0x50.toByte() &&
                    header[1] == 0x4B.toByte() &&
                    header[2] == 0x03.toByte() &&
                    header[3] == 0x04.toByte()
            }
        } catch (_: Exception) {
            false
        }
    }
}
