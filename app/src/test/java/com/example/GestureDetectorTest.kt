package com.example

import com.example.gesture.ChopGestureDetector
import com.example.gesture.TapGestureDetector
import com.example.model.DeviceControlType
import com.example.model.Sensitivity
import com.example.model.ShortcutAction
import com.example.model.SystemIntentType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureDetectorTest {

  private val ms = 1_000_000L

  @Test
  fun chopDetector_triggersOnMotorolaSideEdgeKarateChopGripWithCentripetalY() {
    val detector = ChopGestureDetector(hasGyroscope = true, initialSensitivity = Sensitivity.MEDIUM)
    // Exact Motorola GIF grip: phone held on its side edge tilted slightly forward (gx high, gy ~2.5, gz ~1.2)
    detector.onGravitySample(8.9f, 2.5f, 1.2f)

    // Chop 1: strong X chop + natural centripetal Y acceleration + Z wrist rotation
    detector.onGyroscopeSample(0.4f, 0.3f, 3.2f, 100 * ms)
    assertFalse(detector.onLinearAccelerationSample(14.0f, 8.5f, 1.0f, 105 * ms))
    // Rebound / valley crossing
    assertFalse(detector.onLinearAccelerationSample(-4.0f, 1.0f, 0.3f, 190 * ms))
    // Chop 2: same axis + same direction
    detector.onGyroscopeSample(0.3f, 0.2f, 3.4f, 295 * ms)
    assertFalse(detector.onLinearAccelerationSample(14.5f, 8.0f, 0.8f, 300 * ms))
    assertTrue(detector.hasPendingConfirmation())

    // Motion settles cleanly -> fires after settle window
    assertFalse(detector.onLinearAccelerationSample(1.0f, 0.2f, 0.1f, 380 * ms))
    assertTrue(detector.checkPendingConfirmation(300 * ms + 165 * ms))
  }

  @Test
  fun chopDetector_triggersOnUprightVerticalDoubleChop() {
    val detector = ChopGestureDetector(hasGyroscope = true, initialSensitivity = Sensitivity.MEDIUM)
    detector.onGravitySample(0f, 9.5f, 2.0f)

    detector.onGyroscopeSample(2.8f, 0.2f, 0.2f, 100 * ms)
    assertFalse(detector.onLinearAccelerationSample(0.5f, 2.0f, 13.5f, 105 * ms))
    assertFalse(detector.onLinearAccelerationSample(0.2f, 0.5f, -4.0f, 195 * ms))
    detector.onGyroscopeSample(2.9f, 0.2f, 0.2f, 295 * ms)
    assertFalse(detector.onLinearAccelerationSample(0.4f, 1.8f, 14.0f, 300 * ms))
    assertTrue(detector.hasPendingConfirmation())
    assertTrue(detector.checkPendingConfirmation(300 * ms + 165 * ms))
  }

  @Test
  fun chopDetector_rejectsFlatUpsideDownLengthwiseTwistSingleAndContinuousShaking() {
    // 1. Flat on table (gravityZ = 9.8) -> rejected
    val flatDetector = ChopGestureDetector(hasGyroscope = true, initialSensitivity = Sensitivity.HIGH)
    flatDetector.onGravitySample(0f, 0.2f, 9.8f)
    flatDetector.onGyroscopeSample(0f, 0f, 4.0f, 100 * ms)
    assertFalse(flatDetector.onLinearAccelerationSample(18f, 0f, 0f, 105 * ms))
    assertFalse(flatDetector.onLinearAccelerationSample(-6f, 0f, 0f, 190 * ms))
    flatDetector.onGyroscopeSample(0f, 0f, 4.0f, 295 * ms)
    assertFalse(flatDetector.onLinearAccelerationSample(18f, 0f, 0f, 300 * ms))
    assertFalse(flatDetector.hasPendingConfirmation())

    // 2. Upside down (gravityY = -9.5) -> rejected
    val upsideDown = ChopGestureDetector(hasGyroscope = true, initialSensitivity = Sensitivity.HIGH)
    upsideDown.onGravitySample(0f, -9.5f, 1.0f)
    upsideDown.onGyroscopeSample(0f, 0f, 4.0f, 100 * ms)
    assertFalse(upsideDown.onLinearAccelerationSample(18f, 0f, 0f, 105 * ms))
    assertFalse(upsideDown.onLinearAccelerationSample(-6f, 0f, 0f, 190 * ms))
    upsideDown.onGyroscopeSample(0f, 0f, 4.0f, 295 * ms)
    assertFalse(upsideDown.onLinearAccelerationSample(18f, 0f, 0f, 300 * ms))
    assertFalse(upsideDown.hasPendingConfirmation())

    // 3. Lengthwise Y-axis piston shaking -> rejected
    val lengthwise = ChopGestureDetector(hasGyroscope = false, initialSensitivity = Sensitivity.HIGH)
    lengthwise.onGravitySample(0f, 9.8f, 0f)
    assertFalse(lengthwise.onLinearAccelerationSample(1f, 20f, 1f, 100 * ms))
    assertFalse(lengthwise.onLinearAccelerationSample(0f, -10f, 0f, 200 * ms))
    assertFalse(lengthwise.onLinearAccelerationSample(1f, 20f, 1f, 300 * ms))
    assertFalse(lengthwise.hasPendingConfirmation())

    // 4. Camera-twist around Y axis -> rejected
    val cameraTwist = ChopGestureDetector(hasGyroscope = true, initialSensitivity = Sensitivity.MEDIUM)
    cameraTwist.onGravitySample(8.5f, 3.0f, 0f)
    cameraTwist.onGyroscopeSample(0.2f, 8.0f, 2.0f, 100 * ms)
    assertFalse(cameraTwist.onLinearAccelerationSample(14f, 0f, 0f, 105 * ms))
    assertFalse(cameraTwist.onLinearAccelerationSample(-4f, 0f, 0f, 190 * ms))
    cameraTwist.onGyroscopeSample(0.2f, 8.0f, 2.0f, 295 * ms)
    assertFalse(cameraTwist.onLinearAccelerationSample(14f, 0f, 0f, 300 * ms))
    assertFalse(cameraTwist.hasPendingConfirmation())

    // 5. Single hard shake with opposite rebound -> rejected
    val singleShake = ChopGestureDetector(hasGyroscope = false, initialSensitivity = Sensitivity.MEDIUM)
    singleShake.onGravitySample(8.8f, 2.5f, 0f)
    assertFalse(singleShake.onLinearAccelerationSample(18f, 0f, 0f, 100 * ms))
    assertFalse(singleShake.onLinearAccelerationSample(-18f, 0f, 0f, 220 * ms))
    assertFalse(singleShake.onLinearAccelerationSample(0f, 0f, 0f, 320 * ms))
    assertFalse(singleShake.hasPendingConfirmation())

    // 6. Continuous wild shaking (3rd peak inside settle window) -> cancelled
    val wildShake = ChopGestureDetector(hasGyroscope = false, initialSensitivity = Sensitivity.MEDIUM)
    wildShake.onGravitySample(8.8f, 2.5f, 0f)
    wildShake.onLinearAccelerationSample(14f, 0f, 0f, 100 * ms)
    wildShake.onLinearAccelerationSample(-5f, 0f, 0f, 180 * ms)
    wildShake.onLinearAccelerationSample(14f, 0f, 0f, 280 * ms)
    assertTrue(wildShake.hasPendingConfirmation())
    assertFalse(wildShake.onLinearAccelerationSample(14f, 0f, 0f, 400 * ms))
    assertFalse(wildShake.hasPendingConfirmation())
    assertFalse(wildShake.checkPendingConfirmation(500 * ms))
  }

  @Test
  fun sensitivityThresholds_areStrictlyMonotonicFromVeryLowToVeryHigh() {
    val levels = Sensitivity.entries
    for (i in 0 until levels.lastIndex) {
      val lower = ChopGestureDetector.thresholdsFor(levels[i])
      val higher = ChopGestureDetector.thresholdsFor(levels[i + 1])
      assertTrue(lower.accelPeakThreshold > higher.accelPeakThreshold)
      assertTrue(lower.gyroPeakThreshold > higher.gyroPeakThreshold)

      val lowerTap = TapGestureDetector.thresholdsFor(levels[i])
      val higherTap = TapGestureDetector.thresholdsFor(levels[i + 1])
      assertTrue(lowerTap.tapImpulseThreshold > higherTap.tapImpulseThreshold)
      assertTrue(lowerTap.tapJerkThreshold > higherTap.tapJerkThreshold)
    }
  }

  @Test
  fun tapDetector_firesDoubleTapImmediatelyAndDisambiguatesTripleTap() {
    val detector = TapGestureDetector(hasGyroscope = true, initialSensitivity = Sensitivity.MEDIUM)
    detector.updateConfig(Sensitivity.MEDIUM, tripleTapAssigned = false)

    detector.onGyroscopeSample(0.1f, 0.1f, 0.1f, 90 * ms)
    assertEquals(TapGestureDetector.TapResult.NONE, detector.onLinearAccelerationSample(0f, 0f, 0.1f, 90 * ms))
    assertEquals(TapGestureDetector.TapResult.NONE, detector.onLinearAccelerationSample(0.3f, 0.2f, 10.5f, 100 * ms))
    assertEquals(TapGestureDetector.TapResult.NONE, detector.onLinearAccelerationSample(0.1f, 0.1f, 0.2f, 140 * ms))
    assertEquals(
      TapGestureDetector.TapResult.DOUBLE_TAP,
      detector.onLinearAccelerationSample(0.3f, 0.2f, 10.5f, 270 * ms),
    )

    detector.updateConfig(Sensitivity.MEDIUM, tripleTapAssigned = true)
    val t0 = 2000 * ms
    detector.onLinearAccelerationSample(0f, 0f, 0.1f, t0 - 10 * ms)
    detector.onLinearAccelerationSample(0f, 0f, 10.5f, t0)
    detector.onLinearAccelerationSample(0f, 0f, 0.1f, t0 + 40 * ms)
    assertEquals(TapGestureDetector.TapResult.NONE, detector.onLinearAccelerationSample(0f, 0f, 10.5f, t0 + 180 * ms))
    assertTrue(detector.hasPendingDoubleTap())
    detector.onLinearAccelerationSample(0f, 0f, 0.1f, t0 + 220 * ms)
    assertEquals(
      TapGestureDetector.TapResult.TRIPLE_TAP,
      detector.onLinearAccelerationSample(0f, 0f, 10.5f, t0 + 360 * ms),
    )
  }

  @Test
  fun shortcutAction_roundTripSerializationIncludesScreenshots() {
    val samples =
      listOf(
        ShortcutAction.None,
        ShortcutAction.ToggleFlashlight,
        ShortcutAction.TakeScreenshot,
        ShortcutAction.LongScreenshot,
        ShortcutAction.OpenQuickSettings,
        ShortcutAction.OpenSystemSettings,
        ShortcutAction.LaunchApp("com.foo.bar", "Foo | 100% App"),
        ShortcutAction.LaunchActivity("com.foo.bar", "com.foo.bar.Main", "Camera | Quick"),
        ShortcutAction.DeviceControl(DeviceControlType.TOGGLE_DND),
        ShortcutAction.SystemIntent(SystemIntentType.INTERNET_PANEL),
        ShortcutAction.AppShortcut("intent:#Intent;action=android.intent.action.SET_TIMER;end", "Timer | 50%"),
      )

    for (action in samples) {
      val serialized = action.serialize()
      val deserialized = ShortcutAction.deserialize(serialized)
      assertEquals(action, deserialized)
    }
  }
}
