package com.example.service

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

object GestureServiceState {
  private val _isServiceRunning = MutableStateFlow(false)
  val isServiceRunning: StateFlow<Boolean> = _isServiceRunning.asStateFlow()

  private val _isAccessibilityRunning = MutableStateFlow(false)
  val isAccessibilityRunning: StateFlow<Boolean> = _isAccessibilityRunning.asStateFlow()

  fun setServiceRunning(running: Boolean) {
    _isServiceRunning.value = running
  }

  fun setAccessibilityRunning(running: Boolean) {
    _isAccessibilityRunning.value = running
  }
}
