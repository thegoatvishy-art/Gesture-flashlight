package com.example.ui

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.example.R
import com.example.data.AppQueryRepository
import com.example.model.DeviceControlType
import com.example.model.GestureSlot
import com.example.model.InstalledAppInfo
import com.example.model.PermissionStatus
import com.example.model.ShortcutAction
import com.example.model.SystemIntentType

private enum class ConfigStep {
  ACTION_LIST,
  PICK_APP,
  PICK_APP_FOR_ACTIVITY,
  PICK_ACTIVITY,
  PICK_SHORTCUT,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShortcutConfigScreen(
  slot: GestureSlot,
  currentAction: ShortcutAction,
  permissions: PermissionStatus,
  pickerState: PickerUiState,
  appQueryRepository: AppQueryRepository,
  onLoadPickerMetadata: () -> Unit,
  onLoadActivitiesForApp: (String) -> Unit,
  onSelectAction: (ShortcutAction) -> Unit,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  var step by remember { mutableStateOf(ConfigStep.ACTION_LIST) }
  var selectedAppForActivity by remember { mutableStateOf<InstalledAppInfo?>(null) }
  var searchQuery by remember { mutableStateOf("") }

  LaunchedEffect(Unit) {
    onLoadPickerMetadata()
  }

  val shortcutCreatorLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
      if (result.resultCode == Activity.RESULT_OK) {
        val data = result.data
        @Suppress("DEPRECATION")
        val shortcutIntent = data?.getParcelableExtra<Intent>(Intent.EXTRA_SHORTCUT_INTENT)
        @Suppress("DEPRECATION")
        val shortcutName = data?.getStringExtra(Intent.EXTRA_SHORTCUT_NAME)
        if (shortcutIntent != null) {
          val uri = shortcutIntent.toUri(Intent.URI_INTENT_SCHEME)
          val label = shortcutName?.takeIf { it.isNotBlank() } ?: context.getString(R.string.action_app_shortcut)
          onSelectAction(ShortcutAction.AppShortcut(intentUri = uri, label = label))
          onNavigateBack()
        }
      }
    }

  val handleBack: () -> Unit = {
    when (step) {
      ConfigStep.ACTION_LIST -> onNavigateBack()
      ConfigStep.PICK_ACTIVITY -> step = ConfigStep.PICK_APP_FOR_ACTIVITY
      else -> {
        searchQuery = ""
        step = ConfigStep.ACTION_LIST
      }
    }
  }

  BackHandler(enabled = step != ConfigStep.ACTION_LIST) {
    handleBack()
  }

  val topBarTitle =
    when (step) {
      ConfigStep.ACTION_LIST ->
        when (slot) {
          GestureSlot.DOUBLE_TAP -> stringResource(R.string.double_tap_title)
          GestureSlot.TRIPLE_TAP -> stringResource(R.string.triple_tap_title)
        }
      ConfigStep.PICK_APP,
      ConfigStep.PICK_APP_FOR_ACTIVITY -> stringResource(R.string.select_app_title)
      ConfigStep.PICK_ACTIVITY ->
        selectedAppForActivity?.label ?: stringResource(R.string.select_activity_title)
      ConfigStep.PICK_SHORTCUT -> stringResource(R.string.select_shortcut_title)
    }

  Scaffold(
    modifier = Modifier.fillMaxSize(),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      TopAppBar(
        title = {
          Text(
            text = topBarTitle,
            style = MaterialTheme.typography.titleLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        },
        navigationIcon = {
          IconButton(
            onClick = handleBack,
            modifier = Modifier.testTag("config_back_button"),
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
      when (step) {
        ConfigStep.ACTION_LIST ->
          ActionListContent(
            currentAction = currentAction,
            permissions = permissions,
            availableIntents = pickerState.availableSystemIntents,
            onSelectAction = { action ->
              onSelectAction(action)
              onNavigateBack()
            },
            onOpenAppPicker = {
              searchQuery = ""
              step = ConfigStep.PICK_APP
            },
            onOpenActivityAppPicker = {
              searchQuery = ""
              step = ConfigStep.PICK_APP_FOR_ACTIVITY
            },
            onOpenShortcutPicker = {
              step = ConfigStep.PICK_SHORTCUT
            },
          )

        ConfigStep.PICK_APP,
        ConfigStep.PICK_APP_FOR_ACTIVITY ->
          AppPickerContent(
            apps = pickerState.installedApps,
            isLoading = pickerState.isLoadingApps,
            searchQuery = searchQuery,
            onSearchChange = { searchQuery = it },
            selectedPackage =
              when (currentAction) {
                is ShortcutAction.LaunchApp -> currentAction.packageName
                is ShortcutAction.LaunchActivity -> currentAction.packageName
                else -> null
              },
            appQueryRepository = appQueryRepository,
            onSelectApp = { app ->
              if (step == ConfigStep.PICK_APP) {
                onSelectAction(ShortcutAction.LaunchApp(app.packageName, app.label))
                onNavigateBack()
              } else {
                selectedAppForActivity = app
                onLoadActivitiesForApp(app.packageName)
                step = ConfigStep.PICK_ACTIVITY
              }
            },
          )

        ConfigStep.PICK_ACTIVITY ->
          ActivityPickerContent(
            activities = pickerState.exportedActivities,
            isLoading = pickerState.isLoadingActivities,
            selectedClassName = (currentAction as? ShortcutAction.LaunchActivity)?.className,
            onSelectActivity = { act ->
              onSelectAction(
                ShortcutAction.LaunchActivity(
                  packageName = act.packageName,
                  className = act.className,
                  label = act.label,
                )
              )
              onNavigateBack()
            },
          )

        ConfigStep.PICK_SHORTCUT ->
          ShortcutPickerContent(
            pickerState = pickerState,
            currentAction = currentAction,
            appQueryRepository = appQueryRepository,
            onSelectBuiltin = { option ->
              onSelectAction(ShortcutAction.AppShortcut(option.intentUri, option.label))
              onNavigateBack()
            },
            onLaunchProvider = { provider ->
              val intent =
                Intent(Intent.ACTION_CREATE_SHORTCUT).apply {
                  component = ComponentName(provider.packageName, provider.className)
                }
              try {
                shortcutCreatorLauncher.launch(intent)
              } catch (_: Exception) {
                // Provider rejected external shortcut creation
              }
            },
          )
      }
    }
  }
}

@Composable
private fun ActionListContent(
  currentAction: ShortcutAction,
  permissions: PermissionStatus,
  availableIntents: List<SystemIntentType>,
  onSelectAction: (ShortcutAction) -> Unit,
  onOpenAppPicker: () -> Unit,
  onOpenActivityAppPicker: () -> Unit,
  onOpenShortcutPicker: () -> Unit,
) {
  val context = LocalContext.current

  LazyColumn(
    modifier =
      Modifier
        .fillMaxWidth()
        .widthIn(max = 600.dp),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    // Primary quick actions
    item {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          ActionRadioRow(
            iconRes = R.drawable.ic_block,
            title = stringResource(R.string.action_none),
            subtitle = null,
            selected = currentAction is ShortcutAction.None,
            onClick = { onSelectAction(ShortcutAction.None) },
            modifier = Modifier.testTag("action_none"),
          )
          SectionDivider()
          ActionRadioRow(
            iconRes = R.drawable.ic_flashlight_on,
            title = stringResource(R.string.action_toggle_flashlight),
            subtitle = null,
            selected = currentAction is ShortcutAction.ToggleFlashlight,
            onClick = { onSelectAction(ShortcutAction.ToggleFlashlight) },
            modifier = Modifier.testTag("action_toggle_flashlight"),
          )
          SectionDivider()
          ActionRadioRow(
            iconRes = R.drawable.ic_screenshot,
            title = stringResource(R.string.action_take_screenshot),
            subtitle =
              if (!permissions.accessibilityEnabled) {
                stringResource(R.string.note_screenshot_accessibility)
              } else {
                null
              },
            selected = currentAction is ShortcutAction.TakeScreenshot,
            onClick = { onSelectAction(ShortcutAction.TakeScreenshot) },
            modifier = Modifier.testTag("action_take_screenshot"),
          )
          SectionDivider()
          ActionRadioRow(
            iconRes = R.drawable.ic_long_screenshot,
            title = stringResource(R.string.action_long_screenshot),
            subtitle =
              if (!permissions.accessibilityEnabled) {
                stringResource(R.string.note_long_screenshot_accessibility)
              } else {
                null
              },
            selected = currentAction is ShortcutAction.LongScreenshot,
            onClick = { onSelectAction(ShortcutAction.LongScreenshot) },
            modifier = Modifier.testTag("action_long_screenshot"),
          )
          SectionDivider()
          ActionRadioRow(
            iconRes = R.drawable.ic_quick_settings,
            title = stringResource(R.string.action_quick_settings),
            subtitle =
              if (!permissions.accessibilityEnabled) {
                stringResource(R.string.note_quick_settings_accessibility)
              } else {
                null
              },
            selected = currentAction is ShortcutAction.OpenQuickSettings,
            onClick = { onSelectAction(ShortcutAction.OpenQuickSettings) },
            modifier = Modifier.testTag("action_quick_settings"),
          )
          SectionDivider()
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { onSelectAction(ShortcutAction.OpenSystemSettings) }
                .padding(horizontal = 20.dp, vertical = 14.dp)
                .testTag("action_system_settings"),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Outlined.Settings,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(22.dp),
            )
            Spacer(modifier = Modifier.width(16.dp))
            Text(
              text = stringResource(R.string.action_system_settings),
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
            RadioButton(
              selected = currentAction is ShortcutAction.OpenSystemSettings,
              onClick = { onSelectAction(ShortcutAction.OpenSystemSettings) },
            )
          }
        }
      }
    }

    // App, Activity, & Shortcut pickers
    item {
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        Column(modifier = Modifier.fillMaxWidth()) {
          ActionPickerRow(
            iconRes = R.drawable.ic_apps,
            title = stringResource(R.string.action_launch_app),
            selectedDetail = (currentAction as? ShortcutAction.LaunchApp)?.appLabel,
            onClick = onOpenAppPicker,
            modifier = Modifier.testTag("action_launch_app"),
          )
          SectionDivider()
          ActionPickerRow(
            iconRes = R.drawable.ic_activity,
            title = stringResource(R.string.action_launch_activity),
            selectedDetail = (currentAction as? ShortcutAction.LaunchActivity)?.label,
            onClick = onOpenActivityAppPicker,
            modifier = Modifier.testTag("action_launch_activity"),
          )
          SectionDivider()
          ActionPickerRow(
            iconRes = R.drawable.ic_shortcut,
            title = stringResource(R.string.action_app_shortcut),
            selectedDetail = (currentAction as? ShortcutAction.AppShortcut)?.label,
            onClick = onOpenShortcutPicker,
            modifier = Modifier.testTag("action_app_shortcut"),
          )
        }
      }
    }

    // Supported Device Controls
    item {
      Column(modifier = Modifier.fillMaxWidth()) {
        Text(
          text = stringResource(R.string.action_device_control),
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
            DeviceControlType.entries.forEachIndexed { index, control ->
              if (index > 0) SectionDivider()
              val note =
                when {
                  control == DeviceControlType.TOGGLE_DND && !permissions.dndAccessGranted ->
                    stringResource(R.string.note_dnd_permission)
                  control == DeviceControlType.TOGGLE_AUTO_ROTATE && !permissions.writeSettingsGranted ->
                    stringResource(R.string.note_write_settings_permission)
                  else -> null
                }
              ActionRadioRow(
                iconRes = R.drawable.ic_sensors,
                title = ActionLabelFormatter.formatDeviceControl(context, control),
                subtitle = note,
                selected =
                  currentAction is ShortcutAction.DeviceControl &&
                    currentAction.control == control,
                onClick = { onSelectAction(ShortcutAction.DeviceControl(control)) },
                modifier = Modifier.testTag("control_${control.key}"),
              )
            }
          }
        }
        Text(
          text = stringResource(R.string.note_protected_sensors),
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp),
        )
      }
    }

    // Available Android System Intents
    if (availableIntents.isNotEmpty()) {
      item {
        Column(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = stringResource(R.string.action_system_intent),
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
              availableIntents.forEachIndexed { index, intentType ->
                if (index > 0) SectionDivider()
                ActionRadioRow(
                  iconRes = R.drawable.ic_launch_intent,
                  title = ActionLabelFormatter.formatSystemIntent(context, intentType),
                  subtitle = null,
                  selected =
                    currentAction is ShortcutAction.SystemIntent &&
                      currentAction.intentType == intentType,
                  onClick = { onSelectAction(ShortcutAction.SystemIntent(intentType)) },
                  modifier = Modifier.testTag("intent_${intentType.key}"),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun AppPickerContent(
  apps: List<InstalledAppInfo>,
  isLoading: Boolean,
  searchQuery: String,
  onSearchChange: (String) -> Unit,
  selectedPackage: String?,
  appQueryRepository: AppQueryRepository,
  onSelectApp: (InstalledAppInfo) -> Unit,
) {
  val filtered =
    remember(apps, searchQuery) {
      if (searchQuery.isBlank()) apps
      else apps.filter { it.label.contains(searchQuery.trim(), ignoreCase = true) }
    }

  Column(
    modifier =
      Modifier
        .fillMaxSize()
        .widthIn(max = 600.dp)
        .padding(horizontal = 20.dp),
  ) {
    OutlinedTextField(
      value = searchQuery,
      onValueChange = onSearchChange,
      modifier =
        Modifier
          .fillMaxWidth()
          .padding(top = 8.dp, bottom = 12.dp)
          .testTag("app_search_input"),
      placeholder = { Text(stringResource(R.string.search_apps_hint)) },
      leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
      trailingIcon = {
        if (searchQuery.isNotEmpty()) {
          IconButton(onClick = { onSearchChange("") }) {
            Icon(
              Icons.Rounded.Close,
              contentDescription = stringResource(R.string.cd_clear_search),
            )
          }
        }
      },
      singleLine = true,
      shape = RoundedCornerShape(28.dp),
    )

    if (isLoading) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
      }
    } else if (filtered.isEmpty()) {
      Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
          text = stringResource(R.string.no_apps_found),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    } else {
      LazyColumn(
        contentPadding = PaddingValues(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        items(filtered, key = { it.packageName }) { app ->
          val iconBitmap =
            remember(app.packageName) {
              try {
                appQueryRepository.loadAppIcon(app.packageName)?.toBitmap(96, 96)?.asImageBitmap()
              } catch (_: Exception) {
                null
              }
            }
          Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            color =
              if (app.packageName == selectedPackage) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
              } else {
                MaterialTheme.colorScheme.surfaceContainerLow
              },
          ) {
            Row(
              modifier =
                Modifier
                  .fillMaxWidth()
                  .minimumInteractiveComponentSize()
                  .clickable { onSelectApp(app) }
                  .padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              if (iconBitmap != null) {
                Image(
                  bitmap = iconBitmap,
                  contentDescription = null,
                  modifier = Modifier.size(36.dp),
                )
              } else {
                Icon(
                  painter = painterResource(R.drawable.ic_apps),
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(28.dp),
                )
              }
              Spacer(modifier = Modifier.width(14.dp))
              Text(
                text = app.label,
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ActivityPickerContent(
  activities: List<com.example.model.ExportedActivityInfo>,
  isLoading: Boolean,
  selectedClassName: String?,
  onSelectActivity: (com.example.model.ExportedActivityInfo) -> Unit,
) {
  if (isLoading) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      CircularProgressIndicator()
    }
    return
  }

  if (activities.isEmpty()) {
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .padding(24.dp),
      contentAlignment = Alignment.Center,
    ) {
      Text(
        text = stringResource(R.string.no_activities_found),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    return
  }

  LazyColumn(
    modifier =
      Modifier
        .fillMaxWidth()
        .widthIn(max = 600.dp),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    items(activities, key = { it.className }) { act ->
      val isSelected = act.className == selectedClassName
      Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color =
          if (isSelected) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
          else MaterialTheme.colorScheme.surfaceContainerLow,
      ) {
        Row(
          modifier =
            Modifier
              .fillMaxWidth()
              .minimumInteractiveComponentSize()
              .clickable { onSelectActivity(act) }
              .padding(horizontal = 16.dp, vertical = 14.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = act.label,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurface,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            Text(
              text = act.className,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
          RadioButton(selected = isSelected, onClick = { onSelectActivity(act) })
        }
      }
    }
  }
}

@Composable
private fun ShortcutPickerContent(
  pickerState: PickerUiState,
  currentAction: ShortcutAction,
  appQueryRepository: AppQueryRepository,
  onSelectBuiltin: (com.example.model.BuiltinShortcutOption) -> Unit,
  onLaunchProvider: (com.example.model.ShortcutProviderInfo) -> Unit,
) {
  if (pickerState.builtinShortcuts.isEmpty() && pickerState.shortcutProviders.isEmpty()) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
      Text(
        text = stringResource(R.string.no_shortcuts_found),
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    return
  }

  LazyColumn(
    modifier =
      Modifier
        .fillMaxWidth()
        .widthIn(max = 600.dp),
    contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
    verticalArrangement = Arrangement.spacedBy(16.dp),
  ) {
    if (pickerState.builtinShortcuts.isNotEmpty()) {
      item {
        Column(modifier = Modifier.fillMaxWidth()) {
          Text(
            text = stringResource(R.string.builtin_system_shortcuts),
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
              pickerState.builtinShortcuts.forEachIndexed { index, option ->
                if (index > 0) SectionDivider()
                val selected =
                  currentAction is ShortcutAction.AppShortcut &&
                    currentAction.intentUri == option.intentUri
                ActionRadioRow(
                  iconRes = R.drawable.ic_shortcut,
                  title = option.label,
                  subtitle = null,
                  selected = selected,
                  onClick = { onSelectBuiltin(option) },
                )
              }
            }
          }
        }
      }
    }

    if (pickerState.shortcutProviders.isNotEmpty()) {
      item {
        Text(
          text = stringResource(R.string.pick_from_app_shortcuts),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(start = 8.dp),
        )
      }
      items(pickerState.shortcutProviders, key = { "${it.packageName}/${it.className}" }) { provider ->
        val iconBitmap =
          remember(provider.packageName) {
            appQueryRepository.loadAppIcon(provider.packageName)?.toBitmap(96, 96)?.asImageBitmap()
          }
        Surface(
          modifier = Modifier.fillMaxWidth(),
          shape = RoundedCornerShape(16.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .minimumInteractiveComponentSize()
                .clickable { onLaunchProvider(provider) }
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            if (iconBitmap != null) {
              Image(
                bitmap = iconBitmap,
                contentDescription = null,
                modifier = Modifier.size(32.dp),
              )
            } else {
              Icon(
                painter = painterResource(R.drawable.ic_shortcut),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp),
              )
            }
            Spacer(modifier = Modifier.width(14.dp))
            Text(
              text = provider.label,
              style = MaterialTheme.typography.bodyLarge,
              color = MaterialTheme.colorScheme.onSurface,
              modifier = Modifier.weight(1f),
            )
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun ActionRadioRow(
  iconRes: Int,
  title: String,
  subtitle: String?,
  selected: Boolean,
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
    Icon(
      painter = painterResource(iconRes),
      contentDescription = null,
      tint =
        if (selected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(22.dp),
    )
    Spacer(modifier = Modifier.width(16.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      if (!subtitle.isNullOrBlank()) {
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    RadioButton(selected = selected, onClick = onClick)
  }
}

@Composable
private fun ActionPickerRow(
  iconRes: Int,
  title: String,
  selectedDetail: String?,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isSelected = selectedDetail != null
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .minimumInteractiveComponentSize()
        .clickable(onClick = onClick)
        .padding(horizontal = 20.dp, vertical = 16.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
      painter = painterResource(iconRes),
      contentDescription = null,
      tint =
        if (isSelected) MaterialTheme.colorScheme.primary
        else MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(22.dp),
    )
    Spacer(modifier = Modifier.width(16.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(
        text = title,
        style = MaterialTheme.typography.bodyLarge,
        color = MaterialTheme.colorScheme.onSurface,
      )
      if (selectedDetail != null) {
        Spacer(modifier = Modifier.height(2.dp))
        Text(
          text = selectedDetail,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    Icon(
      imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
      contentDescription = stringResource(R.string.cd_chevron),
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun SectionDivider() {
  HorizontalDivider(
    modifier = Modifier.padding(horizontal = 20.dp),
    thickness = 1.dp,
    color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f),
  )
}
