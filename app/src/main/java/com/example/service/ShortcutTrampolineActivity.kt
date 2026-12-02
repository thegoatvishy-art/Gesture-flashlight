package com.example.service

import android.app.Activity
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import com.example.hardware.ActionExecutor
import com.example.hardware.FlashlightController
import com.example.model.ShortcutAction

/**
 * Translucent, no-history trampoline invoked by Android launcher shortcuts and Quick Settings tile.
 * Finishes immediately so the underlying app is unobstructed before screenshot/scroll capture.
 */
class ShortcutTrampolineActivity : Activity() {

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)

    val action =
      when (intent?.action) {
        ACTION_LONG_SCREENSHOT -> ShortcutAction.LongScreenshot
        ACTION_SCREENSHOT -> ShortcutAction.TakeScreenshot
        ACTION_TOGGLE_TORCH -> ShortcutAction.ToggleFlashlight
        else -> null
      }

    val customDelayMs = intent?.getLongExtra(EXTRA_DELAY_MS, -1L) ?: -1L

    finish()
    @Suppress("DEPRECATION")
    overridePendingTransition(0, 0)

    if (action == null) return

    val appContext = applicationContext
    val delayMs =
      when {
        customDelayMs >= 0L -> customDelayMs
        action == ShortcutAction.TakeScreenshot || action == ShortcutAction.LongScreenshot -> 450L
        else -> 0L
      }

    Handler(Looper.getMainLooper()).postDelayed(
      {
        try {
          val executor = ActionExecutor(appContext, FlashlightController.getInstance(appContext))
          executor.execute(action)
        } catch (_: Exception) {
          // Never crash background shortcut trampoline
        }
      },
      delayMs,
    )
  }

  companion object {
    const val ACTION_LONG_SCREENSHOT = "com.example.action.SHORTCUT_LONG_SCREENSHOT"
    const val ACTION_SCREENSHOT = "com.example.action.SHORTCUT_SCREENSHOT"
    const val ACTION_TOGGLE_TORCH = "com.example.action.SHORTCUT_TOGGLE_TORCH"
    const val EXTRA_DELAY_MS = "com.example.extra.DELAY_MS"
  }
}
