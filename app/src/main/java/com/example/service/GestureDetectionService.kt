package com.example.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.GesturePreferencesRepository
import com.example.gesture.ChopGestureDetector
import com.example.gesture.TapGestureDetector
import com.example.hardware.ActionExecutor
import com.example.hardware.FlashlightController
import com.example.model.GesturePreferences
import com.example.model.ShortcutAction
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class GestureDetectionService : Service(), SensorEventListener {

  private val exceptionHandler = CoroutineExceptionHandler { _, _ -> }
  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Default + exceptionHandler)
  private val mainHandler = Handler(Looper.getMainLooper())

  private lateinit var preferencesRepository: GesturePreferencesRepository
  private lateinit var flashlightController: FlashlightController
  private lateinit var actionExecutor: ActionExecutor

  private var sensorManager: SensorManager? = null
  private var accelSensor: Sensor? = null
  private var gyroSensor: Sensor? = null
  private var gravitySensor: Sensor? = null
  private var usingLinearAcceleration: Boolean = false
  private var sensorsRegistered: Boolean = false

  private var chopDetector: ChopGestureDetector? = null
  private var tapDetector: TapGestureDetector? = null

  @Volatile private var currentPrefs: GesturePreferences = GesturePreferences()
  private var lastTorchOn: Boolean = false

  private val chopConfirmRunnable =
    Runnable {
      val detector = chopDetector ?: return@Runnable
      if (detector.checkPendingConfirmation(SystemClock.elapsedRealtimeNanos())) {
        tapDetector?.resetState()
        mainHandler.removeCallbacks(tapTimeoutRunnable)
        onChopDetected()
      }
    }

  private val tapTimeoutRunnable =
    Runnable {
      val detector = tapDetector ?: return@Runnable
      val result = detector.checkPendingTimeout(SystemClock.elapsedRealtimeNanos())
      if (result == TapGestureDetector.TapResult.DOUBLE_TAP) {
        onDoubleTapDetected()
      }
    }

  override fun onCreate() {
    super.onCreate()
    preferencesRepository = GesturePreferencesRepository(this)
    flashlightController = FlashlightController.getInstance(this)
    actionExecutor = ActionExecutor(this, flashlightController)

    sensorManager = getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    resolveSensors()

    val hasGyro = gyroSensor != null
    chopDetector = ChopGestureDetector(hasGyroscope = hasGyro)
    tapDetector = TapGestureDetector(hasGyroscope = hasGyro)

    createNotificationChannel()
    val startedForeground =
      startForegroundCompat(buildNotification(isTorchOn = flashlightController.torchState.value.isTorchOn))
    if (!startedForeground) {
      stopSelf()
      return
    }
    GestureServiceState.setServiceRunning(true)

    observePreferences()
    observeTorchState()
  }

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    when (intent?.action) {
      ACTION_STOP -> {
        serviceScope.launch { preferencesRepository.setGesturesEnabled(false) }
        stopSelfSafely()
        return START_NOT_STICKY
      }
      ACTION_TORCH_OFF -> {
        flashlightController.setTorch(false)
        return START_STICKY
      }
    }

    ensureSensorsRegistered()
    return START_STICKY
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onDestroy() {
    unregisterSensors()
    mainHandler.removeCallbacks(chopConfirmRunnable)
    mainHandler.removeCallbacks(tapTimeoutRunnable)
    GestureServiceState.setServiceRunning(false)
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun resolveSensors() {
    val sm = sensorManager ?: return
    val linearWakeup = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION, true)
    val linearDefault = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    if (linearWakeup != null || linearDefault != null) {
      accelSensor = linearWakeup ?: linearDefault
      usingLinearAcceleration = true
      gravitySensor =
        sm.getDefaultSensor(Sensor.TYPE_GRAVITY, true)
          ?: sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
    } else {
      val rawWakeup = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER, true)
      val rawDefault = sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
      accelSensor = rawWakeup ?: rawDefault
      usingLinearAcceleration = false
      gravitySensor = null
    }

    gyroSensor =
      sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE, true)
        ?: sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
  }

  private fun observePreferences() {
    serviceScope.launch {
      preferencesRepository.preferencesFlow.collectLatest { prefs ->
        currentPrefs = prefs
        chopDetector?.updateSensitivity(prefs.sensitivity)
        tapDetector?.updateConfig(
          sensitivity = prefs.sensitivity,
          tripleTapAssigned = prefs.tripleTapAction != ShortcutAction.None,
        )
        if (!prefs.gesturesEnabled) {
          stopSelfSafely()
        } else {
          ensureSensorsRegistered()
        }
      }
    }
  }

  private fun observeTorchState() {
    serviceScope.launch {
      flashlightController.torchState.collectLatest { state ->
        if (state.isTorchOn != lastTorchOn) {
          lastTorchOn = state.isTorchOn
          updateNotification(state.isTorchOn)
        }
      }
    }
  }

  private fun ensureSensorsRegistered() {
    if (sensorsRegistered) return
    val sm = sensorManager ?: return
    val accel = accelSensor ?: return

    try {
      // 100Hz (10,000us) captures short back-tap impulses and wrist chops reliably
      sm.registerListener(this, accel, SAMPLING_PERIOD_US)
      gyroSensor?.let { gyro ->
        sm.registerListener(this, gyro, SAMPLING_PERIOD_US)
      }
      gravitySensor?.let { grav ->
        sm.registerListener(this, grav, SensorManager.SENSOR_DELAY_UI)
      }
      sensorsRegistered = true
    } catch (_: SecurityException) {
      // Fallback safely to SENSOR_DELAY_GAME if OEM restricts custom sampling period
      try {
        sm.registerListener(this, accel, SensorManager.SENSOR_DELAY_GAME)
        gyroSensor?.let { gyro -> sm.registerListener(this, gyro, SensorManager.SENSOR_DELAY_GAME) }
        gravitySensor?.let { grav -> sm.registerListener(this, grav, SensorManager.SENSOR_DELAY_UI) }
        sensorsRegistered = true
      } catch (_: Exception) {
        sensorsRegistered = false
      }
    } catch (_: Exception) {
      sensorsRegistered = false
    }
  }

  private fun unregisterSensors() {
    if (!sensorsRegistered) return
    try {
      sensorManager?.unregisterListener(this)
    } catch (_: Exception) {
      // Ignore unregister errors on teardown
    }
    sensorsRegistered = false
  }

  override fun onSensorChanged(event: SensorEvent?) {
    val sensorEvent = event ?: return
    val type = sensorEvent.sensor.type
    // Always use SystemClock.elapsedRealtimeNanos() across sensor events AND Handler timers
    // because SensorEvent.timestamp uses a different clock epoch on many OEM devices.
    val nowNs = SystemClock.elapsedRealtimeNanos()

    when (type) {
      Sensor.TYPE_GRAVITY -> {
        chopDetector?.onGravitySample(
          sensorEvent.values[0],
          sensorEvent.values[1],
          sensorEvent.values[2],
        )
      }
      Sensor.TYPE_GYROSCOPE -> {
        val gx = sensorEvent.values[0]
        val gy = sensorEvent.values[1]
        val gz = sensorEvent.values[2]
        chopDetector?.onGyroscopeSample(gx, gy, gz, nowNs)
        if (isAnyTapShortcutConfigured()) {
          tapDetector?.onGyroscopeSample(gx, gy, gz, nowNs)
        }
      }
      Sensor.TYPE_LINEAR_ACCELERATION,
      Sensor.TYPE_ACCELEROMETER -> {
        val x = sensorEvent.values[0]
        val y = sensorEvent.values[1]
        val z = sensorEvent.values[2]

        val chop = chopDetector
        val chopTriggered =
          if (usingLinearAcceleration) {
            chop?.onLinearAccelerationSample(x, y, z, nowNs) == true
          } else {
            chop?.onRawAccelerometerSample(x, y, z, nowNs) == true
          }

        if (chopTriggered) {
          mainHandler.removeCallbacks(chopConfirmRunnable)
          tapDetector?.resetState()
          mainHandler.removeCallbacks(tapTimeoutRunnable)
          onChopDetected()
          return
        } else if (chop != null && chop.hasPendingConfirmation()) {
          mainHandler.removeCallbacks(chopConfirmRunnable)
          mainHandler.postDelayed(chopConfirmRunnable, chop.settleWindowMs() + 15L)
        }

        if (isAnyTapShortcutConfigured()) {
          val detector = tapDetector ?: return
          val tapResult =
            if (usingLinearAcceleration) {
              detector.onLinearAccelerationSample(x, y, z, nowNs)
            } else {
              detector.onRawAccelerometerSample(x, y, z, nowNs)
            }

          when (tapResult) {
            TapGestureDetector.TapResult.DOUBLE_TAP -> {
              mainHandler.removeCallbacks(tapTimeoutRunnable)
              onDoubleTapDetected()
            }
            TapGestureDetector.TapResult.TRIPLE_TAP -> {
              mainHandler.removeCallbacks(tapTimeoutRunnable)
              onTripleTapDetected()
            }
            TapGestureDetector.TapResult.NONE -> {
              if (detector.hasPendingDoubleTap()) {
                mainHandler.removeCallbacks(tapTimeoutRunnable)
                mainHandler.postDelayed(tapTimeoutRunnable, detector.tripleWaitWindowMs() + 15L)
              }
            }
          }
        }
      }
    }
  }

  override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {
    // No action needed on accuracy changes.
  }

  private fun isAnyTapShortcutConfigured(): Boolean {
    val prefs = currentPrefs
    return prefs.doubleTapAction != ShortcutAction.None ||
      prefs.tripleTapAction != ShortcutAction.None
  }

  private fun onChopDetected() {
    val toggled = flashlightController.toggleTorch()
    if (toggled) {
      actionExecutor.vibratePulse(doublePulse = true)
    }
  }

  private fun onDoubleTapDetected() {
    val action = currentPrefs.doubleTapAction
    if (action != ShortcutAction.None) {
      actionExecutor.execute(action)
    }
  }

  private fun onTripleTapDetected() {
    val action = currentPrefs.tripleTapAction
    if (action != ShortcutAction.None) {
      actionExecutor.execute(action)
    }
  }

  private fun createNotificationChannel() {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val channel =
      NotificationChannel(
        CHANNEL_ID,
        getString(R.string.notification_channel_name),
        NotificationManager.IMPORTANCE_LOW,
      ).apply {
        description = getString(R.string.notification_channel_desc)
        setShowBadge(false)
      }
    nm.createNotificationChannel(channel)
  }

  private fun buildNotification(isTorchOn: Boolean): Notification {
    val openAppIntent =
      Intent(this, MainActivity::class.java).apply {
        flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
      }
    val openAppPending =
      PendingIntent.getActivity(
        this,
        0,
        openAppIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent = Intent(this, GestureDetectionService::class.java).apply { action = ACTION_STOP }
    val stopPending =
      PendingIntent.getService(
        this,
        1,
        stopIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val builder =
      NotificationCompat.Builder(this, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_flashlight_on)
        .setContentTitle(getString(R.string.notification_title_active))
        .setContentText(
          if (isTorchOn) {
            getString(R.string.notification_text_torch_on)
          } else {
            getString(R.string.notification_text_listening)
          }
        )
        .setOngoing(true)
        .setSilent(true)
        .setCategory(NotificationCompat.CATEGORY_SERVICE)
        .setContentIntent(openAppPending)

    if (isTorchOn) {
      val torchOffIntent =
        Intent(this, GestureDetectionService::class.java).apply { action = ACTION_TORCH_OFF }
      val torchOffPending =
        PendingIntent.getService(
          this,
          2,
          torchOffIntent,
          PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
      builder.addAction(0, getString(R.string.notification_action_torch_off), torchOffPending)
    }

    builder.addAction(0, getString(R.string.notification_action_stop), stopPending)
    return builder.build()
  }

  private fun updateNotification(isTorchOn: Boolean) {
    val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    try {
      nm.notify(NOTIFICATION_ID, buildNotification(isTorchOn))
    } catch (_: SecurityException) {
      // Ignore if notification permission revoked
    }
  }

  private fun startForegroundCompat(notification: Notification): Boolean {
    return try {
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
        startForeground(
          NOTIFICATION_ID,
          notification,
          ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
        )
      } else {
        startForeground(NOTIFICATION_ID, notification)
      }
      true
    } catch (_: Exception) {
      false
    }
  }

  private fun stopSelfSafely() {
    unregisterSensors()
    try {
      stopForeground(STOP_FOREGROUND_REMOVE)
    } catch (_: Exception) {
      // Ignore if not in foreground
    }
    stopSelf()
  }

  companion object {
    private const val CHANNEL_ID = "gesture_torch_service"
    private const val NOTIFICATION_ID = 1001
    private const val SAMPLING_PERIOD_US = 10_000 // 100Hz

    const val ACTION_START = "com.example.action.START_GESTURE_SERVICE"
    const val ACTION_STOP = "com.example.action.STOP_GESTURE_SERVICE"
    const val ACTION_TORCH_OFF = "com.example.action.TORCH_OFF"

    fun start(context: Context): Boolean {
      val intent =
        Intent(context.applicationContext, GestureDetectionService::class.java).apply {
          action = ACTION_START
        }
      return try {
        ContextCompat.startForegroundService(context.applicationContext, intent)
        true
      } catch (_: Exception) {
        false
      }
    }

    fun stop(context: Context) {
      try {
        val intent = Intent(context.applicationContext, GestureDetectionService::class.java)
        context.applicationContext.stopService(intent)
      } catch (_: Exception) {
        // Ignore stop errors
      }
    }
  }
}
