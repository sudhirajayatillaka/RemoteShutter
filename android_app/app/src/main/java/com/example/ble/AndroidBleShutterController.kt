package com.example.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import com.example.model.BleAvailability
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.ShutterMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

class AndroidBleShutterController(
    private val context: Context,
) : BleShutterController {

    private val bluetoothManager: BluetoothManager? =
        context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    private val bluetoothAdapter: BluetoothAdapter?
        get() = bluetoothManager?.adapter

    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeGatt: BluetoothGatt? = null
    private var onTimeCharacteristic: BluetoothGattCharacteristic? = null
    private var offTimeCharacteristic: BluetoothGattCharacteristic? = null
    private var modeCharacteristic: BluetoothGattCharacteristic? = null
    private var batteryCharacteristic: BluetoothGattCharacteristic? = null
    private var activeScanCallback: ScanCallback? = null

    private val gattLock = Any()
    private val gattQueue = ArrayDeque<GattOperation>()
    private var inFlightOperation: GattOperation? = null

    private val discoveredByMac = LinkedHashMap<String, BleDeviceItem>()

    private val _availability = MutableStateFlow(computeAvailability())
    override val availability: StateFlow<BleAvailability> = _availability.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    override val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _discoveredDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
    override val discoveredDevices: StateFlow<List<BleDeviceItem>> = _discoveredDevices.asStateFlow()

    private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
    override val connectionState: StateFlow<BleConnectionState> = _connectionState.asStateFlow()

    private val _lastEventLog = MutableStateFlow<String?>(null)
    override val lastEventLog: StateFlow<String?> = _lastEventLog.asStateFlow()

    private val stopScanRunnable = Runnable { stopScan() }

    override fun refreshEnvironmentState() {
        val current = computeAvailability()
        _availability.value = current
        if (current != BleAvailability.AVAILABLE && _isScanning.value) {
            stopScan()
        }
    }

    @SuppressLint("MissingPermission")
    override fun startScan() {
        refreshEnvironmentState()
        if (_availability.value != BleAvailability.AVAILABLE) {
            return
        }
        val scanner = bluetoothAdapter?.bluetoothLeScanner
        if (scanner == null) {
            _availability.value = BleAvailability.BLUETOOTH_DISABLED
            return
        }

        stopScan()

        discoveredByMac.clear()
        // Keep currently connected device visible at top of discovered list while scanning.
        val currentConnected = (_connectionState.value as? BleConnectionState.Connected)?.device
        if (currentConnected != null) {
            discoveredByMac[currentConnected.address] = currentConnected
        }
        publishSortedDevices()

        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                recordScanResult(result)
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach(::recordScanResult)
            }

            override fun onScanFailed(errorCode: Int) {
                _isScanning.value = false
                _lastEventLog.value = "Scan error ($errorCode)"
            }
        }

        activeScanCallback = callback
        val settings = ScanSettings.Builder()
            .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)
            .build()

        try {
            scanner.startScan(null, settings, callback)
            _isScanning.value = true
            mainHandler.postDelayed(stopScanRunnable, SCAN_PERIOD_MS)
        } catch (_: SecurityException) {
            _isScanning.value = false
            _availability.value = BleAvailability.PERMISSION_REQUIRED
        }
    }

    @SuppressLint("MissingPermission")
    override fun stopScan() {
        mainHandler.removeCallbacks(stopScanRunnable)
        val callback = activeScanCallback ?: run {
            _isScanning.value = false
            return
        }
        activeScanCallback = null
        _isScanning.value = false
        try {
            bluetoothAdapter?.bluetoothLeScanner?.stopScan(callback)
        } catch (_: SecurityException) {
            _availability.value = BleAvailability.PERMISSION_REQUIRED
        } catch (_: IllegalStateException) {
            // Adapter turned off while stopping scan
        }
    }

    @SuppressLint("MissingPermission")
    override fun connect(device: BleDeviceItem) {
        refreshEnvironmentState()
        if (_availability.value != BleAvailability.AVAILABLE) {
            return
        }
        val adapter = bluetoothAdapter ?: return
        stopScan()
        closeGattInternal()

        _connectionState.value = BleConnectionState.Connecting(device)
        _lastEventLog.value = "Connecting · ${device.name}"

        try {
            val remoteDevice = adapter.getRemoteDevice(device.address)
            activeGatt = remoteDevice.connectGatt(
                context,
                false,
                createGattCallback(device),
                BluetoothDevice.TRANSPORT_LE,
            )
        } catch (_: SecurityException) {
            _availability.value = BleAvailability.PERMISSION_REQUIRED
            _connectionState.value = BleConnectionState.Disconnected
        } catch (_: IllegalArgumentException) {
            _connectionState.value = BleConnectionState.Disconnected
            _lastEventLog.value = "Invalid MAC · ${device.address}"
        }
    }

    @SuppressLint("MissingPermission")
    override fun disconnect() {
        val currentName = when (val state = _connectionState.value) {
            is BleConnectionState.Connected -> state.device.name
            is BleConnectionState.Connecting -> state.device.name
            BleConnectionState.Disconnected -> null
        }
        closeGattInternal()
        _connectionState.value = BleConnectionState.Disconnected
        if (currentName != null) {
            _lastEventLog.value = "Disconnected · $currentName"
        }
    }

    override fun sendMode(mode: ShutterMode): Result<Unit> {
        val gatt = activeGatt
        val char = modeCharacteristic
        if (_connectionState.value !is BleConnectionState.Connected || gatt == null) {
            return Result.failure(IllegalStateException("Not connected to a BLE shutter remote."))
        }
        if (char == null) {
            return Result.failure(IllegalStateException("Shutter mode characteristic not discovered."))
        }

        val payload = byteArrayOf(mode.wireValue)
        return enqueueAndRun(
            gatt = gatt,
            operations = listOf(
                GattOperation.Write(
                    characteristic = char,
                    payload = payload,
                    description = "mode=${mode.wireValue}",
                ),
            ),
        )
    }

    override fun sendTiming(onTimeMs: Int, offTimeMs: Int): Result<Unit> {
        val gatt = activeGatt
        val onChar = onTimeCharacteristic
        val offChar = offTimeCharacteristic
        if (_connectionState.value !is BleConnectionState.Connected || gatt == null) {
            return Result.failure(IllegalStateException("Not connected to a BLE shutter remote."))
        }
        if (onChar == null || offChar == null) {
            return Result.failure(IllegalStateException("Shutter timer characteristics not discovered."))
        }

        val onBytes = encodeLittleEndianInt32(onTimeMs.coerceAtLeast(0))
        val offBytes = encodeLittleEndianInt32(offTimeMs.coerceAtLeast(0))
        return enqueueAndRun(
            gatt = gatt,
            operations = listOf(
                GattOperation.Write(
                    characteristic = onChar,
                    payload = onBytes,
                    description = "onTimeMS=${onTimeMs.coerceAtLeast(0)}",
                ),
                GattOperation.Write(
                    characteristic = offChar,
                    payload = offBytes,
                    description = "offTimeMS=${offTimeMs.coerceAtLeast(0)}",
                ),
            ),
        )
    }

    override fun release() {
        stopScan()
        closeGattInternal()
    }

    private fun enqueueAndRun(
        gatt: BluetoothGatt,
        operations: List<GattOperation>,
    ): Result<Unit> {
        return synchronized(gattLock) {
            operations.forEach { gattQueue.addLast(it) }
            if (inFlightOperation == null) {
                dispatchNextLocked(gatt)
            } else {
                Result.success(Unit)
            }
        }
    }

    @SuppressLint("MissingPermission")
    private fun dispatchNextLocked(gatt: BluetoothGatt): Result<Unit> {
        val next = gattQueue.removeFirstOrNull() ?: return Result.success(Unit)
        inFlightOperation = next
        return try {
            val dispatched = when (next) {
                is GattOperation.Write -> {
                    val writeType = if (
                        (next.characteristic.properties and BluetoothGattCharacteristic.PROPERTY_WRITE) != 0
                    ) {
                        BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                    } else {
                        BluetoothGattCharacteristic.WRITE_TYPE_NO_RESPONSE
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        gatt.writeCharacteristic(next.characteristic, next.payload, writeType) ==
                            BluetoothStatusCodes.SUCCESS
                    } else {
                        @Suppress("DEPRECATION")
                        next.characteristic.value = next.payload
                        next.characteristic.writeType = writeType
                        @Suppress("DEPRECATION")
                        gatt.writeCharacteristic(next.characteristic)
                    }
                }

                is GattOperation.Read -> {
                    gatt.readCharacteristic(next.characteristic)
                }
            }

            if (dispatched) {
                Result.success(Unit)
            } else {
                inFlightOperation = null
                Result.failure(IllegalStateException("BLE GATT operation rejected by stack."))
            }
        } catch (_: SecurityException) {
            inFlightOperation = null
            _availability.value = BleAvailability.PERMISSION_REQUIRED
            Result.failure(SecurityException("Missing BLUETOOTH_CONNECT permission."))
        }
    }

    @SuppressLint("MissingPermission")
    private fun recordScanResult(result: ScanResult) {
        val device = result.device ?: return
        val address = device.address ?: return
        val advertisedName = result.scanRecord?.deviceName ?: run {
            try {
                device.name
            } catch (_: SecurityException) {
                null
            }
        }
        val displayName = advertisedName?.takeIf { it.isNotBlank() } ?: "BLE Device (${address.takeLast(5)})"
        val item = BleDeviceItem(
            name = displayName,
            address = address,
            rssi = result.rssi,
        )
        discoveredByMac[address] = item
        publishSortedDevices()
    }

    private fun publishSortedDevices() {
        _discoveredDevices.value = discoveredByMac.values
            .sortedByDescending { it.rssi }
            .toList()
    }

    @SuppressLint("MissingPermission")
    private fun createGattCallback(targetDevice: BleDeviceItem): BluetoothGattCallback {
        return object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                    _connectionState.value = BleConnectionState.Connected(
                        device = targetDevice,
                        characteristicUuid = null,
                    )
                    _lastEventLog.value = "Paired: ${targetDevice.name}"
                    try {
                        gatt.discoverServices()
                        gatt.readRemoteRssi()
                    } catch (_: SecurityException) {
                        _availability.value = BleAvailability.PERMISSION_REQUIRED
                    }
                } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                    closeGattInternal()
                    _connectionState.value = BleConnectionState.Disconnected
                    _lastEventLog.value = if (status != BluetoothGatt.GATT_SUCCESS) {
                        "Link lost ($status)"
                    } else {
                        "Ready · Disconnected"
                    }
                }
            }

            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) return

                val timerService = gatt.getService(SHUTTER_TIMER_SERVICE_UUID)
                val modeService = gatt.getService(SHUTTER_MODE_SERVICE_UUID)
                val batteryService = gatt.getService(BATTERY_SERVICE_UUID)

                val onChar = timerService?.getCharacteristic(SHUTTER_ON_TIME_MS_CHAR_UUID)
                    ?: findCharacteristicByUuid(gatt, SHUTTER_ON_TIME_MS_CHAR_UUID)
                val offChar = timerService?.getCharacteristic(SHUTTER_OFF_TIME_MS_CHAR_UUID)
                    ?: findCharacteristicByUuid(gatt, SHUTTER_OFF_TIME_MS_CHAR_UUID)
                val modeChar = modeService?.getCharacteristic(SHUTTER_MODE_CHAR_UUID)
                    ?: findCharacteristicByUuid(gatt, SHUTTER_MODE_CHAR_UUID)
                val battChar = batteryService?.getCharacteristic(BATTERY_LEVEL_CHAR_UUID)
                    ?: findCharacteristicByUuid(gatt, BATTERY_LEVEL_CHAR_UUID)

                onTimeCharacteristic = onChar
                offTimeCharacteristic = offChar
                modeCharacteristic = modeChar
                batteryCharacteristic = battChar

                val primaryUuid = (modeChar ?: onChar ?: offChar)?.uuid?.toString()
                val current = _connectionState.value
                if (current is BleConnectionState.Connected) {
                    _connectionState.value = current.copy(characteristicUuid = primaryUuid)
                }

                if (onChar != null && offChar != null && modeChar != null) {
                    _lastEventLog.value = "Ready · ${targetDevice.name}"
                } else {
                    _lastEventLog.value = "Missing ShutterLink GATT services"
                }

                if (battChar != null) {
                    enqueueAndRun(gatt, listOf(GattOperation.Read(battChar)))
                }
            }

            override fun onCharacteristicWrite(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                synchronized(gattLock) {
                    val completed = inFlightOperation
                    inFlightOperation = null
                    if (status != BluetoothGatt.GATT_SUCCESS && completed is GattOperation.Write) {
                        _lastEventLog.value = "GATT write error ($status) · ${completed.description}"
                    }
                    dispatchNextLocked(gatt)
                }
            }

            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                value: ByteArray,
                status: Int,
            ) {
                handleCharacteristicRead(gatt, characteristic, value, status)
            }

            @Deprecated("Deprecated in Java")
            override fun onCharacteristicRead(
                gatt: BluetoothGatt,
                characteristic: BluetoothGattCharacteristic,
                status: Int,
            ) {
                @Suppress("DEPRECATION")
                val value = characteristic.value ?: ByteArray(0)
                handleCharacteristicRead(gatt, characteristic, value, status)
            }

            override fun onReadRemoteRssi(gatt: BluetoothGatt, rssi: Int, status: Int) {
                if (status != BluetoothGatt.GATT_SUCCESS) return
                _connectionState.update { state ->
                    when (state) {
                        is BleConnectionState.Connected ->
                            state.copy(device = state.device.copy(rssi = rssi))
                        is BleConnectionState.Connecting ->
                            state.copy(device = state.device.copy(rssi = rssi))
                        BleConnectionState.Disconnected -> state
                    }
                }
            }
        }
    }

    private fun handleCharacteristicRead(
        gatt: BluetoothGatt,
        characteristic: BluetoothGattCharacteristic,
        value: ByteArray,
        status: Int,
    ) {
        if (status == BluetoothGatt.GATT_SUCCESS &&
            characteristic.uuid == BATTERY_LEVEL_CHAR_UUID &&
            value.isNotEmpty()
        ) {
            val batteryPercent = (value[0].toInt() and 0xFF).coerceIn(0, 100)
            _connectionState.update { state ->
                if (state is BleConnectionState.Connected) {
                    state.copy(batteryPercent = batteryPercent)
                } else {
                    state
                }
            }
        }
        synchronized(gattLock) {
            inFlightOperation = null
            dispatchNextLocked(gatt)
        }
    }

    private fun findCharacteristicByUuid(
        gatt: BluetoothGatt,
        uuid: UUID,
    ): BluetoothGattCharacteristic? {
        return gatt.services
            .asSequence()
            .flatMap { it.characteristics.asSequence() }
            .firstOrNull { it.uuid == uuid }
    }

    @SuppressLint("MissingPermission")
    private fun closeGattInternal() {
        synchronized(gattLock) {
            gattQueue.clear()
            inFlightOperation = null
        }
        onTimeCharacteristic = null
        offTimeCharacteristic = null
        modeCharacteristic = null
        batteryCharacteristic = null
        activeGatt?.let { gatt ->
            try {
                gatt.disconnect()
                gatt.close()
            } catch (_: SecurityException) {
                // Ignore if permission was revoked at runtime
            }
        }
        activeGatt = null
    }

    private fun computeAvailability(): BleAvailability {
        val hasBleFeature = context.packageManager.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE)
        val adapter = bluetoothAdapter
        if (!hasBleFeature || adapter == null) {
            return BleAvailability.HARDWARE_UNAVAILABLE
        }
        if (!hasRequiredPermissions()) {
            return BleAvailability.PERMISSION_REQUIRED
        }
        return if (adapter.isEnabled) {
            BleAvailability.AVAILABLE
        } else {
            BleAvailability.BLUETOOTH_DISABLED
        }
    }

    private fun hasRequiredPermissions(): Boolean {
        return requiredBlePermissions().all { permission ->
            ContextCompat.checkSelfPermission(context, permission) ==
                PackageManager.PERMISSION_GRANTED
        }
    }

    private sealed interface GattOperation {
        class Write(
            val characteristic: BluetoothGattCharacteristic,
            val payload: ByteArray,
            val description: String,
        ) : GattOperation

        class Read(
            val characteristic: BluetoothGattCharacteristic,
        ) : GattOperation
    }

    companion object {
        private const val SCAN_PERIOD_MS = 10_000L

        // Battery Level Service (0x180F) & Characteristic (0x2A19)
        val BATTERY_SERVICE_UUID: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
        val BATTERY_LEVEL_CHAR_UUID: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")

        // Shutter Timer Service & Characteristics (decoded from NimBLE little-endian BLE_UUID128_INIT)
        val SHUTTER_TIMER_SERVICE_UUID: UUID = UUID.fromString("b717015a-3ad0-4987-a76b-6c87e9811df0")
        val SHUTTER_ON_TIME_MS_CHAR_UUID: UUID = UUID.fromString("f5c019f6-f386-4ec0-8653-79305073b7f6")
        val SHUTTER_OFF_TIME_MS_CHAR_UUID: UUID = UUID.fromString("5e89b95e-89b8-4894-9a0a-dbb5b43971a7")

        // Shutter Mode Service & Characteristic (decoded from NimBLE little-endian BLE_UUID128_INIT)
        val SHUTTER_MODE_SERVICE_UUID: UUID = UUID.fromString("5fcb6f44-5e27-41e2-8024-872a1f225a2a")
        val SHUTTER_MODE_CHAR_UUID: UUID = UUID.fromString("64491603-ea5b-4597-8886-d0f4b26c0810")

        fun encodeLittleEndianInt32(value: Int): ByteArray {
            return ByteBuffer.allocate(4)
                .order(ByteOrder.LITTLE_ENDIAN)
                .putInt(value)
                .array()
        }

        fun requiredBlePermissions(): List<String> {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                listOf(
                    Manifest.permission.BLUETOOTH_SCAN,
                    Manifest.permission.BLUETOOTH_CONNECT,
                )
            } else {
                listOf(Manifest.permission.ACCESS_FINE_LOCATION)
            }
        }
    }
}
