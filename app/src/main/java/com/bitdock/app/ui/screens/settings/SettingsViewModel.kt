package com.bitdock.app.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.model.ConnectedUsbDevice
import com.bitdock.app.domain.model.DuplicatePolicy
import com.bitdock.app.domain.model.MissingTagFallback
import com.bitdock.app.domain.model.NamingPreset
import com.bitdock.app.domain.model.PairedDap
import com.bitdock.app.domain.model.SourceRetentionPolicy
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.UsbDeviceRepository
import com.bitdock.app.domain.usecase.FormatTrackNameUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
    private val settingsRepository: SettingsRepository,
    private val usbDeviceRepository: UsbDeviceRepository,
    private val formatTrackNameUseCase: FormatTrackNameUseCase,
    private val audioEngine: AudioEngine
) : ViewModel() {

    private val _uiState = MutableStateFlow(SettingsUiState())
    val uiState: StateFlow<SettingsUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            combine(
                settingsRepository.settings,
                usbDeviceRepository.connectedDevices
            ) { settings, devices ->
                SettingsUiState(
                    settings = settings,
                    connectedDevices = devices,
                    livePreviewFileName = formatTrackNameUseCase.preview(settings.namingConfig),
                    audioEngineLabel = audioEngine.engineLabel()
                )
            }.collect { state ->
                _uiState.value = state
            }
        }
    }

    fun refreshUsbDevices() {
        usbDeviceRepository.refreshDevices()
    }

    fun pairDevice(device: ConnectedUsbDevice) {
        viewModelScope.launch {
            settingsRepository.setPairedDap(
                PairedDap(
                    vendorId = device.vendorId,
                    productId = device.productId,
                    deviceName = device.deviceName,
                    productName = device.productName,
                    manufacturerName = device.manufacturerName,
                    pairedAtEpochMs = System.currentTimeMillis()
                )
            )
            if (!device.hasPermission) {
                usbDeviceRepository.requestPermission(device)
            }
        }
    }

    fun requestUsbPermission(device: ConnectedUsbDevice) {
        usbDeviceRepository.requestPermission(device)
    }

    fun unpairDap() {
        viewModelScope.launch {
            settingsRepository.setPairedDap(null)
        }
    }

    fun setUsbAutoPromptEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setUsbAutoPromptEnabled(enabled)
        }
    }

    fun selectPreset(preset: NamingPreset) {
        if (preset == NamingPreset.CUSTOM) return
        viewModelScope.launch {
            settingsRepository.setNamingPattern(preset.pattern)
        }
    }

    fun updateNamingPattern(pattern: String) {
        viewModelScope.launch {
            settingsRepository.setNamingPattern(pattern)
        }
    }

    fun appendToken(token: String) {
        val current = _uiState.value.settings.namingPattern
        val next = if (current.isBlank()) {
            token
        } else if (current.endsWith(" ") || current.endsWith("-")) {
            "$current$token"
        } else {
            "$current - $token"
        }
        updateNamingPattern(next)
    }

    fun setMissingTagFallback(fallback: MissingTagFallback) {
        viewModelScope.launch {
            settingsRepository.setMissingTagFallback(fallback)
        }
    }

    fun setStripEmojis(strip: Boolean) {
        viewModelScope.launch {
            settingsRepository.setStripEmojis(strip)
        }
    }

    fun setTrackNumberPadding(padding: Int) {
        viewModelScope.launch {
            settingsRepository.setTrackNumberPadding(padding)
        }
    }

    fun setSkipDryRunPreview(skip: Boolean) {
        viewModelScope.launch {
            settingsRepository.setSkipDryRunPreview(skip)
        }
    }

    fun setMirrorDeletionsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setMirrorDeletionsEnabled(enabled)
        }
    }

    fun toggleTranscodeExtension(ext: String) {
        val current = _uiState.value.settings.transcodeExtensions
        val normalized = ext.lowercase().trimStart('.')
        val updated = if (normalized in current) current - normalized else current + normalized
        viewModelScope.launch {
            settingsRepository.setTranscodeExtensions(updated)
        }
    }

    fun setForceMp3ToSaveSpace(force: Boolean) {
        viewModelScope.launch {
            settingsRepository.setForceMp3ToSaveSpace(force)
        }
    }

    fun setWriteId3v23Tags(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setWriteId3v23Tags(enabled)
        }
    }

    fun setResizeAlbumArt300(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setResizeAlbumArt300(enabled)
        }
    }

    fun setStripAlbumArt(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setStripAlbumArt(enabled)
        }
    }

    fun setDownsampleHiResFlac(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setDownsampleHiResFlac(enabled)
        }
    }

    fun setMatchAcrossExtensions(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setMatchAcrossExtensions(enabled)
        }
    }

    fun setDuplicatePolicy(policy: DuplicatePolicy) {
        viewModelScope.launch {
            settingsRepository.setDuplicatePolicy(policy)
        }
    }

    fun setMinBitrateImprovementKbps(kbps: Int) {
        viewModelScope.launch {
            settingsRepository.setMinBitrateImprovementKbps(kbps)
        }
    }

    fun setSourceRetentionPolicy(policy: SourceRetentionPolicy) {
        viewModelScope.launch {
            settingsRepository.setSourceRetentionPolicy(policy)
        }
    }
}
