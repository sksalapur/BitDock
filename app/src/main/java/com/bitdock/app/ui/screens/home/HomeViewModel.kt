package com.bitdock.app.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bitdock.app.domain.model.CorruptFileIssue
import com.bitdock.app.domain.model.SyncLogEvent
import com.bitdock.app.domain.model.SyncLogEventType
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.repository.SafStorageRepository
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.SyncController
import com.bitdock.app.domain.repository.SyncLogRepository
import com.bitdock.app.domain.repository.UsbDeviceRepository
import com.bitdock.app.domain.usecase.BuildSyncPlanUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val safStorageRepository: SafStorageRepository,
    private val usbDeviceRepository: UsbDeviceRepository,
    private val buildSyncPlanUseCase: BuildSyncPlanUseCase,
    private val syncController: SyncController,
    private val syncLogRepository: SyncLogRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private var lastLoadedDapUri: String? = null

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                usbDeviceRepository.connectedDevices,
                syncController.progress,
                syncController.lastScanResult
            ) { settings, devices, progress, scanResult ->
                Quad(settings, devices, progress, scanResult)
            }.collect { (settings, devices, progress, scanResult) ->
                val previousDapUri = lastLoadedDapUri
                _uiState.update { state ->
                    state.copy(
                        settings = settings,
                        connectedDevices = devices,
                        syncProgress = progress,
                        scanResult = scanResult
                    )
                }
                if (settings.dapTreeUri != previousDapUri) {
                    lastLoadedDapUri = settings.dapTreeUri
                    refreshStorageInfo(settings.dapTreeUri)
                }
            }
        }
    }

    private data class Quad<A, B, C, D>(val first: A, val second: B, val third: C, val fourth: D)

    fun onSourceFolderSelected(treeUri: String) {
        viewModelScope.launch {
            runCatching {
                safStorageRepository.takePersistablePermission(treeUri)
                val name = safStorageRepository.resolveTreeDisplayName(treeUri)
                settingsRepository.setSourceFolder(treeUri, name)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(bannerMessage = error.message ?: "Could not access selected source folder.")
                }
            }
        }
    }

    fun onDapFolderSelected(treeUri: String) {
        viewModelScope.launch {
            runCatching {
                safStorageRepository.takePersistablePermission(treeUri)
                val name = safStorageRepository.resolveTreeDisplayName(treeUri)
                settingsRepository.setDapFolder(treeUri, name)
                refreshStorageInfo(treeUri)
            }.onFailure { error ->
                _uiState.update {
                    it.copy(bannerMessage = error.message ?: "Could not access selected DAP folder.")
                }
            }
        }
    }

    fun refreshStatus() {
        usbDeviceRepository.refreshDevices()
        refreshStorageInfo(_uiState.value.settings.dapTreeUri)
    }

    fun onSyncNowClicked() {
        val currentSettings = _uiState.value.settings
        if (_uiState.value.syncProgress.isActive) return
        if (!currentSettings.hasRequiredFolders) {
            _uiState.update {
                it.copy(bannerMessage = "Select both a Phone Source folder and DAP SD Card Root first.")
            }
            return
        }
        if (currentSettings.skipDryRunPreview) {
            syncController.startSync()
        } else {
            openDryRunPreview()
        }
    }

    fun openDryRunPreview() {
        val currentSettings = _uiState.value.settings
        if (!currentSettings.hasRequiredFolders || _uiState.value.isBuildingPreview) return
        if (_uiState.value.syncProgress.isActive) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBuildingPreview = true, bannerMessage = null) }
            runCatching {
                buildSyncPlanUseCase.execute(currentSettings)
            }.onSuccess { plan ->
                val defaultDecisions = buildMap {
                    plan.playlists.forEach { playlist ->
                        playlist.conflicts.forEach { conflict ->
                            put(conflict.conflictKey, conflict.recommendedReplace)
                        }
                    }
                }
                _uiState.update { state ->
                    state.copy(
                        isBuildingPreview = false,
                        previewPlan = plan,
                        conflictDecisions = defaultDecisions
                    )
                }
            }.onFailure { error ->
                _uiState.update { state ->
                    state.copy(
                        isBuildingPreview = false,
                        bannerMessage = error.message ?: "Failed to scan folders for sync preview."
                    )
                }
            }
        }
    }

    fun setConflictDecision(conflictKey: String, replace: Boolean) {
        _uiState.update { state ->
            state.copy(
                conflictDecisions = state.conflictDecisions + (conflictKey to replace)
            )
        }
    }

    fun dismissPreview() {
        _uiState.update { it.copy(previewPlan = null, conflictDecisions = emptyMap()) }
    }

    fun confirmAndStartSync() {
        val rawPlan = _uiState.value.previewPlan ?: return
        val decisions = _uiState.value.conflictDecisions
        val resolvedPlan = if (rawPlan.hasUnresolvedConflicts) {
            rawPlan.withConflictDecisions(decisions)
        } else {
            rawPlan
        }
        if (!resolvedPlan.hasSufficientSpace || resolvedPlan.hasUnresolvedConflicts) return
        _uiState.update { it.copy(previewPlan = null, conflictDecisions = emptyMap()) }
        syncController.startSync(
            mirrorDeletionsOverride = resolvedPlan.mirrorDeletionsEnabled,
            conflictDecisions = decisions
        )
    }

    fun onScanCorruptFilesClicked() {
        val currentSettings = _uiState.value.settings
        if (_uiState.value.syncProgress.isActive) return
        if (currentSettings.dapTreeUri.isNullOrBlank()) {
            _uiState.update {
                it.copy(bannerMessage = "Select your DAP SD Card Root folder before running a health scan.")
            }
            return
        }
        syncController.startCorruptScan()
    }

    fun dismissScanResult() {
        syncController.clearLastScanResult()
    }

    fun deleteSelectedCorruptFiles(selected: List<CorruptFileIssue>) {
        if (selected.isEmpty() || _uiState.value.isDeletingCorruptFiles) return
        viewModelScope.launch {
            _uiState.update { it.copy(isDeletingCorruptFiles = true) }
            var deleted = 0
            var failed = 0
            val now = System.currentTimeMillis()
            val events = mutableListOf<SyncLogEvent>()

            for (issue in selected) {
                if (safStorageRepository.deleteTrack(issue.uri)) {
                    deleted++
                    events.add(
                        SyncLogEvent(
                            type = SyncLogEventType.CORRUPT_DELETED,
                            playlistName = issue.playlistName,
                            trackName = issue.fileName,
                            detail = "Deleted (${issue.reason.label})",
                            timestampEpochMs = now
                        )
                    )
                } else {
                    failed++
                    events.add(
                        SyncLogEvent(
                            type = SyncLogEventType.ERROR,
                            playlistName = issue.playlistName,
                            trackName = issue.fileName,
                            detail = "Could not delete corrupt file (${issue.reason.label}).",
                            timestampEpochMs = now
                        )
                    )
                }
            }

            val message = "Deleted $deleted corrupt file(s)" + if (failed > 0) " ($failed failed)." else "."
            syncLogRepository.appendLog(
                SyncRunLog(
                    id = "corrupt_del_$now",
                    summary = SyncSummary(
                        timestampEpochMs = now,
                        status = if (failed > 0 && deleted == 0) SyncStatus.FAILED else SyncStatus.COMPLETED,
                        copiedCount = 0,
                        skippedCount = 0,
                        deletedCount = deleted,
                        failedCount = failed,
                        bytesTransferred = 0L,
                        durationMs = 0L,
                        message = message
                    ),
                    events = events
                )
            )
            syncController.clearLastScanResult()
            _uiState.update {
                it.copy(
                    isDeletingCorruptFiles = false,
                    bannerMessage = message
                )
            }
            refreshStorageInfo(_uiState.value.settings.dapTreeUri)
        }
    }

    fun cancelActiveSync() {
        syncController.cancelSync()
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }

    private fun refreshStorageInfo(dapUri: String?) {
        if (dapUri.isNullOrBlank()) {
            _uiState.update { it.copy(storageInfo = null, isRefreshingStorage = false) }
            return
        }
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshingStorage = true) }
            val info = runCatching { safStorageRepository.getStorageInfo(dapUri) }.getOrNull()
            _uiState.update { it.copy(storageInfo = info, isRefreshingStorage = false) }
        }
    }
}
