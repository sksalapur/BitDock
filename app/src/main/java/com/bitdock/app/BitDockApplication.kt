package com.bitdock.app

import android.app.Application
import android.content.IntentFilter
import android.hardware.usb.UsbManager
import androidx.core.content.ContextCompat
import com.bitdock.app.domain.audio.AudioEngine
import com.bitdock.app.domain.model.SourceRetentionPolicy
import com.bitdock.app.domain.repository.SettingsRepository
import com.bitdock.app.service.NotificationConstants
import com.bitdock.app.service.SyncNotificationHelper
import com.bitdock.app.service.UsbAttachReceiver
import dagger.hilt.android.HiltAndroidApp
import javax.inject.Inject
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

@HiltAndroidApp
class BitDockApplication : Application() {

    @Inject lateinit var notificationHelper: SyncNotificationHelper
    @Inject lateinit var settingsRepository: SettingsRepository
    @Inject lateinit var audioEngine: AudioEngine

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var dynamicUsbReceiver: UsbAttachReceiver? = null

    override fun onCreate() {
        super.onCreate()
        notificationHelper.ensureChannels()
        registerDynamicUsbReceiver()
        performStartupCacheHygiene()
    }

    private fun performStartupCacheHygiene() {
        appScope.launch {
            runCatching {
                val settings = settingsRepository.currentSettings()
                val purgeAll = settings.sourceRetentionPolicy != SourceRetentionPolicy.KEEP_CONVERTED_CACHE
                audioEngine.cleanupTranscodeCache(purgeAll = purgeAll)
            }
        }
    }

    private fun registerDynamicUsbReceiver() {
        val receiver = UsbAttachReceiver()
        val filter = IntentFilter().apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
            addAction(NotificationConstants.ACTION_USB_PERMISSION)
        }
        ContextCompat.registerReceiver(
            this,
            receiver,
            filter,
            ContextCompat.RECEIVER_EXPORTED
        )
        dynamicUsbReceiver = receiver
    }

    override fun onTerminate() {
        dynamicUsbReceiver?.let { receiver ->
            runCatching { unregisterReceiver(receiver) }
        }
        dynamicUsbReceiver = null
        super.onTerminate()
    }
}
