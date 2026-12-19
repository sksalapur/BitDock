package com.bitdock.app.ui.screens.settings

import com.bitdock.app.domain.model.AppSettings
import com.bitdock.app.domain.model.ConnectedUsbDevice

data class SettingsUiState(
    val settings: AppSettings = AppSettings(),
    val connectedDevices: List<ConnectedUsbDevice> = emptyList(),
    val livePreviewFileName: String = "Time - Pink Floyd.flac",
    val audioEngineLabel: String = "FFmpegKit 16KB"
)
