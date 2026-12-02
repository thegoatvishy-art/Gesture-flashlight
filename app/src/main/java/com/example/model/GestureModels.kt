package com.example.model

enum class Sensitivity(val key: String, val stepIndex: Int) {
  VERY_LOW("very_low", 0),
  LOW("low", 1),
  MEDIUM("medium", 2),
  HIGH("high", 3),
  VERY_HIGH("very_high", 4);

  companion object {
    fun fromKey(key: String?): Sensitivity =
      entries.firstOrNull { it.key == key } ?: MEDIUM

    fun fromStepIndex(index: Int): Sensitivity =
      entries.getOrElse(index.coerceIn(0, entries.lastIndex)) { MEDIUM }
  }
}

enum class GestureSlot(val routeArg: String) {
  DOUBLE_TAP("double_tap"),
  TRIPLE_TAP("triple_tap");

  companion object {
    fun fromRouteArg(arg: String?): GestureSlot =
      entries.firstOrNull { it.routeArg == arg } ?: DOUBLE_TAP
  }
}

enum class DeviceControlType(val key: String) {
  TOGGLE_DND("toggle_dnd"),
  TOGGLE_RINGER("toggle_ringer"),
  TOGGLE_AUTO_ROTATE("toggle_auto_rotate");

  companion object {
    fun fromKey(key: String?): DeviceControlType? =
      entries.firstOrNull { it.key == key }
  }
}

enum class SystemIntentType(val key: String) {
  CAMERA("camera"),
  DIALER("dialer"),
  ALARMS("alarms"),
  INTERNET_PANEL("internet_panel"),
  VOLUME_PANEL("volume_panel"),
  BLUETOOTH("bluetooth"),
  BATTERY("battery");

  companion object {
    fun fromKey(key: String?): SystemIntentType? =
      entries.firstOrNull { it.key == key }
  }
}

sealed class ShortcutAction {
  data object None : ShortcutAction()
  data object ToggleFlashlight : ShortcutAction()
  data object TakeScreenshot : ShortcutAction()
  data object LongScreenshot : ShortcutAction()
  data object OpenQuickSettings : ShortcutAction()
  data object OpenSystemSettings : ShortcutAction()
  data class LaunchApp(val packageName: String, val appLabel: String) : ShortcutAction()
  data class LaunchActivity(
    val packageName: String,
    val className: String,
    val label: String,
  ) : ShortcutAction()

  data class DeviceControl(val control: DeviceControlType) : ShortcutAction()
  data class SystemIntent(val intentType: SystemIntentType) : ShortcutAction()
  data class AppShortcut(val intentUri: String, val label: String) : ShortcutAction()

  fun serialize(): String =
    when (this) {
      None -> "none"
      ToggleFlashlight -> "toggle_flashlight"
      TakeScreenshot -> "take_screenshot"
      LongScreenshot -> "long_screenshot"
      OpenQuickSettings -> "quick_settings"
      OpenSystemSettings -> "system_settings"
      is LaunchApp -> "app|$packageName|${escape(appLabel)}"
      is LaunchActivity -> "activity|$packageName|$className|${escape(label)}"
      is DeviceControl -> "control|${control.key}"
      is SystemIntent -> "intent|${intentType.key}"
      is AppShortcut -> "shortcut|${escape(label)}|${escape(intentUri)}"
    }

  companion object {
    private fun escape(value: String): String =
      value.replace("%", "%25").replace("|", "%7C")

    private fun unescape(value: String): String =
      value.replace("%7C", "|").replace("%25", "%")

    fun deserialize(raw: String?): ShortcutAction {
      if (raw.isNullOrBlank()) return None
      val parts = raw.split("|")
      return when (parts.firstOrNull()) {
        "toggle_flashlight" -> ToggleFlashlight
        "take_screenshot" -> TakeScreenshot
        "long_screenshot" -> LongScreenshot
        "quick_settings" -> OpenQuickSettings
        "system_settings" -> OpenSystemSettings
        "app" -> {
          val pkg = parts.getOrNull(1).orEmpty()
          val label = unescape(parts.getOrNull(2).orEmpty())
          if (pkg.isNotEmpty()) LaunchApp(pkg, label.ifEmpty { pkg }) else None
        }
        "activity" -> {
          val pkg = parts.getOrNull(1).orEmpty()
          val cls = parts.getOrNull(2).orEmpty()
          val label = unescape(parts.getOrNull(3).orEmpty())
          if (pkg.isNotEmpty() && cls.isNotEmpty()) {
            LaunchActivity(pkg, cls, label.ifEmpty { cls.substringAfterLast('.') })
          } else {
            None
          }
        }
        "control" -> {
          val type = DeviceControlType.fromKey(parts.getOrNull(1))
          if (type != null) DeviceControl(type) else None
        }
        "intent" -> {
          val type = SystemIntentType.fromKey(parts.getOrNull(1))
          if (type != null) SystemIntent(type) else None
        }
        "shortcut" -> {
          val label = unescape(parts.getOrNull(1).orEmpty())
          val uri = unescape(parts.getOrNull(2).orEmpty())
          if (uri.isNotEmpty()) AppShortcut(uri, label.ifEmpty { "Shortcut" }) else None
        }
        else -> None
      }
    }
  }
}

data class GesturePreferences(
  val gesturesEnabled: Boolean = false,
  val sensitivity: Sensitivity = Sensitivity.MEDIUM,
  val doubleTapAction: ShortcutAction = ShortcutAction.TakeScreenshot,
  val tripleTapAction: ShortcutAction = ShortcutAction.None,
)

data class InstalledAppInfo(
  val packageName: String,
  val label: String,
)

data class ExportedActivityInfo(
  val packageName: String,
  val className: String,
  val label: String,
)

data class ShortcutProviderInfo(
  val packageName: String,
  val className: String,
  val label: String,
)

data class BuiltinShortcutOption(
  val id: String,
  val label: String,
  val intentUri: String,
)

data class HardwareCapabilities(
  val hasFlash: Boolean = true,
  val hasAccelerometer: Boolean = true,
  val hasGyroscope: Boolean = true,
)

data class PermissionStatus(
  val notificationsGranted: Boolean = true,
  val notificationsRequired: Boolean = false,
  val accessibilityEnabled: Boolean = false,
  val dndAccessGranted: Boolean = false,
  val writeSettingsGranted: Boolean = false,
  val batteryUnrestricted: Boolean = false,
)
