package com.bitdock.app.service

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.bitdock.app.MainActivity
import com.bitdock.app.R
import com.bitdock.app.domain.model.SyncProgress
import com.bitdock.app.domain.model.SyncStatus
import com.bitdock.app.domain.model.SyncSummary
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SyncNotificationHelper @Inject constructor(
    @ApplicationContext private val context: Context
) {
    fun ensureChannels() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val syncChannel = NotificationChannel(
            NotificationConstants.CHANNEL_SYNC_PROGRESS,
            context.getString(R.string.notification_channel_sync_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = context.getString(R.string.notification_channel_sync_description)
            setShowBadge(false)
        }

        val usbChannel = NotificationChannel(
            NotificationConstants.CHANNEL_USB_PROMPT,
            context.getString(R.string.notification_channel_usb_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.notification_channel_usb_description)
        }

        manager.createNotificationChannels(listOf(syncChannel, usbChannel))
    }

    fun buildProgressNotification(progress: SyncProgress): Notification {
        val openAppIntent = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val cancelIntent = PendingIntent.getService(
            context,
            1,
            Intent(context, SyncForegroundService::class.java).apply {
                action = NotificationConstants.ACTION_CANCEL_SYNC
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (progress.status) {
            SyncStatus.SCANNING -> "Scanning playlists..."
            SyncStatus.SCANNING_HEALTH -> "Health Scan${progress.currentPlaylist?.let { ": $it" }.orEmpty()}"
            SyncStatus.PROBING -> "Probing${progress.currentPlaylist?.let { ": $it" }.orEmpty()}"
            SyncStatus.CONVERTING -> "Converting${progress.currentPlaylist?.let { ": $it" }.orEmpty()}"
            SyncStatus.DELETING -> "Mirroring deletions${progress.currentPlaylist?.let { ": $it" }.orEmpty()}"
            SyncStatus.COPYING -> "Copying${progress.currentPlaylist?.let { ": $it" }.orEmpty()}"
            else -> "BitDock Sync"
        }

        val text = when {
            !progress.stageDetail.isNullOrBlank() && !progress.currentTrack.isNullOrBlank() ->
                "${progress.currentTrack} • ${progress.stageDetail}"
            !progress.currentTrack.isNullOrBlank() -> progress.currentTrack
            progress.totalTracks > 0 -> "${progress.completedTracks} of ${progress.totalTracks} tracks"
            else -> "Preparing transfer..."
        }

        val indeterminate = progress.status == SyncStatus.SCANNING ||
            progress.status == SyncStatus.PROBING ||
            progress.status == SyncStatus.CONVERTING ||
            progress.totalTracks <= 0

        return NotificationCompat.Builder(context, NotificationConstants.CHANNEL_SYNC_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification_sync)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(openAppIntent)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(progress.totalTracks.coerceAtLeast(1), progress.completedTracks.coerceAtLeast(0), indeterminate)
            .addAction(
                0,
                context.getString(R.string.notification_action_cancel),
                cancelIntent
            )
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    @SuppressLint("MissingPermission")
    fun postProgress(progress: SyncProgress) {
        if (!canPostNotifications()) return
        NotificationManagerCompat.from(context).notify(
            NotificationConstants.NOTIFICATION_ID_SYNC_PROGRESS,
            buildProgressNotification(progress)
        )
    }

    @SuppressLint("MissingPermission")
    fun postResult(summary: SyncSummary) {
        if (!canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            context,
            2,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val title = when (summary.status) {
            SyncStatus.COMPLETED -> "DAP Sync Complete"
            SyncStatus.CANCELLED -> "DAP Sync Cancelled"
            SyncStatus.FAILED -> "DAP Sync Failed"
            else -> "DAP Sync Updated"
        }

        val detail = summary.message ?: buildString {
            append("${summary.copiedCount} copied")
            if (summary.upgradedCount > 0) append(", ${summary.upgradedCount} upgraded")
            if (summary.convertedCount > 0) append(", ${summary.convertedCount} converted")
            append(", ${summary.skippedCount} skipped")
            if (summary.deletedCount > 0) append(", ${summary.deletedCount} deleted")
            if (summary.failedCount > 0) append(", ${summary.failedCount} failed")
        }

        val notification = NotificationCompat.Builder(context, NotificationConstants.CHANNEL_SYNC_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification_sync)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(
            NotificationConstants.NOTIFICATION_ID_SYNC_RESULT,
            notification
        )
    }

    @SuppressLint("MissingPermission")
    fun postPairedDapConnectedPrompt(deviceLabel: String) {
        if (!canPostNotifications()) return
        val openPreviewIntent = PendingIntent.getActivity(
            context,
            3,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(NotificationConstants.EXTRA_OPEN_SYNC_PREVIEW, true)
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, NotificationConstants.CHANNEL_USB_PROMPT)
            .setSmallIcon(R.drawable.ic_notification_sync)
            .setContentTitle("Paired DAP Connected")
            .setContentText("$deviceLabel detected. Tap to review and sync playlists.")
            .setContentIntent(openPreviewIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(
            NotificationConstants.NOTIFICATION_ID_USB_PROMPT,
            notification
        )
    }

    @SuppressLint("MissingPermission")
    fun postScanResult(title: String, detail: String) {
        if (!canPostNotifications()) return
        val openAppIntent = PendingIntent.getActivity(
            context,
            4,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, NotificationConstants.CHANNEL_SYNC_PROGRESS)
            .setSmallIcon(R.drawable.ic_notification_sync)
            .setContentTitle(title)
            .setContentText(detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(detail))
            .setContentIntent(openAppIntent)
            .setAutoCancel(true)
            .build()

        NotificationManagerCompat.from(context).notify(
            NotificationConstants.NOTIFICATION_ID_SCAN_RESULT,
            notification
        )
    }

    private fun canPostNotifications(): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
    }
}
