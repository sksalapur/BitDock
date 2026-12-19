package com.bitdock.app.data.usb

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import com.bitdock.app.domain.model.ConnectedUsbDevice
import com.bitdock.app.domain.repository.UsbDeviceRepository
import com.bitdock.app.service.NotificationConstants
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

@Singleton
class AndroidUsbDeviceRepository @Inject constructor(
    @ApplicationContext private val context: Context
) : UsbDeviceRepository {

    private val usbManager: UsbManager? =
        context.getSystemService(Context.USB_SERVICE) as? UsbManager

    private val _connectedDevices = MutableStateFlow<List<ConnectedUsbDevice>>(emptyList())
    override val connectedDevices: StateFlow<List<ConnectedUsbDevice>> =
        _connectedDevices.asStateFlow()

    init {
        refreshDevices()
    }

    override fun refreshDevices(): List<ConnectedUsbDevice> {
        val manager = usbManager ?: run {
            _connectedDevices.value = emptyList()
            return emptyList()
        }
        val mapped = manager.deviceList.values
            .map { device -> device.toDomain(manager.hasPermission(device)) }
            .sortedWith(
                compareByDescending<ConnectedUsbDevice> { it.isMassStorage }
                    .thenBy { it.displayLabel.lowercase() }
            )
        _connectedDevices.value = mapped
        return mapped
    }

    override fun requestPermission(device: ConnectedUsbDevice) {
        val manager = usbManager ?: return
        val usbDevice = manager.deviceList.values.firstOrNull {
            it.deviceId == device.deviceId ||
                (it.vendorId == device.vendorId && it.productId == device.productId)
        } ?: return

        val intent = Intent(NotificationConstants.ACTION_USB_PERMISSION).apply {
            setPackage(context.packageName)
        }
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
        val pendingIntent = PendingIntent.getBroadcast(
            context,
            usbDevice.deviceId,
            intent,
            flags
        )
        manager.requestPermission(usbDevice, pendingIntent)
    }

    override fun hasPermission(vendorId: Int, productId: Int): Boolean {
        val manager = usbManager ?: return false
        val usbDevice = manager.deviceList.values.firstOrNull {
            it.vendorId == vendorId && it.productId == productId
        } ?: return false
        return manager.hasPermission(usbDevice)
    }

    companion object {
        fun isMassStorageDevice(device: UsbDevice): Boolean {
            if (device.deviceClass == UsbConstants.USB_CLASS_MASS_STORAGE) {
                return true
            }
            for (index in 0 until device.interfaceCount) {
                if (device.getInterface(index).interfaceClass == UsbConstants.USB_CLASS_MASS_STORAGE) {
                    return true
                }
            }
            return false
        }

        fun UsbDevice.toDomain(hasPermission: Boolean): ConnectedUsbDevice {
            return ConnectedUsbDevice(
                deviceId = deviceId,
                deviceName = deviceName,
                vendorId = vendorId,
                productId = productId,
                productName = runCatching { productName }.getOrNull(),
                manufacturerName = runCatching { manufacturerName }.getOrNull(),
                isMassStorage = isMassStorageDevice(this),
                hasPermission = hasPermission
            )
        }
    }
}
