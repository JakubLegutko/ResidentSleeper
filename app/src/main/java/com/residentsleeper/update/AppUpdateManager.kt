package com.residentsleeper.update

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.FileProvider
import com.residentsleeper.BuildConfig
import com.residentsleeper.data.backup.DataBackupManager
import com.residentsleeper.data.local.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

sealed class UpdateCheckResult {
    data class UpdateAvailable(val info: AppUpdateInfo) : UpdateCheckResult()
    data object UpToDate : UpdateCheckResult()
    data class Error(val message: String) : UpdateCheckResult()
}

sealed class InstallResult {
    data object Launched : InstallResult()
    data object NeedsPermission : InstallResult()
    data class Error(val message: String) : InstallResult()
}

object AppUpdateManager {

    private const val LATEST_RELEASE_URL =
        "https://api.github.com/repos/JakubLegutko/ResidentSleeper/releases/latest"
    private const val PREFS_NAME = "resident_sleeper_update_prefs"
    private const val KEY_LAST_CHECK_MS = "last_check_ms"
    private const val KEY_SKIPPED_TAG = "skipped_tag"
    private const val CHECK_INTERVAL_MS = 12L * 60L * 60L * 1000L // 12 hours

    /**
     * Reads the installed APK's versionName directly from PackageManager at runtime
     * (avoiding compile-time Kotlin inlining of BuildConfig.VERSION_NAME).
     */
    fun currentVersionName(context: Context? = null): String {
        if (context != null) {
            val pkgVersion = runCatching {
                @Suppress("DEPRECATION")
                context.packageManager.getPackageInfo(context.packageName, 0).versionName
            }.getOrNull()
            if (!pkgVersion.isNullOrBlank()) return pkgVersion
        }
        return BuildConfig.VERSION_NAME
    }

    /**
     * Exports all active profiles and events to a JSON backup file before applying an update.
     * - On Android 10+ (API 29+), saves directly into `Downloads/ResidentSleeper/` via MediaStore
     *   (zero permissions needed, survives app uninstall, directly selectable in Import Backup).
     * - Also keeps an app-private fallback copy in `filesDir/pre_update_backups/` (keeps latest 5).
     * Returns a human-readable location string on success.
     */
    suspend fun createPreUpdateBackup(context: Context): Result<String> = withContext(Dispatchers.IO) {
        try {
            val db = AppDatabase.getDatabase(context)
            val profiles = db.babyProfileDao().getAllProfilesSync()
            val events = db.babyEventDao().getAllEvents()
            val json = DataBackupManager.exportToJson(profiles, events)

            val stamp = SimpleDateFormat("yyyy-MM-dd_HHmmss", Locale.US).format(Date())
            val safeVer = currentVersionName(context).replace(Regex("[^A-Za-z0-9._-]"), "_")
            val fileName = "ResidentSleeper_PreUpdate_v${safeVer}_$stamp.json"

            // Always save an internal safety copy (pruned to last 5)
            val internalDir = File(context.filesDir, "pre_update_backups").apply { mkdirs() }
            File(internalDir, fileName).writeText(json, Charsets.UTF_8)
            internalDir.listFiles()
                ?.sortedByDescending { it.lastModified() }
                ?.drop(5)
                ?.forEach { it.delete() }

            // Save user-accessible copy in Downloads/ResidentSleeper/ on Android 10+ (survives uninstall)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, fileName)
                    put(MediaStore.Downloads.MIME_TYPE, "application/json")
                    put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/ResidentSleeper")
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                if (uri != null) {
                    resolver.openOutputStream(uri)?.use { out ->
                        out.write(json.toByteArray(Charsets.UTF_8))
                    }
                    values.clear()
                    values.put(MediaStore.Downloads.IS_PENDING, 0)
                    resolver.update(uri, values, null, null)
                    return@withContext Result.success("Downloads/ResidentSleeper/$fileName")
                }
            }

            // Fallback for Android 8-9: app external Documents/backups
            val externalDir = context.getExternalFilesDir(Environment.DIRECTORY_DOCUMENTS)
            if (externalDir != null) {
                val backupDir = File(externalDir, "backups").apply { mkdirs() }
                val outFile = File(backupDir, fileName)
                outFile.writeText(json, Charsets.UTF_8)
                return@withContext Result.success("Documents/backups/$fileName")
            }

            Result.success(fileName)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun skipVersion(context: Context, versionTag: String) {
        context.applicationContext
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_SKIPPED_TAG, versionTag)
            .apply()
    }

    suspend fun checkForUpdate(
        context: Context,
        force: Boolean = false
    ): UpdateCheckResult = withContext(Dispatchers.IO) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (!force) {
            val lastCheck = prefs.getLong(KEY_LAST_CHECK_MS, 0L)
            if (now - lastCheck < CHECK_INTERVAL_MS) {
                return@withContext UpdateCheckResult.UpToDate
            }
        }

        val installedVersion = currentVersionName(context)
        try {
            val conn = (URL(LATEST_RELEASE_URL).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 10_000
                readTimeout = 10_000
                setRequestProperty("Accept", "application/vnd.github+json")
                setRequestProperty("User-Agent", "ResidentSleeper-Android/$installedVersion")
            }
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                return@withContext UpdateCheckResult.Error("GitHub returned HTTP $code")
            }
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()

            prefs.edit().putLong(KEY_LAST_CHECK_MS, now).apply()

            val release = GitHubReleaseParser.parseLatestRelease(body)
                ?: return@withContext UpdateCheckResult.UpToDate

            if (!SemanticVersion.isNewer(release.versionTag, installedVersion)) {
                return@withContext UpdateCheckResult.UpToDate
            }

            val skippedTag = prefs.getString(KEY_SKIPPED_TAG, null)
            if (!force && skippedTag == release.versionTag) {
                return@withContext UpdateCheckResult.UpToDate
            }

            UpdateCheckResult.UpdateAvailable(release)
        } catch (e: Exception) {
            UpdateCheckResult.Error(e.localizedMessage ?: "Unable to check for updates")
        }
    }

    suspend fun downloadApk(
        context: Context,
        info: AppUpdateInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        try {
            val updatesDir = File(context.cacheDir, "updates").apply { mkdirs() }
            // Remove older downloaded APKs to keep cache clean
            updatesDir.listFiles()?.forEach { it.delete() }

            val safeTag = info.versionTag.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val targetFile = File(updatesDir, "residentsleeper-$safeTag.apk")

            val conn = (URL(info.apkDownloadUrl).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = true
                connectTimeout = 15_000
                readTimeout = 30_000
                setRequestProperty("User-Agent", "ResidentSleeper-Android/${currentVersionName(context)}")
            }
            val status = conn.responseCode
            if (status != HttpURLConnection.HTTP_OK) {
                conn.disconnect()
                return@withContext Result.failure(IllegalStateException("Download failed (HTTP $status)"))
            }

            val totalBytes = conn.contentLengthLong.takeIf { it > 0L } ?: info.apkSizeBytes
            var downloaded = 0L
            conn.inputStream.use { input ->
                FileOutputStream(targetFile).use { output ->
                    val buffer = ByteArray(16 * 1024)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        if (totalBytes > 0L) {
                            onProgress((downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                    output.flush()
                }
            }
            conn.disconnect()
            onProgress(1f)
            Result.success(targetFile)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun installApk(context: Context, apkFile: File): InstallResult {
        if (!apkFile.exists()) {
            return InstallResult.Error("Downloaded APK not found.")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !context.packageManager.canRequestPackageInstalls()
        ) {
            val settingsIntent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(settingsIntent) }
            return InstallResult.NeedsPermission
        }

        return try {
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                apkFile
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(installIntent)
            InstallResult.Launched
        } catch (e: Exception) {
            InstallResult.Error(e.localizedMessage ?: "Unable to launch package installer.")
        }
    }
}
