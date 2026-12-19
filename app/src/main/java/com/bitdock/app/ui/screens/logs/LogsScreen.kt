package com.bitdock.app.ui.screens.logs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.bitdock.app.domain.model.SyncLogEvent
import com.bitdock.app.domain.model.SyncLogEventType
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.ui.components.BitDockCard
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
import com.bitdock.app.ui.theme.SkyContainer
import com.bitdock.app.ui.theme.SkyOnContainer

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LogsScreen(
    viewModel: LogsViewModel = hiltViewModel()
) {
    val logs by viewModel.logs.collectAsStateWithLifecycle()
    val selectedFilter by viewModel.selectedFilter.collectAsStateWithLifecycle()
    var confirmClear by remember { mutableStateOf(false) }

    val filteredLogs = remember(logs, selectedFilter) {
        logs.filter { run ->
            when (selectedFilter) {
                LogFilter.ALL -> true
                LogFilter.UPGRADES -> run.summary.upgradedCount > 0 ||
                    run.events.any { it.type == SyncLogEventType.UPGRADED }
                LogFilter.CONVERSIONS -> run.summary.convertedCount > 0 ||
                    run.events.any { it.type == SyncLogEventType.CONVERTED }
                LogFilter.ERRORS -> run.summary.failedCount > 0 ||
                    run.summary.status == SyncStatus.FAILED ||
                    run.events.any { it.type == SyncLogEventType.ERROR }
            }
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
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Activity Logs",
                        style = MaterialTheme.typography.headlineMedium
                    )
                    Text(
                        text = "Timestamped sync runs, quality upgrades, conversions & errors",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (logs.isNotEmpty()) {
                    IconButton(onClick = { confirmClear = true }) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = "Clear logs"
                        )
                    }
                }
            }
        }

        item {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LogFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = selectedFilter == filter,
                        onClick = { viewModel.selectFilter(filter) },
                        label = { Text(filter.label) }
                    )
                }
            }
        }

        if (filteredLogs.isEmpty()) {
            item {
                BitDockCard {
                    Text(
                        text = if (logs.isEmpty()) {
                            "No sync runs recorded yet."
                        } else {
                            "No sync runs match the '${selectedFilter.label}' filter."
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        } else {
            items(filteredLogs, key = { it.id }) { run ->
                SyncRunLogCard(run = run, activeFilter = selectedFilter)
            }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear Sync Logs?") },
            text = { Text("This permanently deletes all saved sync history entries on this phone.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmClear = false
                        viewModel.clearAllLogs()
                    }
                ) {
                    Text("Clear", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun SyncRunLogCard(
    run: SyncRunLog,
    activeFilter: LogFilter
) {
    val summary = run.summary
    val (pillBg, pillFg) = when (summary.status) {
        SyncStatus.COMPLETED -> EmeraldContainer to EmeraldOnContainer
        SyncStatus.CANCELLED -> AmberContainer to AmberOnContainer
        SyncStatus.FAILED -> RoseContainer to RoseOnContainer
        else -> MaterialTheme.colorScheme.surfaceVariant to MaterialTheme.colorScheme.onSurfaceVariant
    }

    val visibleEvents = run.events.filter { event ->
        when (activeFilter) {
            LogFilter.ALL -> true
            LogFilter.UPGRADES -> event.type == SyncLogEventType.UPGRADED
            LogFilter.CONVERSIONS -> event.type == SyncLogEventType.CONVERTED
            LogFilter.ERRORS -> event.type == SyncLogEventType.ERROR
        }
    }.take(25)

    BitDockCard {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = formatTimestamp(summary.timestampEpochMs),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    text = "${formatBytes(summary.bytesTransferred)} • ${summary.durationMs / 1000.0}s",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            StatusPill(
                label = summary.status.name,
                containerColor = pillBg,
                contentColor = pillFg
            )
        }

        Text(
            text = "New: ${summary.copiedCount} • Upgraded: ${summary.upgradedCount} • Converted: ${summary.convertedCount} • Skipped: ${summary.skippedCount} • Deleted: ${summary.deletedCount} • Failed: ${summary.failedCount}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )

        summary.message?.let { msg ->
            Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = if (summary.status == SyncStatus.FAILED) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.primary
                }
            )
        }

        if (visibleEvents.isNotEmpty()) {
            HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.4f))
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                visibleEvents.forEach { event ->
                    SyncEventRow(event = event)
                }
            }
        }
    }
}

@Composable
private fun SyncEventRow(event: SyncLogEvent) {
    val (label, bg, fg) = when (event.type) {
        SyncLogEventType.UPGRADED -> Triple("UPGRADE", SkyContainer, SkyOnContainer)
        SyncLogEventType.CONVERTED -> Triple("CONVERT", EmeraldContainer, EmeraldOnContainer)
        SyncLogEventType.COPIED -> Triple("COPIED", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        SyncLogEventType.SKIPPED -> Triple("SKIPPED", MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurfaceVariant)
        SyncLogEventType.DELETED -> Triple("DELETED", AmberContainer, AmberOnContainer)
        SyncLogEventType.SOURCE_DELETED -> Triple("SRC DEL", AmberContainer, AmberOnContainer)
        SyncLogEventType.RENAMED -> Triple("RENAMED", SkyContainer, SkyOnContainer)
        SyncLogEventType.HEALTH_SCAN -> Triple("SCAN", EmeraldContainer, EmeraldOnContainer)
        SyncLogEventType.CORRUPT_DELETED -> Triple("CLEANED", AmberContainer, AmberOnContainer)
        SyncLogEventType.ERROR -> Triple("ERROR", RoseContainer, RoseOnContainer)
    }

    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "${event.playlistName} / ${event.trackName}",
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                StatusPill(label = label, containerColor = bg, contentColor = fg)
            }
            Text(
                text = event.detail,
                style = MaterialTheme.typography.labelSmall,
                color = if (event.type == SyncLogEventType.ERROR) {
                    MaterialTheme.colorScheme.error
                } else if (event.type == SyncLogEventType.DELETED) {
                    AmberWarning
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
        }
    }
}
