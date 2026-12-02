package com.example.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Path
import android.os.Build
import android.view.Display
import android.view.accessibility.AccessibilityEvent
import androidx.annotation.RequiresApi
import com.example.hardware.ActionExecutor
import com.example.hardware.FlashlightController
import com.example.hardware.LongScreenshotCapturer
import java.lang.ref.WeakReference
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

/**
 * Minimal, privacy-preserving AccessibilityService (canRetrieveWindowContent=false) used solely
 * when triggered by user-configured gestures or shortcuts to take screenshots, capture scrolling
 * long screenshots, expand Quick Settings, or launch shortcuts reliably.
 */
class GestureAccessibilityService : AccessibilityService() {

  private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main + exceptionHandler)

  override fun onServiceConnected() {
    super.onServiceConnected()
    instanceRef = WeakReference(this)
    GestureServiceState.setAccessibilityRunning(true)
  }

  override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    // Intentionally empty: this service never reads screen text or inspects window content.
  }

  override fun onInterrupt() {
    // No ongoing accessibility feedback to interrupt.
  }

  override fun onUnbind(intent: Intent?): Boolean {
    instanceRef = null
    GestureServiceState.setAccessibilityRunning(false)
    return super.onUnbind(intent)
  }

  override fun onDestroy() {
    instanceRef = null
    GestureServiceState.setAccessibilityRunning(false)
    serviceScope.cancel()
    super.onDestroy()
  }

  @RequiresApi(Build.VERSION_CODES.R)
  suspend fun captureScreenBitmapWithRetry(): Bitmap? {
    val first = captureScreenBitmapOnce()
    if (first.bitmap != null) return first.bitmap
    // Error code 3 == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT: wait and retry once
    if (first.errorCode == ERROR_TAKE_SCREENSHOT_INTERVAL_TIME_SHORT) {
      delay(1_200L)
      return captureScreenBitmapOnce().bitmap
    }
    return null
  }

  private data class CaptureAttempt(val bitmap: Bitmap?, val errorCode: Int)

  @RequiresApi(Build.VERSION_CODES.R)
  private suspend fun captureScreenBitmapOnce(): CaptureAttempt =
    suspendCancellableCoroutine { cont ->
      try {
        takeScreenshot(
          Display.DEFAULT_DISPLAY,
          mainExecutor,
          object : TakeScreenshotCallback {
            override fun onSuccess(screenshot: ScreenshotResult) {
              val buffer = screenshot.hardwareBuffer
              val bitmap =
                try {
                  val hw = Bitmap.wrapHardwareBuffer(buffer, screenshot.colorSpace)
                  val sw = hw?.copy(Bitmap.Config.ARGB_8888, false)
                  hw?.recycle()
                  sw
                } catch (_: Throwable) {
                  null
                } finally {
                  try {
                    buffer.close()
                  } catch (_: Exception) {
                    // Ignore close errors
                  }
                }
              if (cont.isActive) cont.resume(CaptureAttempt(bitmap, 0))
            }

            override fun onFailure(errorCode: Int) {
              if (cont.isActive) cont.resume(CaptureAttempt(null, errorCode))
            }
          },
        )
      } catch (_: Throwable) {
        if (cont.isActive) cont.resume(CaptureAttempt(null, -1))
      }
    }

  suspend fun dispatchScrollUp(screenWidth: Int, screenHeight: Int): Boolean =
    suspendCancellableCoroutine { cont ->
      try {
        val centerX = screenWidth * 0.5f
        val startY = screenHeight * 0.72f
        val endY = screenHeight * 0.30f

        val path =
          Path().apply {
            moveTo(centerX, startY)
            lineTo(centerX, endY)
          }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 340L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()

        val dispatched =
          dispatchGesture(
            gesture,
            object : GestureResultCallback() {
              override fun onCompleted(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(true)
              }

              override fun onCancelled(gestureDescription: GestureDescription?) {
                if (cont.isActive) cont.resume(false)
              }
            },
            null,
          )

        if (!dispatched && cont.isActive) {
          cont.resume(false)
        }
      } catch (_: Throwable) {
        if (cont.isActive) cont.resume(false)
      }
    }

  companion object {
    @Volatile private var instanceRef: WeakReference<GestureAccessibilityService>? = null
    private val isCapturingLongScreenshot = AtomicBoolean(false)

    fun isConnected(): Boolean = instanceRef?.get() != null

    fun performQuickSettings(): Boolean {
      val service = instanceRef?.get() ?: return false
      return try {
        service.performGlobalAction(GLOBAL_ACTION_QUICK_SETTINGS)
      } catch (_: Exception) {
        false
      }
    }

    fun takeSystemScreenshot(): Boolean {
      val service = instanceRef?.get() ?: return false
      return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        try {
          service.performGlobalAction(GLOBAL_ACTION_TAKE_SCREENSHOT)
        } catch (_: Exception) {
          false
        }
      } else {
        false
      }
    }

    fun triggerLongScreenshot(): Boolean {
      val service = instanceRef?.get() ?: return false
      if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
        return takeSystemScreenshot()
      }
      if (!isCapturingLongScreenshot.compareAndSet(false, true)) {
        return true
      }

      val executor = ActionExecutor(service, FlashlightController.getInstance(service))
      service.serviceScope.launch {
        try {
          val savedUri = LongScreenshotCapturer.captureAndSave(service)
          if (savedUri != null) {
            executor.vibratePulse(doublePulse = true)
          }
        } finally {
          isCapturingLongScreenshot.set(false)
        }
      }
      return true
    }

    fun launchActivity(intent: Intent): Boolean {
      val service = instanceRef?.get() ?: return false
      return try {
        val launchIntent = Intent(intent).apply { addFlags(Intent.FLAG_ACTIVITY_NEW_TASK) }
        service.startActivity(launchIntent)
        true
      } catch (_: Exception) {
        false
      }
    }
  }
}
