package com.example.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.Sensitivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
  uiState: GestureTorchUiState,
  onToggleGestures: (Boolean) -> Unit,
  onSelectSensitivity: (Sensitivity) -> Unit,
  onPermissionResult: () -> Unit,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission(),
    ) {
      onPermissionResult()
    }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge,
          )
        },
        navigationIcon = {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier.testTag("settings_back_button"),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = stringResource(R.string.cd_navigate_back),
            )
          }
        },
        colors =
          TopAppBarDefaults.topAppBarColors(
            containerColor = MaterialTheme.colorScheme.background,
            scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          ),
      )
    },
  ) { innerPadding ->
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(innerPadding),
      contentAlignment = Alignment.TopCenter,
    ) {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .widthIn(max = 600.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp),
      ) {
        // 1. Gesture Enable / Disable
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = stringResource(R.string.settings_gesture_detection),
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
            Switch(
              checked = uiState.preferences.gesturesEnabled,
              onCheckedChange = onToggleGestures,
              enabled = uiState.hardware.hasAccelerometer,
              modifier = Modifier.testTag("settings_gesture_switch"),
            )
          }
        }

        // 2. Gesture Detection Sensitivity
        SensitivitySelectorSection(
          selectedSensitivity = uiState.preferences.sensitivity,
          onSelectSensitivity = onSelectSensitivity,
        )

        // 3. Background Service Status
        Column(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = stringResource(R.string.settings_service_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
          )
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(modifier = Modifier.fillMaxWidth()) {
              StatusInfoRow(
                title = stringResource(R.string.settings_service_section),
                value =
                  if (uiState.isServiceRunning) {
                    stringResource(R.string.settings_service_running)
                  } else {
                    stringResource(R.string.settings_service_stopped)
                  },
                isPositive = uiState.isServiceRunning,
              )
              SettingsDivider()
              val hwParts = buildList {
                if (uiState.hardware.hasAccelerometer) add("Accelerometer")
                if (uiState.hardware.hasGyroscope) add("Gyroscope")
                if (uiState.hardware.hasFlash) add("Flash")
              }
              StatusInfoRow(
                title = stringResource(R.string.settings_hardware_summary),
                value = hwParts.ifEmpty { listOf("Unavailable") }.joinToString(" · "),
                isPositive = uiState.hardware.hasAccelerometer && uiState.hardware.hasFlash,
              )
              SettingsDivider()
              PermissionActionRow(
                title = stringResource(R.string.settings_battery_optimization),
                statusText =
                  if (uiState.permissions.batteryUnrestricted) {
                    stringResource(R.string.settings_battery_unrestricted)
                  } else {
                    stringResource(R.string.settings_battery_optimized)
                  },
                isGranted = uiState.permissions.batteryUnrestricted,
                onClick = {
                  launchSettingsIntent(
                    context,
                    Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS),
                  )
                },
                modifier = Modifier.testTag("battery_optimization_row"),
              )
            }
          }
        }

        // 4. Required Permissions Status
        Column(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = stringResource(R.string.settings_permissions_section),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp, bottom = 8.dp),
          )
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(modifier = Modifier.fillMaxWidth()) {
              if (uiState.permissions.notificationsRequired) {
                PermissionActionRow(
                  title = stringResource(R.string.perm_notifications),
                  statusText =
                    if (uiState.permissions.notificationsGranted) {
                      stringResource(R.string.perm_granted)
                    } else {
                      stringResource(R.string.perm_required)
                    },
                  isGranted = uiState.permissions.notificationsGranted,
                  onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                      if (uiState.permissions.notificationsGranted) {
                        launchSettingsIntent(
                          context,
                          Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).apply {
                            putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                          },
                        )
                      } else {
                        notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                      }
                    }
                  },
                  modifier = Modifier.testTag("perm_notifications_row"),
                )
                SettingsDivider()
              }

              PermissionActionRow(
                title = stringResource(R.string.perm_accessibility),
                statusText =
                  if (uiState.permissions.accessibilityEnabled) {
                    stringResource(R.string.perm_granted)
                  } else {
                    stringResource(R.string.perm_optional_off)
                  },
                isGranted = uiState.permissions.accessibilityEnabled,
                onClick = {
                  launchSettingsIntent(context, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                },
                modifier = Modifier.testTag("perm_accessibility_row"),
              )
              SettingsDivider()

              PermissionActionRow(
                title = stringResource(R.string.perm_dnd),
                statusText =
                  if (uiState.permissions.dndAccessGranted) {
                    stringResource(R.string.perm_granted)
                  } else {
                    stringResource(R.string.perm_optional_off)
                  },
                isGranted = uiState.permissions.dndAccessGranted,
                onClick = {
                  launchSettingsIntent(
                    context,
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS),
                  )
                },
                modifier = Modifier.testTag("perm_dnd_row"),
              )
              SettingsDivider()

              PermissionActionRow(
                title = stringResource(R.string.perm_write_settings),
                statusText =
                  if (uiState.permissions.writeSettingsGranted) {
                    stringResource(R.string.perm_granted)
                  } else {
                    stringResource(R.string.perm_optional_off)
                  },
                isGranted = uiState.permissions.writeSettingsGranted,
                onClick = {
                  launchSettingsIntent(
                    context,
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                      data = Uri.parse("package:${context.packageName}")
                    },
                  )
                },
                modifier = Modifier.testTag("perm_write_settings_row"),
              )
              SettingsDivider()
              PermissionActionRow(
                title = stringResource(R.string.pin_long_screenshot_title),
                statusText = stringResource(R.string.pin_long_screenshot_subtitle),
                isGranted = false,
                onClick = { pinLongScreenshotShortcut(context) },
                modifier = Modifier.testTag("pin_long_screenshot_row"),
              )
            }
          }
        }

        // Creator credit footer
        Box(
          modifier =
            Modifier
              .fillMaxWidth()
              .padding(top = 4.dp, bottom = 16.dp),
          contentAlignment = Alignment.Center,
        ) {
          Text(
            text = stringResource(R.string.settings_created_by),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("creator_credit_text"),
          )
        }
      }
    }
  }
}

@Composable
private fun StatusInfoRow(
  title: String,
  value: String,
  isPositive: Boolean,
) {
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .padding(horizontal = 20.dp, vertical = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(
      text = title,
      style = MaterialTheme.typography.bodyLarge,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
    Spacer(modifier = Modifier.width(12.dp))
    Text(
      text = value,
      style = MaterialTheme.typography.bodyMedium,
      color =
        if (isPositive) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun PermissionActionRow(
  title: String,
  statusText: String,
  isGranted: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .clickable(onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = statusText,
        style = MaterialTheme.typography.bodySmall,
        color =
          if (isGranted) MaterialTheme.colorScheme.primary
          else MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Icon(
      imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun SettingsDivider() {
  HorizontalDivider(
    modifier = Modifier.padding(horizontal = 20.dp),
    thickness = 1.dp,
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
  )
}

private fun launchSettingsIntent(context: Context, intent: Intent) {
  try {
    context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
  } catch (_: Exception) {
    try {
      context.startActivity(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
          data = Uri.parse("package:${context.packageName}")
          addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
      )
    } catch (_: Exception) {
      // No settings activity available
    }
  }
}

private fun pinLongScreenshotShortcut(context: Context) {
  try {
    val shortcutManager = context.getSystemService(android.content.pm.ShortcutManager::class.java)
    if (shortcutManager != null && shortcutManager.isRequestPinShortcutSupported) {
      val shortcutIntent =
        Intent(context, com.example.service.ShortcutTrampolineActivity::class.java).apply {
          action = com.example.service.ShortcutTrampolineActivity.ACTION_LONG_SCREENSHOT
        }
      val iconBitmap = android.graphics.Bitmap.createBitmap(192, 192, android.graphics.Bitmap.Config.ARGB_8888)
      val canvas = android.graphics.Canvas(iconBitmap)
      canvas.drawColor(0xFF1B1F26.toInt())
      val drawable = androidx.core.content.ContextCompat.getDrawable(context, R.drawable.ic_long_screenshot)
      drawable?.let {
        it.setTint(0xFFFFB300.toInt())
        it.setBounds(48, 48, 144, 144)
        it.draw(canvas)
      }
      val pinInfo =
        android.content.pm.ShortcutInfo.Builder(context, "pinned_long_screenshot")
          .setShortLabel(context.getString(R.string.shortcut_long_screenshot_short))
          .setLongLabel(context.getString(R.string.action_long_screenshot))
          .setIcon(android.graphics.drawable.Icon.createWithAdaptiveBitmap(iconBitmap))
          .setIntent(shortcutIntent)
          .build()
      shortcutManager.requestPinShortcut(pinInfo, null)
    } else {
      android.widget.Toast.makeText(
        context,
        context.getString(R.string.pin_shortcut_unsupported),
        android.widget.Toast.LENGTH_SHORT,
      ).show()
    }
  } catch (_: Exception) {
    android.widget.Toast.makeText(
      context,
      context.getString(R.string.pin_shortcut_unsupported),
      android.widget.Toast.LENGTH_SHORT,
    ).show()
  }
}
