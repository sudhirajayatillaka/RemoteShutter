package com.example

import com.example.ble.AndroidBleShutterController
import com.example.ble.BleShutterController
import com.example.data.SavedTimingConfig
import com.example.data.TimingPreferencesRepository
import com.example.model.BleAvailability
import com.example.model.BleConnectionState
import com.example.model.BleDeviceItem
import com.example.model.ShutterMode
import com.example.model.TimeUnitOption
import com.example.ui.ShutterViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ShutterViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `selecting mode and sending timing transmits expected BLE commands when connected`() = runTest {
        val fakeBle = FakeBleShutterController()
        val fakePrefs = FakeTimingPreferencesRepository()
        val viewModel = ShutterViewModel(fakeBle, fakePrefs)
        advanceUntilIdle()

        val device = BleDeviceItem(
            name = "RemoteShutter",
            address = "F4:12:FA:88:19:02",
            rssi = -54,
        )
        viewModel.onSelectDevice(device)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.isConnected)
        assertFalse(viewModel.uiState.value.isDevicePickerOpen)

        viewModel.onModeSelected(ShutterMode.ON)
        assertEquals(ShutterMode.ON, viewModel.uiState.value.activeMode)
        assertEquals("TX · MODE=ON (2)", viewModel.uiState.value.txLog)
        assertEquals(listOf(ShutterMode.ON), fakeBle.sentModes)

        viewModel.onOnTimeChanged("1.5")
        viewModel.onOffTimeChanged("3.0")
        viewModel.onTimeUnitSelected(TimeUnitOption.SECONDS)
        advanceUntilIdle()

        assertEquals("1.5s ON · 3.0s OFF", viewModel.uiState.value.cycleSummary)

        viewModel.onSendTiming()
        assertEquals("TX · ON=1.5s OFF=3.0s", viewModel.uiState.value.txLog)
        assertEquals(1500 to 3000, fakeBle.sentTimings.last())

        // Selecting TIMER ensures current timing is sent before enabling TIMER mode
        viewModel.onModeSelected(ShutterMode.TIMER)
        assertEquals(ShutterMode.TIMER, viewModel.uiState.value.activeMode)
        assertEquals("TX · MODE=TIMER (1)", viewModel.uiState.value.txLog)
        assertEquals(1500 to 3000, fakeBle.sentTimings.last())
        assertEquals(ShutterMode.TIMER, fakeBle.sentModes.last())

        viewModel.onModeSelected(ShutterMode.OFF)
        assertEquals(ShutterMode.OFF, viewModel.uiState.value.activeMode)
        assertEquals("TX · MODE=OFF (0)", viewModel.uiState.value.txLog)
        assertEquals(ShutterMode.OFF, fakeBle.sentModes.last())
    }

    @Test
    fun `decimal sanitization strips invalid characters and extra dots`() = runTest {
        val viewModel = ShutterViewModel(
            FakeBleShutterController(),
            FakeTimingPreferencesRepository(),
        )
        advanceUntilIdle()

        viewModel.onOnTimeChanged("12.3.4abc")
        assertEquals("12.34", viewModel.uiState.value.onTimeInput)
    }

    @Test
    fun `nimble UUIDs and little-endian int32 encoding match ESP32-C3 firmware`() {
        assertEquals(
            "b717015a-3ad0-4987-a76b-6c87e9811df0",
            AndroidBleShutterController.SHUTTER_TIMER_SERVICE_UUID.toString(),
        )
        assertEquals(
            "f5c019f6-f386-4ec0-8653-79305073b7f6",
            AndroidBleShutterController.SHUTTER_ON_TIME_MS_CHAR_UUID.toString(),
        )
        assertEquals(
            "5e89b95e-89b8-4894-9a0a-dbb5b43971a7",
            AndroidBleShutterController.SHUTTER_OFF_TIME_MS_CHAR_UUID.toString(),
        )
        assertEquals(
            "5fcb6f44-5e27-41e2-8024-872a1f225a2a",
            AndroidBleShutterController.SHUTTER_MODE_SERVICE_UUID.toString(),
        )
        assertEquals(
            "64491603-ea5b-4597-8886-d0f4b26c0810",
            AndroidBleShutterController.SHUTTER_MODE_CHAR_UUID.toString(),
        )

        // 1500 ms = 0x000005DC -> little endian [0xDC, 0x05, 0x00, 0x00]
        assertArrayEquals(
            byteArrayOf(0xDC.toByte(), 0x05, 0x00, 0x00),
            AndroidBleShutterController.encodeLittleEndianInt32(1500),
        )
        assertEquals(0.toByte(), ShutterMode.OFF.wireValue)
        assertEquals(1.toByte(), ShutterMode.TIMER.wireValue)
        assertEquals(2.toByte(), ShutterMode.ON.wireValue)
    }

    private class FakeBleShutterController : BleShutterController {
        private val _availability = MutableStateFlow(BleAvailability.AVAILABLE)
        override val availability: StateFlow<BleAvailability> = _availability

        private val _isScanning = MutableStateFlow(false)
        override val isScanning: StateFlow<Boolean> = _isScanning

        private val _discoveredDevices = MutableStateFlow<List<BleDeviceItem>>(emptyList())
        override val discoveredDevices: StateFlow<List<BleDeviceItem>> = _discoveredDevices

        private val _connectionState = MutableStateFlow<BleConnectionState>(BleConnectionState.Disconnected)
        override val connectionState: StateFlow<BleConnectionState> = _connectionState

        private val _lastEventLog = MutableStateFlow<String?>(null)
        override val lastEventLog: StateFlow<String?> = _lastEventLog

        val sentModes = mutableListOf<ShutterMode>()
        val sentTimings = mutableListOf<Pair<Int, Int>>()

        override fun refreshEnvironmentState() = Unit

        override fun startScan() {
            _isScanning.value = true
        }

        override fun stopScan() {
            _isScanning.value = false
        }

        override fun connect(device: BleDeviceItem) {
            _connectionState.value = BleConnectionState.Connected(
                device = device,
                characteristicUuid = AndroidBleShutterController.SHUTTER_MODE_CHAR_UUID.toString(),
            )
            _lastEventLog.value = "Paired: ${device.name}"
        }

        override fun disconnect() {
            _connectionState.value = BleConnectionState.Disconnected
        }

        override fun sendMode(mode: ShutterMode): Result<Unit> {
            sentModes += mode
            return Result.success(Unit)
        }

        override fun sendTiming(onTimeMs: Int, offTimeMs: Int): Result<Unit> {
            sentTimings += (onTimeMs to offTimeMs)
            return Result.success(Unit)
        }

        override fun release() = Unit
    }

    private class FakeTimingPreferencesRepository : TimingPreferencesRepository {
        private val _flow = MutableStateFlow(SavedTimingConfig())
        override val timingConfigFlow: Flow<SavedTimingConfig> = _flow

        override suspend fun saveTimingConfig(
            onTime: String,
            offTime: String,
            unit: TimeUnitOption,
        ) {
            _flow.value = SavedTimingConfig(onTime, offTime, unit)
        }
    }
}
