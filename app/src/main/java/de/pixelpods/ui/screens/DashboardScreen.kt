package de.pixelpods.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.SettingsVoice
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState

enum class WidgetPresetSize {
    MINI_1X1,
    SQUARE_2X2,
    WIDE_4X2
}

enum class QuickTileKind {
    MODE_CYCLE,
    CONTROL_DIALOG,
    CONVERSATION
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DashboardScreen(
    state: PodsUiState,
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    onReconnectClick: () -> Unit,
    onPinWidgetPreset: (WidgetPresetSize) -> Unit,
    onAddQuickTile: (QuickTileKind) -> Unit,
    onOpenPixelClearCallingSettings: () -> Unit,
    onSelectNoiseMode: (NoiseControlMode) -> Unit,
    onAdaptiveStrengthChange: (Int) -> Unit,
    onToggleConversationAwareness: (Boolean) -> Unit,
    onToggleStemMode: (NoiseControlMode) -> Unit,
    onToggleInEarAutoPause: (Boolean) -> Unit,
    onToggleOneBudAnc: (Boolean) -> Unit,
    onToggleCaseSounds: (Boolean) -> Unit,
    onUpdateCallSettings: (CallEnhancerSettings) -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            LargeTopAppBar(
                title = {
                    Column {
                        Text(
                            text = "PixelPods",
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "AirPods Pro 2 × Google Pixel 8 Pro",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                },
                actions = {
                    IconButton(onClick = onReconnectClick) {
                        Icon(
                            imageVector = Icons.Outlined.Refresh,
                            contentDescription = "AirPods neu verbinden"
                        )
                    }
                },
                scrollBehavior = scrollBehavior
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            if (missingPermissions.isNotEmpty()) {
                PermissionsOnboardingCard(
                    missingCount = missingPermissions.size,
                    onGrantClick = onRequestPermissions
                )
            }

            HeroConnectionAndBatteryCard(
                state = state,
                onReconnectClick = onReconnectClick,
                onPinDefaultWidgetClick = { onPinWidgetPreset(WidgetPresetSize.SQUARE_2X2) }
            )

            WidgetsAndQuickTilesCard(
                onPinWidgetPreset = onPinWidgetPreset,
                onAddQuickTile = onAddQuickTile
            )

            ListeningModeControlCard(
                state = state,
                onSelectMode = onSelectNoiseMode,
                onAdaptiveStrengthChange = onAdaptiveStrengthChange,
                onToggleConversationAwareness = onToggleConversationAwareness
            )

            SmartCallEnhancerCard(
                state = state,
                onUpdateCallSettings = onUpdateCallSettings,
                onOpenPixelClearCalling = onOpenPixelClearCallingSettings
            )

            StemAndComfortCard(
                state = state,
                onToggleStemMode = onToggleStemMode,
                onToggleInEarAutoPause = onToggleInEarAutoPause,
                onToggleOneBudAnc = onToggleOneBudAnc,
                onToggleCaseSounds = onToggleCaseSounds
            )

            Spacer(modifier = Modifier.height(24.dp))
        }
    }
}

@Composable
private fun PermissionsOnboardingCard(
    missingCount: Int,
    onGrantClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer
        ),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Security,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer
                )
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "Berechtigungen erforderlich ($missingCount offen)",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onErrorContainer
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "Für die direkte AAP-L2CAP-Steuerung, Akkustände im Widget und die automatische " +
                    "Telefonie-Optimierung benötigt PixelPods Bluetooth- und Telefonstatus-Zugriff.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onGrantClick) {
                Text("Berechtigungen jetzt freigeben")
            }
        }
    }
}

@Composable
private fun HeroConnectionAndBatteryCard(
    state: PodsUiState,
    onReconnectClick: () -> Unit,
    onPinDefaultWidgetClick: () -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
        ),
        shape = RoundedCornerShape(28.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(44.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primaryContainer)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            text = state.metadata.name,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                        val subText = buildString {
                            append(
                                when (val st = state.aapStatus) {
                                    is AapConnectionStatus.Connected -> "AAP Direktkanal aktiv (PSM 0x1001)"
                                    is AapConnectionStatus.Connecting -> "Verbinde AAP-Kanal…"
                                    is AapConnectionStatus.BleFallbackOnly -> "Nur BLE-Lesemodus"
                                    is AapConnectionStatus.Error -> st.message
                                    AapConnectionStatus.Disconnected ->
                                        if (state.lidState.labelDe.isNotBlank()) state.lidState.labelDe
                                        else if (state.hasBleKeys) "Standby · Closed-Case BLE aktiv"
                                        else "Nicht verbunden"
                                }
                            )
                            if (state.metadata.firmwareVersion.isNotBlank()) {
                                append(" · FW ${state.metadata.firmwareVersion}")
                            }
                        }
                        Text(
                            text = subText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Surface(
                color = if (state.hasBleKeys) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = if (state.hasBleKeys) {
                        "IRK & AES-Schlüssel aktiv: 1%-genaue Akkuanzeige auch getrennt & bei geschlossenem Case."
                    } else {
                        "Tipp: Verbinde die AirPods einmal kurz aktiv, damit PixelPods den IRK- & AES-Schlüssel für die 1%-Closed-Case-Anzeige speichert."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (state.hasBleKeys) {
                        MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                )
            }

            if (state.aapStatus is AapConnectionStatus.BleFallbackOnly) {
                Spacer(Modifier.height(10.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = state.aapStatus.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(12.dp)
                    )
                }
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                BatteryGaugeItem(
                    title = "Links",
                    battery = state.battery.left,
                    subtitle = state.primaryPlacement.labelDe
                )
                BatteryGaugeItem(
                    title = "Rechts",
                    battery = state.battery.right,
                    subtitle = state.secondaryPlacement.labelDe
                )
                BatteryGaugeItem(
                    title = "Ladecase",
                    battery = state.battery.case,
                    subtitle = if (state.battery.isExactOnePercent) "1%-Präzision" else "BLE-Beacon"
                )
            }

            Spacer(Modifier.height(18.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onReconnectClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Outlined.BluetoothConnected, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Verbinden")
                }
                OutlinedButton(
                    onClick = onPinDefaultWidgetClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("2×2 Widget")
                }
            }
        }
    }
}

@Composable
private fun WidgetsAndQuickTilesCard(
    onPinWidgetPreset: (WidgetPresetSize) -> Unit,
    onAddQuickTile: (QuickTileKind) -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            SectionHeader(
                icon = Icons.Outlined.AutoAwesome,
                title = "Widgets & Quick-Settings-Kacheln",
                subtitle = "Mit 1 Tipp auf dem Homescreen oder in der Statusleiste platzieren"
            )

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Homescreen-Widgets (frei skalierbar von 1×1 bis 4×3):",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = { onPinWidgetPreset(WidgetPresetSize.MINI_1X1) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("1×1 Mini")
                }
                FilledTonalButton(
                    onClick = { onPinWidgetPreset(WidgetPresetSize.SQUARE_2X2) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("2×2 Quadrat")
                }
                FilledTonalButton(
                    onClick = { onPinWidgetPreset(WidgetPresetSize.WIDE_4X2) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("4×2 Leiste")
                }
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            Text(
                text = "Schnelleinstellungen (Statusleiste / Kacheln):",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedButton(
                    onClick = { onAddQuickTile(QuickTileKind.CONTROL_DIALOG) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+ Control-Popup")
                }
                OutlinedButton(
                    onClick = { onAddQuickTile(QuickTileKind.MODE_CYCLE) },
                    modifier = Modifier.weight(1f)
                ) {
                    Text("+ 1-Tap Modus")
                }
            }
            Spacer(Modifier.height(6.dp))
            OutlinedButton(
                onClick = { onAddQuickTile(QuickTileKind.CONVERSATION) },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("+ Kachel „AirPods Gespräch“ (Konversationserkennung)")
            }
        }
    }
}

@Composable
private fun BatteryGaugeItem(
    title: String,
    battery: ComponentBattery,
    subtitle: String
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(68.dp)) {
            val progress = (battery.levelPercent ?: 0) / 100f
            CircularProgressIndicator(
                progress = { progress },
                strokeWidth = 6.dp,
                trackColor = MaterialTheme.colorScheme.surfaceVariant,
                modifier = Modifier.fillMaxSize()
            )
            Text(
                text = battery.levelPercent?.let { "$it%" } ?: "–",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            if (battery.status.isCharging) {
                Icon(
                    imageVector = Icons.Outlined.BatteryChargingFull,
                    contentDescription = "Lädt",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
        Text(
            text = subtitle,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ListeningModeControlCard(
    state: PodsUiState,
    onSelectMode: (NoiseControlMode) -> Unit,
    onAdaptiveStrengthChange: (Int) -> Unit,
    onToggleConversationAwareness: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            SectionHeader(
                icon = Icons.Outlined.GraphicEq,
                title = "Geräuschkontrolle (1-Tap Wechsel)",
                subtitle = state.noiseMode.descriptionDe
            )

            Spacer(Modifier.height(14.dp))

            val modes = listOf(
                NoiseControlMode.OFF,
                NoiseControlMode.TRANSPARENCY,
                NoiseControlMode.ADAPTIVE,
                NoiseControlMode.ANC
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                modes.forEachIndexed { index, mode ->
                    SegmentedButton(
                        selected = state.noiseMode == mode,
                        onClick = { onSelectMode(mode) },
                        shape = SegmentedButtonDefaults.itemShape(index = index, count = modes.size)
                    ) {
                        Text(
                            text = mode.shortLabelDe,
                            maxLines = 1,
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            if (state.noiseMode == NoiseControlMode.ADAPTIVE) {
                Spacer(Modifier.height(16.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Adaptive Geräuschfilterung (H2-Chip)",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = "${state.adaptiveNoiseStrength}%",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Slider(
                    value = state.adaptiveNoiseStrength.toFloat(),
                    onValueChange = { onAdaptiveStrengthChange(it.toInt()) },
                    valueRange = 0f..100f
                )
                Text(
                    text = "Stufenlos 0–100 % einstellbar (feiner als die 3 Stufen auf iOS).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.RecordVoiceOver,
                title = "Konversationserkennung",
                description = if (state.isSpeakingDetected) {
                    "Sprache erkannt – Medienlautstärke aktuell abgesenkt"
                } else {
                    "Senkt Medienlautstärke automatisch ab und hebt Stimmen hervor, sobald du sprichst"
                },
                checked = state.conversationAwarenessEnabled,
                onCheckedChange = onToggleConversationAwareness
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartCallEnhancerCard(
    state: PodsUiState,
    onUpdateCallSettings: (CallEnhancerSettings) -> Unit,
    onOpenPixelClearCalling: () -> Unit
) {
    val cs = state.callSettings
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        ),
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.weight(1f)) {
                    SectionHeader(
                        icon = Icons.Outlined.Call,
                        title = "Besser Telefonieren (Smart Call Enhancer)",
                        subtitle = "Optimiert Mobilfunk- & WhatsApp/VoIP-Gespräche auf dem Pixel 8 Pro"
                    )
                }
                if (state.isCallActive) {
                    AssistChip(
                        onClick = {},
                        label = { Text("Aktiv im Call") }
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.Hearing,
                title = "Auto-Transparenz bei Anrufen",
                description = "Schaltet beim Abheben automatisch auf Transparenz (verhindert dumpfe eigene Stimme im ANC) und nach dem Auflegen zurück",
                checked = cs.autoTransparencyOnCall,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(autoTransparencyOnCall = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.AutoAwesome,
                title = "Konversationserkennung im Call pausieren",
                description = "Verhindert, dass WhatsApp, Teams oder Meet den Gesprächspartner herunterregeln, wenn du selbst sprichst",
                checked = cs.pauseConversationAwarenessInCall,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(pauseConversationAwarenessInCall = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.SettingsVoice,
                title = "H2-Sprachklarheit (Headphone Accommodations)",
                description = "Aktiviert Apples Präsenz-Anhebung (1–4 kHz) für deutlich klarere Stimmen trotz Bluetooth-HFP",
                checked = cs.enableCallVoiceBoost,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(enableCallVoiceBoost = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.Headphones,
                title = "Kopfgesten bei eingehenden Anrufen",
                description = "Kopfnicken = Anruf annehmen · Kopfschütteln = Anruf ablehnen (wie ab iOS 18)",
                checked = cs.headGesturesForCalls,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(headGesturesForCalls = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.TouchApp,
                title = "1× Stiel-Drücken zum Stummschalten (Mute)",
                description = "1× Drücken = Mikrofon stumm/frei · 2× Drücken = Anruf beenden",
                checked = cs.singlePressMuteInCall,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(singlePressMuteInCall = it))
                }
            )

            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.Mic,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "Aktives AirPods-Mikrofon (Tipp gegen Seitenwind)",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(Modifier.height(8.dp))

            val micModes = MicrophoneMode.entries
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                micModes.forEachIndexed { idx, micMode ->
                    SegmentedButton(
                        selected = cs.preferredMicMode == micMode,
                        onClick = { onUpdateCallSettings(cs.copy(preferredMicMode = micMode)) },
                        shape = SegmentedButtonDefaults.itemShape(index = idx, count = micModes.size)
                    ) {
                        Text(
                            text = when (micMode) {
                                MicrophoneMode.AUTO -> "Auto"
                                MicrophoneMode.ALWAYS_LEFT -> "Links"
                                MicrophoneMode.ALWAYS_RIGHT -> "Rechts"
                            },
                            style = MaterialTheme.typography.labelMedium
                        )
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            OutlinedButton(
                onClick = onOpenPixelClearCalling,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Pixel 8 Pro „Klare Anrufe“ (Clear Calling) prüfen")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StemAndComfortCard(
    state: PodsUiState,
    onToggleStemMode: (NoiseControlMode) -> Unit,
    onToggleInEarAutoPause: (Boolean) -> Unit,
    onToggleOneBudAnc: (Boolean) -> Unit,
    onToggleCaseSounds: (Boolean) -> Unit
) {
    Card(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            SectionHeader(
                icon = Icons.Outlined.TouchApp,
                title = "Stiel-Steuerung & Tragekomfort",
                subtitle = "Wähle mindestens 2 Modi für das Gedrückthalten am AirPod-Stiel"
            )

            Spacer(Modifier.height(10.dp))

            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                NoiseControlMode.entries.forEach { mode ->
                    FilterChip(
                        selected = mode in state.stemCycleModes,
                        onClick = { onToggleStemMode(mode) },
                        label = { Text(mode.labelDe) }
                    )
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.Headphones,
                title = "Automatische Ohrerkennung (Play / Pause)",
                description = "Pausiert Medien sofort beim Herausnehmen eines AirPods und setzt beim Einsetzen fort",
                checked = state.inEarAutoPauseEnabled,
                onCheckedChange = onToggleInEarAutoPause
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.Hearing,
                title = "ANC mit nur einem AirPod",
                description = "Erlaubt aktive Geräuschunterdrückung auch bei Einzelnutzung eines Ohrhörers",
                checked = state.oneBudAncEnabled,
                onCheckedChange = onToggleOneBudAnc
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.BatteryChargingFull,
                title = "Ladecase-Töne aktivieren",
                description = "Signalton am Ladecase beim Verbinden mit einem Ladegerät",
                checked = state.caseChargingSoundsEnabled,
                onCheckedChange = onToggleCaseSounds
            )
        }
    }
}

@Composable
private fun SectionHeader(
    icon: ImageVector,
    title: String,
    subtitle: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun SettingSwitchRow(
    icon: ImageVector,
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.width(8.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}
