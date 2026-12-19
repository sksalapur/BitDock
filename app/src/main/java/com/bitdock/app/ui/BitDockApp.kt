package com.bitdock.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.bitdock.app.ui.navigation.BitDockDestination
import com.bitdock.app.ui.screens.home.HomeScreen
import com.bitdock.app.ui.screens.logs.LogsScreen
import com.bitdock.app.ui.screens.renamer.RenamerScreen
import com.bitdock.app.ui.screens.settings.SettingsScreen

@Composable
fun BitDockApp(
    openSyncPreviewNonce: Int,
    onSyncPreviewHandled: () -> Unit,
    openSettingsNonce: Int = 0,
    onOpenSettingsHandled: () -> Unit = {}
) {
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { }

    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    LaunchedEffect(openSyncPreviewNonce) {
        if (openSyncPreviewNonce > 0) {
            navController.navigate(BitDockDestination.HOME.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    LaunchedEffect(openSettingsNonce) {
        if (openSettingsNonce > 0) {
            navController.navigate(BitDockDestination.SETTINGS.route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
            onOpenSettingsHandled()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                BitDockDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = currentRoute == destination.route,
                        onClick = {
                            navController.navigate(destination.route) {
                                popUpTo(navController.graph.findStartDestination().id) {
                                    saveState = true
                                }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        icon = {
                            Icon(
                                imageVector = destination.icon,
                                contentDescription = destination.label
                            )
                        },
                        label = { Text(destination.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BitDockDestination.HOME.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(BitDockDestination.HOME.route) {
                HomeScreen(
                    openSyncPreviewNonce = openSyncPreviewNonce,
                    onSyncPreviewHandled = onSyncPreviewHandled,
                    onNavigateToSettings = {
                        navController.navigate(BitDockDestination.SETTINGS.route) {
                            popUpTo(navController.graph.findStartDestination().id) {
                                saveState = true
                            }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }
                )
            }
            composable(BitDockDestination.RENAMER.route) {
                RenamerScreen()
            }
            composable(BitDockDestination.LOGS.route) {
                LogsScreen()
            }
            composable(BitDockDestination.SETTINGS.route) {
                SettingsScreen()
            }
        }
    }
}
