package com.example.hardware

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.widget.Toast
import androidx.annotation.RequiresApi
import androidx.core.app.NotificationCompat
import com.example.R
import com.example.service.GestureAccessibilityService
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * Captures a scrolling ("long") screenshot on Android 11+ (API 30+) by coordinating
 * AccessibilityService.takeScreenshot() and smooth scroll gestures, performing all pixel
 * analysis off the main thread, finding high-detail overlap bands between consecutive frames,
 * stitching newly revealed content, and saving to Pictures/Screenshots via MediaStore.
 */
object LongScreenshotCapturer {

  private const val MAX_FRAMES = 5
  private const val MAX_STITCHED_HEIGHT = 10_000
  private const val SCROLL_SETTLE_DELAY_MS = 1_300L
  private const val SCREENSHOT_CHANNEL_ID = "gesture_torch_screenshots"
  private const val SCREENSHOT_NOTIFICATION_ID = 2005

  @RequiresApi(Build.VERSION_CODES.R)
  suspend fun captureAndSave(service: GestureAccessibilityService): Uri? {
    val context = service.applicationContext
    val frames = mutableListOf<Bitmap>()

    try {
      showToast(context, context.getString(R.string.toast_long_screenshot_started))

      val firstFrame = service.captureScreenBitmapWithRetry()
      if (firstFrame == null) {
        showToast(context, context.getString(R.string.toast_long_screenshot_failed))
        return null
      }
      frames.add(firstFrame)

      val screenWidth = firstFrame.width
      val screenHeight = firstFrame.height

      for (step in 1 until MAX_FRAMES) {
        val scrolled = service.dispatchScrollUp(screenWidth, screenHeight)
        if (!scrolled) break

        // Wait safely beyond Android's ~1s AccessibilityService.takeScreenshot rate limit
        delay(SCROLL_SETTLE_DELAY_MS)

        val nextFrame = service.captureScreenBitmapWithRetry() ?: break
        val previousFrame = frames.last()

        val identical =
          withContext(Dispatchers.Default) {
            isFrameVirtuallyIdentical(previousFrame, nextFrame)
          }
        if (identical) {
          nextFrame.recycle()
          break
        }
        frames.add(nextFrame)
      }

      val stitched =
        withContext(Dispatchers.Default) {
          stitchFrames(frames)
        }

      val savedUri =
        withContext(Dispatchers.IO) {
          saveBitmapToScreenshots(context, stitched)
        }

      if (stitched !== frames.firstOrNull() && !stitched.isRecycled) {
        stitched.recycle()
      }

      if (savedUri != null) {
        postSavedNotification(context, savedUri)
        showToast(context, context.getString(R.string.notification_long_screenshot_saved_title))
      } else {
        showToast(context, context.getString(R.string.toast_long_screenshot_failed))
      }
      return savedUri
    } catch (_: Throwable) {
      showToast(context, context.getString(R.string.toast_long_screenshot_failed))
      return null
    } finally {
      frames.forEach { bmp ->
        if (!bmp.isRecycled) bmp.recycle()
      }
    }
  }

  private suspend fun showToast(context: Context, message: String) {
    withContext(Dispatchers.Main) {
      try {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
      } catch (_: Exception) {
        // Ignore toast errors in restricted contexts
      }
    }
  }

  private fun isFrameVirtuallyIdentical(a: Bitmap, b: Bitmap): Boolean {
    if (a.width != b.width || a.height != b.height) return false
    val w = a.width
    val h = a.height
    val top = (h * 0.16f).toInt()
    val bottom = (h * 0.86f).toInt()
    if (bottom <= top) return true

    val rowStep = ((bottom - top) / 24).coerceAtLeast(1)
    val colStep = (w / 24).coerceAtLeast(1)

    var totalDiff = 0L
    var samples = 0
    var y = top
    while (y < bottom) {
      var x = w / 8
      while (x < (w * 7) / 8) {
        totalDiff += pixelLumaDiff(a.getPixel(x, y), b.getPixel(x, y))
        samples++
        x += colStep
      }
      y += rowStep
    }
    if (samples == 0) return true
    return (totalDiff.toFloat() / samples) < 3.5f
  }

  private fun stitchFrames(frames: List<Bitmap>): Bitmap {
    if (frames.isEmpty()) throw IllegalArgumentException("No frames to stitch")
    if (frames.size == 1) {
      return frames[0].copy(Bitmap.Config.ARGB_8888, false)
    }

    val width = frames[0].width
    val height = frames[0].height
    val topChrome = (height * 0.14f).toInt()
    val bottomChrome = (height * 0.10f).toInt()
    val contentEndY = (height - bottomChrome).coerceAtLeast(topChrome + 1)

    data class Slice(val bitmap: Bitmap, val srcTop: Int, val srcBottom: Int)

    val slices = mutableListOf<Slice>()
    slices.add(Slice(frames[0], 0, contentEndY))
    var totalHeight = contentEndY

    for (i in 1 until frames.size) {
      val prev = frames[i - 1]
      val curr = frames[i]
      val newContentStartY = findNewContentStartRow(prev, curr, topChrome, contentEndY)
      val srcTop =
        newContentStartY?.coerceIn(topChrome, contentEndY)
          ?: (topChrome + ((contentEndY - topChrome) * 0.42f).toInt()).coerceAtMost(contentEndY)

      val sliceHeight = (contentEndY - srcTop).coerceAtLeast(0)
      if (sliceHeight <= 16) continue
      if (totalHeight + sliceHeight + bottomChrome > MAX_STITCHED_HEIGHT) {
        val remaining = (MAX_STITCHED_HEIGHT - bottomChrome - totalHeight).coerceAtLeast(0)
        if (remaining > 16) {
          slices.add(Slice(curr, srcTop, srcTop + remaining))
          totalHeight += remaining
        }
        break
      }
      slices.add(Slice(curr, srcTop, contentEndY))
      totalHeight += sliceHeight
    }

    val lastFrame = frames.last()
    if (bottomChrome > 0 && contentEndY < height) {
      slices.add(Slice(lastFrame, contentEndY, height))
      totalHeight += (height - contentEndY)
    }

    val result = Bitmap.createBitmap(width, totalHeight.coerceAtLeast(1), Bitmap.Config.ARGB_8888)
    val canvas = Canvas(result)
    var dstY = 0
    for (slice in slices) {
      val h = slice.srcBottom - slice.srcTop
      if (h <= 0) continue
      val srcRect = Rect(0, slice.srcTop, width, slice.srcBottom)
      val dstRect = Rect(0, dstY, width, dstY + h)
      canvas.drawBitmap(slice.bitmap, srcRect, dstRect, null)
      dstY += h
    }
    return result
  }

  /**
   * Selects a high-detail horizontal template band in the lower half of [prev] (avoiding uniform
   * blank strips that falsely match everywhere), locates where that band scrolled up to in [curr],
   * and returns the exact Y row in [curr] corresponding to [contentEndY] in [prev].
   */
  private fun findNewContentStartRow(
    prev: Bitmap,
    curr: Bitmap,
    topChrome: Int,
    contentEndY: Int,
  ): Int? {
    val width = prev.width
    val bandHeight = 44.coerceAtMost((contentEndY - topChrome) / 5).coerceAtLeast(12)
    val sampleCols = IntArray(24) { idx ->
      val frac = 0.08f + (0.84f * idx / 23f)
      (width * frac).toInt().coerceIn(0, width - 1)
    }
    val bandRowOffsets = intArrayOf(0, bandHeight / 3, (bandHeight * 2) / 3, bandHeight - 1)

    // Pick the highest-contrast band in the lower 45% of prev's content area
    val searchTemplateMin = (topChrome + ((contentEndY - topChrome) * 0.50f).toInt())
    val searchTemplateMax = (contentEndY - bandHeight).coerceAtLeast(searchTemplateMin)
    var bestTemplateTop = searchTemplateMax
    var bestVariance = -1L

    var tY = searchTemplateMax
    while (tY >= searchTemplateMin) {
      var variance = 0L
      val midRow = tY + bandHeight / 2
      var prevLuma = luma(prev.getPixel(sampleCols[0], midRow))
      for (c in 1 until sampleCols.size) {
        val currLuma = luma(prev.getPixel(sampleCols[c], midRow))
        variance += abs(currLuma - prevLuma)
        prevLuma = currLuma
      }
      if (variance > bestVariance) {
        bestVariance = variance
        bestTemplateTop = tY
      }
      tY -= 20
    }

    // If the region is completely blank (no visual edges), use fallback crop
    if (bestVariance < 60L) return null

    val templatePixels = IntArray(bandRowOffsets.size * sampleCols.size)
    var pIdx = 0
    for (rOff in bandRowOffsets) {
      val y = bestTemplateTop + rOff
      for (x in sampleCols) {
        templatePixels[pIdx++] = prev.getPixel(x, y)
      }
    }

    // The template must have moved UPWARD in curr (candY < bestTemplateTop - 24)
    val maxSearchY = (bestTemplateTop - 24).coerceAtLeast(topChrome)
    if (maxSearchY <= topChrome) return null

    fun evaluateCandidate(candY: Int): Float {
      var diff = 0L
      var idx = 0
      for (rOff in bandRowOffsets) {
        val y = candY + rOff
        for (x in sampleCols) {
          diff += pixelLumaDiff(templatePixels[idx++], curr.getPixel(x, y))
        }
      }
      return diff.toFloat() / templatePixels.size
    }

    var bestY = -1
    var bestScore = Float.MAX_VALUE
    var y = topChrome
    while (y <= maxSearchY) {
      val score = evaluateCandidate(y)
      if (score < bestScore) {
        bestScore = score
        bestY = y
      }
      y += 4
    }

    if (bestY < 0) return null

    val fineStart = (bestY - 4).coerceAtLeast(topChrome)
    val fineEnd = (bestY + 4).coerceAtMost(maxSearchY)
    for (fy in fineStart..fineEnd) {
      val score = evaluateCandidate(fy)
      if (score < bestScore) {
        bestScore = score
        bestY = fy
      }
    }

    if (bestScore > 20.0f) return null

    // Scroll delta = bestTemplateTop - bestY; new content begins at contentEndY - scrollDelta
    val scrollDelta = bestTemplateTop - bestY
    return (contentEndY - scrollDelta).coerceIn(topChrome, contentEndY)
  }

  private fun luma(pixel: Int): Int {
    val r = (pixel shr 16) and 0xFF
    val g = (pixel shr 8) and 0xFF
    val b = pixel and 0xFF
    return (r + g + b) / 3
  }

  private fun pixelLumaDiff(p1: Int, p2: Int): Int {
    val r1 = (p1 shr 16) and 0xFF
    val g1 = (p1 shr 8) and 0xFF
    val b1 = p1 and 0xFF
    val r2 = (p2 shr 16) and 0xFF
    val g2 = (p2 shr 8) and 0xFF
    val b2 = p2 and 0xFF
    return (abs(r1 - r2) + abs(g1 - g2) + abs(b1 - b2)) / 3
  }

  private fun saveBitmapToScreenshots(context: Context, bitmap: Bitmap): Uri? {
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val fileName = "GestureTorch_Long_$timestamp.png"
    val resolver = context.contentResolver

    val values =
      ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
          put(
            MediaStore.Images.Media.RELATIVE_PATH,
            "${Environment.DIRECTORY_PICTURES}/Screenshots",
          )
          put(MediaStore.Images.Media.IS_PENDING, 1)
        }
      }

    val uri =
      try {
        resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
      } catch (_: Exception) {
        null
      } ?: return null

    return try {
      resolver.openOutputStream(uri)?.use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
      }
      if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
      }
      uri
    } catch (_: Exception) {
      try {
        resolver.delete(uri, null, null)
      } catch (_: Exception) {
        // Ignore cleanup errors
      }
      null
    }
  }

  private fun postSavedNotification(context: Context, uri: Uri) {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
    val channel =
      NotificationChannel(
        SCREENSHOT_CHANNEL_ID,
        context.getString(R.string.action_long_screenshot),
        NotificationManager.IMPORTANCE_DEFAULT,
      )
    nm.createNotificationChannel(channel)

    val viewIntent =
      Intent(Intent.ACTION_VIEW).apply {
        setDataAndType(uri, "image/png")
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
      }
    val pendingIntent =
      PendingIntent.getActivity(
        context,
        SCREENSHOT_NOTIFICATION_ID,
        viewIntent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val notification =
      NotificationCompat.Builder(context, SCREENSHOT_CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_long_screenshot)
        .setContentTitle(context.getString(R.string.notification_long_screenshot_saved_title))
        .setContentText(context.getString(R.string.notification_long_screenshot_saved_text))
        .setAutoCancel(true)
        .setContentIntent(pendingIntent)
        .build()

    try {
      nm.notify(SCREENSHOT_NOTIFICATION_ID, notification)
    } catch (_: SecurityException) {
      // Ignore if POST_NOTIFICATIONS is not granted
    }
  }
}
