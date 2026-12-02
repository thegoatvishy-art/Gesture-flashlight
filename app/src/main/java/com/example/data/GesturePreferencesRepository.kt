package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.model.GesturePreferences
import com.example.model.GestureSlot
import com.example.model.Sensitivity
import com.example.model.ShortcutAction
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.gestureDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "gesture_torch_prefs")

class GesturePreferencesRepository(context: Context) {

  private val dataStore = context.applicationContext.gestureDataStore

  val preferencesFlow: Flow<GesturePreferences> =
    dataStore.data
      .catch { exception ->
        if (exception is IOException) {
          emit(emptyPreferences())
        } else {
          throw exception
        }
      }
      .map { prefs ->
        GesturePreferences(
          gesturesEnabled = prefs[KEY_GESTURES_ENABLED] ?: false,
          sensitivity = Sensitivity.fromKey(prefs[KEY_SENSITIVITY]),
          doubleTapAction =
            prefs[KEY_DOUBLE_TAP_ACTION]?.let(ShortcutAction::deserialize)
              ?: ShortcutAction.TakeScreenshot,
          tripleTapAction = ShortcutAction.deserialize(prefs[KEY_TRIPLE_TAP_ACTION]),
        )
      }

  suspend fun getCurrentPreferences(): GesturePreferences = preferencesFlow.first()

  suspend fun setGesturesEnabled(enabled: Boolean) {
    dataStore.edit { prefs -> prefs[KEY_GESTURES_ENABLED] = enabled }
  }

  suspend fun setSensitivity(sensitivity: Sensitivity) {
    dataStore.edit { prefs -> prefs[KEY_SENSITIVITY] = sensitivity.key }
  }

  suspend fun setShortcutAction(slot: GestureSlot, action: ShortcutAction) {
    dataStore.edit { prefs ->
      val key =
        when (slot) {
          GestureSlot.DOUBLE_TAP -> KEY_DOUBLE_TAP_ACTION
          GestureSlot.TRIPLE_TAP -> KEY_TRIPLE_TAP_ACTION
        }
      prefs[key] = action.serialize()
    }
  }

  private companion object {
    val KEY_GESTURES_ENABLED = booleanPreferencesKey("gestures_enabled")
    val KEY_SENSITIVITY = stringPreferencesKey("sensitivity")
    val KEY_DOUBLE_TAP_ACTION = stringPreferencesKey("double_tap_action")
    val KEY_TRIPLE_TAP_ACTION = stringPreferencesKey("triple_tap_action")
  }
}
