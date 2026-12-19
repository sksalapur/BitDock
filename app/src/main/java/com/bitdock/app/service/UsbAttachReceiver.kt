package com.bitdock.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.bitdock.app.data.usb.AndroidUsbDeviceRepository
import com.bitdock.app.data.usb.AndroidUsbDeviceRepository.Companion.toDomain
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.domain.repository.SyncController
import com.bitdock.app.domain.repository.UsbDeviceRepository
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@AndroidEntryPoint
class UsbAttachReceiver : BroadcastReceiver() {

    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var usbDeviceRepository: UsbDeviceRepository
    @Inject lateinit var syncNotificationHelper: SyncNotificationHelper
    @Inject lateinit var syncController: SyncController

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        val device = intent.extractUsbDevice()

        val pendingResult = goAsync()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope.launch {
            try {
                syncNotificationHelper.ensureChannels()
                usbDeviceRepository.refreshDevices()

                when (action) {
                    UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                        if (device == null || !AndroidUsbDeviceRepository.isMassStorageDevice(device)) {
                            return@launch
                        }
                        handlePairedDeviceReady(
                            device = device,
                            permissionJustGranted = false
                        )
                    }

                    UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                        // Refresh already updated StateFlow; SyncForegroundService observes disconnects.
                    }

                    NotificationConstants.ACTION_USB_PERMISSION -> {
                        val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                        if (granted && device != null && AndroidUsbDeviceRepository.isMassStorageDevice(device)) {
                            handlePairedDeviceReady(
                                device = device,
                                permissionJustGranted = true
                            )
                        }
                    }
                }
            } finally {
                pendingResult.finish()
            }
        }
    }

    private suspend fun handlePairedDeviceReady(
        device: UsbDevice,
        permissionJustGranted: Boolean
    ) {
        val settings = settingsRepository.currentSettings()
        if (!settings.usbAutoPromptEnabled) return

        val pairedDap = settings.pairedDap ?: return
        if (!pairedDap.matches(device.vendorId, device.productId)) return

        val hasPermission = permissionJustGranted ||
            usbDeviceRepository.hasPermission(device.vendorId, device.productId)

        if (!hasPermission) {
            usbDeviceRepository.requestPermission(device.toDomain(hasPermission = false))
            syncNotificationHelper.postPairedDapConnectedPrompt(pairedDap.displayLabel)
            return
        }

        if (settings.skipDryRunPreview && settings.hasRequiredFolders) {
            runCatching {
                syncController.startSync()
            }.onFailure {
                // On Android 12+ background FGS restrictions may require tapping the notification.
                syncNotificationHelper.postPairedDapConnectedPrompt(pairedDap.displayLabel)
            }
        } else {
            syncNotificationHelper.postPairedDapConnectedPrompt(pairedDap.displayLabel)
        }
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
