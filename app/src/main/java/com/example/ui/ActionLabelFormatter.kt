package com.example.ui

import android.content.Context
import com.example.R
import com.example.model.DeviceControlType
import com.example.model.Sensitivity
import com.example.model.ShortcutAction
import com.example.model.SystemIntentType

object ActionLabelFormatter {
  fun formatAction(context: Context, action: ShortcutAction): String =
    when (action) {
      ShortcutAction.None -> context.getString(R.string.action_none)
      ShortcutAction.ToggleFlashlight -> context.getString(R.string.action_toggle_flashlight)
      ShortcutAction.TakeScreenshot -> context.getString(R.string.action_take_screenshot)
      ShortcutAction.LongScreenshot -> context.getString(R.string.action_long_screenshot)
      ShortcutAction.OpenQuickSettings -> context.getString(R.string.action_quick_settings)
      ShortcutAction.OpenSystemSettings -> context.getString(R.string.action_system_settings)
      is ShortcutAction.LaunchApp -> action.appLabel
      is ShortcutAction.LaunchActivity -> action.label
      is ShortcutAction.DeviceControl -> formatDeviceControl(context, action.control)
      is ShortcutAction.SystemIntent -> formatSystemIntent(context, action.intentType)
      is ShortcutAction.AppShortcut -> action.label
    }

  fun formatSensitivity(context: Context, sensitivity: Sensitivity): String =
    when (sensitivity) {
      Sensitivity.VERY_LOW -> context.getString(R.string.sensitivity_very_low)
      Sensitivity.LOW -> context.getString(R.string.sensitivity_low)
      Sensitivity.MEDIUM -> context.getString(R.string.sensitivity_medium)
      Sensitivity.HIGH -> context.getString(R.string.sensitivity_high)
      Sensitivity.VERY_HIGH -> context.getString(R.string.sensitivity_very_high)
    }

  fun formatDeviceControl(context: Context, control: DeviceControlType): String =
    when (control) {
      DeviceControlType.TOGGLE_DND -> context.getString(R.string.control_toggle_dnd)
      DeviceControlType.TOGGLE_RINGER -> context.getString(R.string.control_toggle_ringer)
      DeviceControlType.TOGGLE_AUTO_ROTATE -> context.getString(R.string.control_toggle_auto_rotate)
    }

  fun formatSystemIntent(context: Context, intentType: SystemIntentType): String =
    when (intentType) {
      SystemIntentType.CAMERA -> context.getString(R.string.intent_camera)
      SystemIntentType.DIALER -> context.getString(R.string.intent_dialer)
      SystemIntentType.ALARMS -> context.getString(R.string.intent_alarms)
      SystemIntentType.INTERNET_PANEL -> context.getString(R.string.intent_internet_panel)
      SystemIntentType.VOLUME_PANEL -> context.getString(R.string.intent_volume_panel)
      SystemIntentType.BLUETOOTH -> context.getString(R.string.intent_bluetooth)
      SystemIntentType.BATTERY -> context.getString(R.string.intent_battery)
    }
}
