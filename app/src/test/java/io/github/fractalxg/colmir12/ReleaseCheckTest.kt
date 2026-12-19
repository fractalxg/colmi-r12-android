package io.github.fractalxg.colmir12

import org.json.JSONObject
import org.junit.Test

class ReleaseCheckTest {
    private fun release() = JSONObject("""{
        "tag_name":"v1.10.0", "assets":[
            {"name":"colmi-r12-1.10.0.apk","size":12345,"state":"uploaded"}
        ]
    }""")

    @Test fun comparesNumbersAndUsesOfficialAsset() {
        val result = checkNotNull(parseRelease("1.9.9", release()))
        check(result.size == 12345L)
        check(result.url == "https://github.com/fractalxg/colmi-r12-android/releases/download/v1.10.0/colmi-r12-1.10.0.apk")
        check(parseRelease("1.10.0", release()) == null)
        check(parseRelease("2.0.0", release()) == null)
    }

    @Test fun ignoresDraftAndPrerelease() {
        for (key in listOf("draft", "prerelease")) {
            check(parseRelease("1.0.0", release().put(key, true)) == null)
        }
    }

    @Test fun rejectsIncompleteAndMismatchedAssets() {
        for ((key, value) in listOf("size" to 0, "size" to 100000001, "state" to "new", "name" to "other.apk")) {
            val data = release()
            data.getJSONArray("assets").getJSONObject(0).put(key, value)
            check(runCatching { parseRelease("1.0.0", data) }.isFailure)
        }
    }

    @Test fun removesTruncatedAndOversizedDownloads() {
        kotlinx.coroutines.runBlocking {
            val release = RingRelease("v1.0.0", 10)
            val file = java.io.File.createTempFile("update-test", ".apk")
            try {
                for (size in listOf(9, 11)) {
                    val result = runCatching { release.copyDownload(ByteArray(size).inputStream(), file) {} }
                    check(result.isFailure && !file.exists())
                }
                var progress = 0
                release.copyDownload(ByteArray(10).inputStream(), file) { progress = it }
                check(progress == 100 && file.length() == 10L)
            } finally {
                file.delete()
            }
        }
    }
}
