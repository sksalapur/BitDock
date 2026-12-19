package com.bitdock.app.ui.screens.renamer

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.RenameCollisionPolicy
import com.bitdock.app.domain.model.RenamePlanItem
import com.bitdock.app.ui.components.BitDockCard
import com.bitdock.app.ui.components.SectionHeader
import com.bitdock.app.ui.components.StatusPill
import com.bitdock.app.ui.theme.AmberContainer
import com.bitdock.app.ui.theme.AmberOnContainer
import com.bitdock.app.ui.theme.AmberWarning
import com.bitdock.app.ui.theme.EmeraldContainer
import com.bitdock.app.ui.theme.EmeraldOnContainer
import com.bitdock.app.ui.theme.SkyContainer
import com.bitdock.app.ui.theme.SkyOnContainer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RenamerScreen(
    viewModel: RenamerViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var confirmApply by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Batch Renamer",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "Safely standardize filenames across your existing DAP library",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (state.settings.dapTreeUri.isNullOrBlank()) {
            item {
                BitDockCard {
                    Text(
                        text = "DAP Folder Not Selected",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Connect your DAP via USB OTG and select the DAP SD Card Root on the Dashboard tab to preview and rename existing tracks.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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
            BitDockCard {
                SectionHeader(
                    title = "Target Naming Template",
                    subtitle = "Reuses FormatTrackNameUseCase with FAT32 sanitization."
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    NamingPreset.entries.filter { it != NamingPreset.CUSTOM }.forEach { preset ->
                        FilterChip(
                            selected = state.activePreset == preset,
                            onClick = { viewModel.selectPreset(preset) },
                            label = { Text(preset.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = state.pattern,
                    onValueChange = viewModel::updatePattern,
                    label = { Text("Custom Pattern Builder") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    NamingConfig.SUPPORTED_TOKENS.forEach { token ->
                        AssistChip(
                            onClick = {
                                val next = when {
                                    state.pattern.isBlank() -> token
                                    state.pattern.endsWith(" ") || state.pattern.endsWith("-") ->
                                        "${state.pattern}$token"
                                    else -> "${state.pattern} - $token"
                                }
                                viewModel.updatePattern(next)
                            },
                            label = { Text(token, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text(
                            text = "LIVE PREVIEW",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = state.livePreviewFileName,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Track padding:",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.weight(1f)
                    )
                    listOf(2, 3).forEach { digits ->
                        FilterChip(
                            selected = state.trackNumberPadding == digits,
                            onClick = { viewModel.setTrackNumberPadding(digits) },
                            label = { Text("$digits digits") }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(text = "When tags are missing", style = MaterialTheme.typography.labelLarge)
                MissingTagFallback.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setFallback(option) }
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = state.fallback == option,
                            onClick = { viewModel.setFallback(option) }
                        )
                        Text(text = option.label, style = MaterialTheme.typography.bodySmall)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(text = "Strip emojis", style = MaterialTheme.typography.bodyMedium)
                    Switch(checked = state.stripEmojis, onCheckedChange = viewModel::setStripEmojis)
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(text = "Filename collision handling", style = MaterialTheme.typography.labelLarge)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    RenameCollisionPolicy.entries.forEach { policy ->
                        FilterChip(
                            selected = state.collisionPolicy == policy,
                            onClick = { viewModel.setCollisionPolicy(policy) },
                            label = { Text(policy.label) }
                        )
                    }
                }
            }
        }

        item {
            BitDockCard {
                if (state.progress.isActive) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = "Renaming DAP Library...",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text("${state.progress.completed}/${state.progress.total}")
                    }
                    LinearProgressIndicator(
                        progress = { state.progress.fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                    )
                    state.progress.currentFile?.let { file ->
                        Text(
                            text = "${state.progress.currentPlaylist.orEmpty()} / $file",
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    OutlinedButton(
                        onClick = viewModel::cancelRename,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cancel Rename")
                    }
                } else {
                    Button(
                        onClick = viewModel::previewChanges,
                        enabled = !state.settings.dapTreeUri.isNullOrBlank() && !state.isBuildingPreview,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        if (state.isBuildingPreview) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Scanning DAP Library...")
                        } else {
                            Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Preview Changes")
                        }
                    }

                    state.plan?.let { plan ->
                        OutlinedButton(
                            onClick = { confirmApply = true },
                            enabled = plan.hasPendingRenames,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Icon(
                                Icons.Rounded.DriveFileRenameOutline,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                if (plan.hasPendingRenames) {
                                    "Apply Rename to DAP (${plan.renameCount})"
                                } else {
                                    "No Changes Needed"
                                }
                            )
                        }
                    }
                }
            }
        }

        state.lastResult?.let { result ->
            item {
                BitDockCard {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("Last Rename Result", style = MaterialTheme.typography.titleMedium)
                        StatusPill(
                            label = if (result.failedCount > 0) "ISSUES" else "DONE",
                            containerColor = if (result.failedCount > 0) AmberContainer else EmeraldContainer,
                            contentColor = if (result.failedCount > 0) AmberOnContainer else EmeraldOnContainer
                        )
                    }
                    Text(result.message, style = MaterialTheme.typography.bodyMedium)
                    Text(
                        text = "Renamed: ${result.renamedCount} • Skipped: ${result.skippedCount} • Failed: ${result.failedCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        state.plan?.let { plan ->
            item {
                BitDockCard {
                    Text(
                        text = "Preview Summary",
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = "Total: ${plan.totalFiles} • Rename: ${plan.renameCount} • Skip: ${plan.skipCount} • Collisions: ${plan.collisionCount}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(
                items = plan.items.sortedBy { it.willSkip },
                key = { "${it.playlistName}/${it.uri}" }
            ) { item ->
                RenamePreviewRow(item = item)
            }
        }
    }

    val plan = state.plan
    if (confirmApply && plan != null) {
        AlertDialog(
            onDismissRequest = { confirmApply = false },
            title = { Text("Apply ${plan.renameCount} rename(s)?") },
            text = {
                Text(
                    "Files on your DAP will be renamed using your previewed pattern. " +
                        "Case-only changes automatically use a safe two-step FAT32 rename."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmApply = false
                        viewModel.applyRename()
                    }
                ) {
                    Text("Apply Rename")
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmApply = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun RenamePreviewRow(item: RenamePlanItem) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = item.playlistName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                val (label, bg, fg) = when {
                    item.hasCollision && item.willSkip -> Triple("COLLISION SKIP", AmberContainer, AmberOnContainer)
                    item.hasCollision -> Triple("COLLISION → (N)", AmberContainer, AmberOnContainer)
                    item.isCaseOnlyRename -> Triple("2-STEP CASE", SkyContainer, SkyOnContainer)
                    item.willSkip -> Triple("SKIP", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> Triple("RENAME", EmeraldContainer, EmeraldOnContainer)
                }
                StatusPill(label = label, containerColor = bg, contentColor = fg)
            }

            if (item.willSkip && !item.hasCollision) {
                Text(
                    text = item.currentFileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            } else {
                Text(
                    text = item.currentFileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "→ ${item.targetFileName}",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (item.willSkip) AmberWarning else MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            item.collisionNote?.let { note ->
                Text(
                    text = note,
                    style = MaterialTheme.typography.labelSmall,
                    color = AmberWarning
                )
            }
        }
    }
}
