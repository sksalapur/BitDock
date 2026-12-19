package com.bitdock.app

import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.bitdock.app.data.usb.AndroidUsbDeviceRepository
import com.bitdock.app.data.usb.AndroidUsbDeviceRepository.Companion.toDomain
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.SyncController
import com.bitdock.app.domain.repository.UsbDeviceRepository
import com.bitdock.app.service.NotificationConstants
import com.bitdock.app.service.SyncNotificationHelper
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.launch

/**
 * Translucent zero-history trampoline for cold-start USB_DEVICE_ATTACHED intents on Android 8+.
 * Immediately dispatches permission/prompt/sync routing and finishes without lingering UI.
 */
@AndroidEntryPoint
class UsbAttachActivity : ComponentActivity() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var usbDeviceRepository: UsbDeviceRepository
    @Inject lateinit var syncNotificationHelper: SyncNotificationHelper
    @Inject lateinit var syncController: SyncController

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val device = intent?.extractUsbDevice()
        if (device == null || !AndroidUsbDeviceRepository.isMassStorageDevice(device)) {
            finish()
            return
        }

        lifecycleScope.launch {
            try {
                syncNotificationHelper.ensureChannels()
                usbDeviceRepository.refreshDevices()
                val settings = settingsRepository.currentSettings()
                if (!settings.usbAutoPromptEnabled) {
                    return@launch
                }

                val pairedDap = settings.pairedDap
                if (pairedDap == null) {
                    // Prompt the user in Settings to pair this newly attached USB Mass Storage DAP.
                    launchMainActivity(openSettings = true, openSyncPreview = false)
                    return@launch
                }

                if (!pairedDap.matches(device.vendorId, device.productId)) {
                    // Ignore unrelated flash drives / storage devices.
                    return@launch
                }

                val hasPermission = usbDeviceRepository.hasPermission(device.vendorId, device.productId)
                if (!hasPermission) {
                    usbDeviceRepository.requestPermission(device.toDomain(hasPermission = false))
                    syncNotificationHelper.postPairedDapConnectedPrompt(pairedDap.displayLabel)
                    return@launch
                }

                if (settings.skipDryRunPreview && settings.hasRequiredFolders) {
                    runCatching {
                        syncController.startSync()
                    }.onFailure {
                        launchMainActivity(openSettings = false, openSyncPreview = true)
                    }
                } else {
                    launchMainActivity(openSettings = false, openSyncPreview = true)
                }
            } finally {
                finish()
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    overrideActivityTransition(OVERRIDE_TRANSITION_CLOSE, 0, 0)
                } else {
                    @Suppress("DEPRECATION")
                    overridePendingTransition(0, 0)
                }
            }
        }
    }

    private fun launchMainActivity(
        openSettings: Boolean,
        openSyncPreview: Boolean
    ) {
        val mainIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_SINGLE_TOP or
                Intent.FLAG_ACTIVITY_CLEAR_TOP
            if (openSettings) putExtra(NotificationConstants.EXTRA_OPEN_SETTINGS, true)
            if (openSyncPreview) putExtra(NotificationConstants.EXTRA_OPEN_SYNC_PREVIEW, true)
        }
        startActivity(mainIntent)
    }

    private fun Intent.extractUsbDevice(): UsbDevice? {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            getParcelableExtra(UsbManager.EXTRA_DEVICE, UsbDevice::class.java)
        } else {
            @Suppress("DEPRECATION")
            getParcelableExtra(UsbManager.EXTRA_DEVICE)
        }
    }
}
