package com.example.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import android.provider.AlarmClock
import android.provider.MediaStore
import android.provider.Settings
import com.example.R
import com.example.model.BuiltinShortcutOption
import com.example.model.ExportedActivityInfo
import com.example.model.InstalledAppInfo
import com.example.model.ShortcutProviderInfo
import com.example.model.SystemIntentType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class AppQueryRepository(private val context: Context) {

  private val packageManager: PackageManager = context.packageManager

  suspend fun loadLaunchableApps(): List<InstalledAppInfo> =
    withContext(Dispatchers.IO) {
      val mainIntent =
        Intent(Intent.ACTION_MAIN, null).apply {
          addCategory(Intent.CATEGORY_LAUNCHER)
        }
      val resolved = queryActivitiesCompat(mainIntent)
      val ownPackage = context.packageName
      resolved
        .mapNotNull { info ->
          val pkg = info.activityInfo?.packageName ?: return@mapNotNull null
          if (pkg == ownPackage) return@mapNotNull null
          val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
          InstalledAppInfo(packageName = pkg, label = label.ifEmpty { pkg })
        }
        .distinctBy { it.packageName }
        .sortedBy { it.label.lowercase() }
    }

  suspend fun loadExportedActivities(packageName: String): List<ExportedActivityInfo> =
    withContext(Dispatchers.IO) {
      try {
        val packageInfo =
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            packageManager.getPackageInfo(
              packageName,
              PackageManager.PackageInfoFlags.of(PackageManager.GET_ACTIVITIES.toLong()),
            )
          } else {
            @Suppress("DEPRECATION")
            packageManager.getPackageInfo(packageName, PackageManager.GET_ACTIVITIES)
          }
        val activities = packageInfo.activities ?: return@withContext emptyList()
        activities
          .filter { act -> act.exported && act.enabled && act.permission.isNullOrEmpty() }
          .map { act ->
            val rawLabel = act.loadLabel(packageManager)?.toString()?.trim().orEmpty()
            val simpleClass = act.name.substringAfterLast('.')
            val displayLabel =
              if (rawLabel.isNotEmpty() && !rawLabel.equals(packageName, ignoreCase = true)) {
                "$rawLabel ($simpleClass)"
              } else {
                simpleClass
              }
            ExportedActivityInfo(
              packageName = packageName,
              className = act.name,
              label = displayLabel,
            )
          }
          .distinctBy { it.className }
          .sortedBy { it.label.lowercase() }
      } catch (_: Exception) {
        emptyList()
      }
    }

  suspend fun loadShortcutProviders(): List<ShortcutProviderInfo> =
    withContext(Dispatchers.IO) {
      val intent = Intent(Intent.ACTION_CREATE_SHORTCUT)
      queryActivitiesCompat(intent)
        .mapNotNull { info ->
          val act = info.activityInfo ?: return@mapNotNull null
          if (!act.exported) return@mapNotNull null
          val label = info.loadLabel(packageManager)?.toString()?.trim().orEmpty()
          ShortcutProviderInfo(
            packageName = act.packageName,
            className = act.name,
            label = label.ifEmpty { act.name.substringAfterLast('.') },
          )
        }
        .distinctBy { "${it.packageName}/${it.className}" }
        .sortedBy { it.label.lowercase() }
    }

  suspend fun loadBuiltinShortcuts(): List<BuiltinShortcutOption> =
    withContext(Dispatchers.IO) {
      val candidates =
        listOf(
          Triple(
            "new_timer",
            context.getString(R.string.shortcut_new_timer),
            Intent(AlarmClock.ACTION_SET_TIMER),
          ),
          Triple(
            "new_alarm",
            context.getString(R.string.shortcut_new_alarm),
            Intent(AlarmClock.ACTION_SET_ALARM),
          ),
          Triple(
            "voice_command",
            context.getString(R.string.shortcut_voice_command),
            Intent(Intent.ACTION_VOICE_COMMAND),
          ),
        )
      candidates.mapNotNull { (id, label, intent) ->
        if (intent.resolveActivity(packageManager) != null) {
          BuiltinShortcutOption(
            id = id,
            label = label,
            intentUri = intent.toUri(Intent.URI_INTENT_SCHEME),
          )
        } else {
          null
        }
      }
    }

  suspend fun loadAvailableSystemIntents(): List<SystemIntentType> =
    withContext(Dispatchers.IO) {
      SystemIntentType.entries.filter { type ->
        val intent = buildSystemIntent(type)
        intent.resolveActivity(packageManager) != null
      }
    }

  fun loadAppIcon(packageName: String): Drawable? =
    try {
      packageManager.getApplicationIcon(packageName)
    } catch (_: Exception) {
      null
    }

  private fun queryActivitiesCompat(intent: Intent) =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      packageManager.queryIntentActivities(
        intent,
        PackageManager.ResolveInfoFlags.of(0L),
      )
    } else {
      @Suppress("DEPRECATION")
      packageManager.queryIntentActivities(intent, 0)
    }

  companion object {
    fun buildSystemIntent(type: SystemIntentType): Intent =
      when (type) {
        SystemIntentType.CAMERA -> Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA)
        SystemIntentType.DIALER -> Intent(Intent.ACTION_DIAL)
        SystemIntentType.ALARMS -> Intent(AlarmClock.ACTION_SHOW_ALARMS)
        SystemIntentType.INTERNET_PANEL ->
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
          } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
          }
        SystemIntentType.VOLUME_PANEL ->
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_VOLUME)
          } else {
            Intent(Settings.ACTION_SOUND_SETTINGS)
          }
        SystemIntentType.BLUETOOTH -> Intent(Settings.ACTION_BLUETOOTH_SETTINGS)
        SystemIntentType.BATTERY -> Intent(Intent.ACTION_POWER_USAGE_SUMMARY)
      }
  }
}
