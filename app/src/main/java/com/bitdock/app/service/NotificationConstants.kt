package com.bitdock.app.service

object NotificationConstants {
    const val CHANNEL_SYNC_PROGRESS = "bitdock_sync_progress"
    const val CHANNEL_USB_PROMPT = "bitdock_usb_prompt"

    const val NOTIFICATION_ID_SYNC_PROGRESS = 1001
    const val NOTIFICATION_ID_SYNC_RESULT = 1002
    const val NOTIFICATION_ID_USB_PROMPT = 1003

    const val ACTION_START_SYNC = "com.bitdock.app.action.START_SYNC"
    const val ACTION_START_CORRUPT_SCAN = "com.bitdock.app.action.START_CORRUPT_SCAN"
    const val ACTION_CANCEL_SYNC = "com.bitdock.app.action.CANCEL_SYNC"
    const val ACTION_USB_PERMISSION = "com.bitdock.app.action.USB_PERMISSION"

    const val EXTRA_MIRROR_DELETIONS = "com.bitdock.app.extra.MIRROR_DELETIONS"
    const val EXTRA_CONFLICT_DECISIONS_JSON = "com.bitdock.app.extra.CONFLICT_DECISIONS_JSON"
    const val EXTRA_OPEN_SYNC_PREVIEW = "com.bitdock.app.extra.OPEN_SYNC_PREVIEW"
    const val EXTRA_OPEN_SETTINGS = "com.bitdock.app.extra.OPEN_SETTINGS"

    const val NOTIFICATION_ID_SCAN_PROGRESS = 1004
    const val NOTIFICATION_ID_SCAN_RESULT = 1005

    const val WAKELOCK_TAG = "BitDock::SyncWakeLock"
    const val WAKELOCK_TIMEOUT_MS = 2 * 60 * 60 * 1000L
}
