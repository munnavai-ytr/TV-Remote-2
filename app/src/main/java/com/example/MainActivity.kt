package com.example

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.rememberNavController
import com.example.nexremote.bluetoothhid.BluetoothHidManager
import com.example.nexremote.data.repository.AutoReconnectCoordinator
import com.example.nexremote.domain.model.AppSettings
import com.example.nexremote.domain.repository.SettingsRepository
import com.example.nexremote.presentation.guide.GuideController
import com.example.nexremote.presentation.guide.GuideOverlay
import com.example.nexremote.presentation.guide.LocalGuideController
import com.example.nexremote.presentation.navigation.NexRemoteRootScaffold
import com.example.nexremote.presentation.theme.NexRemoteTheme
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class MainActivity : ComponentActivity(), com.example.nexremote.bluetoothhid.HardwareVolumeKeyHost {
  @Inject lateinit var settingsRepository: SettingsRepository
  @Inject lateinit var autoReconnectCoordinator: AutoReconnectCoordinator
  @Inject lateinit var bluetoothHidManager: BluetoothHidManager
  @Inject lateinit var guideController: GuideController

  private var volumeKeyInterceptor: ((android.view.KeyEvent) -> Boolean)? = null

  override fun setVolumeKeyInterceptor(handler: ((android.view.KeyEvent) -> Boolean)?) {
    volumeKeyInterceptor = handler
  }

  override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
    if (volumeKeyInterceptor?.invoke(event) == true) {
      return true
    }
    return super.dispatchKeyEvent(event)
  }

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    autoReconnectCoordinator.start()
    ensureBluetoothHidSession()
    enableEdgeToEdge(
      statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
      navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
    )
    setContent {
      val settings by
        settingsRepository.settings.collectAsStateWithLifecycle(initialValue = AppSettings())

      val notificationPermissionLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { _ ->
          // Connection remains functional even if notification permission is denied.
        }

      LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
          ContextCompat.checkSelfPermission(
            this@MainActivity,
            Manifest.permission.POST_NOTIFICATIONS,
          ) != PackageManager.PERMISSION_GRANTED
        ) {
          notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
      }

      LaunchedEffect(settings.keepScreenAwake) {
        if (settings.keepScreenAwake) {
          window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
          window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
      }

      val navController = rememberNavController()
      CompositionLocalProvider(LocalGuideController provides guideController) {
        NexRemoteTheme {
          Box(modifier = Modifier.fillMaxSize()) {
            NexRemoteRootScaffold(navController = navController)
            GuideOverlay(
              controller = guideController,
              navController = navController,
            )
          }
        }
      }
    }
  }

  override fun onResume() {
    super.onResume()
    ensureBluetoothHidSession()
  }

  override fun onStop() {
    super.onStop()
    bluetoothHidManager.releaseAllInputs()
  }

  private fun ensureBluetoothHidSession() {
    bluetoothHidManager.refreshEnvironmentState()
    if (bluetoothHidManager.hasRequiredRuntimePermissions()) {
      bluetoothHidManager.startSession()
    }
  }
}
