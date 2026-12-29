package com.residentsleeper.update

/**
 * Lightweight semantic version parser/comparator supporting tags like
 * "v1.6.0", "V1.6.1-beta.2", "1.6", "2.0.0".
 */
data class SemanticVersion(
    val major: Int,
    val minor: Int,
    val patch: Int,
    val preRelease: String? = null
) : Comparable<SemanticVersion> {

    override fun compareTo(other: SemanticVersion): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        if (patch != other.patch) return patch.compareTo(other.patch)
        return when {
            preRelease == null && other.preRelease == null -> 0
            preRelease == null -> 1   // stable > pre-release
            other.preRelease == null -> -1
            else -> preRelease.compareTo(other.preRelease, ignoreCase = true)
        }
    }

    companion object {
        fun parse(raw: String): SemanticVersion? {
            val cleaned = raw.trim().removePrefix("v").removePrefix("V")
            if (cleaned.isEmpty()) return null
            val dashIdx = cleaned.indexOf('-')
            val core = if (dashIdx >= 0) cleaned.substring(0, dashIdx) else cleaned
            val pre = if (dashIdx >= 0) cleaned.substring(dashIdx + 1).takeIf { it.isNotBlank() } else null

            val parts = core.split('.')
            if (parts.isEmpty() || parts.size > 3) return null
            val major = parts.getOrNull(0)?.toIntOrNull() ?: return null
            val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
            val patch = parts.getOrNull(2)?.toIntOrNull() ?: 0
            return SemanticVersion(major, minor, patch, pre)
        }

        fun isNewer(remoteVersion: String, currentVersion: String): Boolean {
            val remote = parse(remoteVersion) ?: return false
            val current = parse(currentVersion) ?: return false
            return remote > current
        }
    }
}
