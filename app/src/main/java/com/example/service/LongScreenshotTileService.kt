package com.example.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService

/**
 * Quick Settings Tile giving one-tap access to Long Screenshot directly from Android's
 * Quick Settings shade anywhere in the phone.
 */
class LongScreenshotTileService : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    try {
      qsTile?.apply {
        state = Tile.STATE_INACTIVE
        updateTile()
      }
    } catch (_: Exception) {
      // Ignore tile update errors on OEM launchers
    }
  }

  override fun onClick() {
    super.onClick()
    try {
      if (!GestureAccessibilityService.isConnected()) {
        val settingsIntent =
          Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        launchAndCollapse(settingsIntent, requestCode = 0)
        return
      }

      // Allow 750ms for the Quick Settings shade animation to fully collapse before capturing frame 1
      val trampoline =
        Intent(this, ShortcutTrampolineActivity::class.java).apply {
          action = ShortcutTrampolineActivity.ACTION_LONG_SCREENSHOT
          putExtra(ShortcutTrampolineActivity.EXTRA_DELAY_MS, 750L)
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      launchAndCollapse(trampoline, requestCode = 1)
    } catch (_: Exception) {
      // Never crash Quick Settings TileService
    }
  }

  private fun launchAndCollapse(intent: Intent, requestCode: Int) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val pending =
        PendingIntent.getActivity(
          this,
          requestCode,
          intent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      startActivityAndCollapse(pending)
    } else {
      @Suppress("DEPRECATION")
      startActivityAndCollapse(intent)
    }
  }
}
