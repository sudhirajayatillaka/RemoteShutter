# Remote Shutter

Remote Shutter is a Bluetooth Low Energy camera shutter remote consisting of ESP32-C3 firmware and an Android control app.

The ESP32-C3 exposes a BLE GATT interface that controls a camera's autofocus and shutter outputs. The Android app scans for the remote, connects to it, selects shutter behavior, and configures ON/OFF timing cycles.

## Features

- BLE device discovery and connection from Android
- Continuous timer mode with configurable ON and OFF durations
- Direct ON and OFF shutter modes
- Battery-level reporting from the ESP32-C3
- Timing values remembered in Android DataStore
- Seconds, milliseconds, and minutes supported in the app
- ESP32-C3 deep-light-power configuration and NimBLE GATT server

## App screenshots

| Main control screen | BLE device scanner |
|---|---|
| ![Remote shutter main control screen](images/app_main.jpeg) | ![Remote shutter BLE device scanner](images/app_scan.jpeg) |

## Repository layout

```text
RemoteShutter/
├── firmware/                 ESP-IDF firmware for ESP32-C3
│   ├── main/main.c           BLE services, ADC, GPIO, and shutter task
│   └── CMakeLists.txt        ESP-IDF project configuration
├── android_app/              Android Jetpack Compose app
│   └── app/src/main/java     BLE controller, UI, ViewModel, and preferences
├── Schematic/                Hardware schematic PDF
├── images/                   Prototype photos
└── .vscode/settings.json     Local firmware CMake source directory
```

## Hardware

The firmware target is an **ESP32-C3**. The configured outputs and battery input are:

| Signal | ESP32-C3 GPIO |
|---|---:|
| Camera autofocus | GPIO 20 |
| Camera shutter release | GPIO 21 |
| Battery voltage / 2 | GPIO 1 / ADC_CHANNEL_1 |

The battery circuit must divide the battery voltage by two before it reaches GPIO 1. The firmware treats 3.30 V as 0% and 4.20 V as 100% battery.

GPIO 20 and GPIO 21 are configured as outputs. The intended camera connection uses these signals to control the autofocus and shutter circuits. Refer to the provided [schematic](Schematic/Schematic_2026-12-01.pdf) before wiring.

Prototype photographs showing the top and bottom of the circuit board:

| Top | Bottom |
|---|---|
| ![Prototype top](images/prot_up.jpg) | ![Prototype bottom](images/prot_down.jpg) |

## BLE protocol

The device advertises as **RemoteShutter**.

| Service | Characteristic | UUID | Operations |
|---|---|---|---|
| Battery Level | Battery Level | `0000180f-...` / `00002a19-...` | Read |
| Shutter Timer | ON time in milliseconds | `b717015a-3ad0-4987-a76b-6c87e9811df0` / `f5c019f6-f386-4ec0-8653-79305073b7f6` | Read, Write |
| Shutter Timer | OFF time in milliseconds | `b717015a-3ad0-4987-a76b-6c87e9811df0` / `5e89b95e-89b8-4894-9a0a-dbb5b43971a7` | Read, Write |
| Shutter Mode | Mode | `5fcb6f44-5e27-41e2-8024-872a1f225a2a` / `64491603-ea5b-4597-8886-d0f4b26c0810` | Read, Write |

The mode characteristic accepts one byte:

| Value | Mode |
|---:|---|
| `0` | OFF: release the shutter output |
| `1` | TIMER: toggle the shutter output using the configured ON/OFF durations |
| `2` | ON: hold the shutter output active |

The timer characteristic values are little-endian signed 32-bit integers in milliseconds. The Android app converts seconds or minutes to milliseconds before writing them.

## Build and flash the firmware

### Prerequisites

- ESP-IDF with support for ESP32-C3
- An ESP32-C3 board connected by USB
- CMake and Ninja available through the ESP-IDF environment

From an ESP-IDF terminal:

```powershell
cd firmware
idf.py set-target esp32c3
idf.py build
idf.py -p COM5 flash monitor
```

Replace `COM5` with the serial port used by your board. The existing `sdkconfig` is configured for:

- ESP32-C3
- 4 MB flash
- NimBLE Bluetooth
- 160 MHz maximum CPU frequency
- Light-sleep support

To open a clean configuration menu:

```powershell
idf.py menuconfig
```

## Build the Android app

### Prerequisites

- Android Studio
- Android SDK 36
- A BLE-capable Android device
- Android 7.0/API 24 or newer

Open the `android_app` directory in Android Studio, allow Gradle synchronization, and run the `app` configuration on a physical device.

The app requests runtime BLE permissions appropriate to the Android version. Android 12 and newer require Bluetooth scan and connect permissions; older versions use fine location permission for BLE scanning.

From Windows PowerShell:

```powershell
cd android_app
.\gradlew.bat assembleDebug
.\gradlew.bat testDebugUnitTest
```

The debug APK is created at:

```text
android_app/app/build/outputs/apk/debug/app-debug.apk
```

## Usage

1. Flash the ESP32-C3 firmware and power on the remote.
2. Install and open the Android app on an Android device.
3. Enable Bluetooth and grant the requested BLE permissions.
4. Open the device picker and wait for **RemoteShutter** to appear.
5. Connect to the remote.
6. Choose **ON**, **OFF**, or **TIMER**.
7. For timer mode, enter ON and OFF durations, select a time unit, and send them over BLE.

Timing preferences are stored locally by the Android app in `shutterlink_preferences`.

## Development notes

- The app uses Kotlin, Jetpack Compose, coroutines, and Android DataStore Preferences.
- BLE operations are serialized through a GATT write queue.
- Battery level is read once while the GATT services are discovered.
- The firmware uses NimBLE in peripheral mode and advertises continuously after connecting or disconnecting.
- Generated firmware builds and Android build artifacts are excluded or ignored in normal repository workflows.
