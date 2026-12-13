package id.sch.smkmutukemlagi.pinjamtei.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import id.sch.smkmutukemlagi.pinjamtei.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

data class UpdateInfo(
    val latestVersionName: String = "",
    val releaseNotes: String = "",
    val downloadUrl: String = "",
    val isUpdateAvailable: Boolean = false,
    val sha256: String = ""
)

class AppUpdateManager(private val context: Context) {

    companion object {
        private const val GITHUB_RELEASES_API_URL =
            "https://api.github.com/repos/iskakfatoni/inventaris-tei-smkmutukemlagi/releases/latest"
        private const val GITHUB_RELEASES_PAGE_URL =
            "https://github.com/iskakfatoni/inventaris-tei-smkmutukemlagi/releases"
        private const val MAX_APK_BYTES = 150L * 1024L * 1024L

        private val TRUSTED_DOWNLOAD_HOSTS = setOf(
            "github.com",
            "api.github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "github-releases.githubusercontent.com"
        )

        fun isTrustedUrl(urlStr: String): Boolean {
            return try {
                val url = URL(urlStr)
                if (!url.protocol.equals("https", ignoreCase = true)) return false
                val host = url.host.lowercase()
                TRUSTED_DOWNLOAD_HOSTS.contains(host) || host.endsWith(".githubusercontent.com")
            } catch (_: Exception) {
                false
            }
        }
    }

    suspend fun checkForUpdates(): UpdateInfo = withContext(Dispatchers.IO) {
        return@withContext try {
            val url = URL(GITHUB_RELEASES_API_URL)
            val connection = url.openConnection() as HttpURLConnection
            connection.connectTimeout = 8000
            connection.readTimeout = 8000
            connection.setRequestProperty("Accept", "application/vnd.github+json")
            connection.setRequestProperty("User-Agent", "Inventaris-TEI-Android-App")

            try {
                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val responseText = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = JSONObject(responseText)

                    val tagName = json.optString("tag_name", BuildConfig.VERSION_NAME)
                        .removePrefix("v")
                        .removePrefix("V")
                        .trim()
                    val body = json.optString("body", "Perbaikan bug dan peningkatan performa.")

                    var apkUrl = ""
                    var apkSha256 = ""
                    val assets = json.optJSONArray("assets")
                    if (assets != null) {
                        for (i in 0 until assets.length()) {
                            val asset = assets.getJSONObject(i)
                            val name = asset.optString("name", "")
                            if (name.endsWith(".apk", ignoreCase = true)) {
                                apkUrl = asset.optString("browser_download_url", "")
                                apkSha256 = asset.optString("digest", "")
                                    .removePrefix("sha256:")
                                    .removePrefix("SHA256:")
                                    .trim()
                                break
                            }
                        }
                    }

                    if (apkUrl.isBlank()) {
                        apkUrl = json.optString("html_url", GITHUB_RELEASES_PAGE_URL)
                    }

                    val currentVersion = BuildConfig.VERSION_NAME
                    val isNewer = isVersionNewer(tagName, currentVersion)

                    UpdateInfo(
                        latestVersionName = tagName,
                        releaseNotes = body,
                        downloadUrl = apkUrl,
                        isUpdateAvailable = isNewer,
                        sha256 = apkSha256
                    )
                } else {
                    UpdateInfo()
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: Exception) {
            UpdateInfo()
        }
    }

    private fun isVersionNewer(latest: String, current: String): Boolean {
        try {
            val latestParts = latest.split(".", "-", "_").mapNotNull { it.toIntOrNull() }
            val currentParts = current.split(".", "-", "_").mapNotNull { it.toIntOrNull() }

            val maxLen = maxOf(latestParts.size, currentParts.size)
            for (i in 0 until maxLen) {
                val l = latestParts.getOrElse(i) { 0 }
                val c = currentParts.getOrElse(i) { 0 }
                if (l > c) return true
                if (l < c) return false
            }
        } catch (_: Exception) {
        }
        return false
    }

    suspend fun downloadAndInstallApk(
        urlStr: String,
        expectedSha256: String,
        onProgress: (String) -> Unit
    ): Boolean = withContext(Dispatchers.IO) {
        return@withContext try {
            if (!isTrustedUrl(urlStr)) {
                onProgress("Update Error: URL unduhan tidak tepercaya diblokir.")
                return@withContext false
            }

            if (urlStr.endsWith(".apk", ignoreCase = true) || urlStr.contains("assets")) {
                val cleanExpected = expectedSha256.trim().lowercase()
                if (!cleanExpected.matches(Regex("^[0-9a-f]{64}$"))) {
                    onProgress("Keamanan: Digest SHA-256 APK rilis tidak ditemukan atau tidak valid.")
                    return@withContext false
                }

                onProgress("Mengunduh APK versi terbaru dari GitHub...")
                var currentUrl = urlStr
                var redirects = 0
                val maxRedirects = 5
                val apkFile = File(context.getExternalFilesDir(null), "update-inventaris-tei.apk")

                while (redirects < maxRedirects) {
                    if (!isTrustedUrl(currentUrl)) {
                        onProgress("Update Error: Host redirect tidak tepercaya diblokir.")
                        return@withContext false
                    }

                    val url = URL(currentUrl)
                    val connection = url.openConnection() as HttpURLConnection
                    connection.connectTimeout = 15000
                    connection.readTimeout = 30000
                    connection.setRequestProperty("User-Agent", "Inventaris-TEI-Android-App")
                    connection.instanceFollowRedirects = false

                    try {
                        val status = connection.responseCode

                        if (status == HttpURLConnection.HTTP_MOVED_TEMP ||
                            status == HttpURLConnection.HTTP_MOVED_PERM ||
                            status == 307 ||
                            status == 308
                        ) {
                            val newLocation = connection.getHeaderField("Location")
                            if (newLocation.isNullOrBlank()) {
                                onProgress("Error: Lokasi redirect tidak ditemukan.")
                                return@withContext false
                            }
                            currentUrl = URL(url, newLocation).toString()
                            redirects++
                            continue
                        }

                        if (status == HttpURLConnection.HTTP_OK) {
                            val actualSha256 = connection.inputStream.use { input ->
                                copyApkBoundedAndHash(input, apkFile, MAX_APK_BYTES)
                            }
                            if (actualSha256 == null) {
                                apkFile.delete()
                                onProgress("Keamanan: Ukuran APK melebihi batas 150 MB.")
                                return@withContext false
                            }
                            if (!actualSha256.equals(cleanExpected, ignoreCase = true)) {
                                apkFile.delete()
                                onProgress("Keamanan: Verifikasi SHA-256 APK gagal.")
                                return@withContext false
                            }
                            onProgress("Unduhan selesai! Membuka installer Android...")
                            installApk(apkFile)
                            return@withContext true
                        } else {
                            onProgress("Gagal mengunduh APK: HTTP $status")
                            return@withContext false
                        }
                    } finally {
                        connection.disconnect()
                    }
                }

                onProgress("Error: Terlalu banyak redirect.")
                false
            } else {
                onProgress("Membuka halaman rilis GitHub di browser...")
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(urlStr)).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
                true
            }
        } catch (e: Exception) {
            onProgress("Update Error: ${e.message}")
            false
        }
    }

    private fun copyApkBoundedAndHash(input: InputStream, destFile: File, maxBytes: Long): String? {
        val digest = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(8192)
        var total = 0L
        destFile.outputStream().use { output ->
            while (true) {
                val read = input.read(buf)
                if (read < 0) break
                total += read
                if (total > maxBytes) return null
                digest.update(buf, 0, read)
                output.write(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun installApk(apkFile: File) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !context.packageManager.canRequestPackageInstalls()) {
            runCatching {
                val settingsIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                ).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(settingsIntent)
            }
            return
        }

        val intent = Intent(Intent.ACTION_VIEW)
        val apkUri: Uri = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
        } else {
            Uri.fromFile(apkFile)
        }

        intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }
}
