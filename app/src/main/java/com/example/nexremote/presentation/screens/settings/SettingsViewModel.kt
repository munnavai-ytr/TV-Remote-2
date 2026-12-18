package com.example.nexremote.presentation.screens.settings

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.nexremote.core.common.CrashReportStore
import com.example.nexremote.domain.model.AppSettings
import com.example.nexremote.domain.model.DefaultRemoteLayout
import com.example.nexremote.domain.model.LanguagePreference
import com.example.nexremote.domain.repository.SettingsRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@HiltViewModel
class SettingsViewModel @Inject constructor(
  private val settingsRepository: SettingsRepository,
  @ApplicationContext private val context: Context,
) : ViewModel() {
  val settings: StateFlow<AppSettings> =
    settingsRepository.settings.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = AppSettings(),
    )

  private val _lastCrashReport =
    MutableStateFlow(CrashReportStore.readLastCrashReport(context))
  val lastCrashReport: StateFlow<String?> = _lastCrashReport.asStateFlow()

  fun refreshLastCrashReport() {
    _lastCrashReport.value = CrashReportStore.readLastCrashReport(context)
  }

  fun clearLastCrashReport() {
    CrashReportStore.clearLastCrashReport(context)
    _lastCrashReport.value = null
  }

  fun setHapticFeedback(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.setHapticFeedback(enabled) }
  }

  fun setSoundEffects(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.setSoundEffects(enabled) }
  }

  fun setAutoReconnect(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.setAutoReconnect(enabled) }
  }

  fun setKeepScreenAwake(enabled: Boolean) {
    viewModelScope.launch { settingsRepository.setKeepScreenAwake(enabled) }
  }

  fun setDefaultRemoteLayout(layout: DefaultRemoteLayout) {
    viewModelScope.launch { settingsRepository.setDefaultRemoteLayout(layout) }
  }

  fun setLanguagePreference(language: LanguagePreference) {
    viewModelScope.launch { settingsRepository.setLanguagePreference(language) }
  }
}
