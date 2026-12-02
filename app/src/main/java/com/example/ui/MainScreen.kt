package com.example.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.GestureSlot
import com.example.model.Sensitivity

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainScreen(
  uiState: GestureTorchUiState,
  onToggleGestures: (Boolean) -> Unit,
  onToggleFlashlightDirect: () -> Unit,
  onSelectSensitivity: (Sensitivity) -> Unit,
  onConfigureShortcut: (GestureSlot) -> Unit,
  onOpenSettings: () -> Unit,
  onPermissionResult: () -> Unit,
) {
  val context = LocalContext.current
  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission(),
    ) {
      onPermissionResult()
      onToggleGestures(true)
    }

  val handleGestureSwitchChange: (Boolean) -> Unit = { enabled ->
    if (enabled &&
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      !uiState.permissions.notificationsGranted
    ) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      onToggleGestures(enabled)
    }
  }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineSmall,
          )
        },
        actions = {
          IconButton(
            onClick = onOpenSettings,
            modifier = Modifier.testTag("settings_button"),
          ) {
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = stringResource(R.string.cd_settings),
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
        // 1. Main Chop-Chop Flashlight Toggle Surface
        val isTorchOn = uiState.torchState.isTorchOn
        val isEnabled = uiState.preferences.gesturesEnabled
        val heroContainerColor by
          animateColorAsState(
            targetValue =
              when {
                isTorchOn -> MaterialTheme.colorScheme.primaryContainer
                isEnabled -> MaterialTheme.colorScheme.surfaceContainerHigh
                else -> MaterialTheme.colorScheme.surfaceContainerLow
              },
            label = "hero_surface_color",
          )
        val iconBadgeColor by
          animateColorAsState(
            targetValue =
              when {
                isTorchOn -> MaterialTheme.colorScheme.primary
                isEnabled -> MaterialTheme.colorScheme.primaryContainer
                else -> MaterialTheme.colorScheme.surfaceContainerHighest
              },
            label = "torch_badge_color",
          )
        val iconTintColor by
          animateColorAsState(
            targetValue =
              when {
                isTorchOn -> MaterialTheme.colorScheme.onPrimary
                isEnabled -> MaterialTheme.colorScheme.onPrimaryContainer
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            label = "torch_icon_tint",
          )

        val statusText =
          when {
            !uiState.hardware.hasAccelerometer -> stringResource(R.string.status_no_sensor)
            !uiState.hardware.hasFlash -> stringResource(R.string.status_no_flash)
            !uiState.torchState.isAvailable -> stringResource(R.string.status_camera_busy)
            isTorchOn -> stringResource(R.string.status_torch_on)
            isEnabled -> stringResource(R.string.status_active)
            else -> stringResource(R.string.status_paused)
          }

        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(24.dp),
          color = heroContainerColor,
          tonalElevation = if (isEnabled) 2.dp else 0.dp,
        ) {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Surface(
              onClick = onToggleFlashlightDirect,
              enabled = uiState.hardware.hasFlash && uiState.torchState.isAvailable,
              shape = CircleShape,
              color = iconBadgeColor,
              modifier =
                Modifier
                  .size(52.dp)
                  .testTag("direct_torch_button"),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  painter =
                    painterResource(
                      if (isTorchOn) R.drawable.ic_flashlight_on else R.drawable.ic_flashlight_off
                    ),
                  contentDescription = stringResource(R.string.cd_toggle_flashlight),
                  tint = iconTintColor,
                  modifier = Modifier.size(26.dp),
                )
              }
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = stringResource(R.string.chop_flashlight_title),
                style = MaterialTheme.typography.titleMedium,
                color =
                  if (isTorchOn) MaterialTheme.colorScheme.onPrimaryContainer
                  else MaterialTheme.colorScheme.onSurface,
              )
              Spacer(modifier = Modifier.height(2.dp))
              Text(
                text = statusText,
                style = MaterialTheme.typography.bodyMedium,
                color =
                  if (isTorchOn) MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                  else MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }

            Spacer(modifier = Modifier.width(12.dp))

            Switch(
              checked = isEnabled,
              onCheckedChange = handleGestureSwitchChange,
              enabled = uiState.hardware.hasAccelerometer,
              modifier = Modifier.testTag("gesture_enable_switch"),
            )
          }
        }

        // Compact notification permission notice only when needed on Android 13+
        if (uiState.preferences.gesturesEnabled &&
          uiState.permissions.notificationsRequired &&
          !uiState.permissions.notificationsGranted
        ) {
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
          ) {
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 16.dp, vertical = 10.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = stringResource(R.string.perm_notifications),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.weight(1f),
              )
              TextButton(
                onClick = {
                  if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                  }
                },
                modifier = Modifier.testTag("allow_notifications_button"),
              ) {
                Text(stringResource(R.string.perm_grant_action))
              }
            }
          }
        }

        // 2. Double Tap & Triple Tap Shortcuts Surface
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(modifier = Modifier.fillMaxWidth()) {
            ShortcutRow(
              iconRes = R.drawable.ic_double_tap,
              iconContentDescription = stringResource(R.string.cd_double_tap),
              title = stringResource(R.string.double_tap_title),
              selectedActionLabel =
                ActionLabelFormatter.formatAction(context, uiState.preferences.doubleTapAction),
              onClick = { onConfigureShortcut(GestureSlot.DOUBLE_TAP) },
              modifier = Modifier.testTag("double_tap_row"),
            )

            HorizontalDivider(
              modifier = Modifier.padding(horizontal = 20.dp),
              thickness = 1.dp,
              color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
            )

            ShortcutRow(
              iconRes = R.drawable.ic_triple_tap,
              iconContentDescription = stringResource(R.string.cd_triple_tap),
              title = stringResource(R.string.triple_tap_title),
              selectedActionLabel =
                ActionLabelFormatter.formatAction(context, uiState.preferences.tripleTapAction),
              onClick = { onConfigureShortcut(GestureSlot.TRIPLE_TAP) },
              modifier = Modifier.testTag("triple_tap_row"),
            )
          }
        }

        // 3. Sensor Sensitivity Selector
        SensitivitySelectorSection(
          selectedSensitivity = uiState.preferences.sensitivity,
          onSelectSensitivity = onSelectSensitivity,
        )
      }
    }
  }
}

@Composable
private fun ShortcutRow(
  iconRes: Int,
  iconContentDescription: String,
  title: String,
  selectedActionLabel: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .clickable(onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 18.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Surface(
      shape = CircleShape,
      color = MaterialTheme.colorScheme.surfaceContainerHigh,
      modifier = Modifier.size(40.dp),
    ) {
      Box(contentAlignment = Alignment.Center) {
        Icon(
          painter = painterResource(iconRes),
          contentDescription = iconContentDescription,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(22.dp),
        )
      }
    }

    Spacer(modifier = Modifier.width(16.dp))

    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = selectedActionLabel,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }

    Icon(
      imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
      contentDescription = stringResource(R.string.cd_chevron),
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
fun SensitivitySelectorSection(
  selectedSensitivity: Sensitivity,
  onSelectSensitivity: (Sensitivity) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  Surface(
    modifier = modifier.fillMaxWidth(),
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 18.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          painter = painterResource(R.drawable.ic_tune),
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(20.dp),
        )
        Spacer(modifier = Modifier.width(10.dp))
        Text(
          text = stringResource(R.string.sensitivity_title),
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        Surface(
          shape = RoundedCornerShape(12.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = ActionLabelFormatter.formatSensitivity(context, selectedSensitivity),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }

      Spacer(modifier = Modifier.height(10.dp))

      androidx.compose.material3.Slider(
        value = selectedSensitivity.stepIndex.toFloat(),
        onValueChange = { raw ->
          val next = Sensitivity.fromStepIndex(kotlin.math.round(raw).toInt())
          if (next != selectedSensitivity) {
            onSelectSensitivity(next)
          }
        },
        valueRange = 0f..4f,
        steps = 3,
        modifier =
          Modifier
            .fillMaxWidth()
            .testTag("sensitivity_selector"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = stringResource(R.string.sensitivity_low),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier =
            Modifier
              .clickable { onSelectSensitivity(Sensitivity.LOW) }
              .testTag("sensitivity_low"),
        )
        Text(
          text = stringResource(R.string.sensitivity_medium),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier =
            Modifier
              .clickable { onSelectSensitivity(Sensitivity.MEDIUM) }
              .testTag("sensitivity_medium"),
        )
        Text(
          text = stringResource(R.string.sensitivity_high),
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier =
            Modifier
              .clickable { onSelectSensitivity(Sensitivity.HIGH) }
              .testTag("sensitivity_high"),
        )
      }
    }
  }
}
