package com.bitdock.app.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.ui.graphics.vector.ImageVector

enum class BitDockDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    HOME(
        route = "home",
        label = "Dashboard",
        icon = Icons.Rounded.Dashboard
    ),
    RENAMER(
        route = "renamer",
        label = "Renamer",
        icon = Icons.Rounded.DriveFileRenameOutline
    ),
    LOGS(
        route = "logs",
        label = "Logs",
        icon = Icons.Rounded.History
    ),
    SETTINGS(
        route = "settings",
        label = "Settings",
        icon = Icons.Rounded.Settings
    )
}
