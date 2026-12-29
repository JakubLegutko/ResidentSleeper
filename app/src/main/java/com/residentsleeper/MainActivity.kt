package com.residentsleeper

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import android.content.Intent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.residentsleeper.data.sync.FirestoreSyncManager
import com.residentsleeper.ui.components.AppUpdateDialog
import com.residentsleeper.ui.dashboard.DashboardScreen
import com.residentsleeper.update.AppUpdateInfo
import com.residentsleeper.update.AppUpdateManager
import com.residentsleeper.update.UpdateCheckResult
import com.residentsleeper.ui.dashboard.DashboardViewModel
import com.residentsleeper.ui.notifications.NotificationCenterScreen
import com.residentsleeper.ui.notifications.NotificationCenterViewModel
import com.residentsleeper.ui.review.ReviewScreen
import com.residentsleeper.ui.review.ReviewViewModel
import com.residentsleeper.ui.settings.SettingsScreen
import com.residentsleeper.ui.settings.SettingsViewModel
import com.residentsleeper.ui.theme.ResidentSleeperTheme

class MainActivity : AppCompatActivity() {

    private val requestNotificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
            // Permission result handled
        }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onStart() {
        super.onStart()
        FirestoreSyncManager.getInstance(this).startForegroundSync()
    }

    override fun onStop() {
        super.onStop()
        FirestoreSyncManager.getInstance(this).stopForegroundSync()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        checkAndRequestNotificationPermission()

        setContent {
            ResidentSleeperTheme {
                val navController = rememberNavController()
                var availableUpdate by remember { mutableStateOf<AppUpdateInfo?>(null) }

                LaunchedEffect(Unit) {
                    when (val result = AppUpdateManager.checkForUpdate(this@MainActivity, force = false)) {
                        is UpdateCheckResult.UpdateAvailable -> availableUpdate = result.info
                        else -> Unit
                    }
                }

                LaunchedEffect(intent) {
                    if (intent?.getStringExtra("navigate_to") == "notifications") {
                        navController.navigate("notifications")
                    }
                }

                val updateInfo = availableUpdate
                if (updateInfo != null) {
                    AppUpdateDialog(
                        updateInfo = updateInfo,
                        onDismiss = { availableUpdate = null },
                        onSkipVersion = {
                            AppUpdateManager.skipVersion(this@MainActivity, updateInfo.versionTag)
                            availableUpdate = null
                        }
                    )
                }

                NavHost(
                    navController = navController,
                    startDestination = "dashboard"
                ) {
                    composable("dashboard") {
                        val dashboardViewModel: DashboardViewModel = viewModel()
                        DashboardScreen(
                            viewModel = dashboardViewModel,
                            onNavigateToReviews = { navController.navigate("reviews") },
                            onNavigateToSettings = { navController.navigate("settings") },
                            onNavigateToNotifications = { navController.navigate("notifications") }
                        )
                    }
                    composable("reviews") {
                        val reviewViewModel: ReviewViewModel = viewModel()
                        ReviewScreen(
                            viewModel = reviewViewModel,
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }
                    composable("settings") {
                        val settingsViewModel: SettingsViewModel = viewModel()
                        SettingsScreen(
                            viewModel = settingsViewModel,
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }
                    composable("notifications") {
                        val notificationCenterViewModel: NotificationCenterViewModel = viewModel()
                        NotificationCenterScreen(
                            viewModel = notificationCenterViewModel,
                            onNavigateBack = { navController.popBackStack() }
                        )
                    }
                }
            }
        }
    }

    private fun checkAndRequestNotificationPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(
                    this,
                    Manifest.permission.POST_NOTIFICATIONS
                ) != PackageManager.PERMISSION_GRANTED
            ) {
                requestNotificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }
}
