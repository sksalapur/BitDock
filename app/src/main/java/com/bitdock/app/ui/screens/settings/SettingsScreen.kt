package com.bitdock.app.ui.screens.settings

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Usb
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitdock.app.domain.audio.AudioProcessingConfig
import com.bitdock.app.domain.model.ConnectedUsbDevice
import com.bitdock.app.domain.model.DuplicatePolicy
import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.SourceRetentionPolicy
import com.bitdock.app.ui.components.BitDockCard
import com.bitdock.app.ui.components.SectionHeader
import com.bitdock.app.ui.components.StatusPill
import com.bitdock.app.ui.theme.AmberWarning
import com.bitdock.app.ui.theme.EmeraldContainer
import com.bitdock.app.ui.theme.EmeraldOnContainer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    var patternDraft by remember { mutableStateOf(settings.namingPattern) }
    var initializedPattern by remember { mutableStateOf(false) }

    LaunchedEffect(settings.namingPattern) {
        if (!initializedPattern && settings.namingPattern.isNotBlank()) {
            patternDraft = settings.namingPattern
            initializedPattern = true
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium
                )
                Text(
                    text = "USB OTG pairing, track naming rules, and sync safety",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        item {
            BitDockCard {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    SectionHeader(
                        title = "USB OTG DAP Pairing",
                        subtitle = "Only the paired VID:PID triggers auto-prompts.",
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = viewModel::refreshUsbDevices) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Scan USB devices"
                        )
                    }
                }

                ToggleRow(
                    title = "USB Auto-Prompt",
                    subtitle = "Notify when your paired DAP connects via USB OTG.",
                    checked = settings.usbAutoPromptEnabled,
                    onCheckedChange = viewModel::setUsbAutoPromptEnabled
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                val paired = settings.pairedDap
                if (paired != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Paired DAP: ${paired.displayLabel}",
                                style = MaterialTheme.typography.bodyLarge
                            )
                            Text(
                                text = "VID:PID ${paired.formattedVidPid}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        OutlinedButton(onClick = viewModel::unpairDap) {
                            Icon(Icons.Rounded.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Unpair")
                        }
                    }
                } else {
                    Text(
                        text = "No DAP paired yet. Connect your player in USB Mass Storage mode and tap Pair Connected DAP.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                val massStorageDevices = state.connectedDevices.filter { it.isMassStorage }
                if (massStorageDevices.isNotEmpty()) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
                    Text(
                        text = "Connected USB Mass Storage",
                        style = MaterialTheme.typography.labelLarge
                    )
                    massStorageDevices.forEach { device ->
                        ConnectedUsbDeviceRow(
                            device = device,
                            isPaired = paired?.matches(device.vendorId, device.productId) == true,
                            onPair = { viewModel.pairDevice(device) },
                            onGrantPermission = { viewModel.requestUsbPermission(device) }
                        )
                    }
                } else {
                    Text(
                        text = "No USB Mass Storage devices currently detected.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        item {
            BitDockCard {
                SectionHeader(
                    title = "Track Naming Formatter",
                    subtitle = "FAT32-safe filenames formatted on copy. Default: {title} - {artist}"
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    NamingPreset.entries.filter { it != NamingPreset.CUSTOM }.forEach { preset ->
                        FilterChip(
                            selected = settings.namingPreset == preset,
                            onClick = {
                                patternDraft = preset.pattern
                                viewModel.selectPreset(preset)
                            },
                            label = { Text(preset.label) }
                        )
                    }
                }

                OutlinedTextField(
                    value = patternDraft,
                    onValueChange = { updated ->
                        patternDraft = updated
                        viewModel.updateNamingPattern(updated)
                    },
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
                                patternDraft = if (patternDraft.isBlank()) {
                                    token
                                } else if (patternDraft.endsWith(" ") || patternDraft.endsWith("-")) {
                                    "$patternDraft$token"
                                } else {
                                    "$patternDraft - $token"
                                }
                                viewModel.updateNamingPattern(patternDraft)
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
                            selected = settings.trackNumberPadding == digits,
                            onClick = { viewModel.setTrackNumberPadding(digits) },
                            label = { Text("$digits digits") }
                        )
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(
                    text = "When tags are missing",
                    style = MaterialTheme.typography.labelLarge
                )
                MissingTagFallback.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setMissingTagFallback(option) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.missingTagFallback == option,
                            onClick = { viewModel.setMissingTagFallback(option) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                ToggleRow(
                    title = "Strip Emojis",
                    subtitle = "Removes emoji characters from formatted FAT32 filenames.",
                    checked = settings.stripEmojis,
                    onCheckedChange = viewModel::setStripEmojis
                )
            }
        }

        item {
            BitDockCard {
                SectionHeader(
                    title = "Sync Behavior",
                    subtitle = "Controls dry-run previews and deletion safety."
                )

                ToggleRow(
                    title = "Skip Dry-Run Preview",
                    subtitle = "Auto-starts sync immediately after USB permission (or Sync Now tap).",
                    checked = settings.skipDryRunPreview,
                    onCheckedChange = viewModel::setSkipDryRunPreview
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                ToggleRow(
                    title = "Mirror Deletions",
                    subtitle = "OFF by default. Deletes DAP tracks missing from the source playlist folder.",
                    checked = settings.mirrorDeletionsEnabled,
                    onCheckedChange = viewModel::setMirrorDeletionsEnabled,
                    subtitleColor = if (settings.mirrorDeletionsEnabled) AmberWarning else null
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Audio Engine",
                            style = MaterialTheme.typography.bodyLarge
                        )
                        Text(
                            text = state.audioEngineLabel,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    StatusPill(
                        label = "PHASE 2",
                        containerColor = EmeraldContainer,
                        contentColor = EmeraldOnContainer
                    )
                }
            }
        }

        item {
            BitDockCard {
                SectionHeader(
                    title = "Transcoding & Smart Codec Mode",
                    subtitle = "AAC .m4a → MP3 320k CBR • ALAC .m4a → FLAC 16-bit / 44.1 kHz"
                )

                Text(
                    text = "Formats to auto-convert for DAP compatibility:",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    AudioProcessingConfig.OPTIONAL_TRANSCODE_EXTENSIONS.forEach { ext ->
                        val selected = ext in settings.transcodeExtensions
                        FilterChip(
                            selected = selected,
                            onClick = { viewModel.toggleTranscodeExtension(ext) },
                            label = { Text(".${ext.uppercase()}") }
                        )
                    }
                }

                ToggleRow(
                    title = "Force MP3 to save space",
                    subtitle = "Encodes lossless ALAC & downsampled FLAC to strict MP3 320k CBR.",
                    checked = settings.forceMp3ToSaveSpace,
                    onCheckedChange = viewModel::setForceMp3ToSaveSpace
                )
            }
        }

        item {
            BitDockCard {
                SectionHeader(
                    title = "DAP Compatibility Sanitizer",
                    subtitle = "Tuned for Audiocular M61 / MP3-01F firmware compatibility."
                )

                ToggleRow(
                    title = "Write ID3v2.3 tags",
                    subtitle = "Avoids ID3v2.4 frames that older DAPs fail to parse.",
                    checked = settings.writeId3v23Tags,
                    onCheckedChange = viewModel::setWriteId3v23Tags
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                ToggleRow(
                    title = "Resize album art (max 300×300 JPEG)",
                    subtitle = "Encodes baseline JPEG cover art to prevent DAP lag.",
                    checked = settings.resizeAlbumArt300 && !settings.stripAlbumArt,
                    enabled = !settings.stripAlbumArt,
                    onCheckedChange = viewModel::setResizeAlbumArt300
                )

                ToggleRow(
                    title = "Strip album art completely",
                    subtitle = "Removes embedded cover art from converted tracks.",
                    checked = settings.stripAlbumArt,
                    onCheckedChange = viewModel::setStripAlbumArt
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                ToggleRow(
                    title = "Downsample hi-res FLAC (>16-bit / >48 kHz)",
                    subtitle = "Converts hi-res FLAC to 16-bit / 44.1 kHz during sync.",
                    checked = settings.downsampleHiResFlac,
                    onCheckedChange = viewModel::setDownsampleHiResFlac
                )
            }
        }

        item {
            BitDockCard {
                SectionHeader(
                    title = "Duplicate Policy & Quality Engine",
                    subtitle = "Evaluates true pre-transcode source quality before replacing."
                )

                ToggleRow(
                    title = "Match across extensions",
                    subtitle = "Matches normalized base names (e.g., Song.mp3 vs Song.flac).",
                    checked = settings.matchAcrossExtensions,
                    onCheckedChange = viewModel::setMatchAcrossExtensions
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                DuplicatePolicy.entries.forEach { policy ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setDuplicatePolicy(policy) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.duplicatePolicy == policy,
                            onClick = { viewModel.setDuplicatePolicy(policy) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = policy.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = policy.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))

                Text(
                    text = "Min lossy improvement threshold: +${settings.minBitrateImprovementKbps} kbps",
                    style = MaterialTheme.typography.labelLarge
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf(0, 16, 32, 64).forEach { threshold ->
                        FilterChip(
                            selected = settings.minBitrateImprovementKbps == threshold,
                            onClick = { viewModel.setMinBitrateImprovementKbps(threshold) },
                            label = { Text("+$threshold kbps") }
                        )
                    }
                }
            }
        }

        item {
            BitDockCard {
                SectionHeader(
                    title = "Source & Cache Retention Policy",
                    subtitle = "Controls what happens after a verified DAP write."
                )

                SourceRetentionPolicy.entries.forEach { option ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { viewModel.setSourceRetentionPolicy(option) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = settings.sourceRetentionPolicy == option,
                            onClick = { viewModel.setSourceRetentionPolicy(option) }
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(text = option.label, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                text = option.description,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (option == SourceRetentionPolicy.DELETE_SOURCE_AFTER_VERIFY) {
                                    AmberWarning
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ConnectedUsbDeviceRow(
    device: ConnectedUsbDevice,
    isPaired: Boolean,
    onPair: () -> Unit,
    onGrantPermission: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Usb,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                    Column {
                        Text(
                            text = device.displayLabel,
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = "VID:PID ${device.formattedVidPid}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (isPaired) {
                    StatusPill(
                        label = "PAIRED",
                        containerColor = EmeraldContainer,
                        contentColor = EmeraldOnContainer
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (!isPaired) {
                    Button(
                        onClick = onPair,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Pair Connected DAP")
                    }
                }
                if (!device.hasPermission) {
                    OutlinedButton(
                        onClick = onGrantPermission,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Grant USB Access")
                    }
                }
            }
        }
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    subtitleColor: Color? = null
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = subtitleColor ?: MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}
