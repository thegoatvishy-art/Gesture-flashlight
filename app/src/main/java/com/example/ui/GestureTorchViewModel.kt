package com.example.ui

import android.Manifest
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.AppQueryRepository
import com.example.data.GesturePreferencesRepository
import com.example.hardware.FlashlightController
import com.example.hardware.TorchState
import com.example.model.BuiltinShortcutOption
import com.example.model.ExportedActivityInfo
import com.example.model.GesturePreferences
import com.example.model.GestureSlot
import com.example.model.HardwareCapabilities
import com.example.model.InstalledAppInfo
import com.example.model.PermissionStatus
import com.example.model.Sensitivity
import com.example.model.ShortcutAction
import com.example.model.ShortcutProviderInfo
import com.example.model.SystemIntentType
import com.example.service.GestureAccessibilityService
import com.example.service.GestureDetectionService
import com.example.service.GestureServiceState
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class GestureTorchUiState(
  val preferences: GesturePreferences = GesturePreferences(),
  val torchState: TorchState = TorchState(),
  val isServiceRunning: Boolean = false,
  val hardware: HardwareCapabilities = HardwareCapabilities(),
  val permissions: PermissionStatus = PermissionStatus(),
)

data class PickerUiState(
  val isLoadingApps: Boolean = false,
  val installedApps: List<InstalledAppInfo> = emptyList(),
  val isLoadingActivities: Boolean = false,
  val exportedActivities: List<ExportedActivityInfo> = emptyList(),
  val availableSystemIntents: List<SystemIntentType> = emptyList(),
  val shortcutProviders: List<ShortcutProviderInfo> = emptyList(),
  val builtinShortcuts: List<BuiltinShortcutOption> = emptyList(),
)

class GestureTorchViewModel(application: Application) : AndroidViewModel(application) {

  private val appContext: Context = application.applicationContext
  private val preferencesRepository = GesturePreferencesRepository(appContext)
  val appQueryRepository = AppQueryRepository(appContext)
  private val flashlightController = FlashlightController.getInstance(appContext)

  private val hardwareCapabilities = detectHardwareCapabilities()
  private val _permissions = MutableStateFlow(readPermissionStatus())
  private val _pickerState = MutableStateFlow(PickerUiState())
  val pickerState: StateFlow<PickerUiState> = _pickerState.asStateFlow()

  val uiState: StateFlow<GestureTorchUiState> =
    combine(
      preferencesRepository.preferencesFlow,
      flashlightController.torchState,
      GestureServiceState.isServiceRunning,
      GestureServiceState.isAccessibilityRunning,
      _permissions,
    ) { prefs, torch, serviceRunning, accessibilityRunning, perms ->
      GestureTorchUiState(
        preferences = prefs,
        torchState = torch,
        isServiceRunning = serviceRunning,
        hardware = hardwareCapabilities.copy(hasFlash = torch.hasFlashHardware),
        permissions = perms.copy(accessibilityEnabled = accessibilityRunning || perms.accessibilityEnabled),
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue =
        GestureTorchUiState(
          torchState = flashlightController.torchState.value,
          isServiceRunning = GestureServiceState.isServiceRunning.value,
          hardware = hardwareCapabilities,
          permissions = _permissions.value,
        ),
    )

  init {
    // Ensure background service stays synchronized with saved toggle on app launch
    viewModelScope.launch {
      val prefs = preferencesRepository.getCurrentPreferences()
      if (prefs.gesturesEnabled && hardwareCapabilities.hasAccelerometer && !GestureServiceState.isServiceRunning.value) {
        GestureDetectionService.start(appContext)
      }
    }
  }

  fun refreshPermissions() {
    _permissions.value = readPermissionStatus()
  }

  fun setGesturesEnabled(enabled: Boolean) {
    viewModelScope.launch {
      preferencesRepository.setGesturesEnabled(enabled)
      if (enabled) {
        if (hardwareCapabilities.hasAccelerometer) {
          GestureDetectionService.start(appContext)
        }
      } else {
        GestureDetectionService.stop(appContext)
      }
    }
  }

  fun setSensitivity(sensitivity: Sensitivity) {
    viewModelScope.launch {
      preferencesRepository.setSensitivity(sensitivity)
    }
  }

  fun setShortcutAction(slot: GestureSlot, action: ShortcutAction) {
    viewModelScope.launch {
      preferencesRepository.setShortcutAction(slot, action)
    }
  }

  fun toggleFlashlightDirect() {
    flashlightController.toggleTorch()
  }

  fun loadPickerMetadata() {
    val current = _pickerState.value
    if (current.installedApps.isNotEmpty() || current.isLoadingApps) return
    viewModelScope.launch {
      _pickerState.value = _pickerState.value.copy(isLoadingApps = true)
      val apps = appQueryRepository.loadLaunchableApps()
      val intents = appQueryRepository.loadAvailableSystemIntents()
      val providers = appQueryRepository.loadShortcutProviders()
      val builtins = appQueryRepository.loadBuiltinShortcuts()
      _pickerState.value =
        _pickerState.value.copy(
          isLoadingApps = false,
          installedApps = apps,
          availableSystemIntents = intents,
          shortcutProviders = providers,
          builtinShortcuts = builtins,
        )
    }
  }

  fun loadActivitiesForApp(packageName: String) {
    viewModelScope.launch {
      _pickerState.value = _pickerState.value.copy(isLoadingActivities = true, exportedActivities = emptyList())
      val activities = appQueryRepository.loadExportedActivities(packageName)
      _pickerState.value =
        _pickerState.value.copy(
          isLoadingActivities = false,
          exportedActivities = activities,
        )
    }
  }

  private fun detectHardwareCapabilities(): HardwareCapabilities {
    val sm = appContext.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    val hasAccel =
      sm?.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION) != null ||
        sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER) != null
    val hasGyro = sm?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
    val hasFlash = flashlightController.torchState.value.hasFlashHardware
    return HardwareCapabilities(
      hasFlash = hasFlash,
      hasAccelerometer = hasAccel,
      hasGyroscope = hasGyro,
    )
  }

  private fun readPermissionStatus(): PermissionStatus {
    val notificationsRequired = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val notificationsGranted =
      if (notificationsRequired) {
        ContextCompat.checkSelfPermission(
          appContext,
          Manifest.permission.POST_NOTIFICATIONS,
        ) == PackageManager.PERMISSION_GRANTED
      } else {
        true
      }

    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    val dndGranted = nm?.isNotificationPolicyAccessGranted == true
    val writeSettingsGranted = Settings.System.canWrite(appContext)
    val pm = appContext.getSystemService(Context.POWER_SERVICE) as? PowerManager
    val batteryUnrestricted = pm?.isIgnoringBatteryOptimizations(appContext.packageName) == true
    val accessibilityEnabled = isAccessibilityServiceEnabled()

    return PermissionStatus(
      notificationsGranted = notificationsGranted,
      notificationsRequired = notificationsRequired,
      accessibilityEnabled = accessibilityEnabled,
      dndAccessGranted = dndGranted,
      writeSettingsGranted = writeSettingsGranted,
      batteryUnrestricted = batteryUnrestricted,
    )
  }

  private fun isAccessibilityServiceEnabled(): Boolean {
    if (GestureAccessibilityService.isConnected()) return true
    return try {
      val enabledServices =
        Settings.Secure.getString(
          appContext.contentResolver,
          Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES,
        ) ?: return false
      val expectedId = "${appContext.packageName}/${GestureAccessibilityService::class.java.name}"
      val shortId = "${appContext.packageName}/.service.GestureAccessibilityService"
      enabledServices.split(':').any { it.equals(expectedId, ignoreCase = true) || it.equals(shortId, ignoreCase = true) }
    } catch (_: Exception) {
      false
    }
  }
}
