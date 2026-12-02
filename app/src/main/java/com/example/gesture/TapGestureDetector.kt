package com.example.gesture

import com.example.model.Sensitivity
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Detects physical back-of-phone double-tap and triple-tap impulses using high-frequency Z-axis
 * linear acceleration & jerk while rejecting rotational wrist chops via gyroscope velocity.
 */
class TapGestureDetector(
  private val hasGyroscope: Boolean,
  initialSensitivity: Sensitivity = Sensitivity.MEDIUM,
) {

  enum class TapResult {
    NONE,
    DOUBLE_TAP,
    TRIPLE_TAP,
  }

  data class Thresholds(
    val tapImpulseThreshold: Float,
    val tapJerkThreshold: Float,
    val maxLateralRatio: Float,
    val maxGyroForTap: Float,
    val minTapGapNs: Long,
    val maxTapGapNs: Long,
    val tripleWaitWindowNs: Long,
    val cooldownNs: Long,
  )

  private var thresholds: Thresholds = thresholdsFor(initialSensitivity)
  private var tripleTapEnabled: Boolean = false

  private var tapCount: Int = 0
  private var lastTapTimestampNs: Long = Long.MIN_VALUE
  private var lastTriggerTimestampNs: Long = Long.MIN_VALUE
  private var pendingDoubleTapDeadlineNs: Long = Long.MIN_VALUE
  private var inImpulse: Boolean = false
  private var prevAz: Float = 0f
  private var hasPrevSample: Boolean = false

  private var recentMaxGyro: Float = 0f
  private var recentGyroTimestampNs: Long = Long.MIN_VALUE

  private val gravity = FloatArray(3)
  private var gravityInitialized = false

  fun updateConfig(sensitivity: Sensitivity, tripleTapAssigned: Boolean) {
    thresholds = thresholdsFor(sensitivity)
    tripleTapEnabled = tripleTapAssigned
    resetState()
  }

  fun resetState() {
    tapCount = 0
    lastTapTimestampNs = Long.MIN_VALUE
    pendingDoubleTapDeadlineNs = Long.MIN_VALUE
    inImpulse = false
  }

  fun onGyroscopeSample(gx: Float, gy: Float, gz: Float, timestampNs: Long) {
    val omega = sqrt(gx * gx + gy * gy + gz * gz)
    if (timestampNs - recentGyroTimestampNs > GYRO_DECAY_WINDOW_NS || omega > recentMaxGyro) {
      recentMaxGyro = omega
      recentGyroTimestampNs = timestampNs
    }
  }

  /**
   * Feeds a gravity-free linear acceleration sample (m/s^2).
   * Returns [TapResult.DOUBLE_TAP] or [TapResult.TRIPLE_TAP] when a gesture resolves.
   */
  fun onLinearAccelerationSample(ax: Float, ay: Float, az: Float, timestampNs: Long): TapResult {
    val jerkZ = if (hasPrevSample) abs(az - prevAz) else abs(az)
    prevAz = az
    hasPrevSample = true

    if (lastTriggerTimestampNs != Long.MIN_VALUE &&
      timestampNs - lastTriggerTimestampNs < thresholds.cooldownNs
    ) {
      return TapResult.NONE
    }

    val timeoutResult = checkPendingTimeout(timestampNs)
    if (timeoutResult != TapResult.NONE) {
      return timeoutResult
    }

    val absZ = abs(az)
    val lateral = sqrt(ax * ax + ay * ay)
    val settleThreshold = thresholds.tapImpulseThreshold * 0.42f

    if (inImpulse) {
      if (absZ < settleThreshold) {
        inImpulse = false
      }
      return TapResult.NONE
    }

    // Reject wrist rotation (chops or waving) so chops never trigger back-taps
    if (hasGyroscope &&
      recentGyroTimestampNs != Long.MIN_VALUE &&
      timestampNs - recentGyroTimestampNs <= GYRO_DECAY_WINDOW_NS &&
      recentMaxGyro > thresholds.maxGyroForTap
    ) {
      return TapResult.NONE
    }

    // A back-of-phone tap delivers a sharp, high-jerk Z impulse dominating lateral motion
    val isCrispTap =
      (absZ >= thresholds.tapImpulseThreshold || jerkZ >= thresholds.tapJerkThreshold * 1.25f) &&
        jerkZ >= thresholds.tapJerkThreshold &&
        (lateral <= absZ * thresholds.maxLateralRatio || absZ >= thresholds.tapImpulseThreshold * 1.4f)

    if (!isCrispTap) {
      if (tapCount == 1 &&
        lastTapTimestampNs != Long.MIN_VALUE &&
        timestampNs - lastTapTimestampNs > thresholds.maxTapGapNs
      ) {
        resetState()
      }
      return TapResult.NONE
    }

    inImpulse = true

    if (tapCount == 0) {
      tapCount = 1
      lastTapTimestampNs = timestampNs
      return TapResult.NONE
    }

    val gapNs = timestampNs - lastTapTimestampNs
    if (gapNs < thresholds.minTapGapNs) {
      return TapResult.NONE
    }

    if (gapNs > thresholds.maxTapGapNs) {
      tapCount = 1
      lastTapTimestampNs = timestampNs
      pendingDoubleTapDeadlineNs = Long.MIN_VALUE
      return TapResult.NONE
    }

    tapCount++
    lastTapTimestampNs = timestampNs

    return when (tapCount) {
      2 -> {
        if (!tripleTapEnabled) {
          lastTriggerTimestampNs = timestampNs
          resetState()
          TapResult.DOUBLE_TAP
        } else {
          pendingDoubleTapDeadlineNs = timestampNs + thresholds.tripleWaitWindowNs
          TapResult.NONE
        }
      }
      3 -> {
        lastTriggerTimestampNs = timestampNs
        resetState()
        TapResult.TRIPLE_TAP
      }
      else -> {
        resetState()
        TapResult.NONE
      }
    }
  }

  fun onRawAccelerometerSample(x: Float, y: Float, z: Float, timestampNs: Long): TapResult {
    if (!gravityInitialized) {
      gravity[0] = x
      gravity[1] = y
      gravity[2] = z
      gravityInitialized = true
      return TapResult.NONE
    }
    val alpha = 0.84f
    gravity[0] = alpha * gravity[0] + (1f - alpha) * x
    gravity[1] = alpha * gravity[1] + (1f - alpha) * y
    gravity[2] = alpha * gravity[2] + (1f - alpha) * z

    return onLinearAccelerationSample(
      x - gravity[0],
      y - gravity[1],
      z - gravity[2],
      timestampNs,
    )
  }

  fun checkPendingTimeout(nowNs: Long): TapResult {
    if (tapCount == 2 &&
      pendingDoubleTapDeadlineNs != Long.MIN_VALUE &&
      nowNs >= pendingDoubleTapDeadlineNs
    ) {
      lastTriggerTimestampNs = nowNs
      resetState()
      return TapResult.DOUBLE_TAP
    }
    return TapResult.NONE
  }

  fun hasPendingDoubleTap(): Boolean =
    tapCount == 2 && pendingDoubleTapDeadlineNs != Long.MIN_VALUE

  fun tripleWaitWindowMs(): Long = thresholds.tripleWaitWindowNs / MS_TO_NS

  companion object {
    private const val MS_TO_NS = 1_000_000L
    private const val GYRO_DECAY_WINDOW_NS = 180L * MS_TO_NS

    fun thresholdsFor(sensitivity: Sensitivity): Thresholds =
      when (sensitivity) {
        Sensitivity.VERY_LOW ->
          Thresholds(
            tapImpulseThreshold = 14.0f,
            tapJerkThreshold = 11.0f,
            maxLateralRatio = 0.80f,
            maxGyroForTap = 1.8f,
            minTapGapNs = 115L * MS_TO_NS,
            maxTapGapNs = 420L * MS_TO_NS,
            tripleWaitWindowNs = 360L * MS_TO_NS,
            cooldownNs = 1000L * MS_TO_NS,
          )
        Sensitivity.LOW ->
          Thresholds(
            tapImpulseThreshold = 11.0f,
            tapJerkThreshold = 8.5f,
            maxLateralRatio = 0.88f,
            maxGyroForTap = 2.1f,
            minTapGapNs = 110L * MS_TO_NS,
            maxTapGapNs = 450L * MS_TO_NS,
            tripleWaitWindowNs = 370L * MS_TO_NS,
            cooldownNs = 950L * MS_TO_NS,
          )
        Sensitivity.MEDIUM ->
          Thresholds(
            tapImpulseThreshold = 8.2f,
            tapJerkThreshold = 6.2f,
            maxLateralRatio = 0.96f,
            maxGyroForTap = 2.4f,
            minTapGapNs = 105L * MS_TO_NS,
            maxTapGapNs = 480L * MS_TO_NS,
            tripleWaitWindowNs = 380L * MS_TO_NS,
            cooldownNs = 900L * MS_TO_NS,
          )
        Sensitivity.HIGH ->
          Thresholds(
            tapImpulseThreshold = 5.8f,
            tapJerkThreshold = 4.2f,
            maxLateralRatio = 1.05f,
            maxGyroForTap = 2.7f,
            minTapGapNs = 95L * MS_TO_NS,
            maxTapGapNs = 520L * MS_TO_NS,
            tripleWaitWindowNs = 390L * MS_TO_NS,
            cooldownNs = 850L * MS_TO_NS,
          )
        Sensitivity.VERY_HIGH ->
          Thresholds(
            tapImpulseThreshold = 4.0f,
            tapJerkThreshold = 2.8f,
            maxLateralRatio = 1.15f,
            maxGyroForTap = 3.0f,
            minTapGapNs = 90L * MS_TO_NS,
            maxTapGapNs = 560L * MS_TO_NS,
            tripleWaitWindowNs = 400L * MS_TO_NS,
            cooldownNs = 800L * MS_TO_NS,
          )
      }
  }
}
