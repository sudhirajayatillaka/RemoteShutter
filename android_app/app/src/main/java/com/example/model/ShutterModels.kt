package com.example.model

enum class ShutterMode(val label: String, val wireValue: Byte) {
    ON(label = "ON", wireValue = 2),
    OFF(label = "OFF", wireValue = 0),
    TIMER(label = "TIMER", wireValue = 1),
}

enum class TimeUnitOption(val symbol: String, val displayLabel: String) {
    SECONDS(symbol = "s", displayLabel = "sec"),
    MILLISECONDS(symbol = "ms", displayLabel = "ms"),
    MINUTES(symbol = "m", displayLabel = "min"),
    ;

    fun toMillis(rawValue: Double): Long {
        val clamped = rawValue.coerceAtLeast(0.0)
        return when (this) {
            SECONDS -> (clamped * 1000.0).toLong()
            MILLISECONDS -> clamped.toLong()
            MINUTES -> (clamped * 60_000.0).toLong()
        }
    }
}

data class BleDeviceItem(
    val name: String,
    val address: String,
    val rssi: Int,
) {
    val formattedRssi: String
        get() = "$rssi dBm"
}

enum class BleAvailability {
    AVAILABLE,
    BLUETOOTH_DISABLED,
    PERMISSION_REQUIRED,
    HARDWARE_UNAVAILABLE,
}

sealed interface BleConnectionState {
    data object Disconnected : BleConnectionState
    data class Connecting(val device: BleDeviceItem) : BleConnectionState
    data class Connected(
        val device: BleDeviceItem,
        val characteristicUuid: String?,
        val batteryPercent: Int? = null,
    ) : BleConnectionState
}

data class ShutterUiState(
    val activeMode: ShutterMode = ShutterMode.OFF,
    val onTimeInput: String = "2.5",
    val offTimeInput: String = "5.0",
    val timeUnit: TimeUnitOption = TimeUnitOption.SECONDS,
    val bleAvailability: BleAvailability = BleAvailability.AVAILABLE,
    val connectionState: BleConnectionState = BleConnectionState.Disconnected,
    val isScanning: Boolean = false,
    val discoveredDevices: List<BleDeviceItem> = emptyList(),
    val txLog: String = "Ready · Idle",
    val isDevicePickerOpen: Boolean = false,
) {
    val cycleSummary: String
        get() {
            val onText = onTimeInput.ifBlank { "0" }
            val offText = offTimeInput.ifBlank { "0" }
            return "$onText${timeUnit.symbol} ON · $offText${timeUnit.symbol} OFF"
        }

    val connectedDevice: BleDeviceItem?
        get() = when (connectionState) {
            is BleConnectionState.Connected -> connectionState.device
            is BleConnectionState.Connecting -> connectionState.device
            BleConnectionState.Disconnected -> null
        }

    val isConnected: Boolean
        get() = connectionState is BleConnectionState.Connected
}
