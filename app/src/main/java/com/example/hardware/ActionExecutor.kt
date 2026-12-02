package com.example.hardware

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.data.AppQueryRepository
import com.example.model.DeviceControlType
import com.example.model.ShortcutAction
import com.example.service.GestureAccessibilityService

class ActionExecutor(
  private val context: Context,
  private val flashlightController: FlashlightController,
) {

  private val appContext = context.applicationContext

  fun execute(action: ShortcutAction): Boolean {
    return when (action) {
      ShortcutAction.None -> false
      ShortcutAction.ToggleFlashlight -> {
        val toggled = flashlightController.toggleTorch()
        if (toggled) vibratePulse(doublePulse = false)
        toggled
      }
      ShortcutAction.TakeScreenshot -> {
        if (GestureAccessibilityService.takeSystemScreenshot()) {
          vibratePulse(doublePulse = false)
          true
        } else {
          showToast(appContext.getString(R.string.toast_enable_accessibility))
          launchActivitySafely(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            appContext.getString(R.string.perm_accessibility),
          )
          false
        }
      }
      ShortcutAction.LongScreenshot -> {
        if (GestureAccessibilityService.triggerLongScreenshot()) {
          vibratePulse(doublePulse = false)
          true
        } else {
          showToast(appContext.getString(R.string.toast_enable_accessibility))
          launchActivitySafely(
            Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS),
            appContext.getString(R.string.perm_accessibility),
          )
          false
        }
      }
      ShortcutAction.OpenQuickSettings -> {
        vibratePulse(doublePulse = false)
        if (GestureAccessibilityService.performQuickSettings()) {
          true
        } else {
          // Fallback to Android Settings panel when Accessibility service is not enabled
          val fallback =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
              Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
            } else {
              Intent(Settings.ACTION_SETTINGS)
            }
          launchActivitySafely(fallback, appContext.getString(R.string.action_quick_settings))
        }
      }
      ShortcutAction.OpenSystemSettings -> {
        vibratePulse(doublePulse = false)
        launchActivitySafely(
          Intent(Settings.ACTION_SETTINGS),
          appContext.getString(R.string.action_system_settings),
        )
      }
      is ShortcutAction.LaunchApp -> {
        vibratePulse(doublePulse = false)
        val intent = appContext.packageManager.getLaunchIntentForPackage(action.packageName)
        if (intent != null) {
          launchActivitySafely(intent, action.appLabel)
        } else {
          false
        }
      }
      is ShortcutAction.LaunchActivity -> {
        vibratePulse(doublePulse = false)
        val intent =
          Intent().apply {
            component = ComponentName(action.packageName, action.className)
          }
        launchActivitySafely(intent, action.label)
      }
      is ShortcutAction.DeviceControl -> {
        val ok = executeDeviceControl(action.control)
        if (ok) vibratePulse(doublePulse = false)
        ok
      }
      is ShortcutAction.SystemIntent -> {
        vibratePulse(doublePulse = false)
        val intent = AppQueryRepository.buildSystemIntent(action.intentType)
        launchActivitySafely(intent, action.intentType.name)
      }
      is ShortcutAction.AppShortcut -> {
        vibratePulse(doublePulse = false)
        val intent =
          try {
            Intent.parseUri(action.intentUri, Intent.URI_INTENT_SCHEME)
          } catch (_: Exception) {
            null
          }
        if (intent != null) {
          launchActivitySafely(intent, action.label)
        } else {
          false
        }
      }
    }
  }

  private fun executeDeviceControl(control: DeviceControlType): Boolean {
    return when (control) {
      DeviceControlType.TOGGLE_DND -> {
        val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
          ?: return false
        if (!nm.isNotificationPolicyAccessGranted) {
          launchActivitySafely(
            Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
            appContext.getString(R.string.control_toggle_dnd),
          )
          return false
        }
        val nextFilter =
          if (nm.currentInterruptionFilter == NotificationManager.INTERRUPTION_FILTER_ALL) {
            NotificationManager.INTERRUPTION_FILTER_PRIORITY
          } else {
            NotificationManager.INTERRUPTION_FILTER_ALL
          }
        nm.setInterruptionFilter(nextFilter)
        true
      }
      DeviceControlType.TOGGLE_RINGER -> {
        val audio = appContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
          ?: return false
        return try {
          val nextMode =
            if (audio.ringerMode == AudioManager.RINGER_MODE_NORMAL) {
              AudioManager.RINGER_MODE_VIBRATE
            } else {
              AudioManager.RINGER_MODE_NORMAL
            }
          audio.ringerMode = nextMode
          true
        } catch (_: SecurityException) {
          false
        }
      }
      DeviceControlType.TOGGLE_AUTO_ROTATE -> {
        if (!Settings.System.canWrite(appContext)) {
          val intent =
            Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
              data = Uri.parse("package:${appContext.packageName}")
            }
          launchActivitySafely(intent, appContext.getString(R.string.control_toggle_auto_rotate))
          return false
        }
        val current =
          Settings.System.getInt(
            appContext.contentResolver,
            Settings.System.ACCELEROMETER_ROTATION,
            0,
          )
        Settings.System.putInt(
          appContext.contentResolver,
          Settings.System.ACCELEROMETER_ROTATION,
          if (current == 1) 0 else 1,
        )
        true
      }
    }
  }

  private fun launchActivitySafely(rawIntent: Intent, label: String): Boolean {
    val intent =
      Intent(rawIntent).apply {
        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }

    // Prefer AccessibilityService context when active (exempt from background activity launch limits)
    if (GestureAccessibilityService.launchActivity(intent)) {
      return true
    }

    return try {
      appContext.startActivity(intent)
      true
    } catch (_: Exception) {
      postQuickLaunchNotification(intent, label)
      false
    }
  }

  private fun postQuickLaunchNotification(intent: Intent, label: String) {
    val nm = appContext.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
      ?: return
    val channel =
      NotificationChannel(
        LAUNCH_CHANNEL_ID,
        appContext.getString(R.string.notification_action_channel_launch),
        NotificationManager.IMPORTANCE_HIGH,
      )
    nm.createNotificationChannel(channel)

    val pendingIntent =
      PendingIntent.getActivity(
        appContext,
        label.hashCode(),
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(appContext, LAUNCH_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_flashlight_on)
        .setContentTitle(appContext.getString(R.string.app_name))
        .setContentText(appContext.getString(R.string.notification_tap_to_open, label))
        .setAutoCancel(true)
        .setPriority(NotificationCompat.PRIORITY_HIGH)
        .setContentIntent(pendingIntent)
        .build()

    try {
      nm.notify(LAUNCH_NOTIFICATION_ID, notification)
    } catch (_: SecurityException) {
      // POST_NOTIFICATIONS not granted
    }
  }

  fun vibratePulse(doublePulse: Boolean = false) {
    val vibrator =
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val manager = appContext.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        manager?.defaultVibrator
      } else {
        @Suppress("DEPRECATION")
        appContext.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
      } ?: return

    if (!vibrator.hasVibrator()) return

    try {
      val effect =
        if (doublePulse) {
          VibrationEffect.createWaveform(longArrayOf(0L, 35L, 55L, 35L), -1)
        } else {
          VibrationEffect.createOneShot(40L, VibrationEffect.DEFAULT_AMPLITUDE)
        }
      vibrator.vibrate(effect)
    } catch (_: Exception) {
      // Ignore vibrator errors on restricted devices
    }
  }

  private fun showToast(message: String) {
    android.os.Handler(android.os.Looper.getMainLooper()).post {
      try {
        android.widget.Toast.makeText(appContext, message, android.widget.Toast.LENGTH_SHORT).show()
      } catch (_: Exception) {
        // Ignore toast errors in restricted background contexts
      }
    }
  }

  companion object {
    private const val LAUNCH_CHANNEL_ID = "gesture_torch_launch"
    private const val LAUNCH_NOTIFICATION_ID = 2002
  }
}
