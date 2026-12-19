package com.bitdock.app.domain.model

data class PairedDap(
    val vendorId: Int,
    val productId: Int,
    val deviceName: String,
    val productName: String? = null,
    val manufacturerName: String? = null,
    val pairedAtEpochMs: Long
) {
    val displayLabel: String
        get() = listOfNotNull(
            manufacturerName?.takeIf { it.isNotBlank() },
            productName?.takeIf { it.isNotBlank() }
        ).joinToString(" ").ifBlank { deviceName }

    val formattedVidPid: String
        get() = formatUsbId(vendorId, productId)

    fun matches(otherVendorId: Int, otherProductId: Int): Boolean {
        return vendorId == otherVendorId && productId == otherProductId
    }

    companion object {
        fun formatUsbId(vendorId: Int, productId: Int): String {
            return String.format(
                java.util.Locale.ROOT,
                "%04X:%04X",
                vendorId and 0xFFFF,
                productId and 0xFFFF
            )
        }
    }
}

data class ConnectedUsbDevice(
    val deviceId: Int,
    val deviceName: String,
    val vendorId: Int,
    val productId: Int,
    val productName: String?,
    val manufacturerName: String?,
    val isMassStorage: Boolean,
    val hasPermission: Boolean
) {
    val displayLabel: String
        get() = listOfNotNull(
            manufacturerName?.takeIf { it.isNotBlank() },
            productName?.takeIf { it.isNotBlank() }
        ).joinToString(" ").ifBlank { deviceName }

    val formattedVidPid: String
        get() = PairedDap.formatUsbId(vendorId, productId)
}
