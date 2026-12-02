package com.example.hardware

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Handler
import android.os.Looper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class TorchState(
  val hasFlashHardware: Boolean = false,
  val isTorchOn: Boolean = false,
  val isAvailable: Boolean = true,
)

class FlashlightController private constructor(context: Context) {

  private val appContext = context.applicationContext
  private val cameraManager =
    appContext.getSystemService(Context.CAMERA_SERVICE) as? CameraManager

  private val _torchState = MutableStateFlow(TorchState())
  val torchState: StateFlow<TorchState> = _torchState.asStateFlow()

  private var torchCameraId: String? = null
  private val mainHandler = Handler(Looper.getMainLooper())

  private val torchCallback =
    object : CameraManager.TorchCallback() {
      override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
        if (cameraId == torchCameraId) {
          _torchState.value =
            _torchState.value.copy(
              isTorchOn = enabled,
              isAvailable = true,
            )
        }
      }

      override fun onTorchModeUnavailable(cameraId: String) {
        if (cameraId == torchCameraId) {
          _torchState.value =
            _torchState.value.copy(
              isTorchOn = false,
              isAvailable = false,
            )
        }
      }
    }

  init {
    resolveTorchCameraId()
    registerCallback()
  }

  private fun resolveTorchCameraId() {
    val hasFlashFeature =
      appContext.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_FLASH)
    val manager = cameraManager
    if (manager == null) {
      _torchState.value = TorchState(hasFlashHardware = false, isTorchOn = false, isAvailable = false)
      return
    }

    var backFlashId: String? = null
    var anyFlashId: String? = null
    try {
      for (id in manager.cameraIdList) {
        val chars = manager.getCameraCharacteristics(id)
        val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        if (!hasFlash) continue
        if (anyFlashId == null) anyFlashId = id
        val facing = chars.get(CameraCharacteristics.LENS_FACING)
        if (facing == CameraCharacteristics.LENS_FACING_BACK) {
          backFlashId = id
          break
        }
      }
    } catch (_: Exception) {
      // Camera service temporarily inaccessible
    }

    torchCameraId = backFlashId ?: anyFlashId
    val hardwareSupported = torchCameraId != null || hasFlashFeature
    _torchState.value =
      TorchState(
        hasFlashHardware = hardwareSupported,
        isTorchOn = false,
        isAvailable = torchCameraId != null,
      )
  }

  private fun registerCallback() {
    try {
      cameraManager?.registerTorchCallback(torchCallback, mainHandler)
    } catch (_: Exception) {
      // Ignore if camera service unavailable on device
    }
  }

  @Synchronized
  fun toggleTorch(): Boolean {
    return setTorch(!_torchState.value.isTorchOn)
  }

  @Synchronized
  fun setTorch(enabled: Boolean): Boolean {
    val manager = cameraManager ?: return false
    if (torchCameraId == null) {
      resolveTorchCameraId()
    }
    val id = torchCameraId ?: return false

    return try {
      manager.setTorchMode(id, enabled)
      _torchState.value = _torchState.value.copy(isTorchOn = enabled, isAvailable = true)
      true
    } catch (_: CameraAccessException) {
      _torchState.value = _torchState.value.copy(isTorchOn = false, isAvailable = false)
      false
    } catch (_: IllegalArgumentException) {
      _torchState.value = _torchState.value.copy(isTorchOn = false, isAvailable = false)
      false
    } catch (_: SecurityException) {
      _torchState.value = _torchState.value.copy(isTorchOn = false, isAvailable = false)
      false
    }
  }

  companion object {
    @Volatile private var instance: FlashlightController? = null

    fun getInstance(context: Context): FlashlightController {
      return instance
        ?: synchronized(this) {
          instance ?: FlashlightController(context).also { instance = it }
        }
    }
  }
}
