package com.bitdock.app

import android.content.Intent
import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.mutableIntStateOf
import com.bitdock.app.service.NotificationConstants
import com.bitdock.app.ui.BitDockApp
import com.bitdock.app.ui.theme.BitDockTheme
import dagger.hilt.android.AndroidEntryPoint

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val openSyncPreviewNonce = mutableIntStateOf(0)
    private val openSettingsNonce = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        consumeNavigationExtras(intent)

        setContent {
            BitDockTheme(darkTheme = true) {
                BitDockApp(
                    openSyncPreviewNonce = openSyncPreviewNonce.intValue,
                    onSyncPreviewHandled = { openSyncPreviewNonce.intValue = 0 },
                    openSettingsNonce = openSettingsNonce.intValue,
                    onOpenSettingsHandled = { openSettingsNonce.intValue = 0 }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        consumeNavigationExtras(intent)
    }

    private fun consumeNavigationExtras(intent: Intent?) {
        if (intent?.getBooleanExtra(NotificationConstants.EXTRA_OPEN_SYNC_PREVIEW, false) == true) {
            openSyncPreviewNonce.intValue += 1
            intent.removeExtra(NotificationConstants.EXTRA_OPEN_SYNC_PREVIEW)
        }
        if (intent?.getBooleanExtra(NotificationConstants.EXTRA_OPEN_SETTINGS, false) == true) {
            openSettingsNonce.intValue += 1
            intent.removeExtra(NotificationConstants.EXTRA_OPEN_SETTINGS)
        }
    }
}
