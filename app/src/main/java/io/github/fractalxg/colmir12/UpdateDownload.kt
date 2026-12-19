package io.github.fractalxg.colmir12

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.pm.PackageInfoCompat
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

@Suppress("DEPRECATION")
private fun PackageInfo.certificates() = if (Build.VERSION.SDK_INT >= 28)
    signingInfo?.apkContentsSigners.orEmpty().toSet() else signatures.orEmpty().toSet()

@Suppress("DEPRECATION")
private fun Context.verifyUpdate(file: File, release: RingRelease) {
    check(file.length() == release.size)
    val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
        else PackageManager.GET_SIGNATURES
    val current = packageManager.getPackageInfo(packageName, flags)
    val next = checkNotNull(packageManager.getPackageArchiveInfo(file.path, flags))
    check(next.packageName == packageName && next.versionName == release.tag.drop(1))
    check(PackageInfoCompat.getLongVersionCode(next) > PackageInfoCompat.getLongVersionCode(current))
    val trusted = current.certificates()
    check(trusted.isNotEmpty() && trusted == next.certificates())
}

internal suspend fun Context.fetchUpdate(release: RingRelease, progress: (Int) -> Unit): File =
    withContext(Dispatchers.IO) {
        val dir = File(cacheDir, "updates").apply { mkdirs() }
        val target = File(dir, release.filename)
        if (target.exists()) {
            if (runCatching { verifyUpdate(target, release) }.isSuccess) return@withContext target
            target.delete()
        }
        val temp = File.createTempFile("download-", ".apk", dir)
        try {
            val connection = URL(release.url).openConnection() as HttpsURLConnection
            try {
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.setRequestProperty("Accept-Encoding", "identity")
                check(connection.responseCode == 200 && connection.url.protocol == "https")
                connection.inputStream.use { input ->
                    release.copyDownload(input, temp, progress)
                }
            } finally {
                connection.disconnect()
            }
            verifyUpdate(temp, release)
            ensureActive()
            check(temp.renameTo(target))
            target
        } finally {
            temp.delete()
        }
    }
