package io.github.fractalxg.colmir12

import android.Manifest
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

internal data class UpdateControls(
    val version: String, val available: String?, val checking: Boolean,
    val checkNow: () -> Unit, val install: () -> Unit
)

private const val CHANNEL = "app_updates"
private const val NOTICE = 701
private const val TOKEN = "download_request"

internal fun Context.consumeUpdateRequest(intent: Intent): Boolean {
    val token = intent.getStringExtra(TOKEN) ?: return false
    val prefs = getSharedPreferences(CHANNEL, Context.MODE_PRIVATE)
    if (token != prefs.getString(TOKEN, null)) return false
    prefs.edit().remove(TOKEN).apply()
    return true
}

private fun Context.notifyRelease(release: RingRelease) {
    val manager = getSystemService(NotificationManager::class.java) ?: return
    if (!manager.areNotificationsEnabled()) return
    manager.createNotificationChannel(NotificationChannel(CHANNEL, "Atualizações", NotificationManager.IMPORTANCE_DEFAULT))
    val token = UUID.randomUUID().toString()
    getSharedPreferences(CHANNEL, Context.MODE_PRIVATE).edit().putString(TOKEN, token).apply()
    val launch = Intent(this, MainActivity::class.java).putExtra(TOKEN, token)
        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
    val tap = PendingIntent.getActivity(this, NOTICE, launch,
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
    manager.notify(NOTICE, Notification.Builder(this, CHANNEL)
        .setSmallIcon(R.drawable.ic_ring_launcher_foreground)
        .setContentTitle("COLMI R12 ${release.tag} disponível")
        .setContentText("Toque para baixar a atualização.")
        .setContentIntent(tap).setAutoCancel(true).setOnlyAlertOnce(true).build())
}

@Composable
internal fun rememberUpdates(request: Long): UpdateControls {
    val context = LocalContext.current
    val preferences = remember { context.getSharedPreferences(CHANNEL, Context.MODE_PRIVATE) }
    val version = remember { context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty() }
    var available by remember { mutableStateOf<RingRelease?>(null) }
    var manual by remember { mutableIntStateOf(0) }
    var checking by remember { mutableStateOf(false) }
    var handled by rememberSaveable { mutableLongStateOf(0L) }
    var pendingTap by rememberSaveable { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var downloadTag by rememberSaveable { mutableStateOf<String?>(null) }
    var size by rememberSaveable { mutableLongStateOf(0L) }
    var waiting by rememberSaveable { mutableStateOf(false) }
    var percent by remember { mutableIntStateOf(0) }

    fun download(release: RingRelease) {
        if (downloadTag != null) return
        message = null
        percent = 0
        size = release.size
        downloadTag = release.tag
        context.getSystemService(NotificationManager::class.java)?.cancel(NOTICE)
    }

    val notifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it && downloadTag == null) available?.let(context::notifyRelease)
    }
    val settings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (!context.packageManager.canRequestPackageInstalls()) {
            downloadTag = null
            message = "Instalação não autorizada. Toque em Atualizar para tentar novamente."
        }
        waiting = false
    }

    LaunchedEffect(request, manual) {
        if (request != 0L && request != handled) {
            pendingTap = true
            handled = request
        }
        val fromNotice = pendingTap
        checking = true
        try {
            val release = withContext(Dispatchers.IO) { latestRingRelease(version) }
            available = release
            when {
                release == null -> {
                    context.getSystemService(NotificationManager::class.java)?.cancel(NOTICE)
                    if (manual > 0 || fromNotice) message = "O COLMI R12 já está atualizado."
                }
                fromNotice -> download(release)
                manual > 0 || downloadTag != null -> Unit
                Build.VERSION.SDK_INT >= 33 && context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                    != PackageManager.PERMISSION_GRANTED -> {
                    if (!preferences.getBoolean("asked_notifications", false)) {
                        preferences.edit().putBoolean("asked_notifications", true).apply()
                        notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                }
                else -> context.notifyRelease(release)
            }
            pendingTap = false
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            pendingTap = false
            if (manual > 0 || fromNotice) message = "Não foi possível verificar a versão. Tente novamente."
        } finally {
            checking = false
        }
    }

    LaunchedEffect(downloadTag, waiting) {
        val tag = downloadTag ?: return@LaunchedEffect
        if (waiting) return@LaunchedEffect
        try {
            val file = context.fetchUpdate(RingRelease(tag, size)) { percent = it }
            if (!context.packageManager.canRequestPackageInstalls()) {
                waiting = true
                settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}")))
            } else {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", file)
                context.startActivity(Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
                downloadTag = null
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            downloadTag = null
            waiting = false
            message = "Não foi possível baixar, validar ou abrir a atualização. Tente novamente."
        }
    }
    if (downloadTag != null && !waiting) {
        AlertDialog(onDismissRequest = {}, title = { Text(if (percent == 100) "Validando atualização" else "Baixando · $percent%") },
            text = { LinearProgressIndicator(progress = { percent / 100f }) },
            confirmButton = { TextButton(onClick = { downloadTag = null }) { Text("Cancelar") } })
    }
    message?.let { text ->
        AlertDialog(onDismissRequest = { message = null }, title = { Text("Atualizações") },
            text = { Text(text) }, confirmButton = { TextButton(onClick = { message = null }) { Text("Fechar") } })
    }
    return UpdateControls(version, available?.tag, checking, { manual++ }, { available?.let(::download) })
}
