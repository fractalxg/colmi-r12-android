package io.github.fractalxg.colmir12

import org.json.JSONObject
import java.io.File
import java.io.InputStream
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.ensureActive
import java.net.HttpURLConnection
import java.net.URL

private val stableTag = Regex("v?([0-9]{1,6})\\.([0-9]{1,6})\\.([0-9]{1,6})")

private fun versionKey(value: String): Long? {
    val version = stableTag.matchEntire(value) ?: return null
    return version.groupValues.drop(1).fold(0L) { key, part -> key * 1_000_000L + part.toLong() }
}

internal data class RingRelease(val tag: String, val size: Long) {
    val filename get() = "colmi-r12-${tag.drop(1)}.apk"
    val url get() = "https://github.com/fractalxg/colmi-r12-android/releases/download/$tag/$filename"
}

internal fun parseRelease(installed: String, release: JSONObject): RingRelease? {
    if (release.optBoolean("draft") || release.optBoolean("prerelease")) return null
    val tag = release.getString("tag_name")
    require(tag.startsWith('v'))
    if (requireNotNull(versionKey(tag)) <= requireNotNull(versionKey(installed))) return null
    val assets = release.getJSONArray("assets")
    for (index in 0 until assets.length()) {
        val asset = assets.getJSONObject(index)
        val candidate = RingRelease(tag, asset.optLong("size"))
        if (asset.optString("name") == candidate.filename && asset.optString("state") == "uploaded" &&
            candidate.size in 1L..100_000_000L) return candidate
    }
    error("APK indisponível")
}

internal fun latestRingRelease(installed: String): RingRelease? {
    val url = URL("https://api.github.com/repos/fractalxg/colmi-r12-android/releases/latest")
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8000
        connection.readTimeout = 8000
        connection.setRequestProperty("Accept", "application/vnd.github+json")
        connection.setRequestProperty("User-Agent", "COLMI-R12-Android")
        check(connection.responseCode == 200)
        return connection.inputStream.bufferedReader().use { parseRelease(installed, JSONObject(it.readText())) }
    } finally {
        connection.disconnect()
    }
}

internal suspend fun RingRelease.copyDownload(input: InputStream, file: File, progress: (Int) -> Unit) {
    try {
        file.outputStream().buffered().use { output ->
            val buffer = ByteArray(65536)
            var bytes = 0L
            while (true) {
                coroutineContext.ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                bytes += n
                check(bytes <= size)
                output.write(buffer, 0, n)
                progress((bytes * 100 / size).toInt())
            }
            check(bytes == size)
        }
    } catch (e: Exception) {
        file.delete()
        throw e
    }
}
