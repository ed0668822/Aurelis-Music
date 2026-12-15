// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import android.text.format.Formatter
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.music.aurelis.R
import com.music.aurelis.data.stats.Backup
import com.music.aurelis.data.stats.BackupEncryption
import com.music.aurelis.data.stats.drive.DriveBiometricUnlock
import com.music.aurelis.data.stats.drive.DriveSyncCadence
import com.music.aurelis.data.stats.drive.GoogleDriveAuthManager
import com.music.aurelis.data.stats.drive.GoogleDriveBackupRepository
import com.music.aurelis.ui.components.IosSwitch
import com.music.aurelis.ui.icons.SfIcons
import kotlinx.coroutines.launch

/**
 * Compact AMOLED full-screen sheet for **Aurelis Recovery** — end-to-end
 * encrypted single-container Google Drive backup & periodic sync.
 */
@Composable
internal fun GoogleDriveRecoverySheet(
    onDismiss: () -> Unit,
    localBackupBusy: Boolean,
    onRequestLocalExport: () -> Unit,
    onRequestLocalImport: () -> Unit,
    onPendingRestore: (Backup.BackupFile) -> Unit,
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val state by GoogleDriveAuthManager.state.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Sync, 1 = Vault E2EE
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var showPassphraseDialog by remember { mutableStateOf(false) }
    var passphraseDialogForSync by remember { mutableStateOf(false) }
    var showRestorePassphraseDialog by remember { mutableStateOf(false) }
    var restoreUnlockError by remember { mutableStateOf<String?>(null) }
    var showDeleteCloudConfirm by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }

    val biometricAvailable = remember(context) { DriveBiometricUnlock.isAvailable(context) }

    LaunchedEffect(state.connected) {
        if (state.connected) {
            GoogleDriveBackupRepository.probeRemoteContainer(context)
        }
    }

    fun runSyncWithPassphrase(passphrase: CharArray, persistForAutoSync: Boolean) {
        busy = true
        errorMessage = null
        statusMessage = null
        scope.launch {
            try {
                if (persistForAutoSync) {
                    val targetCadence = state.syncCadence.takeUnless { it == DriveSyncCadence.OFF }
                        ?: DriveSyncCadence.DAILY
                    GoogleDriveBackupRepository.enableAutoSync(context, passphrase, targetCadence)
                }
                GoogleDriveBackupRepository.syncNow(context, passphrase, state.backupScope).fold(
                    onSuccess = { res ->
                        statusMessage = uiResources.getString(
                            R.string.gdrive_backup_sync_succeeded,
                            formatShortTimestamp(res.exportedAt),
                        )
                    },
                    onFailure = { err ->
                        errorMessage = uiResources.getString(
                            R.string.gdrive_backup_sync_failed,
                            err.message ?: uiResources.getString(R.string.unknown_error),
                        )
                    },
                )
            } finally {
                passphrase.fill('\u0000')
                busy = false
            }
        }
    }

    fun runRestoreWithPassphrase(passphrase: CharArray) {
        busy = true
        errorMessage = null
        restoreUnlockError = null
        scope.launch {
            try {
                GoogleDriveBackupRepository.fetchLatestForRestore(context, passphrase).fold(
                    onSuccess = { preview ->
                        showRestorePassphraseDialog = false
                        onPendingRestore(preview.backupFile)
                    },
                    onFailure = { err ->
                        if (err is BackupEncryption.AuthenticationFailed) {
                            restoreUnlockError = uiResources.getString(R.string.backup_unlock_failed)
                            showRestorePassphraseDialog = true
                        } else {
                            errorMessage = uiResources.getString(
                                R.string.gdrive_backup_sync_failed,
                                err.message ?: uiResources.getString(R.string.unknown_error),
                            )
                        }
                    },
                )
            } finally {
                passphrase.fill('\u0000')
                busy = false
            }
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 28.dp),
            ) {
                // Top circular back button
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.85f))
                            .border(
                                width = 0.75.dp,
                                color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                                shape = CircleShape,
                            )
                            .clickable(onClick = onDismiss),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = SfIcons.ArrowBack,
                            contentDescription = stringResource(R.string.close),
                            tint = MaterialTheme.colorScheme.onBackground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }

                // Title
                Text(
                    text = stringResource(R.string.gdrive_recovery_title),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
                Text(
                    text = stringResource(R.string.gdrive_backup_e2e_badge),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )

                Spacer(Modifier.height(14.dp))

                // Compact segmented control: Sync / Vault E2EE
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    RecoverySegmentTab(
                        label = stringResource(R.string.gdrive_tab_sync),
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f),
                    )
                    RecoverySegmentTab(
                        label = stringResource(R.string.gdrive_tab_vault),
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Inline status / error banner
                val bannerError = errorMessage ?: state.error
                if (!bannerError.isNullOrBlank()) {
                    Text(
                        text = bannerError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                } else if (!statusMessage.isNullOrBlank()) {
                    Text(
                        text = statusMessage!!,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }

                if (selectedTab == 0) {
                    // --- TAB 0: SYNC ---
                    val lastSyncLabel = state.lastSyncAt?.let(::formatShortTimestamp)
                        ?: state.remoteModifiedTime?.let(::formatShortTimestamp)
                        ?: stringResource(R.string.gdrive_last_sync_never)
                    val containerSubtitle = when {
                        state.remoteContainerDetected && state.remoteSizeBytes > 0L ->
                            stringResource(
                                R.string.gdrive_container_detected_size,
                                Formatter.formatShortFileSize(context, state.remoteSizeBytes),
                            )
                        state.remoteContainerDetected ->
                            stringResource(R.string.gdrive_container_detected)
                        else -> null
                    }

                    SettingsGroup(topSpacing = 14.dp) {
                        SettingsRow(
                            icon = if (state.connected && state.remoteContainerDetected) SfIcons.CloudDone else SfIcons.Cloud,
                            title = stringResource(R.string.gdrive_last_sync_label),
                            subtitle = containerSubtitle,
                            value = lastSyncLabel,
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Primary pill CTA ("Sync now")
                    val canSync = state.configured && state.connected && !busy && !state.busy
                    Button(
                        onClick = {
                            val stored = GoogleDriveAuthManager.readAutoSyncPassphrase(context)
                            if (stored != null) {
                                runSyncWithPassphrase(stored, persistForAutoSync = false)
                            } else {
                                passphraseDialogForSync = true
                                showPassphraseDialog = true
                            }
                        },
                        enabled = canSync,
                        shape = RoundedCornerShape(999.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.onBackground,
                            contentColor = MaterialTheme.colorScheme.background,
                            disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                            disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(50.dp),
                    ) {
                        if (busy || state.busy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.background,
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.gdrive_backup_sync_now),
                                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            )
                        }
                    }

                    // GOOGLE ACCOUNT
                    SettingsGroup(header = stringResource(R.string.gdrive_section_account)) {
                        if (!state.connected) {
                            SettingsRow(
                                icon = SfIcons.Person,
                                title = stringResource(R.string.gdrive_connect_account),
                                subtitle = if (state.configured) {
                                    stringResource(R.string.gdrive_backup_subtitle)
                                } else {
                                    stringResource(R.string.gdrive_backup_not_configured)
                                },
                                enabled = state.configured && !busy && !state.busy,
                                onClick = { GoogleDriveAuthManager.beginSignIn(context) },
                            )
                        } else {
                            SettingsRow(
                                icon = SfIcons.CloudDone,
                                title = stringResource(R.string.gdrive_connected_account),
                                subtitle = if (state.remoteContainerDetected) {
                                    stringResource(R.string.gdrive_container_detected)
                                } else {
                                    stringResource(R.string.gdrive_container_ready)
                                },
                            )
                            RowDivider()
                            SettingsRow(
                                icon = SfIcons.Logout,
                                title = stringResource(R.string.gdrive_backup_disconnect),
                                subtitle = stringResource(R.string.gdrive_backup_disconnect_subtitle),
                                enabled = !busy,
                                onClick = { showDisconnectConfirm = true },
                            )
                        }
                    }

                    // AUTO SYNC
                    SettingsGroup(
                        header = stringResource(R.string.gdrive_section_auto_sync),
                        footer = stringResource(R.string.gdrive_auto_sync_footer),
                    ) {
                        val cadences = listOf(
                            DriveSyncCadence.OFF to stringResource(R.string.gdrive_cadence_off),
                            DriveSyncCadence.DAILY to stringResource(R.string.gdrive_cadence_daily),
                            DriveSyncCadence.WEEKLY to stringResource(R.string.gdrive_cadence_weekly),
                            DriveSyncCadence.MONTHLY to stringResource(R.string.gdrive_cadence_monthly),
                        )
                        cadences.forEachIndexed { index, (cadence, label) ->
                            if (index > 0) RowDivider()
                            SettingsRow(
                                title = label,
                                enabled = state.connected && !busy,
                                trailing = if (state.syncCadence == cadence) {
                                    {
                                        Icon(
                                            imageVector = SfIcons.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onBackground,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                } else {
                                    null
                                },
                                onClick = {
                                    if (cadence != DriveSyncCadence.OFF && !state.hasPassphrase) {
                                        GoogleDriveAuthManager.setSyncCadence(context, cadence)
                                        passphraseDialogForSync = true
                                        showPassphraseDialog = true
                                    } else {
                                        GoogleDriveBackupRepository.updateSchedule(
                                            context = context,
                                            cadence = cadence,
                                            allowMeteredNetwork = state.syncOverMobileData,
                                        )
                                    }
                                },
                            )
                        }
                    }

                    SettingsGroup(topSpacing = 14.dp) {
                        SettingsRow(
                            icon = SfIcons.SignalCellularAlt,
                            title = stringResource(R.string.gdrive_mobile_data_title),
                            subtitle = stringResource(R.string.gdrive_mobile_data_subtitle),
                            enabled = state.connected && !busy,
                            checked = state.syncOverMobileData,
                            trailing = {
                                IosSwitch(
                                    checked = state.syncOverMobileData,
                                    enabled = state.connected && !busy,
                                    onCheckedChange = { allow ->
                                        GoogleDriveBackupRepository.updateSchedule(
                                            context = context,
                                            cadence = state.syncCadence,
                                            allowMeteredNetwork = allow,
                                        )
                                    },
                                )
                            },
                            onClick = {
                                GoogleDriveBackupRepository.updateSchedule(
                                    context = context,
                                    cadence = state.syncCadence,
                                    allowMeteredNetwork = !state.syncOverMobileData,
                                )
                            },
                        )
                    }

                    // GOOGLE DRIVE: restore the cloud container (backing up is the Sync button).
                    SettingsGroup(
                        header = stringResource(R.string.gdrive_section_drive_backup),
                        footer = stringResource(R.string.gdrive_privacy_footer),
                    ) {
                        SettingsRow(
                            icon = SfIcons.FileDownload,
                            title = stringResource(R.string.gdrive_backup_restore),
                            subtitle = if (state.connected) {
                                stringResource(R.string.gdrive_backup_restore_subtitle)
                            } else {
                                stringResource(R.string.gdrive_connect_first_hint)
                            },
                            enabled = state.connected && !busy,
                            onClick = {
                                val stored = GoogleDriveAuthManager.readAutoSyncPassphrase(context)
                                if (stored != null && state.biometricUnlockEnabled && biometricAvailable) {
                                    DriveBiometricUnlock.authenticate(
                                        context = context,
                                        title = uiResources.getString(R.string.gdrive_biometric_prompt_title),
                                        subtitle = uiResources.getString(R.string.gdrive_biometric_prompt_subtitle),
                                        cancelLabel = uiResources.getString(R.string.cancel),
                                        onSuccess = { runRestoreWithPassphrase(stored) },
                                        onFailure = {
                                            stored.fill('\u0000')
                                            showRestorePassphraseDialog = true
                                        },
                                    )
                                } else {
                                    stored?.fill('\u0000')
                                    restoreUnlockError = null
                                    showRestorePassphraseDialog = true
                                }
                            },
                        )
                    }

                    // LOCAL FILE: encrypted export/import through the system file picker.
                    // Works without a Google account, so it is always available.
                    SettingsGroup(header = stringResource(R.string.gdrive_section_local_file)) {
                        SettingsRow(
                            icon = SfIcons.FileUpload,
                            title = stringResource(R.string.export_data),
                            subtitle = stringResource(R.string.backup_encrypted_subtitle),
                            enabled = !busy && !localBackupBusy,
                            onClick = {
                                onDismiss()
                                onRequestLocalExport()
                            },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.FileDownload,
                            title = stringResource(R.string.import_data),
                            subtitle = stringResource(R.string.backup_restore_subtitle),
                            enabled = !busy && !localBackupBusy,
                            onClick = {
                                onDismiss()
                                onRequestLocalImport()
                            },
                        )
                    }
                } else {
                    // --- TAB 1: VAULT E2EE ---
                    SettingsGroup(header = stringResource(R.string.gdrive_section_vault_security)) {
                        SettingsRow(
                            icon = SfIcons.Key,
                            title = stringResource(R.string.gdrive_vault_passphrase_title),
                            subtitle = if (state.hasPassphrase) {
                                stringResource(R.string.gdrive_vault_passphrase_set)
                            } else {
                                stringResource(R.string.gdrive_vault_passphrase_unset)
                            },
                            enabled = !busy,
                            onClick = {
                                passphraseDialogForSync = false
                                showPassphraseDialog = true
                            },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.Lock,
                            title = stringResource(R.string.gdrive_biometric_title),
                            subtitle = stringResource(R.string.gdrive_biometric_subtitle),
                            enabled = state.hasPassphrase && biometricAvailable && !busy,
                            checked = state.biometricUnlockEnabled,
                            trailing = {
                                IosSwitch(
                                    checked = state.biometricUnlockEnabled,
                                    enabled = state.hasPassphrase && biometricAvailable && !busy,
                                    onCheckedChange = { enable ->
                                        if (enable) {
                                            DriveBiometricUnlock.authenticate(
                                                context = context,
                                                title = uiResources.getString(R.string.gdrive_biometric_prompt_title),
                                                subtitle = uiResources.getString(R.string.gdrive_biometric_prompt_subtitle),
                                                cancelLabel = uiResources.getString(R.string.cancel),
                                                onSuccess = {
                                                    GoogleDriveAuthManager.setBiometricUnlockEnabled(context, true)
                                                },
                                                onFailure = { /* Keep previous state */ },
                                            )
                                        } else {
                                            GoogleDriveAuthManager.setBiometricUnlockEnabled(context, false)
                                        }
                                    },
                                )
                            },
                            onClick = {
                                val next = !state.biometricUnlockEnabled
                                if (next) {
                                    DriveBiometricUnlock.authenticate(
                                        context = context,
                                        title = uiResources.getString(R.string.gdrive_biometric_prompt_title),
                                        subtitle = uiResources.getString(R.string.gdrive_biometric_prompt_subtitle),
                                        cancelLabel = uiResources.getString(R.string.cancel),
                                        onSuccess = {
                                            GoogleDriveAuthManager.setBiometricUnlockEnabled(context, true)
                                        },
                                        onFailure = { /* Keep previous state */ },
                                    )
                                } else {
                                    GoogleDriveAuthManager.setBiometricUnlockEnabled(context, false)
                                }
                            },
                        )
                    }

                    // SELECTIVE DATA CATEGORIES (no standalone Replay; includes AUI profile)
                    val scopeCfg = state.backupScope
                    SettingsGroup(
                        header = stringResource(R.string.gdrive_section_included_data),
                        footer = stringResource(R.string.gdrive_included_data_footer),
                    ) {
                        SettingsRow(
                            icon = SfIcons.History,
                            title = stringResource(R.string.gdrive_scope_history),
                            subtitle = stringResource(R.string.gdrive_scope_history_subtitle),
                            checked = scopeCfg.includeHistoryAndMinutes,
                            trailing = {
                                IosSwitch(
                                    checked = scopeCfg.includeHistoryAndMinutes,
                                    onCheckedChange = {
                                        GoogleDriveAuthManager.updateBackupScope(
                                            context,
                                            scopeCfg.copy(includeHistoryAndMinutes = it),
                                        )
                                    },
                                )
                            },
                            onClick = {
                                GoogleDriveAuthManager.updateBackupScope(
                                    context,
                                    scopeCfg.copy(includeHistoryAndMinutes = !scopeCfg.includeHistoryAndMinutes),
                                )
                            },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.PlaylistPlay,
                            title = stringResource(R.string.gdrive_scope_playlists),
                            subtitle = stringResource(R.string.gdrive_scope_playlists_subtitle),
                            checked = scopeCfg.includePlaylistsAndAlbums,
                            trailing = {
                                IosSwitch(
                                    checked = scopeCfg.includePlaylistsAndAlbums,
                                    onCheckedChange = {
                                        GoogleDriveAuthManager.updateBackupScope(
                                            context,
                                            scopeCfg.copy(includePlaylistsAndAlbums = it),
                                        )
                                    },
                                )
                            },
                            onClick = {
                                GoogleDriveAuthManager.updateBackupScope(
                                    context,
                                    scopeCfg.copy(includePlaylistsAndAlbums = !scopeCfg.includePlaylistsAndAlbums),
                                )
                            },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.Heart,
                            title = stringResource(R.string.gdrive_scope_likes),
                            subtitle = stringResource(R.string.gdrive_scope_likes_subtitle),
                            checked = scopeCfg.includeLikes,
                            trailing = {
                                IosSwitch(
                                    checked = scopeCfg.includeLikes,
                                    onCheckedChange = {
                                        GoogleDriveAuthManager.updateBackupScope(
                                            context,
                                            scopeCfg.copy(includeLikes = it),
                                        )
                                    },
                                )
                            },
                            onClick = {
                                GoogleDriveAuthManager.updateBackupScope(
                                    context,
                                    scopeCfg.copy(includeLikes = !scopeCfg.includeLikes),
                                )
                            },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.Settings,
                            title = stringResource(R.string.gdrive_scope_settings),
                            subtitle = stringResource(R.string.gdrive_scope_settings_subtitle),
                            checked = scopeCfg.includeSettings,
                            trailing = {
                                IosSwitch(
                                    checked = scopeCfg.includeSettings,
                                    onCheckedChange = {
                                        GoogleDriveAuthManager.updateBackupScope(
                                            context,
                                            scopeCfg.copy(includeSettings = it),
                                        )
                                    },
                                )
                            },
                            onClick = {
                                GoogleDriveAuthManager.updateBackupScope(
                                    context,
                                    scopeCfg.copy(includeSettings = !scopeCfg.includeSettings),
                                )
                            },
                        )
                        RowDivider()
                        SettingsRow(
                            icon = SfIcons.AutoAwesome,
                            title = stringResource(R.string.gdrive_scope_intelligence),
                            subtitle = stringResource(R.string.gdrive_scope_intelligence_subtitle),
                            checked = scopeCfg.includeIntelligenceProfile,
                            trailing = {
                                IosSwitch(
                                    checked = scopeCfg.includeIntelligenceProfile,
                                    onCheckedChange = {
                                        GoogleDriveAuthManager.updateBackupScope(
                                            context,
                                            scopeCfg.copy(includeIntelligenceProfile = it),
                                        )
                                    },
                                )
                            },
                            onClick = {
                                GoogleDriveAuthManager.updateBackupScope(
                                    context,
                                    scopeCfg.copy(includeIntelligenceProfile = !scopeCfg.includeIntelligenceProfile),
                                )
                            },
                        )
                    }

                    // CLOUD DELETE (keeps local data intact)
                    if (state.connected) {
                        SettingsGroup(header = stringResource(R.string.gdrive_section_cloud_manage)) {
                            SettingsRow(
                                icon = SfIcons.Trash,
                                iconTint = MaterialTheme.colorScheme.error,
                                title = stringResource(R.string.gdrive_delete_cloud_title),
                                subtitle = stringResource(R.string.gdrive_delete_cloud_subtitle),
                                enabled = !busy,
                                onClick = { showDeleteCloudConfirm = true },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showPassphraseDialog) {
        VaultPassphraseDialog(
            confirmMode = true,
            errorText = null,
            onDismiss = { showPassphraseDialog = false },
            onConfirm = { passphrase ->
                showPassphraseDialog = false
                if (passphraseDialogForSync && state.connected) {
                    runSyncWithPassphrase(passphrase, persistForAutoSync = true)
                } else {
                    val saved = GoogleDriveBackupRepository.enableAutoSync(context, passphrase).isSuccess
                    passphrase.fill('\u0000')
                    if (saved) {
                        statusMessage = uiResources.getString(R.string.gdrive_backup_auto_sync_enabled)
                    } else {
                        errorMessage = uiResources.getString(R.string.gdrive_backup_storage_error)
                    }
                }
            },
        )
    }

    if (showRestorePassphraseDialog) {
        VaultPassphraseDialog(
            confirmMode = false,
            errorText = restoreUnlockError,
            onDismiss = {
                showRestorePassphraseDialog = false
                restoreUnlockError = null
            },
            onConfirm = { passphrase ->
                runRestoreWithPassphrase(passphrase)
            },
        )
    }

    if (showDeleteCloudConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteCloudConfirm = false },
            title = { Text(stringResource(R.string.gdrive_delete_cloud_title)) },
            text = { Text(stringResource(R.string.gdrive_delete_cloud_confirm)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteCloudConfirm = false
                        busy = true
                        errorMessage = null
                        scope.launch {
                            GoogleDriveBackupRepository.deleteRemoteBackup(context).fold(
                                onSuccess = {
                                    statusMessage = uiResources.getString(R.string.gdrive_delete_cloud_done)
                                },
                                onFailure = { err ->
                                    errorMessage = uiResources.getString(
                                        R.string.gdrive_backup_sync_failed,
                                        err.message ?: uiResources.getString(R.string.unknown_error),
                                    )
                                },
                            )
                            busy = false
                        }
                    },
                ) {
                    Text(
                        text = stringResource(R.string.delete),
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteCloudConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }

    if (showDisconnectConfirm) {
        AlertDialog(
            onDismissRequest = { showDisconnectConfirm = false },
            title = { Text(stringResource(R.string.gdrive_backup_disconnect)) },
            text = { Text(stringResource(R.string.gdrive_backup_disconnect_subtitle)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDisconnectConfirm = false
                        GoogleDriveAuthManager.disconnect(context)
                        statusMessage = uiResources.getString(R.string.gdrive_backup_disconnected)
                    },
                ) {
                    Text(stringResource(R.string.gdrive_backup_disconnect))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDisconnectConfirm = false }) {
                    Text(stringResource(R.string.cancel))
                }
            },
        )
    }
}

@Composable
private fun RecoverySegmentTab(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.onBackground else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 9.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelLarge.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            ),
            color = if (selected) {
                MaterialTheme.colorScheme.background
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun VaultPassphraseDialog(
    confirmMode: Boolean,
    errorText: String?,
    onDismiss: () -> Unit,
    onConfirm: (CharArray) -> Unit,
) {
    var password by remember { mutableStateOf("") }
    var confirmation by remember { mutableStateOf("") }
    val inputOptions = KeyboardOptions(keyboardType = KeyboardType.Password, autoCorrectEnabled = false)
    val validLength = password.length in Backup.MIN_PASSPHRASE_LENGTH..Backup.MAX_PASSPHRASE_LENGTH
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (confirmMode) R.string.gdrive_vault_passphrase_title else R.string.backup_unlock_title,
                ),
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = errorText ?: stringResource(
                        if (confirmMode) R.string.gdrive_vault_passphrase_hint else R.string.backup_unlock_hint,
                    ),
                    color = if (errorText != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedTextField(
                    value = password,
                    onValueChange = { if (it.length <= Backup.MAX_PASSPHRASE_LENGTH) password = it },
                    label = { Text(stringResource(R.string.backup_passphrase)) },
                    supportingText = {
                        Text("${password.length} / ${Backup.MAX_PASSPHRASE_LENGTH}")
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = inputOptions,
                    modifier = Modifier.fillMaxWidth(),
                )
                if (confirmMode) {
                    OutlinedTextField(
                        value = confirmation,
                        onValueChange = { if (it.length <= Backup.MAX_PASSPHRASE_LENGTH) confirmation = it },
                        label = { Text(stringResource(R.string.backup_confirm_passphrase)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = inputOptions,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = if (confirmMode) {
                    validLength && password.isNotBlank() && password == confirmation
                } else {
                    password.isNotEmpty()
                },
                onClick = {
                    val chars = password.toCharArray()
                    password = ""
                    confirmation = ""
                    onConfirm(chars)
                },
            ) {
                Text(stringResource(if (confirmMode) R.string.save else R.string.backup_unlock))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

private fun formatShortTimestamp(isoTimestamp: String): String =
    isoTimestamp.substringBefore('T').ifBlank { isoTimestamp }
