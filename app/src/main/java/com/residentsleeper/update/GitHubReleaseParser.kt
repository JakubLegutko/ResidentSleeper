package com.residentsleeper.update

import org.json.JSONObject

data class AppUpdateInfo(
    val versionTag: String,
    val releaseName: String,
    val changelog: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val releaseHtmlUrl: String
)

object GitHubReleaseParser {

    /**
     * Parses a GitHub `/releases/latest` JSON payload and selects the best APK asset
     * (preferring `app-release.apk`, falling back to any `.apk` asset).
     */
    fun parseLatestRelease(jsonString: String): AppUpdateInfo? {
        val root = runCatching { JSONObject(jsonString) }.getOrNull() ?: return null
        if (root.optBoolean("draft", false)) return null

        val tagName = root.optString("tag_name", "").trim()
        if (tagName.isEmpty()) return null

        val releaseName = root.optString("name", "").trim().ifEmpty { tagName }
        val changelog = root.optString("body", "").trim()
        val htmlUrl = root.optString("html_url", "").trim()

        val assets = root.optJSONArray("assets") ?: return null
        var releaseApkUrl: String? = null
        var releaseApkSize = 0L
        var fallbackApkUrl: String? = null
        var fallbackApkSize = 0L

        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val url = asset.optString("browser_download_url", "")
            val size = asset.optLong("size", 0L)
            if (url.isBlank() || !name.endsWith(".apk", ignoreCase = true)) continue

            if (name.equals("app-release.apk", ignoreCase = true) ||
                (name.contains("release", ignoreCase = true) && releaseApkUrl == null)
            ) {
                releaseApkUrl = url
                releaseApkSize = size
            } else if (fallbackApkUrl == null) {
                fallbackApkUrl = url
                fallbackApkSize = size
            }
        }

        val chosenUrl = releaseApkUrl ?: fallbackApkUrl ?: return null
        val chosenSize = if (releaseApkUrl != null) releaseApkSize else fallbackApkSize

        return AppUpdateInfo(
            versionTag = tagName,
            releaseName = releaseName,
            changelog = changelog,
            apkDownloadUrl = chosenUrl,
            apkSizeBytes = chosenSize,
            releaseHtmlUrl = htmlUrl
        )
    }
}
