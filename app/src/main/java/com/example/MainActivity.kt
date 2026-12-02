package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.model.GestureSlot
import com.example.ui.GestureTorchViewModel
import com.example.ui.MainScreen
import com.example.ui.SettingsScreen
import com.example.ui.ShortcutConfigScreen
import com.example.ui.theme.GestureTorchTheme

private const val ROUTE_MAIN = "main"
private const val ROUTE_SETTINGS = "settings"
private const val ARG_SLOT = "slot"
private const val ROUTE_SHORTCUT_CONFIG = "shortcut_config/{$ARG_SLOT}"

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      GestureTorchTheme {
        GestureTorchApp()
      }
    }
  }
}

@Composable
fun GestureTorchApp(viewModel: GestureTorchViewModel = viewModel()) {
  val navController = rememberNavController()
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val pickerState by viewModel.pickerState.collectAsStateWithLifecycle()

  LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
    viewModel.refreshPermissions()
  }

  NavHost(
    navController = navController,
    startDestination = ROUTE_MAIN,
  ) {
    composable(ROUTE_MAIN) {
      MainScreen(
        uiState = uiState,
        onToggleGestures = viewModel::setGesturesEnabled,
        onToggleFlashlightDirect = viewModel::toggleFlashlightDirect,
        onSelectSensitivity = viewModel::setSensitivity,
        onConfigureShortcut = { slot ->
          navController.navigate("shortcut_config/${slot.routeArg}")
        },
        onOpenSettings = {
          navController.navigate(ROUTE_SETTINGS)
        },
        onPermissionResult = viewModel::refreshPermissions,
      )
    }

    composable(
      route = ROUTE_SHORTCUT_CONFIG,
      arguments = listOf(navArgument(ARG_SLOT) { type = NavType.StringType }),
    ) { backStackEntry ->
      val slot = GestureSlot.fromRouteArg(backStackEntry.arguments?.getString(ARG_SLOT))
      val currentAction =
        when (slot) {
          GestureSlot.DOUBLE_TAP -> uiState.preferences.doubleTapAction
          GestureSlot.TRIPLE_TAP -> uiState.preferences.tripleTapAction
        }

      ShortcutConfigScreen(
        slot = slot,
        currentAction = currentAction,
        permissions = uiState.permissions,
        pickerState = pickerState,
        appQueryRepository = viewModel.appQueryRepository,
        onLoadPickerMetadata = viewModel::loadPickerMetadata,
        onLoadActivitiesForApp = viewModel::loadActivitiesForApp,
        onSelectAction = { action -> viewModel.setShortcutAction(slot, action) },
        onNavigateBack = { navController.popBackStack() },
      )
    }

    composable(ROUTE_SETTINGS) {
      SettingsScreen(
        uiState = uiState,
        onToggleGestures = viewModel::setGesturesEnabled,
        onSelectSensitivity = viewModel::setSensitivity,
        onPermissionResult = viewModel::refreshPermissions,
        onNavigateBack = { navController.popBackStack() },
      )
    }
  }
}
