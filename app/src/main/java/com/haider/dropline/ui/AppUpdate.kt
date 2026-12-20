package com.haider.dropline.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.haider.dropline.BuildConfig
import com.haider.dropline.net.Updater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data object UpToDate : UpdateState()
    data class Available(val release: Updater.Release, val showDialog: Boolean) : UpdateState()
    data class Downloading(val progress: Float) : UpdateState()
    data class Failed(val message: String) : UpdateState()
}

/** Checks GitHub for a newer build, downloads the APK and hands it to Android's installer. */
object AppUpdate {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state

    fun check(ctx: Context, manual: Boolean) {
        if (_state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Checking
        scope.launch {
            _state.value = try {
                val rel = withContext(Dispatchers.IO) { Updater().check(BuildConfig.VERSION_CODE) }
                if (rel != null) UpdateState.Available(rel, showDialog = true) else UpdateState.UpToDate
            } catch (e: Exception) {
                if (manual) UpdateState.Failed(e.message ?: "Update check failed") else UpdateState.Idle
            }
        }
    }

    fun dismiss() {
        val s = _state.value
        if (s is UpdateState.Available) _state.value = s.copy(showDialog = false)
    }

    fun downloadAndInstall(ctx: Context, rel: Updater.Release) {
        val app = ctx.applicationContext
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            app.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            _state.value = UpdateState.Available(rel, showDialog = false)
            return
        }
        _state.value = UpdateState.Downloading(0f)
        scope.launch {
            try {
                val dest = File(File(app.cacheDir, "updates"), "Dropline-${rel.build}.apk")
                withContext(Dispatchers.IO) {
                    Updater().download(rel, dest) { p -> _state.value = UpdateState.Downloading(p) }
                }
                val uri = FileProvider.getUriForFile(app, "${app.packageName}.files", dest)
                app.startActivity(
                    Intent(Intent.ACTION_VIEW)
                        .setDataAndType(uri, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
                )
                _state.value = UpdateState.Available(rel, showDialog = false)
            } catch (e: Exception) {
                _state.value = UpdateState.Failed(e.message ?: "Download failed")
            }
        }
    }
}

@Composable
fun UpdateDialog() {
    val ctx = LocalContext.current
    val s by AppUpdate.state.collectAsState()
    when (val u = s) {
        is UpdateState.Available -> if (u.showDialog) {
            AlertDialog(
                onDismissRequest = { AppUpdate.dismiss() },
                title = { Text("Update available") },
                text = {
                    Text(
                        "Dropline ${u.release.tag.removePrefix("v")} is ready (you have ${BuildConfig.VERSION_NAME})." +
                            if (u.release.notes.isNotBlank()) "\n\n${u.release.notes.take(400)}" else "",
                    )
                },
                confirmButton = { TextButton(onClick = { AppUpdate.downloadAndInstall(ctx, u.release) }) { Text("Update") } },
                dismissButton = { TextButton(onClick = { AppUpdate.dismiss() }) { Text("Later") } },
            )
        }
        is UpdateState.Downloading -> AlertDialog(
            onDismissRequest = {},
            title = { Text("Downloading update") },
            text = {
                Column {
                    LinearProgressIndicator(progress = { u.progress })
                    Text("${(u.progress * 100).toInt()}%")
                }
            },
            confirmButton = {},
        )
        else -> Unit
    }
}
