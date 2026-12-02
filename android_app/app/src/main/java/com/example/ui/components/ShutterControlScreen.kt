package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Send
import androidx.compose.material.icons.outlined.Bluetooth
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.BluetoothSearching
import androidx.compose.material.icons.outlined.Camera
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.HourglassEmpty
import androidx.compose.material.icons.outlined.PowerSettingsNew
import androidx.compose.material.icons.outlined.ShutterSpeed
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.model.BleConnectionState
import com.example.model.ShutterMode
import com.example.model.ShutterUiState
import com.example.model.TimeUnitOption
import com.example.ui.theme.LocalShutterLinkExtendedColors
import com.example.ui.theme.ShutterLinkMonoStyles

@Composable
fun ShutterControlScreen(
    uiState: ShutterUiState,
    onOpenDevicePicker: () -> Unit,
    onModeSelected: (ShutterMode) -> Unit,
    onOnTimeChanged: (String) -> Unit,
    onOffTimeChanged: (String) -> Unit,
    onTimeUnitSelected: (TimeUnitOption) -> Unit,
    onSendTiming: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalShutterLinkExtendedColors.current
    val focusManager = LocalFocusManager.current
    val scrollState = rememberScrollState()

    Scaffold(
        modifier = modifier.fillMaxSize(),
        containerColor = MaterialTheme.colorScheme.surface,
        contentWindowInsets = WindowInsets.safeDrawing,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter,
        ) {
            Column(
                modifier = Modifier
                    .widthIn(max = 600.dp)
                    .fillMaxWidth()
                    .verticalScroll(scrollState)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .padding(bottom = 20.dp),
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                TopHeaderBar(
                    uiState = uiState,
                    onOpenDevicePicker = onOpenDevicePicker,
                )

                BleStatusBanner(
                    uiState = uiState,
                    onOpenDevicePicker = onOpenDevicePicker,
                )

                ShutterModeSection(
                    activeMode = uiState.activeMode,
                    onModeSelected = onModeSelected,
                )

                TimerConfigurationCard(
                    onTimeInput = uiState.onTimeInput,
                    offTimeInput = uiState.offTimeInput,
                    selectedUnit = uiState.timeUnit,
                    cycleSummary = uiState.cycleSummary,
                    onOnTimeChanged = onOnTimeChanged,
                    onOffTimeChanged = onOffTimeChanged,
                    onTimeUnitSelected = onTimeUnitSelected,
                    onSendTiming = {
                        focusManager.clearFocus()
                        onSendTiming()
                    },
                    cardBackground = extendedColors.cardElevated,
                    inputBackground = extendedColors.inputBackground,
                )
            }
        }
    }
}

@Composable
private fun TopHeaderBar(
    uiState: ShutterUiState,
    onOpenDevicePicker: () -> Unit,
) {
    val extendedColors = LocalShutterLinkExtendedColors.current

    val pillLabel = when (val conn = uiState.connectionState) {
        is BleConnectionState.Connected -> conn.device.name
        is BleConnectionState.Connecting -> conn.device.name
        BleConnectionState.Disconnected -> if (uiState.isScanning) {
            stringResource(R.string.ble_scanning)
        } else {
            stringResource(R.string.ble_not_connected)
        }
    }

    val pillIcon = when {
        uiState.connectionState is BleConnectionState.Connected -> Icons.Outlined.BluetoothConnected
        uiState.isScanning || uiState.connectionState is BleConnectionState.Connecting ->
            Icons.Outlined.BluetoothSearching
        else -> Icons.Outlined.Bluetooth
    }

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.headlineLarge,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = stringResource(R.string.subtitle_ble_remote),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }

        Surface(
            onClick = onOpenDevicePicker,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .testTag("open_ble_picker_button"),
            shape = CircleShape,
            color = extendedColors.cardElevated,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Icon(
                    imageVector = pillIcon,
                    contentDescription = null,
                    tint = if (uiState.isConnected || uiState.isScanning) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = pillLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthIn(max = 132.dp),
                )
                Icon(
                    imageVector = Icons.Outlined.ExpandMore,
                    contentDescription = stringResource(R.string.ble_devices_btn),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun BleStatusBanner(
    uiState: ShutterUiState,
    onOpenDevicePicker: () -> Unit,
) {
    val extendedColors = LocalShutterLinkExtendedColors.current

    val statusTitle = when (val conn = uiState.connectionState) {
        is BleConnectionState.Connected -> buildString {
            append("Connected · ${conn.device.formattedRssi}")
            conn.batteryPercent?.let { append(" · Batt $it%") }
        }
        is BleConnectionState.Connecting -> "Connecting · ${conn.device.name}"
        BleConnectionState.Disconnected -> if (uiState.isScanning) {
            stringResource(R.string.ble_searching)
        } else {
            stringResource(R.string.ble_not_connected)
        }
    }

    val dotColor = when (uiState.connectionState) {
        is BleConnectionState.Connected -> extendedColors.successDot
        is BleConnectionState.Connecting -> MaterialTheme.colorScheme.primary
        BleConnectionState.Disconnected -> if (uiState.isScanning) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outline
        }
    }

    val infiniteTransition = rememberInfiniteTransition(label = "ble_dot_pulse")
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 1f,
        targetValue = 0.35f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 700),
            repeatMode = RepeatMode.Reverse,
        ),
        label = "pulse_alpha",
    )
    val shouldPulse = uiState.isScanning || uiState.connectionState is BleConnectionState.Connecting

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Row(
                modifier = Modifier.weight(1f).padding(end = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(10.dp)
                        .alpha(if (shouldPulse) pulseAlpha else 1f)
                        .clip(CircleShape)
                        .background(dotColor),
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = statusTitle,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = uiState.txLog,
                        style = ShutterLinkMonoStyles.monoMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("ble_tx_log_text"),
                    )
                }
            }

            Surface(
                onClick = onOpenDevicePicker,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("devices_banner_button"),
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
            ) {
                Text(
                    text = stringResource(R.string.ble_devices_btn),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
}

@Composable
private fun ShutterModeSection(
    activeMode: ShutterMode,
    onModeSelected: (ShutterMode) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = stringResource(R.string.shutter_mode_title),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = "MODE: ${activeMode.label}",
                style = ShutterLinkMonoStyles.monoMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("active_mode_badge"),
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            ShutterModeButton(
                label = stringResource(R.string.mode_on),
                icon = Icons.Outlined.Camera,
                selected = activeMode == ShutterMode.ON,
                useSecondaryAccent = false,
                onClick = { onModeSelected(ShutterMode.ON) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_on_button"),
            )
            ShutterModeButton(
                label = stringResource(R.string.mode_off),
                icon = Icons.Outlined.PowerSettingsNew,
                selected = activeMode == ShutterMode.OFF,
                useSecondaryAccent = false,
                onClick = { onModeSelected(ShutterMode.OFF) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_off_button"),
            )
            ShutterModeButton(
                label = stringResource(R.string.mode_timer),
                icon = Icons.Outlined.Timer,
                selected = activeMode == ShutterMode.TIMER,
                useSecondaryAccent = true,
                onClick = { onModeSelected(ShutterMode.TIMER) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("mode_timer_button"),
            )
        }
    }
}

@Composable
private fun ShutterModeButton(
    label: String,
    icon: ImageVector,
    selected: Boolean,
    useSecondaryAccent: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val extendedColors = LocalShutterLinkExtendedColors.current

    val targetContainerColor = when {
        selected && useSecondaryAccent -> MaterialTheme.colorScheme.secondary
        selected -> MaterialTheme.colorScheme.primary
        else -> extendedColors.cardElevated
    }
    val targetContentColor = when {
        selected && useSecondaryAccent -> MaterialTheme.colorScheme.onSecondary
        selected -> MaterialTheme.colorScheme.onPrimary
        else -> MaterialTheme.colorScheme.onSurface
    }
    val targetBorderColor = when {
        selected && useSecondaryAccent -> MaterialTheme.colorScheme.secondary
        selected -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.outlineVariant
    }

    val containerColor by animateColorAsState(
        targetValue = targetContainerColor,
        animationSpec = tween(durationMillis = 100),
        label = "mode_container_color",
    )
    val contentColor by animateColorAsState(
        targetValue = targetContentColor,
        animationSpec = tween(durationMillis = 100),
        label = "mode_content_color",
    )
    val borderColor by animateColorAsState(
        targetValue = targetBorderColor,
        animationSpec = tween(durationMillis = 100),
        label = "mode_border_color",
    )

    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 76.dp),
        shape = MaterialTheme.shapes.medium,
        color = containerColor,
        contentColor = contentColor,
        border = BorderStroke(1.dp, borderColor),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(24.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun TimerConfigurationCard(
    onTimeInput: String,
    offTimeInput: String,
    selectedUnit: TimeUnitOption,
    cycleSummary: String,
    onOnTimeChanged: (String) -> Unit,
    onOffTimeChanged: (String) -> Unit,
    onTimeUnitSelected: (TimeUnitOption) -> Unit,
    onSendTiming: () -> Unit,
    cardBackground: androidx.compose.ui.graphics.Color,
    inputBackground: androidx.compose.ui.graphics.Color,
) {
    var unitMenuExpanded by remember { mutableStateOf(false) }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = cardBackground,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Card Header + Time Unit Selector
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier.weight(1f).padding(end = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Text(
                        text = stringResource(R.string.timer_config_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                        text = stringResource(R.string.timer_config_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Box {
                    Surface(
                        onClick = { unitMenuExpanded = true },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .testTag("time_unit_button"),
                        shape = RoundedCornerShape(8.dp),
                        color = inputBackground,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = selectedUnit.displayLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Icon(
                                imageVector = Icons.Outlined.ExpandMore,
                                contentDescription = stringResource(R.string.time_unit_desc),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = unitMenuExpanded,
                        onDismissRequest = { unitMenuExpanded = false },
                    ) {
                        TimeUnitOption.entries.forEach { option ->
                            DropdownMenuItem(
                                text = {
                                    Text(
                                        text = option.displayLabel,
                                        style = MaterialTheme.typography.labelMedium,
                                    )
                                },
                                onClick = {
                                    unitMenuExpanded = false
                                    onTimeUnitSelected(option)
                                },
                            )
                        }
                    }
                }
            }

            // 2-Column ON Time / OFF Time Inputs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                TimingInputField(
                    label = stringResource(R.string.on_time_label),
                    helper = stringResource(R.string.on_time_helper),
                    value = onTimeInput,
                    onValueChange = onOnTimeChanged,
                    icon = Icons.Outlined.ShutterSpeed,
                    iconTint = MaterialTheme.colorScheme.primary,
                    inputBackground = inputBackground,
                    imeAction = ImeAction.Next,
                    onDone = {},
                    modifier = Modifier.weight(1f),
                    testTag = "on_time_input",
                )

                TimingInputField(
                    label = stringResource(R.string.off_time_label),
                    helper = stringResource(R.string.off_time_helper),
                    value = offTimeInput,
                    onValueChange = onOffTimeChanged,
                    icon = Icons.Outlined.HourglassEmpty,
                    iconTint = MaterialTheme.colorScheme.secondary,
                    inputBackground = inputBackground,
                    imeAction = ImeAction.Done,
                    onDone = onSendTiming,
                    modifier = Modifier.weight(1f),
                    testTag = "off_time_input",
                )
            }

            // Live Cycle Readout
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(R.string.cycle_summary_label),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = cycleSummary,
                        style = ShutterLinkMonoStyles.monoMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.testTag("cycle_summary_text"),
                    )
                }
            }

            // Primary Send Action
            Button(
                onClick = onSendTiming,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 52.dp)
                    .testTag("send_timing_button"),
                shape = MaterialTheme.shapes.medium,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                ),
                contentPadding = PaddingValues(horizontal = 24.dp, vertical = 14.dp),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.Send,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.size(8.dp))
                Text(
                    text = stringResource(R.string.send_timing_cta),
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }
    }
}

@Composable
private fun TimingInputField(
    label: String,
    helper: String,
    value: String,
    onValueChange: (String) -> Unit,
    icon: ImageVector,
    iconTint: androidx.compose.ui.graphics.Color,
    inputBackground: androidx.compose.ui.graphics.Color,
    imeAction: ImeAction,
    onDone: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
) {
    var isFocused by remember { mutableStateOf(false) }
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) {
            MaterialTheme.colorScheme.primary
        } else {
            MaterialTheme.colorScheme.outlineVariant
        },
        animationSpec = tween(durationMillis = 100),
        label = "input_border_color",
    )

    Column(
        modifier = modifier,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 54.dp)
                .clip(MaterialTheme.shapes.medium)
                .background(inputBackground)
                .border(1.dp, borderColor, MaterialTheme.shapes.medium)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = iconTint,
                    modifier = Modifier.size(18.dp),
                )

                Box(modifier = Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(
                            text = "0.0",
                            style = ShutterLinkMonoStyles.monoLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                        )
                    }
                    BasicTextField(
                        value = value,
                        onValueChange = onValueChange,
                        singleLine = true,
                        textStyle = ShutterLinkMonoStyles.monoLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface,
                        ),
                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = imeAction,
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = { onDone() },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .onFocusChanged { isFocused = it.isFocused }
                            .testTag(testTag),
                    )
                }
            }
        }

        Text(
            text = helper,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
