package com.example.ble

import com.example.model.BleAvailability
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.ShutterMode
import kotlinx.coroutines.flow.StateFlow

interface BleShutterController {
    val availability: StateFlow<BleAvailability>
    val isScanning: StateFlow<Boolean>
    val discoveredDevices: StateFlow<List<BleDeviceItem>>
    val connectionState: StateFlow<BleConnectionState>
    val lastEventLog: StateFlow<String?>

    fun refreshEnvironmentState()
    fun startScan()
    fun stopScan()
    fun connect(device: BleDeviceItem)
    fun disconnect()
    fun sendMode(mode: ShutterMode): Result<Unit>
    fun sendTiming(onTimeMs: Int, offTimeMs: Int): Result<Unit>
    fun release()
}
