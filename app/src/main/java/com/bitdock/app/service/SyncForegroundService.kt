package com.bitdock.app.service

import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import com.bitdock.app.domain.model.SyncLogEvent
import com.bitdock.app.domain.model.SyncLogEventType
import com.bitdock.app.domain.model.SyncProgress
import com.bitdock.app.domain.model.SyncRunLog
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.SyncLogRepository
import com.bitdock.app.domain.repository.UsbDeviceRepository
import com.bitdock.app.domain.usecase.BuildSyncPlanUseCase
import com.bitdock.app.domain.usecase.ScanCorruptAudioUseCase
import com.bitdock.app.domain.usecase.SyncPlaylistsUseCase
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

@AndroidEntryPoint
class SyncForegroundService : Service() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var syncLogRepository: SyncLogRepository
    @Inject lateinit var buildSyncPlanUseCase: BuildSyncPlanUseCase
    @Inject lateinit var syncPlaylistsUseCase: SyncPlaylistsUseCase
    @Inject lateinit var scanCorruptAudioUseCase: ScanCorruptAudioUseCase
    @Inject lateinit var usbDeviceRepository: UsbDeviceRepository
    @Inject lateinit var notificationHelper: SyncNotificationHelper
    @Inject lateinit var syncStateHolder: SyncStateHolder

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var syncJob: Job? = null
    private var usbWatchJob: Job? = null
    private var wakeLock: PowerManager.WakeLock? = null
    @Volatile private var disconnectReason: String? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        notificationHelper.ensureChannels()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            NotificationConstants.ACTION_CANCEL_SYNC -> {
                if (syncJob?.isActive == true) {
                    syncJob?.cancel()
                } else {
                    stopForegroundAndSelf()
                }
            }

            NotificationConstants.ACTION_START_SYNC -> {
                if (syncJob?.isActive == true) {
                    return START_NOT_STICKY
                }
                val mirrorOverride = if (intent.hasExtra(NotificationConstants.EXTRA_MIRROR_DELETIONS)) {
                    intent.getBooleanExtra(NotificationConstants.EXTRA_MIRROR_DELETIONS, false)
                } else {
                    null
                }
                val conflictDecisions = parseConflictDecisions(
                    intent.getStringExtra(NotificationConstants.EXTRA_CONFLICT_DECISIONS_JSON)
                )
                startForegroundSync(mirrorOverride, conflictDecisions)
            }

            NotificationConstants.ACTION_START_CORRUPT_SCAN -> {
                if (syncJob?.isActive == true) {
                    return START_NOT_STICKY
                }
                startForegroundCorruptScan()
            }

            else -> {
                if (syncJob?.isActive != true) {
                    stopForegroundAndSelf()
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundSync(
        mirrorOverride: Boolean?,
        conflictDecisions: Map<String, Boolean>
    ) {
        val initialProgress = SyncProgress(status = SyncStatus.SCANNING)
        syncStateHolder.update(initialProgress)

        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NotificationConstants.NOTIFICATION_ID_SYNC_PROGRESS,
            notificationHelper.buildProgressNotification(initialProgress),
            foregroundType
        )

        acquireWakeLock()
        disconnectReason = null

        syncJob = serviceScope.launch {
            var lastNotificationUpdateMs = 0L
            try {
                val settings = settingsRepository.currentSettings()
                val pairedDap = settings.pairedDap
                val connectedPaired = pairedDap?.takeIf { paired ->
                    usbDeviceRepository.refreshDevices()
                        .any { it.isMassStorage && paired.matches(it.vendorId, it.productId) }
                }

                if (connectedPaired != null) {
                    usbWatchJob = launch {
                        usbDeviceRepository.connectedDevices.collect { devices ->
                            val stillConnected = devices.any {
                                it.isMassStorage && connectedPaired.matches(it.vendorId, it.productId)
                            }
                            if (!stillConnected) {
                                val reason = "Paired DAP was disconnected via USB OTG."
                                disconnectReason = reason
                                syncJob?.cancel(CancellationException(reason))
                            }
                        }
                    }
                }

                val rawPlan = buildSyncPlanUseCase.execute(
                    settings = settings,
                    mirrorDeletionsOverride = mirrorOverride
                )
                val plan = if (conflictDecisions.isNotEmpty()) {
                    rawPlan.withConflictDecisions(conflictDecisions)
                } else {
                    rawPlan
                }

                val rawLog = syncPlaylistsUseCase.execute(
                    plan = plan,
                    audioConfig = settings.audioProcessingConfig,
                    sourceRetentionPolicy = settings.sourceRetentionPolicy
                ) { progress ->
                    syncStateHolder.update(progress)
                    val now = System.currentTimeMillis()
                    if (!progress.isActive || now - lastNotificationUpdateMs >= 250L) {
                        lastNotificationUpdateMs = now
                        notificationHelper.postProgress(progress)
                    }
                }

                val rawSummary = rawLog.summary
                val disconnected = disconnectReason
                val finalSummary = if (disconnected != null && rawSummary.status == SyncStatus.CANCELLED) {
                    syncStateHolder.update(
                        syncStateHolder.progress.value.copy(
                            status = SyncStatus.FAILED,
                            errorMessage = disconnected
                        )
                    )
                    rawSummary.copy(
                        status = SyncStatus.FAILED,
                        failedCount = rawSummary.failedCount + 1,
                        message = disconnected
                    )
                } else {
                    rawSummary
                }
                val finalLog = rawLog.copy(summary = finalSummary)

                withContext(NonCancellable) {
                    settingsRepository.saveLastSyncSummary(finalSummary)
                    syncLogRepository.appendLog(finalLog)
                    notificationHelper.postResult(finalSummary)
                }
            } catch (cancel: CancellationException) {
                val reason = disconnectReason
                    ?: cancel.message?.takeIf { it.isNotBlank() }
                    ?: "Sync cancelled by user."
                val isDisconnect = disconnectReason != null
                val status = if (isDisconnect) SyncStatus.FAILED else SyncStatus.CANCELLED
                val current = syncStateHolder.progress.value
                val summary = SyncSummary(
                    timestampEpochMs = System.currentTimeMillis(),
                    status = status,
                    copiedCount = current.completedTracks,
                    skippedCount = 0,
                    deletedCount = 0,
                    failedCount = if (isDisconnect) 1 else 0,
                    bytesTransferred = current.bytesCopied,
                    durationMs = 0L,
                    message = reason
                )
                syncStateHolder.update(current.copy(status = status, errorMessage = reason))
                withContext(NonCancellable) {
                    settingsRepository.saveLastSyncSummary(summary)
                    syncLogRepository.appendLog(SyncRunLog(id = summary.timestampEpochMs.toString(), summary = summary))
                    notificationHelper.postResult(summary)
                }
            } catch (e: Exception) {
                val message = e.message ?: "Sync failed unexpectedly."
                val summary = SyncSummary(
                    timestampEpochMs = System.currentTimeMillis(),
                    status = SyncStatus.FAILED,
                    copiedCount = 0,
                    skippedCount = 0,
                    deletedCount = 0,
                    failedCount = 1,
                    bytesTransferred = 0L,
                    durationMs = 0L,
                    message = message
                )
                syncStateHolder.update(
                    SyncProgress(
                        status = SyncStatus.FAILED,
                        errorMessage = message
                    )
                )
                withContext(NonCancellable) {
                    settingsRepository.saveLastSyncSummary(summary)
                    syncLogRepository.appendLog(SyncRunLog(id = summary.timestampEpochMs.toString(), summary = summary))
                    notificationHelper.postResult(summary)
                }
            } finally {
                usbWatchJob?.cancel()
                usbWatchJob = null
                disconnectReason = null
                releaseWakeLock()
                stopForegroundAndSelf()
            }
        }
    }

    private fun startForegroundCorruptScan() {
        val initialProgress = SyncProgress(
            status = SyncStatus.SCANNING_HEALTH,
            stageDetail = "Preparing DAP health scan..."
        )
        syncStateHolder.update(initialProgress)
        syncStateHolder.publishScanResult(null)

        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        } else {
            0
        }
        ServiceCompat.startForeground(
            this,
            NotificationConstants.NOTIFICATION_ID_SYNC_PROGRESS,
            notificationHelper.buildProgressNotification(initialProgress),
            foregroundType
        )

        acquireWakeLock()
        disconnectReason = null

        syncJob = serviceScope.launch {
            var lastNotificationUpdateMs = 0L
            try {
                val settings = settingsRepository.currentSettings()
                val dapUri = settings.dapTreeUri
                if (dapUri.isNullOrBlank()) {
                    val err = "Select a DAP SD Card Root folder before scanning."
                    syncStateHolder.update(SyncProgress(status = SyncStatus.FAILED, errorMessage = err))
                    notificationHelper.postScanResult("DAP Health Scan Failed", err)
                    return@launch
                }

                val result = scanCorruptAudioUseCase.scan(dapUri) { progress ->
                    syncStateHolder.update(progress)
                    val now = System.currentTimeMillis()
                    if (!progress.isActive || now - lastNotificationUpdateMs >= 250L) {
                        lastNotificationUpdateMs = now
                        notificationHelper.postProgress(progress)
                    }
                }

                syncStateHolder.publishScanResult(result)
                val logStatus = when {
                    result.errorMessage != null -> SyncStatus.FAILED
                    result.cancelled -> SyncStatus.CANCELLED
                    else -> SyncStatus.COMPLETED
                }
                val events = buildList {
                    add(
                        SyncLogEvent(
                            type = SyncLogEventType.HEALTH_SCAN,
                            playlistName = "DAP Health Scan",
                            trackName = "${result.tracksScanned} track(s) / ${result.playlistsScanned} playlist(s)",
                            detail = result.summaryMessage,
                            timestampEpochMs = result.timestampEpochMs
                        )
                    )
                    result.issues.take(200).forEach { issue ->
                        add(
                            SyncLogEvent(
                                type = SyncLogEventType.ERROR,
                                playlistName = issue.playlistName,
                                trackName = issue.fileName,
                                detail = "${issue.reason.label}: ${issue.detail}",
                                timestampEpochMs = result.timestampEpochMs
                            )
                        )
                    }
                }
                withContext(NonCancellable) {
                    syncLogRepository.appendLog(
                        SyncRunLog(
                            id = "scan_${result.timestampEpochMs}",
                            summary = SyncSummary(
                                timestampEpochMs = result.timestampEpochMs,
                                status = logStatus,
                                copiedCount = 0,
                                skippedCount = result.tracksScanned,
                                deletedCount = 0,
                                failedCount = result.issues.size,
                                bytesTransferred = 0L,
                                durationMs = 0L,
                                message = result.summaryMessage
                            ),
                            events = events
                        )
                    )
                    notificationHelper.postScanResult(
                        title = if (result.isHealthy) "DAP Health Scan Passed" else "DAP Health Scan Complete",
                        detail = result.summaryMessage
                    )
                }
            } finally {
                releaseWakeLock()
                stopForegroundAndSelf()
            }
        }
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as? PowerManager ?: return
        val lock = powerManager.newWakeLock(
            PowerManager.PARTIAL_WAKE_LOCK,
            NotificationConstants.WAKELOCK_TAG
        ).apply {
            setReferenceCounted(false)
            acquire(NotificationConstants.WAKELOCK_TIMEOUT_MS)
        }
        wakeLock = lock
    }

    private fun releaseWakeLock() {
        wakeLock?.let { lock ->
            if (lock.isHeld) {
                runCatching { lock.release() }
            }
        }
        wakeLock = null
    }

    private fun stopForegroundAndSelf() {
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun parseConflictDecisions(json: String?): Map<String, Boolean> {
        if (json.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(json)
            buildMap {
                val keys = obj.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    put(key, obj.optBoolean(key, false))
                }
            }
        }.getOrDefault(emptyMap())
    }

    override fun onDestroy() {
        usbWatchJob?.cancel()
        syncJob?.cancel()
        releaseWakeLock()
        serviceScope.cancel()
        super.onDestroy()
    }
}
