package com.example.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.ble.BleShutterController
import com.example.data.TimingPreferencesRepository
import com.example.model.BleAvailability
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.ShutterMode
import com.example.model.ShutterUiState
import com.example.model.TimeUnitOption
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class ShutterViewModel(
    private val bleController: BleShutterController,
    private val preferencesRepository: TimingPreferencesRepository,
) : ViewModel() {

    private val _uiState = MutableStateFlow(ShutterUiState())
    val uiState: StateFlow<ShutterUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch {
            val saved = preferencesRepository.timingConfigFlow.first()
            _uiState.update { state ->
                state.copy(
                    onTimeInput = saved.onTime,
                    offTimeInput = saved.offTime,
                    timeUnit = saved.unit,
                )
            }
        }

        viewModelScope.launch {
            bleController.availability.collect { availability ->
                _uiState.update { it.copy(bleAvailability = availability) }
            }
        }

        viewModelScope.launch {
            bleController.isScanning.collect { scanning ->
                _uiState.update { it.copy(isScanning = scanning) }
            }
        }

        viewModelScope.launch {
            bleController.discoveredDevices.collect { devices ->
                _uiState.update { it.copy(discoveredDevices = devices) }
            }
        }

        viewModelScope.launch {
            bleController.connectionState.collect { connectionState ->
                _uiState.update { it.copy(connectionState = connectionState) }
            }
        }

        viewModelScope.launch {
            bleController.lastEventLog.collect { log ->
                if (!log.isNullOrBlank()) {
                    _uiState.update { it.copy(txLog = log) }
                }
            }
        }

        bleController.refreshEnvironmentState()
    }

    fun onOpenDevicePicker() {
        bleController.refreshEnvironmentState()
        _uiState.update { it.copy(isDevicePickerOpen = true) }
        if (bleController.availability.value == BleAvailability.AVAILABLE) {
            bleController.startScan()
        }
    }

    fun onCloseDevicePicker() {
        bleController.stopScan()
        _uiState.update { it.copy(isDevicePickerOpen = false) }
    }

    fun onRefreshScan() {
        bleController.refreshEnvironmentState()
        if (bleController.availability.value == BleAvailability.AVAILABLE) {
            bleController.startScan()
        }
    }

    fun onSelectDevice(device: BleDeviceItem) {
        val currentConnected = (_uiState.value.connectionState as? BleConnectionState.Connected)?.device
        if (currentConnected?.address == device.address) {
            _uiState.update { it.copy(isDevicePickerOpen = false) }
            return
        }
        bleController.connect(device)
        _uiState.update { it.copy(isDevicePickerOpen = false) }
    }

    fun onDisconnectDevice() {
        bleController.disconnect()
    }

    fun onModeSelected(mode: ShutterMode) {
        val state = _uiState.value
        val connected = state.connectionState is BleConnectionState.Connected
        val nextLog = if (connected) {
            val timingResult = if (mode == ShutterMode.TIMER) {
                val (onMs, offMs) = computeTimingMillis(state)
                bleController.sendTiming(onMs, offMs)
            } else {
                Result.success(Unit)
            }
            if (timingResult.isFailure) {
                "TX failed · ${timingResult.exceptionOrNull()?.message ?: "Timing error"}"
            } else {
                val modeResult = bleController.sendMode(mode)
                if (modeResult.isSuccess) {
                    "TX · MODE=${mode.label} (${mode.wireValue})"
                } else {
                    "TX failed · ${modeResult.exceptionOrNull()?.message ?: mode.label}"
                }
            }
        } else {
            "Mode ${mode.label} · Connect BLE to send"
        }
        _uiState.update { it.copy(activeMode = mode, txLog = nextLog) }
    }

    fun onOnTimeChanged(rawInput: String) {
        val sanitized = sanitizeDecimalInput(rawInput)
        _uiState.update { it.copy(onTimeInput = sanitized) }
        persistTiming()
    }

    fun onOffTimeChanged(rawInput: String) {
        val sanitized = sanitizeDecimalInput(rawInput)
        _uiState.update { it.copy(offTimeInput = sanitized) }
        persistTiming()
    }

    fun onTimeUnitSelected(unit: TimeUnitOption) {
        _uiState.update { it.copy(timeUnit = unit) }
        persistTiming()
    }

    fun onSendTiming() {
        val state = _uiState.value
        val onText = state.onTimeInput.ifBlank { "0" }
        val offText = state.offTimeInput.ifBlank { "0" }
        val (onMs, offMs) = computeTimingMillis(state)
        val displayPayload = "ON=$onText${state.timeUnit.symbol} OFF=$offText${state.timeUnit.symbol}"

        if (state.connectionState is BleConnectionState.Connected) {
            val result = bleController.sendTiming(onMs, offMs)
            _uiState.update {
                it.copy(
                    txLog = if (result.isSuccess) {
                        "TX · $displayPayload"
                    } else {
                        "TX failed · ${result.exceptionOrNull()?.message ?: "Check BLE"}"
                    },
                )
            }
        } else {
            _uiState.update {
                it.copy(
                    txLog = "No BLE link · $displayPayload",
                    isDevicePickerOpen = true,
                )
            }
            onRefreshScan()
        }
    }

    private fun computeTimingMillis(state: ShutterUiState): Pair<Int, Int> {
        val onText = state.onTimeInput.ifBlank { "0" }
        val offText = state.offTimeInput.ifBlank { "0" }
        val onMs = state.timeUnit.toMillis(onText.toDoubleOrNull() ?: 0.0)
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()
        val offMs = state.timeUnit.toMillis(offText.toDoubleOrNull() ?: 0.0)
            .coerceIn(0L, Int.MAX_VALUE.toLong())
            .toInt()
        return onMs to offMs
    }

    fun onEnvironmentChanged() {
        bleController.refreshEnvironmentState()
        if (_uiState.value.isDevicePickerOpen &&
            bleController.availability.value == BleAvailability.AVAILABLE &&
            !_uiState.value.isScanning
        ) {
            bleController.startScan()
        }
    }

    private fun persistTiming() {
        val current = _uiState.value
        viewModelScope.launch {
            preferencesRepository.saveTimingConfig(
                onTime = current.onTimeInput,
                offTime = current.offTimeInput,
                unit = current.timeUnit,
            )
        }
    }

    private fun sanitizeDecimalInput(input: String): String {
        val filtered = buildString {
            var dotSeen = false
            for (ch in input) {
                if (ch.isDigit()) {
                    append(ch)
                } else if (ch == '.' && !dotSeen) {
                    dotSeen = true
                    append(ch)
                }
            }
        }
        return filtered.take(8)
    }

    override fun onCleared() {
        bleController.release()
        super.onCleared()
    }

    class Factory(
        private val bleController: BleShutterController,
        private val preferencesRepository: TimingPreferencesRepository,
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ShutterViewModel(bleController, preferencesRepository) as T
        }
    }
}
