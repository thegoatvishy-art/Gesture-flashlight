package com.example.gesture

import com.example.model.Sensitivity
import kotlin.math.abs
import kotlin.math.sign

/**
 * Motorola-style Chop-Chop flashlight gesture detector calibrated to the real karate-chop grip:
 * holding the phone upright or on its side edge (screen facing sideways or toward the user,
 * not lying flat face-up/face-down or upside-down) and making two crisp chopping motions.
 *
 * Rejects random/arbitrary shaking via five physical constraints:
 * 1. Chop grip posture: phone is not flat on a surface (|gravityZ| <= 7.4 m/s^2) and not upside-down
 *    (gravityY >= -3.5 m/s^2), supporting both the classic Motorola side-edge karate-chop grip
 *    (|gravityX| dominant, gravityY slightly positive/near-zero) and vertical portrait grip.
 * 2. Strict chop-axis lock: detects sharp impulse along the chop axis (X for side-edge karate chop,
 *    or Z for forward-back portrait chop) while rejecting pure lengthwise Y-axis piston shaking
 *    (accounting for natural centripetal acceleration along Y during a fast wrist swing).
 * 3. Same-direction double chop with return reversal: Chop 1 locks the chop axis and impulse sign,
 *    requires a clear reversal/valley drop on that exact axis, then requires Chop 2 on the same
 *    axis and direction within a bounded window (eliminating single hard shakes).
 * 4. Wrist-rotation gyroscope confirmation (around Z for X-chop, around X for Z-chop) while
 *    rejecting pure camera-twist rotation around Y.
 * 5. Brief settle window after Chop 2: cancels if a 3rd strong peak follows immediately
 *    (rejecting continuous wild shaking or running).
 */
class ChopGestureDetector(
  private val hasGyroscope: Boolean,
  initialSensitivity: Sensitivity = Sensitivity.MEDIUM,
) {

  data class Thresholds(
    val accelPeakThreshold: Float,
    val gyroPeakThreshold: Float,
    val minPeakGapNs: Long,
    val maxPeakGapNs: Long,
    val settleWindowNs: Long,
    val cooldownNs: Long,
  )

  private enum class Axis {
    NONE,
    X,
    Z,
  }

  private enum class State {
    IDLE,
    FIRST_CHOP_ACTIVE,
    AWAITING_SECOND_CHOP,
    PENDING_SETTLE,
  }

  private var thresholds: Thresholds = thresholdsFor(initialSensitivity)
  private var state: State = State.IDLE

  private var lockedAxis: Axis = Axis.NONE
  private var lockedSign: Float = 0f
  private var sawValleyReversal: Boolean = false
  private var firstChopTimestampNs: Long = 0L
  private var secondChopTimestampNs: Long = 0L
  private var pendingConfirmDeadlineNs: Long = Long.MIN_VALUE
  private var lastTriggerTimestampNs: Long = Long.MIN_VALUE

  // Gravity vector (m/s^2); defaults to Motorola karate-chop grip until sensor updates arrive
  private val gravity = floatArrayOf(8.5f, 4.8f, 0f)
  private var gravityInitialized = false

  // Rolling peak gyro angular velocities (rad/s)
  private var peakGyroX: Float = 0f
  private var peakGyroXTimeNs: Long = Long.MIN_VALUE
  private var peakGyroY: Float = 0f
  private var peakGyroYTimeNs: Long = Long.MIN_VALUE
  private var peakGyroZ: Float = 0f
  private var peakGyroZTimeNs: Long = Long.MIN_VALUE

  private var firstChopGyroConfirmed: Boolean = false
  private var secondChopGyroConfirmed: Boolean = false

  fun updateSensitivity(sensitivity: Sensitivity) {
    thresholds = thresholdsFor(sensitivity)
    resetState()
  }

  fun resetState() {
    state = State.IDLE
    lockedAxis = Axis.NONE
    lockedSign = 0f
    sawValleyReversal = false
    firstChopTimestampNs = 0L
    secondChopTimestampNs = 0L
    pendingConfirmDeadlineNs = Long.MIN_VALUE
    firstChopGyroConfirmed = false
    secondChopGyroConfirmed = false
  }

  /**
   * Feeds a gravity vector sample (m/s^2) from TYPE_GRAVITY.
   */
  fun onGravitySample(gx: Float, gy: Float, gz: Float) {
    gravity[0] = gx
    gravity[1] = gy
    gravity[2] = gz
    gravityInitialized = true
  }

  /**
   * Feeds a gyroscope reading (rad/s). Calling this is optional on devices without a gyro.
   * [timestampNs] MUST use the same monotonic clock as acceleration and timeout calls.
   */
  fun onGyroscopeSample(gx: Float, gy: Float, gz: Float, timestampNs: Long) {
    val absGx = abs(gx)
    val absGy = abs(gy)
    val absGz = abs(gz)

    if (peakGyroXTimeNs == Long.MIN_VALUE || timestampNs - peakGyroXTimeNs > GYRO_WINDOW_NS || absGx >= peakGyroX) {
      peakGyroX = absGx
      peakGyroXTimeNs = timestampNs
    }
    if (peakGyroYTimeNs == Long.MIN_VALUE || timestampNs - peakGyroYTimeNs > GYRO_WINDOW_NS || absGy >= peakGyroY) {
      peakGyroY = absGy
      peakGyroYTimeNs = timestampNs
    }
    if (peakGyroZTimeNs == Long.MIN_VALUE || timestampNs - peakGyroZTimeNs > GYRO_WINDOW_NS || absGz >= peakGyroZ) {
      peakGyroZ = absGz
      peakGyroZTimeNs = timestampNs
    }

    if (state == State.FIRST_CHOP_ACTIVE && !firstChopGyroConfirmed) {
      if (hasAxisGyroConfirmation(lockedAxis, timestampNs)) {
        firstChopGyroConfirmed = true
      }
    } else if (state == State.PENDING_SETTLE && !secondChopGyroConfirmed) {
      if (hasAxisGyroConfirmation(lockedAxis, timestampNs)) {
        secondChopGyroConfirmed = true
      }
    }
  }

  /**
   * Feeds a gravity-free linear acceleration sample (m/s^2).
   * Returns true if a valid Motorola double-chop has settled and fired on this sample.
   */
  fun onLinearAccelerationSample(ax: Float, ay: Float, az: Float, timestampNs: Long): Boolean {
    if (lastTriggerTimestampNs != Long.MIN_VALUE &&
      timestampNs >= lastTriggerTimestampNs &&
      timestampNs - lastTriggerTimestampNs < thresholds.cooldownNs
    ) {
      return false
    }

    if (checkPendingConfirmation(timestampNs)) {
      return true
    }

    val absX = abs(ax)
    val absY = abs(ay)
    val absZ = abs(az)

    when (state) {
      State.IDLE -> {
        if (!isChopGripPosture()) return false

        val candidateAxis = pickDominantChopAxis(absX, absY, absZ)
        if (candidateAxis == Axis.NONE) return false

        val primaryValue = axisValue(candidateAxis, ax, az)
        if (abs(primaryValue) >= thresholds.accelPeakThreshold) {
          lockedAxis = candidateAxis
          lockedSign = sign(primaryValue)
          sawValleyReversal = false
          firstChopTimestampNs = timestampNs
          firstChopGyroConfirmed = hasAxisGyroConfirmation(candidateAxis, timestampNs)
          state = State.FIRST_CHOP_ACTIVE
        }
      }

      State.FIRST_CHOP_ACTIVE -> {
        val elapsed = timestampNs - firstChopTimestampNs
        if (elapsed > thresholds.maxPeakGapNs) {
          resetState()
          return false
        }

        // Reject pure lengthwise Y-axis piston shaking
        val primaryValue = axisValue(lockedAxis, ax, az)
        if (absY >= thresholds.accelPeakThreshold * 1.25f && absY > abs(primaryValue) * 1.35f) {
          resetState()
          return false
        }

        if (!firstChopGyroConfirmed && hasAxisGyroConfirmation(lockedAxis, timestampNs)) {
          firstChopGyroConfirmed = true
        }

        val signedProjection = primaryValue * lockedSign
        val valleyLimit = thresholds.accelPeakThreshold * VALLEY_RATIO

        if (signedProjection <= -thresholds.accelPeakThreshold * REBOUND_RATIO) {
          sawValleyReversal = true
        }

        if (signedProjection <= valleyLimit) {
          if (!firstChopGyroConfirmed) {
            resetState()
          } else {
            state = State.AWAITING_SECOND_CHOP
          }
        }
      }

      State.AWAITING_SECOND_CHOP -> {
        val elapsed = timestampNs - firstChopTimestampNs
        if (elapsed > thresholds.maxPeakGapNs) {
          resetState()
          return false
        }

        if (!isChopGripPosture()) {
          resetState()
          return false
        }

        val primaryValue = axisValue(lockedAxis, ax, az)
        if (absY >= thresholds.accelPeakThreshold * 1.25f && absY > abs(primaryValue) * 1.35f) {
          resetState()
          return false
        }

        val signedProjection = primaryValue * lockedSign
        if (signedProjection <= -thresholds.accelPeakThreshold * REBOUND_RATIO) {
          sawValleyReversal = true
        }

        if (elapsed >= thresholds.minPeakGapNs &&
          signedProjection >= thresholds.accelPeakThreshold &&
          isAxisValidForChop(lockedAxis, absX, absY, absZ)
        ) {
          if (sawValleyReversal || elapsed >= thresholds.minPeakGapNs + 40L * MS_TO_NS) {
            secondChopTimestampNs = timestampNs
            secondChopGyroConfirmed = hasAxisGyroConfirmation(lockedAxis, timestampNs)
            pendingConfirmDeadlineNs = timestampNs + thresholds.settleWindowNs
            state = State.PENDING_SETTLE
          }
        }
      }

      State.PENDING_SETTLE -> {
        if (!secondChopGyroConfirmed && hasAxisGyroConfirmation(lockedAxis, timestampNs)) {
          secondChopGyroConfirmed = true
        }

        val sinceSecond = timestampNs - secondChopTimestampNs
        // If a 3rd strong peak hits after the 2nd chop (> 95ms), user is shaking continuously -> cancel!
        if (sinceSecond > 95L * MS_TO_NS) {
          val primaryValue = axisValue(lockedAxis, ax, az)
          val thirdPeakLimit = thresholds.accelPeakThreshold * 0.90f
          if (primaryValue * lockedSign >= thirdPeakLimit || absY >= thresholds.accelPeakThreshold * 1.35f) {
            lastTriggerTimestampNs = timestampNs - thresholds.cooldownNs / 2L
            resetState()
            return false
          }
        }

        if (timestampNs >= pendingConfirmDeadlineNs) {
          return finishPendingConfirmation(timestampNs)
        }
      }
    }

    return false
  }

  /**
   * Feeds a raw accelerometer sample (includes gravity) when TYPE_LINEAR_ACCELERATION is absent.
   */
  fun onRawAccelerometerSample(x: Float, y: Float, z: Float, timestampNs: Long): Boolean {
    if (!gravityInitialized) {
      gravity[0] = x
      gravity[1] = y
      gravity[2] = z
      gravityInitialized = true
      return false
    }
    val alpha = 0.85f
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

  fun checkPendingConfirmation(nowNs: Long): Boolean {
    if (state == State.PENDING_SETTLE &&
      pendingConfirmDeadlineNs != Long.MIN_VALUE &&
      nowNs >= pendingConfirmDeadlineNs
    ) {
      return finishPendingConfirmation(nowNs)
    }
    return false
  }

  fun hasPendingConfirmation(): Boolean =
    state == State.PENDING_SETTLE && pendingConfirmDeadlineNs != Long.MIN_VALUE

  fun settleWindowMs(): Long = thresholds.settleWindowNs / MS_TO_NS

  private fun finishPendingConfirmation(nowNs: Long): Boolean {
    val valid = secondChopGyroConfirmed
    resetState()
    if (valid) {
      lastTriggerTimestampNs = nowNs
      return true
    }
    return false
  }

  private fun isChopGripPosture(): Boolean {
    // Reject flat face-up/face-down on a table (|gz| > 7.4) and upside-down (gy < -3.5).
    // Accepts both the classic Motorola side-edge karate-chop grip (|gx| high, gy ~ 0..6, |gz| low)
    // and upright portrait grip (gy high, |gz| low-to-moderate).
    val notFlat = abs(gravity[2]) <= MAX_FLAT_GRAVITY_Z
    val notUpsideDown = gravity[1] >= MIN_GRAVITY_Y
    return notFlat && notUpsideDown
  }

  private fun pickDominantChopAxis(absX: Float, absY: Float, absZ: Float): Axis {
    if (absX >= absZ && isAxisValidForChop(Axis.X, absX, absY, absZ)) return Axis.X
    if (absZ > absX && isAxisValidForChop(Axis.Z, absX, absY, absZ)) return Axis.Z
    return Axis.NONE
  }

  private fun isAxisValidForChop(axis: Axis, absX: Float, absY: Float, absZ: Float): Boolean {
    // Allow natural centripetal acceleration along Y during fast wrist swings (absPrimary >= 0.85 * absY),
    // while rejecting lengthwise Y-axis shaking and chaotic diagonal shaking between X and Z.
    return when (axis) {
      Axis.X -> absX >= absY * MIN_RATIO_OVER_Y && absX >= absZ * MIN_RATIO_OVER_OTHER_PERP
      Axis.Z -> absZ >= absY * MIN_RATIO_OVER_Y && absZ >= absX * MIN_RATIO_OVER_OTHER_PERP
      Axis.NONE -> false
    }
  }

  private fun axisValue(axis: Axis, ax: Float, az: Float): Float =
    when (axis) {
      Axis.X -> ax
      Axis.Z -> az
      Axis.NONE -> 0f
    }

  private fun hasAxisGyroConfirmation(axis: Axis, timestampNs: Long): Boolean {
    if (!hasGyroscope) return true
    val recentY =
      if (peakGyroYTimeNs != Long.MIN_VALUE && abs(timestampNs - peakGyroYTimeNs) <= GYRO_WINDOW_NS) {
        peakGyroY
      } else {
        0f
      }

    return when (axis) {
      // Karate-chop grip (GIF): wrist swings up & down in phone's X-Y plane -> rotates around Z
      Axis.X -> {
        val recentZ =
          if (peakGyroZTimeNs != Long.MIN_VALUE && abs(timestampNs - peakGyroZTimeNs) <= GYRO_WINDOW_NS) {
            peakGyroZ
          } else {
            0f
          }
        val recentX =
          if (peakGyroXTimeNs != Long.MIN_VALUE && abs(timestampNs - peakGyroXTimeNs) <= GYRO_WINDOW_NS) {
            peakGyroX
          } else {
            0f
          }
        val chopOmega = maxOf(recentZ, recentX * 0.85f)
        chopOmega >= thresholds.gyroPeakThreshold && recentY <= chopOmega * MAX_TWIST_RATIO
      }
      // Portrait forward-back chop: wrist pitches forward & back -> rotates around X
      Axis.Z -> {
        val recentX =
          if (peakGyroXTimeNs != Long.MIN_VALUE && abs(timestampNs - peakGyroXTimeNs) <= GYRO_WINDOW_NS) {
            peakGyroX
          } else {
            0f
          }
        recentX >= thresholds.gyroPeakThreshold && recentY <= recentX * MAX_TWIST_RATIO
      }
      Axis.NONE -> false
    }
  }

  companion object {
    private const val MS_TO_NS = 1_000_000L
    private const val GYRO_WINDOW_NS = 260L * MS_TO_NS
    private const val MAX_FLAT_GRAVITY_Z = 7.4f
    private const val MIN_GRAVITY_Y = -3.5f
    private const val MIN_RATIO_OVER_Y = 0.85f
    private const val MIN_RATIO_OVER_OTHER_PERP = 1.15f
    private const val MAX_TWIST_RATIO = 1.65f
    private const val VALLEY_RATIO = 0.35f
    private const val REBOUND_RATIO = 0.12f

    fun thresholdsFor(sensitivity: Sensitivity): Thresholds =
      when (sensitivity) {
        Sensitivity.VERY_LOW ->
          Thresholds(
            accelPeakThreshold = 17.5f,
            gyroPeakThreshold = 2.8f,
            minPeakGapNs = 115L * MS_TO_NS,
            maxPeakGapNs = 550L * MS_TO_NS,
            settleWindowNs = 165L * MS_TO_NS,
            cooldownNs = 1200L * MS_TO_NS,
          )
        Sensitivity.LOW ->
          Thresholds(
            accelPeakThreshold = 14.5f,
            gyroPeakThreshold = 2.2f,
            minPeakGapNs = 105L * MS_TO_NS,
            maxPeakGapNs = 600L * MS_TO_NS,
            settleWindowNs = 160L * MS_TO_NS,
            cooldownNs = 1100L * MS_TO_NS,
          )
        Sensitivity.MEDIUM ->
          Thresholds(
            accelPeakThreshold = 11.5f,
            gyroPeakThreshold = 1.6f,
            minPeakGapNs = 95L * MS_TO_NS,
            maxPeakGapNs = 680L * MS_TO_NS,
            settleWindowNs = 155L * MS_TO_NS,
            cooldownNs = 1000L * MS_TO_NS,
          )
        Sensitivity.HIGH ->
          Thresholds(
            accelPeakThreshold = 9.0f,
            gyroPeakThreshold = 1.2f,
            minPeakGapNs = 85L * MS_TO_NS,
            maxPeakGapNs = 750L * MS_TO_NS,
            settleWindowNs = 150L * MS_TO_NS,
            cooldownNs = 900L * MS_TO_NS,
          )
        Sensitivity.VERY_HIGH ->
          Thresholds(
            accelPeakThreshold = 7.0f,
            gyroPeakThreshold = 0.85f,
            minPeakGapNs = 80L * MS_TO_NS,
            maxPeakGapNs = 820L * MS_TO_NS,
            settleWindowNs = 145L * MS_TO_NS,
            cooldownNs = 850L * MS_TO_NS,
          )
      }
  }
}
