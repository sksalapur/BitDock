package com.bitdock.app.service

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.bitdock.app.domain.model.CorruptScanResult
import com.bitdock.app.domain.model.SyncProgress
import com.bitdock.app.domain.repository.SyncController
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONObject

@Singleton
class AndroidSyncController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val syncStateHolder: SyncStateHolder
) : SyncController {

    override val progress: StateFlow<SyncProgress> = syncStateHolder.progress
    override val lastScanResult: StateFlow<CorruptScanResult?> = syncStateHolder.lastScanResult

    override fun startSync(
        mirrorDeletionsOverride: Boolean?,
        conflictDecisions: Map<String, Boolean>
    ) {
        val intent = Intent(context, SyncForegroundService::class.java).apply {
            action = NotificationConstants.ACTION_START_SYNC
            if (mirrorDeletionsOverride != null) {
                putExtra(NotificationConstants.EXTRA_MIRROR_DELETIONS, mirrorDeletionsOverride)
            }
            if (conflictDecisions.isNotEmpty()) {
                val json = JSONObject()
                conflictDecisions.forEach { (k, v) -> json.put(k, v) }
                putExtra(NotificationConstants.EXTRA_CONFLICT_DECISIONS_JSON, json.toString())
            }
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override fun startCorruptScan() {
        syncStateHolder.publishScanResult(null)
        val intent = Intent(context, SyncForegroundService::class.java).apply {
            action = NotificationConstants.ACTION_START_CORRUPT_SCAN
        }
        ContextCompat.startForegroundService(context, intent)
    }

    override fun clearLastScanResult() {
        syncStateHolder.publishScanResult(null)
    }

    override fun cancelSync() {
        val intent = Intent(context, SyncForegroundService::class.java).apply {
            action = NotificationConstants.ACTION_CANCEL_SYNC
        }
        context.startService(intent)
    }
}
