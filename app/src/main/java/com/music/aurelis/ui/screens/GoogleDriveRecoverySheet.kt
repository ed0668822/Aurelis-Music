// SPDX-FileCopyrightText: © 2026 Aurelis

package com.music.aurelis.ui.screens

import android.content.ActivityNotFoundException
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.graphics.vector.ImageVector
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
import com.music.aurelis.data.stats.BackupScope
import com.music.aurelis.data.stats.drive.DriveBiometricUnlock
import com.music.aurelis.data.stats.drive.DriveSyncCadence
import com.music.aurelis.data.stats.drive.GoogleDriveAuthManager
import com.music.aurelis.data.stats.drive.GoogleDriveAuthState
import com.music.aurelis.data.stats.drive.GoogleDriveBackupRepository
import com.music.aurelis.ui.components.IosSwitch
import com.music.aurelis.ui.icons.SfIcons
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val AccentBlue = Color(0xFF5B8CFF)
private val AccentEmerald = Color(0xFF34D399)
private val AccentAmber = Color(0xFFFBBF24)
private val AccentCoral = Color(0xFFF87171)

/**
 * Compact AMOLED full-screen sheet for **Aurelis Recovery** — two clean tabs:
 * **Google Drive** (with real two-color Drive storage quota bar) and **Local**
 * (with persistent status, shared category scope, and a clear comparison guide).
 */
@Composable
internal fun GoogleDriveRecoverySheet(
    onDismiss: () -> Unit,
    localBackupBusy: Boolean,
    @Suppress("UNUSED_PARAMETER") onRequestLocalExport: () -> Unit,
    onRequestLocalImport: () -> Unit,
    onPendingRestore: (Backup.BackupFile) -> Unit,
) {
    val context = LocalContext.current
    val uiResources = LocalResources.current
    val scope = rememberCoroutineScope()
    val state by GoogleDriveAuthManager.state.collectAsStateWithLifecycle()

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Google Drive, 1 = Local
    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    var driveAdvancedOpen by remember { mutableStateOf(false) }
    var localCompareOpen by remember { mutableStateOf(true) }
    var localScopeOpen by remember { mutableStateOf(false) }

    var showPassphraseDialog by remember { mutableStateOf(false) }
    var passphraseDialogForSync by remember { mutableStateOf(false) }
    var showRestorePassphraseDialog by remember { mutableStateOf(false) }
    var restoreUnlockError by remember { mutableStateOf<String?>(null) }
    var showDeleteCloudConfirm by remember { mutableStateOf(false) }
    var showDisconnectConfirm by remember { mutableStateOf(false) }
    var showLocalExportPassphraseDialog by remember { mutableStateOf(false) }
    var pendingLocalExportPassphrase by remember { mutableStateOf<CharArray?>(null) }

    val biometricAvailable = remember(context) { DriveBiometricUnlock.isAvailable(context) }

    val localExportPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/octet-stream"),
    ) { target ->
        val passphrase = pendingLocalExportPassphrase?.takeIf { target != null }?.copyOf()
        pendingLocalExportPassphrase?.fill('\u0000')
        pendingLocalExportPassphrase = null
        if (target == null) {
            busy = false
            return@rememberLauncherForActivityResult
        }
        if (passphrase == null) {
            busy = false
            errorMessage = uiResources.getString(R.string.backup_create_again)
            return@rememberLauncherForActivityResult
        }
        scope.launch {
            try {
                val activeScope = GoogleDriveAuthManager.readBackupScope(context)
                Backup.exportLocalEncrypted(context, target, passphrase, activeScope).fold(
                    onSuccess = { summary ->
                        GoogleDriveAuthManager.recordLocalExportMetadata(
                            context = context,
                            exportedAt = summary.exportedAt,
                            months = summary.months,
                            sizeBytes = summary.sizeBytes,
                        )
                        statusMessage = uiResources.getString(
                            R.string.gdrive_your_data_last_local,
                            formatFriendlyTimestamp(summary.exportedAt),
                        )
                    },
                    onFailure = { err ->
                        errorMessage = uiResources.getString(
                            R.string.export_failed,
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

    fun launchLocalExportWithPassphrase(passphrase: CharArray) {
        busy = true
        errorMessage = null
        statusMessage = null
        pendingLocalExportPassphrase = passphrase
        try {
            localExportPicker.launch(Backup.suggestedName())
        } catch (_: ActivityNotFoundException) {
            passphrase.fill('\u0000')
            pendingLocalExportPassphrase = null
            busy = false
            errorMessage = uiResources.getString(R.string.backup_picker_missing)
        }
    }

    LaunchedEffect(state.connected) {
        if (state.connected) {
            GoogleDriveBackupRepository.probeRemoteContainer(context)
        }
    }

    fun runSyncWithPassphrase(passphrase: CharArray, persistForAutoSync: Boolean) {
        if (!state.backupScope.hasAnySelection()) {
            passphrase.fill('\u0000')
            errorMessage = uiResources.getString(R.string.gdrive_scope_empty_error)
            return
        }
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
                            formatFriendlyTimestamp(res.exportedAt),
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

    fun triggerLocalExport() {
        if (!state.backupScope.hasAnySelection()) {
            errorMessage = uiResources.getString(R.string.gdrive_scope_empty_error)
            return
        }
        errorMessage = null
        if (state.reuseVaultForLocal && state.hasPassphrase) {
            val stored = GoogleDriveAuthManager.readAutoSyncPassphrase(context)
            if (stored != null) {
                if (state.biometricUnlockEnabled && biometricAvailable) {
                    DriveBiometricUnlock.authenticate(
                        context = context,
                        title = uiResources.getString(R.string.gdrive_biometric_prompt_title),
                        subtitle = uiResources.getString(R.string.gdrive_biometric_prompt_subtitle),
                        cancelLabel = uiResources.getString(R.string.cancel),
                        onSuccess = { launchLocalExportWithPassphrase(stored) },
                        onFailure = {
                            stored.fill('\u0000')
                            showLocalExportPassphraseDialog = true
                        },
                    )
                } else {
                    launchLocalExportWithPassphrase(stored)
                }
                return
            }
        }
        showLocalExportPassphraseDialog = true
    }

    val activeCategories = countActiveCategories(state.backupScope)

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
                // Top bar: back button + calm privacy pill
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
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

                    Row(
                        modifier = Modifier
                            .clip(RoundedCornerShape(999.dp))
                            .background(AccentEmerald.copy(alpha = 0.12f))
                            .border(0.75.dp, AccentEmerald.copy(alpha = 0.3f), RoundedCornerShape(999.dp))
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Icon(
                            imageVector = SfIcons.Lock,
                            contentDescription = null,
                            tint = AccentEmerald,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = stringResource(R.string.gdrive_private_badge),
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = AccentEmerald,
                        )
                    }
                }

                // Title + approachable subtitle
                Text(
                    text = stringResource(R.string.gdrive_recovery_title),
                    style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )
                Text(
                    text = stringResource(R.string.gdrive_recovery_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp),
                )

                Spacer(Modifier.height(14.dp))

                // Two clean tabs: Google Drive | Local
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
                        label = stringResource(R.string.gdrive_tab_drive),
                        icon = SfIcons.Cloud,
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        modifier = Modifier.weight(1f),
                    )
                    RecoverySegmentTab(
                        label = stringResource(R.string.gdrive_tab_local),
                        icon = SfIcons.Storage,
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        modifier = Modifier.weight(1f),
                    )
                }

                // Inline status / error banner
                val bannerError = errorMessage ?: state.error
                val bannerStatus = statusMessage
                if (!bannerError.isNullOrBlank()) {
                    Text(
                        text = bannerError,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                } else if (!bannerStatus.isNullOrBlank()) {
                    Text(
                        text = bannerStatus,
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentEmerald,
                        modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp),
                    )
                }

                if (selectedTab == 0) {
                    // --- TAB 0: GOOGLE DRIVE ---
                    if (!state.connected) {
                        DriveDisconnectedHero(
                            configured = state.configured,
                            busy = busy || state.busy,
                            onConnect = { GoogleDriveAuthManager.beginSignIn(context) },
                            onSwitchToLocal = { selectedTab = 1 },
                        )
                    } else {
                        DriveConnectedHeroCard(
                            state = state,
                            activeCategories = activeCategories,
                            busy = busy || state.busy,
                            onDisconnect = { showDisconnectConfirm = true },
                            onSyncNow = {
                                val stored = GoogleDriveAuthManager.readAutoSyncPassphrase(context)
                                if (stored != null) {
                                    runSyncWithPassphrase(stored, persistForAutoSync = false)
                                } else {
                                    passphraseDialogForSync = true
                                    showPassphraseDialog = true
                                }
                            },
                            onRestore = {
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

                        // Auto-sync cadence chips + mobile data toggle
                        DriveAutoSyncSection(
                            state = state,
                            busy = busy,
                            onSelectCadence = { cadence ->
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
                            onToggleMobileData = { allow ->
                                GoogleDriveBackupRepository.updateSchedule(
                                    context = context,
                                    cadence = state.syncCadence,
                                    allowMeteredNetwork = allow,
                                )
                            },
                        )

                        // Progressive disclosure: What to back up & security
                        val bioLabel = if (state.biometricUnlockEnabled) {
                            stringResource(R.string.gdrive_biometric_active)
                        } else {
                            stringResource(R.string.gdrive_biometric_manual)
                        }
                        CollapsibleSectionCard(
                            icon = SfIcons.Sliders,
                            iconTint = AccentBlue,
                            title = stringResource(R.string.gdrive_advanced_title),
                            subtitle = stringResource(R.string.gdrive_advanced_summary, activeCategories, bioLabel),
                            expanded = driveAdvancedOpen,
                            onToggle = { driveAdvancedOpen = !driveAdvancedOpen },
                        ) {
                            BackupScopeRows(
                                scopeCfg = state.backupScope,
                                onUpdate = { updated -> GoogleDriveAuthManager.updateBackupScope(context, updated) },
                            )
                            Spacer(Modifier.height(10.dp))
                            SettingsGroup(topSpacing = 0.dp) {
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
                                                        onFailure = {},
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
                                                onFailure = {},
                                            )
                                        } else {
                                            GoogleDriveAuthManager.setBiometricUnlockEnabled(context, false)
                                        }
                                    },
                                )
                                RowDivider()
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
                } else {
                    // --- TAB 1: LOCAL + COMPARISON ---
                    LocalBackupHeroCard(
                        state = state,
                        activeCategories = activeCategories,
                        busy = busy || localBackupBusy,
                        onToggleReuseVault = { reuse ->
                            GoogleDriveAuthManager.setReuseVaultForLocal(context, reuse)
                        },
                        onExport = ::triggerLocalExport,
                        onImport = {
                            errorMessage = null
                            onRequestLocalImport()
                        },
                    )

                    // Clear user-friendly comparison card: Google Drive vs Local
                    CollapsibleSectionCard(
                        icon = SfIcons.Info,
                        iconTint = AccentBlue,
                        title = stringResource(R.string.gdrive_compare_title),
                        subtitle = stringResource(R.string.gdrive_compare_subtitle),
                        expanded = localCompareOpen,
                        onToggle = { localCompareOpen = !localCompareOpen },
                    ) {
                        DriveVsLocalComparisonCard()
                    }

                    // Shared category scope (synced with Google Drive)
                    CollapsibleSectionCard(
                        icon = SfIcons.Sliders,
                        iconTint = AccentEmerald,
                        title = stringResource(R.string.gdrive_local_categories_title),
                        subtitle = stringResource(R.string.gdrive_local_categories_subtitle, activeCategories),
                        expanded = localScopeOpen,
                        onToggle = { localScopeOpen = !localScopeOpen },
                    ) {
                        BackupScopeRows(
                            scopeCfg = state.backupScope,
                            onUpdate = { updated -> GoogleDriveAuthManager.updateBackupScope(context, updated) },
                        )
                    }
                }
            }
        }
    }

    if (showLocalExportPassphraseDialog) {
        VaultPassphraseDialog(
            confirmMode = true,
            errorText = null,
            onDismiss = { showLocalExportPassphraseDialog = false },
            onConfirm = { passphrase ->
                showLocalExportPassphraseDialog = false
                launchLocalExportWithPassphrase(passphrase)
            },
        )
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
private fun DriveDisconnectedHero(
    configured: Boolean,
    busy: Boolean,
    onConnect: () -> Unit,
    onSwitchToLocal: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f), RoundedCornerShape(20.dp))
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(AccentBlue.copy(alpha = 0.16f))
                    .border(0.75.dp, AccentBlue.copy(alpha = 0.35f), RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = SfIcons.Cloud,
                    contentDescription = null,
                    tint = AccentBlue,
                    modifier = Modifier.size(22.dp),
                )
            }
            Text(
                text = stringResource(R.string.gdrive_onboarding_title),
                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
                text = if (configured) {
                    stringResource(R.string.gdrive_onboarding_body)
                } else {
                    stringResource(R.string.gdrive_backup_not_configured)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Button(
                onClick = onConnect,
                enabled = configured && !busy,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onBackground,
                    contentColor = MaterialTheme.colorScheme.background,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.background,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.gdrive_connect_account),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                .clickable(onClick = onSwitchToLocal)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = SfIcons.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.gdrive_prefer_local_title),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.gdrive_prefer_local_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = SfIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
private fun DriveConnectedHeroCard(
    state: GoogleDriveAuthState,
    activeCategories: Int,
    busy: Boolean,
    onDisconnect: () -> Unit,
    onSyncNow: () -> Unit,
    onRestore: () -> Unit,
) {
    val context = LocalContext.current
    val quotaPercent = state.driveQuotaPercent
    val isLowSpace = quotaPercent != null && quotaPercent >= 85
    val isCriticalSpace = quotaPercent != null && quotaPercent >= 95
    val userBarColor = when {
        isCriticalSpace -> AccentCoral
        isLowSpace -> AccentAmber
        else -> AccentBlue
    }
    val statusColor = if (isLowSpace) AccentAmber else AccentEmerald
    val accountLabel = state.accountEmail ?: stringResource(R.string.gdrive_connected_account)
    val avatarInitial = (state.accountDisplayName ?: state.accountEmail ?: "G")
        .firstOrNull()?.uppercaseChar()?.toString() ?: "G"
    val lastSyncLabel = state.lastSyncAt?.let(::formatFriendlyTimestamp)
        ?: state.remoteModifiedTime?.let(::formatFriendlyTimestamp)
        ?: stringResource(R.string.gdrive_last_sync_never)

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f), RoundedCornerShape(20.dp))
            .padding(16.dp)
            .animateContentSize(),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Account header + Sign out chip
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.weight(1f),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .background(AccentBlue.copy(alpha = 0.18f))
                        .border(0.75.dp, AccentBlue.copy(alpha = 0.35f), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = avatarInitial,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                        color = AccentBlue,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = accountLabel,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(7.dp)
                                .clip(CircleShape)
                                .background(statusColor),
                        )
                        Text(
                            text = stringResource(
                                if (isLowSpace) R.string.gdrive_health_low_space else R.string.gdrive_health_healthy,
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = statusColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                    .clickable(enabled = !busy, onClick = onDisconnect)
                    .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
                Text(
                    text = stringResource(R.string.gdrive_disconnect_short),
                    style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Two-color Executive Google Drive Storage Bar
        val limitBytes = state.driveQuotaLimitBytes
        val usageBytes = state.driveQuotaUsageBytes
        val aurelisBytes = state.remoteSizeBytes.coerceAtLeast(0L)

        if (usageBytes != null) {
            val otherBytes = (usageBytes - aurelisBytes).coerceAtLeast(0L)
            val totalRatio = if (limitBytes != null && limitBytes > 0L) {
                (usageBytes.toFloat() / limitBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                0.15f
            }
            val rawAurelisRatio = if (limitBytes != null && limitBytes > 0L && aurelisBytes > 0L) {
                (aurelisBytes.toFloat() / limitBytes.toFloat()).coerceAtLeast(0.025f).coerceAtMost(0.35f)
            } else if (aurelisBytes > 0L) {
                0.04f
            } else {
                0f
            }
            val rawOtherRatio = (totalRatio - rawAurelisRatio).coerceAtLeast(0f)
            val animatedOther by animateFloatAsState(
                targetValue = rawOtherRatio,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                label = "driveOtherRatio",
            )
            val animatedAurelis by animateFloatAsState(
                targetValue = rawAurelisRatio,
                animationSpec = tween(durationMillis = 420, easing = FastOutSlowInEasing),
                label = "driveAurelisRatio",
            )

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                ) {
                    Text(
                        text = if (quotaPercent != null) {
                            stringResource(R.string.gdrive_storage_usage_percent, quotaPercent)
                        } else {
                            stringResource(R.string.gdrive_storage_unlimited)
                        },
                        style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = if (limitBytes != null && limitBytes > 0L) {
                            stringResource(
                                R.string.gdrive_storage_used_of,
                                Formatter.formatShortFileSize(context, usageBytes),
                                Formatter.formatShortFileSize(context, limitBytes),
                            )
                        } else {
                            stringResource(
                                R.string.gdrive_storage_used_only,
                                Formatter.formatShortFileSize(context, usageBytes),
                            )
                        },
                        style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                // Segmented bar: User's other Drive data (Blue/Amber/Coral) + Aurelis Recovery (Emerald)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(10.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.10f)),
                ) {
                    if (animatedOther > 0f) {
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(animatedOther.coerceAtLeast(0.001f))
                                .background(userBarColor),
                        )
                    }
                    if (animatedAurelis > 0f) {
                        if (animatedOther > 0f) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .width(1.5.dp)
                                    .background(MaterialTheme.colorScheme.background),
                            )
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxHeight()
                                .weight(animatedAurelis.coerceAtLeast(0.001f))
                                .background(AccentEmerald),
                        )
                    }
                    val remaining = (1f - animatedOther - animatedAurelis).coerceAtLeast(0f)
                    if (remaining > 0.001f) {
                        Spacer(modifier = Modifier.weight(remaining))
                    }
                }

                // Clear two-color legend + free space
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.weight(1f),
                    ) {
                        LegendDotLabel(
                            color = userBarColor,
                            text = stringResource(
                                R.string.gdrive_storage_other_files,
                                Formatter.formatShortFileSize(context, otherBytes),
                            ),
                        )
                        LegendDotLabel(
                            color = AccentEmerald,
                            text = stringResource(
                                R.string.gdrive_storage_aurelis_usage,
                                Formatter.formatShortFileSize(context, aurelisBytes),
                            ),
                        )
                    }
                    if (limitBytes != null && limitBytes > 0L) {
                        val freeBytes = (limitBytes - usageBytes).coerceAtLeast(0L)
                        Text(
                            text = stringResource(
                                R.string.gdrive_storage_free_space,
                                Formatter.formatShortFileSize(context, freeBytes),
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }

        // Last sync metadata row
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.gdrive_last_sync_label),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                text = "$lastSyncLabel · ${stringResource(R.string.gdrive_categories_count, activeCategories)}",
                style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onBackground,
            )
        }

        // Primary Sync + Secondary Restore CTAs
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onSyncNow,
                enabled = state.configured && !busy,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onBackground,
                    contentColor = MaterialTheme.colorScheme.background,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                ),
                modifier = Modifier
                    .weight(1.35f)
                    .height(46.dp),
            ) {
                if (busy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(17.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.background,
                    )
                } else {
                    Text(
                        text = stringResource(R.string.gdrive_backup_sync_now),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Button(
                onClick = onRestore,
                enabled = !busy,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ),
                modifier = Modifier
                    .weight(0.95f)
                    .height(46.dp),
            ) {
                Text(
                    text = stringResource(R.string.gdrive_restore_short),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DriveAutoSyncSection(
    state: GoogleDriveAuthState,
    busy: Boolean,
    onSelectCadence: (DriveSyncCadence) -> Unit,
    onToggleMobileData: (Boolean) -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = stringResource(R.string.gdrive_section_auto_sync),
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f), RoundedCornerShape(18.dp))
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val cadences = listOf(
                DriveSyncCadence.OFF to stringResource(R.string.gdrive_cadence_off),
                DriveSyncCadence.DAILY to stringResource(R.string.gdrive_cadence_daily),
                DriveSyncCadence.WEEKLY to stringResource(R.string.gdrive_cadence_weekly),
                DriveSyncCadence.MONTHLY to stringResource(R.string.gdrive_cadence_monthly),
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                cadences.forEach { (cadence, label) ->
                    val selected = state.syncCadence == cadence
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (selected) AccentBlue.copy(alpha = 0.20f)
                                else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                            )
                            .border(
                                width = 0.75.dp,
                                color = if (selected) AccentBlue.copy(alpha = 0.55f) else Color.Transparent,
                                shape = RoundedCornerShape(12.dp),
                            )
                            .clickable(enabled = !busy) { onSelectCadence(cadence) }
                            .padding(vertical = 9.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = MaterialTheme.typography.labelMedium.copy(
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            ),
                            color = if (selected) AccentBlue else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = !busy) { onToggleMobileData(!state.syncOverMobileData) }
                    .padding(horizontal = 4.dp, vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.gdrive_mobile_data_title),
                        style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.gdrive_mobile_data_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSwitch(
                    checked = state.syncOverMobileData,
                    enabled = !busy,
                    onCheckedChange = onToggleMobileData,
                )
            }
        }
        Text(
            text = stringResource(R.string.gdrive_auto_sync_footer),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(horizontal = 4.dp),
        )
    }
}

@Composable
private fun LocalBackupHeroCard(
    state: GoogleDriveAuthState,
    activeCategories: Int,
    busy: Boolean,
    onToggleReuseVault: (Boolean) -> Unit,
    onExport: () -> Unit,
    onImport: () -> Unit,
) {
    val context = LocalContext.current
    val lastLocalLabel = state.lastLocalExportAt?.let(::formatFriendlyTimestamp)
        ?: stringResource(R.string.gdrive_local_last_export_never)
    val lastLocalSize = state.lastLocalExportSizeBytes.takeIf { it > 0L }?.let {
        Formatter.formatShortFileSize(context, it)
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
            .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.28f), RoundedCornerShape(20.dp))
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AccentEmerald.copy(alpha = 0.16f))
                    .border(0.75.dp, AccentEmerald.copy(alpha = 0.35f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = SfIcons.Folder,
                    contentDescription = null,
                    tint = AccentEmerald,
                    modifier = Modifier.size(20.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.gdrive_local_card_title),
                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = stringResource(R.string.gdrive_local_card_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Persistent local backup stats
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.45f))
                    .padding(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.gdrive_local_last_export_label),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = lastLocalLabel,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.45f))
                    .padding(10.dp),
            ) {
                Text(
                    text = stringResource(R.string.gdrive_categories_count, activeCategories),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = lastLocalSize ?: stringResource(R.string.gdrive_private_badge),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }

        // Quick vault key reuse toggle when a Keystore passphrase is saved
        if (state.hasPassphrase) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.background.copy(alpha = 0.35f))
                    .clickable(enabled = !busy) { onToggleReuseVault(!state.reuseVaultForLocal) }
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.gdrive_local_reuse_key_title),
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Medium),
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = stringResource(R.string.gdrive_local_reuse_key_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                IosSwitch(
                    checked = state.reuseVaultForLocal,
                    enabled = !busy,
                    onCheckedChange = onToggleReuseVault,
                )
            }
        }

        // Direct Export & Import buttons (stay inside Aurelis Recovery)
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = onExport,
                enabled = !busy,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.onBackground,
                    contentColor = MaterialTheme.colorScheme.background,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) {
                Text(
                    text = stringResource(R.string.gdrive_local_export_cta),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Button(
                onClick = onImport,
                enabled = !busy,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant,
                    contentColor = MaterialTheme.colorScheme.onBackground,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(46.dp),
            ) {
                Text(
                    text = stringResource(R.string.gdrive_local_import_cta),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@Composable
private fun DriveVsLocalComparisonCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
            .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f), RoundedCornerShape(16.dp)),
    ) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.05f))
                .padding(horizontal = 12.dp, vertical = 9.dp),
        ) {
            Text(
                text = stringResource(R.string.gdrive_compare_col_criteria),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.gdrive_tab_drive),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = AccentBlue,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = stringResource(R.string.gdrive_tab_local),
                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.SemiBold),
                color = AccentEmerald,
                modifier = Modifier.weight(1f),
            )
        }

        ComparisonRow(
            criteria = stringResource(R.string.gdrive_compare_row_freq),
            drive = stringResource(R.string.gdrive_compare_row_freq_drive),
            local = stringResource(R.string.gdrive_compare_row_freq_local),
        )
        RowDivider()
        ComparisonRow(
            criteria = stringResource(R.string.gdrive_compare_row_lost),
            drive = stringResource(R.string.gdrive_compare_row_lost_drive),
            local = stringResource(R.string.gdrive_compare_row_lost_local),
            driveColor = AccentEmerald,
            localColor = AccentAmber,
        )
        RowDivider()
        ComparisonRow(
            criteria = stringResource(R.string.gdrive_compare_row_account),
            drive = stringResource(R.string.gdrive_compare_row_account_drive),
            local = stringResource(R.string.gdrive_compare_row_account_local),
            localColor = AccentEmerald,
        )
        RowDivider()
        ComparisonRow(
            criteria = stringResource(R.string.gdrive_compare_row_privacy),
            drive = stringResource(R.string.gdrive_compare_row_privacy_both),
            local = stringResource(R.string.gdrive_compare_row_privacy_both),
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(AccentBlue.copy(alpha = 0.12f))
                .padding(12.dp),
        ) {
            Text(
                text = stringResource(R.string.gdrive_compare_tip),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
        }
    }
}

@Composable
private fun ComparisonRow(
    criteria: String,
    drive: String,
    local: String,
    driveColor: Color = MaterialTheme.colorScheme.onBackground,
    localColor: Color = MaterialTheme.colorScheme.onBackground,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = criteria,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
        Text(
            text = drive,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = driveColor,
            modifier = Modifier
                .weight(1f)
                .padding(end = 4.dp),
        )
        Text(
            text = local,
            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Medium),
            color = localColor,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun BackupScopeRows(
    scopeCfg: BackupScope,
    onUpdate: (BackupScope) -> Unit,
) {
    SettingsGroup(
        topSpacing = 0.dp,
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
                    onCheckedChange = { onUpdate(scopeCfg.copy(includeHistoryAndMinutes = it)) },
                )
            },
            onClick = { onUpdate(scopeCfg.copy(includeHistoryAndMinutes = !scopeCfg.includeHistoryAndMinutes)) },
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
                    onCheckedChange = { onUpdate(scopeCfg.copy(includePlaylistsAndAlbums = it)) },
                )
            },
            onClick = { onUpdate(scopeCfg.copy(includePlaylistsAndAlbums = !scopeCfg.includePlaylistsAndAlbums)) },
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
                    onCheckedChange = { onUpdate(scopeCfg.copy(includeLikes = it)) },
                )
            },
            onClick = { onUpdate(scopeCfg.copy(includeLikes = !scopeCfg.includeLikes)) },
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
                    onCheckedChange = { onUpdate(scopeCfg.copy(includeSettings = it)) },
                )
            },
            onClick = { onUpdate(scopeCfg.copy(includeSettings = !scopeCfg.includeSettings)) },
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
                    onCheckedChange = { onUpdate(scopeCfg.copy(includeIntelligenceProfile = it)) },
                )
            },
            onClick = { onUpdate(scopeCfg.copy(includeIntelligenceProfile = !scopeCfg.includeIntelligenceProfile)) },
        )
    }
}

@Composable
private fun CollapsibleSectionCard(
    icon: ImageVector,
    iconTint: Color,
    title: String,
    subtitle: String,
    expanded: Boolean,
    onToggle: () -> Unit,
    content: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f))
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.22f), RoundedCornerShape(16.dp))
                .clickable(onClick = onToggle)
                .padding(14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(iconTint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(17.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                    color = MaterialTheme.colorScheme.onBackground,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Icon(
                imageVector = SfIcons.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
            )
        }

        AnimatedVisibility(
            visible = expanded,
            enter = fadeIn(tween(200)) + expandVertically(tween(240)),
            exit = fadeOut(tween(150)) + shrinkVertically(tween(200)),
        ) {
            Column(modifier = Modifier.padding(top = 10.dp)) {
                content()
            }
        }
    }
}

@Composable
private fun LegendDotLabel(color: Color, text: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(color),
        )
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun RecoverySegmentTab(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) MaterialTheme.colorScheme.onBackground else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp, horizontal = 8.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (selected) {
                MaterialTheme.colorScheme.background
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            modifier = Modifier.size(15.dp),
        )
        Spacer(Modifier.width(6.dp))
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

private fun countActiveCategories(scope: BackupScope): Int = listOf(
    scope.includeHistoryAndMinutes,
    scope.includePlaylistsAndAlbums,
    scope.includeLikes,
    scope.includeSettings,
    scope.includeIntelligenceProfile,
).count { it }

internal fun formatFriendlyTimestamp(isoTimestamp: String): String {
    return runCatching {
        val instant = Instant.parse(isoTimestamp)
        val zoned = instant.atZone(ZoneId.systemDefault())
        val today = LocalDate.now(ZoneId.systemDefault())
        val timeText = DateTimeFormatter.ofPattern("HH:mm", Locale.getDefault()).format(zoned)
        if (zoned.toLocalDate() == today) {
            timeText
        } else {
            DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.getDefault()).format(zoned)
        }
    }.getOrElse {
        isoTimestamp.substringBefore('T').ifBlank { isoTimestamp }
    }
}
