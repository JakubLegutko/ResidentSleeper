package com.residentsleeper.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.residentsleeper.R
import com.residentsleeper.update.AppUpdateInfo
import com.residentsleeper.update.AppUpdateManager
import com.residentsleeper.update.InstallResult
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.roundToInt

@Composable
fun AppUpdateDialog(
    updateInfo: AppUpdateInfo,
    onDismiss: () -> Unit,
    onSkipVersion: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var isDownloading by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var downloadedApk by remember { mutableStateOf<File?>(null) }
    var backupLocation by remember { mutableStateOf<String?>(null) }
    var needsPermissionHint by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun triggerInstall(file: File) {
        when (val result = AppUpdateManager.installApk(context, file)) {
            InstallResult.Launched -> {
                needsPermissionHint = false
                onDismiss()
            }
            InstallResult.NeedsPermission -> {
                needsPermissionHint = true
            }
            is InstallResult.Error -> {
                errorMessage = result.message
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (!isDownloading) onDismiss() },
        title = {
            Text(
                text = stringResource(R.string.update_dialog_title, updateInfo.versionTag),
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(
                        R.string.update_dialog_versions,
                        AppUpdateManager.currentVersionName(context),
                        updateInfo.versionTag
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                if (updateInfo.changelog.isNotBlank()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = updateInfo.changelog,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                if (isDownloading) {
                    Spacer(modifier = Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = stringResource(
                            R.string.update_downloading_progress,
                            (progress * 100f).roundToInt()
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (!backupLocation.isNullOrBlank()) {
                    Text(
                        text = stringResource(R.string.update_backup_saved, backupLocation!!),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (needsPermissionHint) {
                    Text(
                        text = stringResource(R.string.update_permission_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                if (!errorMessage.isNullOrBlank()) {
                    Text(
                        text = errorMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            val readyFile = downloadedApk
            if (readyFile != null && readyFile.exists()) {
                Button(onClick = { triggerInstall(readyFile) }) {
                    Text(stringResource(R.string.update_btn_install))
                }
            } else {
                Button(
                    enabled = !isDownloading,
                    onClick = {
                        isDownloading = true
                        progress = 0f
                        errorMessage = null
                        needsPermissionHint = false
                        scope.launch {
                            val backupResult = AppUpdateManager.createPreUpdateBackup(context)
                            backupResult.onSuccess { loc -> backupLocation = loc }

                            val result = AppUpdateManager.downloadApk(context, updateInfo) { p ->
                                progress = p
                            }
                            isDownloading = false
                            result.fold(
                                onSuccess = { file ->
                                    downloadedApk = file
                                    triggerInstall(file)
                                },
                                onFailure = { err ->
                                    errorMessage = err.localizedMessage ?: context.getString(R.string.update_download_failed)
                                }
                            )
                        }
                    }
                ) {
                    Text(stringResource(R.string.update_btn_download_install))
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                if (downloadedApk == null) {
                    TextButton(onClick = onSkipVersion) {
                        Text(stringResource(R.string.update_btn_skip))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.update_btn_later))
                }
            }
        }
    )
}
