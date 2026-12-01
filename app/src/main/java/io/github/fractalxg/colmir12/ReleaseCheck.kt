package io.github.fractalxg.colmir12

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

private val stableTag = Regex("v?([0-9]{1,6})\\.([0-9]{1,6})\\.([0-9]{1,6})")

private fun versionKey(value: String): Long? {
    val version = stableTag.matchEntire(value) ?: return null
    return version.groupValues.drop(1).fold(0L) { key, part -> key * 1_000_000L + part.toLong() }
}

internal fun latestRingRelease(installed: String): String? {
    val current = versionKey(installed) ?: return null
    return runCatching {
        val url = URL("https://api.github.com/repos/fractalxg/colmi-r12-android/releases/latest")
        val connection = url.openConnection() as HttpURLConnection
        connection.connectTimeout = 5000
        connection.readTimeout = 5000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "COLMI-R12-Android")
        try {
            if (connection.responseCode != 200) return null
            val release = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
            val tag = release.optString("tag_name")
            val candidate = versionKey(tag) ?: return null
            if (!tag.startsWith("v") || candidate <= current || release.optBoolean("prerelease") || release.optBoolean("draft")) return null
            val assets = release.optJSONArray("assets") ?: return null
            val apk = "colmi-r12-${tag.removePrefix("v")}.apk"
            tag.takeIf { (0 until assets.length()).any { index -> assets.optJSONObject(index)?.optString("name") == apk } }
        } finally {
            connection.disconnect()
        }
    }.getOrNull()
}
