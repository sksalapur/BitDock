package com.bitdock.app.ui.screens.home

import com.bitdock.app.domain.model.AppSettings
import com.bitdock.app.domain.model.ConnectedUsbDevice
import com.bitdock.app.domain.model.CorruptScanResult
import com.bitdock.app.domain.model.StorageInfo
import com.bitdock.app.domain.model.SyncPlan
import com.bitdock.app.domain.model.SyncProgress

enum class DapConnectionStatus {
    PAIRED_CONNECTED,
    PAIRED_DISCONNECTED,
    UNPAIRED_MASS_STORAGE_CONNECTED,
    NO_DAP_PAIRED
}

data class HomeUiState(
    val settings: AppSettings = AppSettings(),
    val connectedDevices: List<ConnectedUsbDevice> = emptyList(),
    val storageInfo: StorageInfo? = null,
    val isRefreshingStorage: Boolean = false,
    val isBuildingPreview: Boolean = false,
    val previewPlan: SyncPlan? = null,
    val conflictDecisions: Map<String, Boolean> = emptyMap(),
    val syncProgress: SyncProgress = SyncProgress(),
    val scanResult: CorruptScanResult? = null,
    val isDeletingCorruptFiles: Boolean = false,
    val bannerMessage: String? = null
) {
    val activeMassStorageDevice: ConnectedUsbDevice?
        get() {
            val paired = settings.pairedDap
            if (paired != null) {
                return connectedDevices.firstOrNull {
                    it.isMassStorage && paired.matches(it.vendorId, it.productId)
                }
            }
            return connectedDevices.firstOrNull { it.isMassStorage }
        }

    val dapConnectionStatus: DapConnectionStatus
        get() {
            val paired = settings.pairedDap
            return when {
                paired != null && connectedDevices.any {
                    it.isMassStorage && paired.matches(it.vendorId, it.productId)
                } -> DapConnectionStatus.PAIRED_CONNECTED

                paired != null -> DapConnectionStatus.PAIRED_DISCONNECTED

                connectedDevices.any { it.isMassStorage } ->
                    DapConnectionStatus.UNPAIRED_MASS_STORAGE_CONNECTED

                else -> DapConnectionStatus.NO_DAP_PAIRED
            }
        }
}
