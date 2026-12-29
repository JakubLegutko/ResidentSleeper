package com.residentsleeper.update

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class AppUpdateTest {

    @Test
    fun `semanticVersion parses standard and prefixed tags and compares accurately`() {
        assertThat(SemanticVersion.isNewer("v1.6.1", "1.6.0")).isTrue()
        assertThat(SemanticVersion.isNewer("V2.0.0", "1.9.9")).isTrue()
        assertThat(SemanticVersion.isNewer("v1.6.0", "1.6.0")).isFalse()
        assertThat(SemanticVersion.isNewer("v1.5.2", "1.6.0")).isFalse()
        assertThat(SemanticVersion.isNewer("v1.6.0", "1.6.0-beta.1")).isTrue()
        assertThat(SemanticVersion.isNewer("v1.6.0-beta.2", "1.6.0-beta.1")).isTrue()
        assertThat(SemanticVersion.isNewer("v1.6.0-beta.1", "1.6.0")).isFalse()
        assertThat(SemanticVersion.isNewer("invalid", "1.6.0")).isFalse()
    }

    @Test
    fun `gitHubReleaseParser prefers app-release apk over debug apk`() {
        val json = """
            {
              "tag_name": "v1.7.0",
              "name": "Release 1.7.0",
              "body": "- Added in-app updater\n- Bug fixes",
              "html_url": "https://github.com/JakubLegutko/ResidentSleeper/releases/tag/v1.7.0",
              "draft": false,
              "assets": [
                {
                  "name": "app-debug.apk",
                  "size": 12345,
                  "browser_download_url": "https://example.com/app-debug.apk"
                },
                {
                  "name": "app-release.apk",
                  "size": 67890,
                  "browser_download_url": "https://example.com/app-release.apk"
                }
              ]
            }
        """.trimIndent()

        val parsed = GitHubReleaseParser.parseLatestRelease(json)
        assertThat(parsed).isNotNull()
        assertThat(parsed!!.versionTag).isEqualTo("v1.7.0")
        assertThat(parsed.apkDownloadUrl).isEqualTo("https://example.com/app-release.apk")
        assertThat(parsed.apkSizeBytes).isEqualTo(67890L)
        assertThat(parsed.changelog).contains("Added in-app updater")
    }

    @Test
    fun `gitHubReleaseParser returns null for drafts or releases without apk assets`() {
        val draftJson = """
            {
              "tag_name": "v1.7.0",
              "draft": true,
              "assets": [{"name": "app-release.apk", "browser_download_url": "https://example.com/app-release.apk"}]
            }
        """.trimIndent()
        val noApkJson = """
            {
              "tag_name": "v1.7.0",
              "draft": false,
              "assets": [{"name": "notes.txt", "browser_download_url": "https://example.com/notes.txt"}]
            }
        """.trimIndent()

        assertThat(GitHubReleaseParser.parseLatestRelease(draftJson)).isNull()
        assertThat(GitHubReleaseParser.parseLatestRelease(noApkJson)).isNull()
    }
}
