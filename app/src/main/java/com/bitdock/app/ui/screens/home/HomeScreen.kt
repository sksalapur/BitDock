package com.bitdock.app.ui.screens.home

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SdStorage
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitdock.app.domain.model.CorruptFileIssue
import com.bitdock.app.domain.model.CorruptScanResult
import com.bitdock.app.domain.model.PlaylistSyncPlan
import com.bitdock.app.domain.model.SyncPlan
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.ui.components.BitDockCard
import com.bitdock.app.ui.components.SectionHeader
import com.bitdock.app.ui.components.StatusPill
import com.bitdock.app.ui.components.formatBytes
import com.bitdock.app.ui.components.formatTimestamp
import com.bitdock.app.ui.theme.AmberContainer
import com.bitdock.app.ui.theme.AmberOnContainer
import com.bitdock.app.ui.theme.AmberWarning
import com.bitdock.app.ui.theme.EmeraldContainer
import com.bitdock.app.ui.theme.EmeraldOnContainer
import com.bitdock.app.ui.theme.RoseContainer
import com.bitdock.app.ui.theme.RoseOnContainer

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeScreen(
    openSyncPreviewNonce: Int,
    onSyncPreviewHandled: () -> Unit,
    onNavigateToSettings: () -> Unit,
    viewModel: HomeViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    val sourcePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.onSourceFolderSelected(uri.toString())
    }

    val dapPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) viewModel.onDapFolderSelected(uri.toString())
    }

    LaunchedEffect(openSyncPreviewNonce) {
        if (openSyncPreviewNonce > 0) {
            viewModel.openDryRunPreview()
            onSyncPreviewHandled()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "BitDock",
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "USB OTG DAP Playlist Sync",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = viewModel::refreshStatus) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = "Refresh status",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        state.bannerMessage?.let { message ->
            item {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = AmberContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.WarningAmber,
                                contentDescription = null,
                                tint = AmberOnContainer,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = message,
                                style = MaterialTheme.typography.bodySmall,
                                color = AmberOnContainer
                            )
                        }
                        TextButton(onClick = viewModel::clearBanner) {
                            Text("Dismiss", color = AmberOnContainer)
                        }
                    }
                }
            }
        }

        item {
            DapConnectionCard(
                state = state,
                onManagePairingClick = onNavigateToSettings
            )
        }

        item {
            StorageUsageCard(state = state)
        }

        item {
            SafFoldersCard(
                sourceName = state.settings.sourceDisplayName,
                dapName = state.settings.dapDisplayName,
                onPickSource = { sourcePicker.launch(null) },
                onPickDap = { dapPicker.launch(null) }
            )
        }

        item {
            SyncActionsCard(
                state = state,
                onSyncClick = viewModel::onSyncNowClicked,
                onScanClick = viewModel::onScanCorruptFilesClicked,
                onCancelClick = viewModel::cancelActiveSync
            )
        }

        item {
            LastSyncSummaryCard(summary = state.settings.lastSyncSummary)
        }
    }

    val plan = state.previewPlan
    if (plan != null) {
        val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = viewModel::dismissPreview,
            sheetState = sheetState,
            containerColor = MaterialTheme.colorScheme.surface
        ) {
            SyncPreviewSheetContent(
                plan = plan,
                conflictDecisions = state.conflictDecisions,
                onConflictDecision = viewModel::setConflictDecision,
                onCancel = viewModel::dismissPreview,
                onConfirm = viewModel::confirmAndStartSync
            )
        }
    }

    val scanResult = state.scanResult
    if (scanResult != null) {
        if (scanResult.isHealthy) {
            AlertDialog(
                onDismissRequest = viewModel::dismissScanResult,
                title = { Text("DAP Health Check Passed") },
                text = { Text(scanResult.summaryMessage) },
                confirmButton = {
                    Button(onClick = viewModel::dismissScanResult) {
                        Text("Done")
                    }
                }
            )
        } else if (scanResult.issues.isNotEmpty()) {
            val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = viewModel::dismissScanResult,
                sheetState = sheetState,
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                CorruptIssuesSheetContent(
                    result = scanResult,
                    isDeleting = state.isDeletingCorruptFiles,
                    onDismiss = viewModel::dismissScanResult,
                    onDeleteSelected = viewModel::deleteSelectedCorruptFiles
                )
            }
        } else {
            AlertDialog(
                onDismissRequest = viewModel::dismissScanResult,
                title = { Text(if (scanResult.cancelled) "Scan Cancelled" else "Scan Issue") },
                text = { Text(scanResult.summaryMessage) },
                confirmButton = {
                    Button(onClick = viewModel::dismissScanResult) {
                        Text("OK")
                    }
                }
            )
        }
    }
}

@Composable
private fun DapConnectionCard(
    state: HomeUiState,
    onManagePairingClick: () -> Unit
) {
    val paired = state.settings.pairedDap
    val (pillLabel, pillBg, pillFg) = when (state.dapConnectionStatus) {
        DapConnectionStatus.PAIRED_CONNECTED ->
            Triple("PAIRED & CONNECTED", EmeraldContainer, EmeraldOnContainer)
        DapConnectionStatus.PAIRED_DISCONNECTED ->
            Triple("PAIRED • UNPLUGGED", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        DapConnectionStatus.UNPAIRED_MASS_STORAGE_CONNECTED ->
            Triple("UNPAIRED USB STORAGE", AmberContainer, AmberOnContainer)
        DapConnectionStatus.NO_DAP_PAIRED ->
            Triple("NO DAP PAIRED", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
    }

    BitDockCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Usb,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "DAP Connection",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            StatusPill(
                label = pillLabel,
                containerColor = pillBg,
                contentColor = pillFg,
                showDot = state.dapConnectionStatus == DapConnectionStatus.PAIRED_CONNECTED
            )
        }

        val subtitle = when {
            paired != null && state.dapConnectionStatus == DapConnectionStatus.PAIRED_CONNECTED ->
                "${paired.displayLabel} (VID:PID ${paired.formattedVidPid})"
            paired != null ->
                "Paired: ${paired.displayLabel} (${paired.formattedVidPid}). Connect via USB OTG to sync."
            state.activeMassStorageDevice != null ->
                "Detected ${state.activeMassStorageDevice!!.displayLabel} (${state.activeMassStorageDevice!!.formattedVidPid}). Pair it in Settings for auto-prompts."
            else ->
                "Connect a USB Mass Storage DAP (e.g., Audiocular M61) and pair it in Settings."
        }

        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            TextButton(onClick = onManagePairingClick) {
                Text(if (paired == null) "Pair DAP in Settings" else "Manage Pairing")
            }
        }
    }
}

@Composable
private fun StorageUsageCard(state: HomeUiState) {
    val storage = state.storageInfo
    BitDockCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.SdStorage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = "DAP Storage",
                    style = MaterialTheme.typography.titleMedium
                )
            }
            if (state.isRefreshingStorage) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp
                )
            } else if (storage != null) {
                Text(
                    text = "${formatBytes(storage.availableBytes)} free",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary
                )
            }
        }

        if (storage != null) {
            LinearProgressIndicator(
                progress = { storage.usedFraction },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
                color = if (storage.usedFraction > 0.9f) AmberWarning else MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Used: ${formatBytes(storage.usedBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = "Total: ${formatBytes(storage.totalBytes)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            Text(
                text = if (state.settings.dapTreeUri.isNullOrBlank()) {
                    "Select your DAP SD Card Root folder below to inspect free space."
                } else {
                    "Storage capacity unavailable from this SAF provider. Free space is checked during preview."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SafFoldersCard(
    sourceName: String?,
    dapName: String?,
    onPickSource: () -> Unit,
    onPickDap: () -> Unit
) {
    BitDockCard {
        SectionHeader(
            title = "SAF Storage Roots",
            subtitle = "Uses persistent Android Storage Access Framework permissions."
        )

        FolderSelectorRow(
            label = "Phone Source Folder",
            selectedName = sourceName ?: "Not selected",
            isSelected = sourceName != null,
            onClick = onPickSource
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

        FolderSelectorRow(
            label = "DAP SD Card Root",
            selectedName = dapName ?: "Not selected",
            isSelected = dapName != null,
            onClick = onPickDap
        )
    }
}

@Composable
private fun FolderSelectorRow(
    label: String,
    selectedName: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = selectedName,
                style = MaterialTheme.typography.bodyLarge,
                color = if (isSelected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        OutlinedButton(onClick = onClick) {
            Icon(
                imageVector = Icons.Rounded.FolderOpen,
                contentDescription = null,
                modifier = Modifier.size(16.dp)
            )
            Spacer(modifier = Modifier.width(6.dp))
            Text(if (isSelected) "Change" else "Select")
        }
    }
}

@Composable
private fun SyncActionsCard(
    state: HomeUiState,
    onSyncClick: () -> Unit,
    onScanClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    val progress = state.syncProgress
    BitDockCard {
        if (progress.isActive) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = when (progress.status) {
                        SyncStatus.SCANNING -> "Scanning playlists..."
                        SyncStatus.SCANNING_HEALTH -> "Scanning DAP health..."
                        SyncStatus.PROBING -> "Probing audio streams..."
                        SyncStatus.CONVERTING -> "Converting for DAP..."
                        SyncStatus.DELETING -> "Mirroring deletions..."
                        else -> "Copying to DAP..."
                    },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = "${progress.completedTracks}/${progress.totalTracks}",
                    style = MaterialTheme.typography.labelLarge
                )
            }
            if (progress.totalTracks > 0 && progress.status != SyncStatus.CONVERTING && progress.status != SyncStatus.PROBING) {
                LinearProgressIndicator(
                    progress = { progress.trackFraction },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
            progress.currentPlaylist?.let { playlist ->
                Text(
                    text = "Playlist: $playlist",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            progress.currentTrack?.let { track ->
                Text(
                    text = track,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            progress.stageDetail?.let { detail ->
                Text(
                    text = detail,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(
                onClick = onCancelClick,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (progress.status == SyncStatus.SCANNING_HEALTH) "Cancel Scan" else "Cancel Sync")
            }
        } else {
            Button(
                onClick = onSyncClick,
                enabled = state.settings.hasRequiredFolders && !state.isBuildingPreview,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp),
                shape = RoundedCornerShape(14.dp)
            ) {
                if (state.isBuildingPreview) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary
                    )
                    Spacer(modifier = Modifier.width(10.dp))
                    Text("Building Dry-Run Preview...")
                } else {
                    Icon(Icons.Rounded.Sync, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = if (state.settings.skipDryRunPreview) "Sync Now" else "Preview & Sync Now",
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            if (state.settings.mirrorDeletionsEnabled) {
                Text(
                    text = "Mirror Deletions is enabled in Settings — orphaned DAP tracks will be removed after confirmation.",
                    style = MaterialTheme.typography.bodySmall,
                    color = AmberWarning
                )
            }

            OutlinedButton(
                onClick = onScanClick,
                enabled = !state.settings.dapTreeUri.isNullOrBlank() && !state.isBuildingPreview,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.HealthAndSafety,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Scan DAP for Corrupt Files")
            }
        }
    }
}

@Composable
private fun LastSyncSummaryCard(summary: SyncSummary?) {
    BitDockCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Last Sync Summary",
                style = MaterialTheme.typography.titleMedium
            )
            if (summary != null) {
                val (bg, fg) = when (summary.status) {
                    SyncStatus.COMPLETED -> EmeraldContainer to EmeraldOnContainer
                    SyncStatus.CANCELLED -> AmberContainer to AmberOnContainer
                    SyncStatus.FAILED -> RoseContainer to RoseOnContainer
                    else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
                }
                StatusPill(label = summary.status.name, containerColor = bg, contentColor = fg)
            }
        }

        if (summary == null) {
            Text(
                text = "No sync completed yet. Pick your folders and run your first playlist mirror.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                text = formatTimestamp(summary.timestampEpochMs),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                SummaryStat(label = "Copied", value = summary.copiedCount.toString())
                SummaryStat(label = "Upgraded", value = summary.upgradedCount.toString())
                SummaryStat(label = "Converted", value = summary.convertedCount.toString())
                SummaryStat(label = "Skipped", value = summary.skippedCount.toString())
                SummaryStat(label = "Failed", value = summary.failedCount.toString())
            }
            Text(
                text = "${formatBytes(summary.bytesTransferred)} transferred • ${summary.message ?: "Completed"}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SummaryStat(label: String, value: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface
        )
        Text(
            text = label,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun SyncPreviewSheetContent(
    plan: SyncPlan,
    conflictDecisions: Map<String, Boolean>,
    onConflictDecision: (String, Boolean) -> Unit,
    onCancel: () -> Unit,
    onConfirm: () -> Unit
) {
    val resolvedPlan = if (plan.hasUnresolvedConflicts) {
        plan.withConflictDecisions(conflictDecisions)
    } else {
        plan
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            text = "Dry-Run Sync Preview",
            style = MaterialTheme.typography.titleLarge
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            SummaryStat(label = "New", value = resolvedPlan.totalNewTracks.toString())
            SummaryStat(label = "Upgrades", value = resolvedPlan.totalUpgrades.toString())
            SummaryStat(label = "Convert", value = resolvedPlan.totalConversions.toString())
            SummaryStat(label = "Skipped", value = resolvedPlan.totalSkippedTracks.toString())
            if (resolvedPlan.totalDeletedTracks > 0) {
                SummaryStat(label = "Delete", value = resolvedPlan.totalDeletedTracks.toString())
            }
        }

        Surface(
            shape = RoundedCornerShape(12.dp),
            color = if (resolvedPlan.hasSufficientSpace) {
                MaterialTheme.colorScheme.surfaceVariant
            } else {
                RoseContainer
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = "Required: ${formatBytes(resolvedPlan.requiredBytes)}  •  Available: ${
                        resolvedPlan.availableBytes?.let(::formatBytes) ?: "Unknown"
                    }",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (resolvedPlan.hasSufficientSpace) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        RoseOnContainer
                    }
                )
                if (!resolvedPlan.hasSufficientSpace) {
                    Text(
                        text = "Insufficient free space on DAP SD Card to complete this sync.",
                        style = MaterialTheme.typography.bodySmall,
                        color = RoseOnContainer
                    )
                }
            }
        }

        if (plan.mirrorDeletionsEnabled && plan.totalDeletedTracks > 0) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = AmberContainer,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteSweep,
                        contentDescription = null,
                        tint = AmberOnContainer
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "Mirror Deletions Warning",
                            style = MaterialTheme.typography.labelLarge,
                            color = AmberOnContainer
                        )
                        Text(
                            text = "${plan.totalDeletedTracks} file(s) on your DAP do not match any source track and will be permanently deleted.",
                            style = MaterialTheme.typography.bodySmall,
                            color = AmberOnContainer
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 300.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(plan.playlists, key = { it.playlistName }) { playlist ->
                PlaylistPreviewRow(
                    playlist = playlist,
                    conflictDecisions = conflictDecisions,
                    onConflictDecision = onConflictDecision
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onCancel,
                modifier = Modifier.weight(1f)
            ) {
                Text("Cancel")
            }
            Button(
                onClick = onConfirm,
                enabled = resolvedPlan.hasSufficientSpace &&
                    !resolvedPlan.hasUnresolvedConflicts &&
                    !resolvedPlan.isEmptyWork,
                modifier = Modifier.weight(1f)
            ) {
                Text(
                    when {
                        resolvedPlan.hasUnresolvedConflicts -> "Resolve ${resolvedPlan.totalConflicts}"
                        resolvedPlan.isEmptyWork -> "Up to Date"
                        else -> "Start Sync"
                    }
                )
            }
        }
    }
}

@Composable
private fun PlaylistPreviewRow(
    playlist: PlaylistSyncPlan,
    conflictDecisions: Map<String, Boolean>,
    onConflictDecision: (String, Boolean) -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = playlist.playlistName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = buildString {
                    append("${playlist.toCopy.size} new")
                    if (playlist.toUpgrade.isNotEmpty()) append(" • ${playlist.toUpgrade.size} upgrade")
                    if (playlist.conflicts.isNotEmpty()) append(" • ${playlist.conflicts.size} conflict")
                    if (playlist.conversionCount > 0) append(" • ${playlist.conversionCount} convert")
                    append(" • ${playlist.toSkip.size} skipped")
                    if (playlist.toDelete.isNotEmpty()) append(" • ${playlist.toDelete.size} delete")
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            playlist.toCopy.take(2).forEach { action ->
                val convertTag = if (action.needsTranscode) " [${action.targetFormat.label}]" else ""
                Text(
                    text = "+ ${action.targetFileName}$convertTag",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            playlist.toUpgrade.take(3).forEach { upgrade ->
                Text(
                    text = "↑ ${upgrade.targetFileName}  (${upgrade.existingProbe.formatSummary} → ${
                        if (upgrade.needsTranscode) upgrade.targetFormat.label else upgrade.sourceProbe.formatSummary
                    })",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.secondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            playlist.conflicts.forEach { conflict ->
                val replaceSelected = conflictDecisions[conflict.conflictKey] ?: conflict.recommendedReplace
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = conflict.targetFileName,
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "Old: ${conflict.existingProbe.formatSummary} → New: ${conflict.sourceProbe.formatSummary}" +
                                if (conflict.needsTranscode) " (${conflict.targetFormat.label})" else "",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = if (conflict.recommendedReplace) "Recommended: Replace" else "Recommended: Keep existing",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (conflict.recommendedReplace) MaterialTheme.colorScheme.primary else AmberWarning
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { onConflictDecision(conflict.conflictKey, false) },
                                colors = if (!replaceSelected) {
                                    ButtonDefaults.outlinedButtonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                                    )
                                } else {
                                    ButtonDefaults.outlinedButtonColors()
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Keep")
                            }
                            Button(
                                onClick = { onConflictDecision(conflict.conflictKey, true) },
                                colors = if (replaceSelected) {
                                    ButtonDefaults.buttonColors()
                                } else {
                                    ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.surfaceVariant,
                                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Replace")
                            }
                        }
                    }
                }
            }
            playlist.toDelete.take(2).forEach { action ->
                Text(
                    text = "- ${action.existing.fileName}",
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberWarning,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun CorruptIssuesSheetContent(
    result: CorruptScanResult,
    isDeleting: Boolean,
    onDismiss: () -> Unit,
    onDeleteSelected: (List<CorruptFileIssue>) -> Unit
) {
    var selectedUris by remember(result) { mutableStateOf(result.issues.map { it.uri }.toSet()) }
    var confirmDelete by remember { mutableStateOf(false) }
    val allSelected = selectedUris.size == result.issues.size && result.issues.isNotEmpty()

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp)
            .padding(bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Corrupt / Incomplete Files",
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    text = "${result.issues.size} issue(s) across ${result.playlistsScanned} playlist(s)",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            TextButton(
                onClick = {
                    selectedUris = if (allSelected) emptySet()
                    else result.issues.map { it.uri }.toSet()
                }
            ) {
                Text(if (allSelected) "Deselect All" else "Select All")
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 320.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(result.issues, key = { it.uri }) { issue ->
                val checked = issue.uri in selectedUris
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Checkbox(
                            checked = checked,
                            onCheckedChange = { isChecked ->
                                selectedUris = if (isChecked) {
                                    selectedUris + issue.uri
                                } else {
                                    selectedUris - issue.uri
                                }
                            }
                        )
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = issue.fileName,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${issue.playlistName} • ${formatBytes(issue.sizeBytes)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            StatusPill(
                                label = issue.reason.label,
                                containerColor = RoseContainer,
                                contentColor = RoseOnContainer
                            )
                            Text(
                                text = issue.detail,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            OutlinedButton(
                onClick = onDismiss,
                enabled = !isDeleting,
                modifier = Modifier.weight(1f)
            ) {
                Text("Close")
            }
            Button(
                onClick = { confirmDelete = true },
                enabled = selectedUris.isNotEmpty() && !isDeleting,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.error,
                    contentColor = MaterialTheme.colorScheme.onError
                ),
                modifier = Modifier.weight(1f)
            ) {
                Text(if (isDeleting) "Deleting..." else "Delete Selected (${selectedUris.size})")
            }
        }
    }

    if (confirmDelete) {
        val chosen = result.issues.filter { it.uri in selectedUris }
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete ${chosen.size} file(s)?") },
            text = {
                Text("Selected corrupt or incomplete files will be permanently deleted from your DAP SD card.")
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        onDeleteSelected(chosen)
                    },
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error,
                        contentColor = MaterialTheme.colorScheme.onError
                    )
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}
