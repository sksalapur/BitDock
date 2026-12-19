package com.bitdock.app.ui.screens.renamer

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bitdock.app.domain.model.AppSettings
import com.bitdock.app.domain.model.BatchRenamePlan
import com.bitdock.app.domain.model.BatchRenameProgress
import com.bitdock.app.domain.model.BatchRenameResult
import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingConfig
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.RenameCollisionPolicy
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.SyncLogRepository
import com.bitdock.app.domain.usecase.BatchRenameDapUseCase
import com.bitdock.app.domain.usecase.FormatTrackNameUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class RenamerUiState(
    val settings: AppSettings = AppSettings(),
    val pattern: String = NamingPreset.default.pattern,
    val fallback: MissingTagFallback = MissingTagFallback.PARSE_FILENAME_THEN_ORIGINAL,
    val stripEmojis: Boolean = false,
    val trackNumberPadding: Int = 2,
    val collisionPolicy: RenameCollisionPolicy = RenameCollisionPolicy.SKIP_COLLIDING,
    val livePreviewFileName: String = "Time - Pink Floyd.flac",
    val isBuildingPreview: Boolean = false,
    val plan: BatchRenamePlan? = null,
    val progress: BatchRenameProgress = BatchRenameProgress(),
    val lastResult: BatchRenameResult? = null,
    val bannerMessage: String? = null
) {
    val namingConfig: NamingConfig
        get() = NamingConfig(
            pattern = pattern.ifBlank { NamingPreset.default.pattern },
            fallback = fallback,
            stripEmojis = stripEmojis,
            trackNumberPadding = trackNumberPadding
        )

    val activePreset: NamingPreset
        get() = NamingPreset.fromPattern(pattern)
}

@HiltViewModel
class RenamerViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val batchRenameDapUseCase: BatchRenameDapUseCase,
    private val formatTrackNameUseCase: FormatTrackNameUseCase,
    private val syncLogRepository: SyncLogRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(RenamerUiState())
    val uiState: StateFlow<RenamerUiState> = _uiState.asStateFlow()

    private var initializedFromSettings = false
    private var renameJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _uiState.update { state ->
                    if (!initializedFromSettings) {
                        initializedFromSettings = true
                        val config = settings.namingConfig
                        state.copy(
                            settings = settings,
                            pattern = config.pattern,
                            fallback = config.fallback,
                            stripEmojis = config.stripEmojis,
                            trackNumberPadding = config.trackNumberPadding,
                            livePreviewFileName = formatTrackNameUseCase.preview(config)
                        )
                    } else {
                        state.copy(settings = settings)
                    }
                }
            }
        }
    }

    fun selectPreset(preset: NamingPreset) {
        if (preset == NamingPreset.CUSTOM) return
        updatePattern(preset.pattern)
    }

    fun updatePattern(pattern: String) {
        _uiState.update { state ->
            val updated = state.copy(pattern = pattern, plan = null)
            updated.copy(livePreviewFileName = formatTrackNameUseCase.preview(updated.namingConfig))
        }
    }

    fun setFallback(fallback: MissingTagFallback) {
        _uiState.update { state ->
            val updated = state.copy(fallback = fallback, plan = null)
            updated.copy(livePreviewFileName = formatTrackNameUseCase.preview(updated.namingConfig))
        }
    }

    fun setStripEmojis(strip: Boolean) {
        _uiState.update { state ->
            val updated = state.copy(stripEmojis = strip, plan = null)
            updated.copy(livePreviewFileName = formatTrackNameUseCase.preview(updated.namingConfig))
        }
    }

    fun setTrackNumberPadding(padding: Int) {
        _uiState.update { state ->
            val updated = state.copy(trackNumberPadding = padding.coerceIn(1, 4), plan = null)
            updated.copy(livePreviewFileName = formatTrackNameUseCase.preview(updated.namingConfig))
        }
    }

    fun setCollisionPolicy(policy: RenameCollisionPolicy) {
        _uiState.update { it.copy(collisionPolicy = policy, plan = null) }
    }

    fun previewChanges() {
        val state = _uiState.value
        val dapUri = state.settings.dapTreeUri
        if (dapUri.isNullOrBlank()) {
            _uiState.update {
                it.copy(bannerMessage = "Select your DAP SD Card Root folder on the Dashboard first.")
            }
            return
        }
        if (state.isBuildingPreview || state.progress.isActive) return

        viewModelScope.launch {
            _uiState.update { it.copy(isBuildingPreview = true, bannerMessage = null, lastResult = null) }
            runCatching {
                batchRenameDapUseCase.buildPlan(
                    dapTreeUri = dapUri,
                    namingConfig = state.namingConfig,
                    collisionPolicy = state.collisionPolicy
                )
            }.onSuccess { plan ->
                _uiState.update { it.copy(isBuildingPreview = false, plan = plan) }
            }.onFailure { error ->
                _uiState.update {
                    it.copy(
                        isBuildingPreview = false,
                        bannerMessage = error.message ?: "Failed to scan DAP library for renaming."
                    )
                }
            }
        }
    }

    fun applyRename() {
        val plan = _uiState.value.plan ?: return
        if (!plan.hasPendingRenames || _uiState.value.progress.isActive) return

        renameJob = viewModelScope.launch {
            val result = batchRenameDapUseCase.applyPlan(plan) { progress ->
                _uiState.update { it.copy(progress = progress) }
            }

            syncLogRepository.appendLog(
                SyncRunLog(
                    id = "rename_${result.timestampEpochMs}",
                    summary = SyncSummary(
                        timestampEpochMs = result.timestampEpochMs,
                        status = when {
                            result.cancelled -> SyncStatus.CANCELLED
                            result.failedCount > 0 && result.renamedCount == 0 -> SyncStatus.FAILED
                            else -> SyncStatus.COMPLETED
                        },
                        copiedCount = result.renamedCount,
                        skippedCount = result.skippedCount,
                        deletedCount = 0,
                        failedCount = result.failedCount,
                        bytesTransferred = 0L,
                        durationMs = 0L,
                        message = result.message
                    ),
                    events = result.events
                )
            )

            _uiState.update {
                it.copy(
                    plan = null,
                    progress = BatchRenameProgress(isActive = false),
                    lastResult = result
                )
            }
        }
    }

    fun cancelRename() {
        renameJob?.cancel()
    }

    fun clearBanner() {
        _uiState.update { it.copy(bannerMessage = null) }
    }
}
