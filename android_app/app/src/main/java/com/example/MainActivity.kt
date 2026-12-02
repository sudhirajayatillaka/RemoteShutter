package com.example

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ble.AndroidBleShutterController
import com.example.data.DataStoreTimingPreferencesRepository
import com.example.ui.ShutterViewModel
import com.example.ui.components.DeviceScanningDialog
import com.example.ui.components.ShutterControlScreen
import com.example.ui.theme.ShutterLinkTheme

class MainActivity : ComponentActivity() {

    private val viewModel: ShutterViewModel by viewModels {
        ShutterViewModel.Factory(
            bleController = AndroidBleShutterController(applicationContext),
            preferencesRepository = DataStoreTimingPreferencesRepository(applicationContext),
        )
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ShutterLinkTheme {
                val uiState by viewModel.uiState.collectAsStateWithLifecycle()
                val context = LocalContext.current

                val permissionLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.RequestMultiplePermissions(),
                ) {
                    viewModel.onEnvironmentChanged()
                }

                val enableBluetoothLauncher = rememberLauncherForActivityResult(
                    contract = ActivityResultContracts.StartActivityForResult(),
                ) {
                    viewModel.onEnvironmentChanged()
                }

                DisposableEffect(context) {
                    val receiver = object : BroadcastReceiver() {
                        override fun onReceive(ctx: Context?, intent: Intent?) {
                            if (intent?.action == BluetoothAdapter.ACTION_STATE_CHANGED) {
                                viewModel.onEnvironmentChanged()
                            }
                        }
                    }
                    context.registerReceiver(
                        receiver,
                        IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
                    )
                    onDispose {
                        context.unregisterReceiver(receiver)
                    }
                }

                ShutterControlScreen(
                    uiState = uiState,
                    onOpenDevicePicker = viewModel::onOpenDevicePicker,
                    onModeSelected = viewModel::onModeSelected,
                    onOnTimeChanged = viewModel::onOnTimeChanged,
                    onOffTimeChanged = viewModel::onOffTimeChanged,
                    onTimeUnitSelected = viewModel::onTimeUnitSelected,
                    onSendTiming = viewModel::onSendTiming,
                )

                if (uiState.isDevicePickerOpen) {
                    DeviceScanningDialog(
                        uiState = uiState,
                        onSelectDevice = viewModel::onSelectDevice,
                        onDisconnectDevice = viewModel::onDisconnectDevice,
                        onRescan = viewModel::onRefreshScan,
                        onRequestPermission = {
                            permissionLauncher.launch(
                                AndroidBleShutterController.requiredBlePermissions().toTypedArray(),
                            )
                        },
                        onEnableBluetooth = {
                            enableBluetoothLauncher.launch(
                                Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),
                            )
                        },
                        onDismiss = viewModel::onCloseDevicePicker,
                    )
                }
            }
        }
    }
}
