package com.bitdock.app.service

import com.bitdock.app.domain.model.CorruptScanResult
import com.bitdock.app.domain.model.SyncProgress
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class SyncStateHolder @Inject constructor() {
    private val _progress = MutableStateFlow(SyncProgress())
    val progress: StateFlow<SyncProgress> = _progress.asStateFlow()

    private val _lastScanResult = MutableStateFlow<CorruptScanResult?>(null)
    val lastScanResult: StateFlow<CorruptScanResult?> = _lastScanResult.asStateFlow()

    fun update(progress: SyncProgress) {
        _progress.value = progress
    }

    fun publishScanResult(result: CorruptScanResult?) {
        _lastScanResult.value = result
    }
}
