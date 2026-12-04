package de.kriz.sprachassistent

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.io.IOException
import java.util.concurrent.TimeUnit

internal data class AvailableUpdate(val version: String, val url: String)

internal object AppUpdates {
    private const val REPOSITORY = "OG-KrizNice/Sprachassistent-Codex"
    private const val GITHUB = "https://github.com/$REPOSITORY"
    private const val RELEASES = "https://api.github.com/repos/$REPOSITORY/releases?per_page=30"
    private val versionPattern = Regex("""v?((?:0|[1-9]\d*)\.(?:0|[1-9]\d*)\.(?:0|[1-9]\d*))""")
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()

    suspend fun check(currentVersion: String = BuildConfig.VERSION_NAME): AvailableUpdate? = withContext(Dispatchers.IO) {
        val request = Request.Builder().url(RELEASES)
            .header("Accept", "application/vnd.github+json")
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Updateprüfung fehlgeschlagen (HTTP ${response.code}).")
            select(response.peekBody(1_048_576).string(), currentVersion)
        }
    }

    internal fun select(releasesJson: String, currentVersion: String): AvailableUpdate? {
        val current = parseVersion(currentVersion) ?: throw IOException("App-Version konnte nicht gelesen werden.")
        val releases = JSONArray(releasesJson)
        var best: AvailableUpdate? = null
        var bestVersion = current
        for (index in 0 until releases.length()) {
            val release = releases.optJSONObject(index) ?: continue
            if (release.optBoolean("draft") || release.optBoolean("prerelease")) continue
            val tag = release.optString("tag_name")
            val version = parseVersion(tag) ?: continue
            if (version <= bestVersion) continue
            val versionName = tag.removePrefix("v")
            val assetName = "Sprachassistent-Lokal-KI-$versionName-Android-Stable.apk"
            val download = "$GITHUB/releases/download/$tag/$assetName"
            val assets = release.optJSONArray("assets") ?: continue
            val available = (0 until assets.length()).any { assetIndex ->
                val asset = assets.optJSONObject(assetIndex)
                asset != null && asset.optString("name") == assetName &&
                    asset.optString("state") == "uploaded" && asset.optString("browser_download_url") == download
            }
            if (available) {
                best = AvailableUpdate(versionName, download)
                bestVersion = version
            }
        }
        return best
    }

    private fun parseVersion(value: String): Version? {
        val match = versionPattern.matchEntire(value) ?: return null
        val parts = match.groupValues[1].split('.').mapNotNull { it.toIntOrNull() }
        return if (parts.size == 3) Version(parts[0], parts[1], parts[2]) else null
    }

    private data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
        override fun compareTo(other: Version): Int =
            compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    }
}
