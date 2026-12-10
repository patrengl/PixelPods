package de.pixelpods.ui.screens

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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.Call
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Hearing
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.SettingsVoice
import androidx.compose.material.icons.outlined.TouchApp
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun AdvancedSettingsTab(
    state: PodsUiState,
    onReconnectClick: () -> Unit,
    onForceBleScan: () -> Unit,
    onOpenHeadMotionTab: () -> Unit,
    onPinWidgetPreset: (WidgetPresetSize) -> Unit,
    onAddQuickTile: (QuickTileKind) -> Unit,
    onOpenPixelClearCallingSettings: () -> Unit,
    onToggleStemMode: (NoiseControlMode) -> Unit,
    onToggleInEarAutoPause: (Boolean) -> Unit,
    onToggleOneBudAnc: (Boolean) -> Unit,
    onToggleCaseSounds: (Boolean) -> Unit,
    onUpdateCallSettings: (CallEnhancerSettings) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        SmartCallEnhancerCard(
            state = state,
            onUpdateCallSettings = onUpdateCallSettings,
            onOpenHeadMotionTab = onOpenHeadMotionTab,
            onOpenPixelClearCalling = onOpenPixelClearCallingSettings
        )

        StemAndComfortCard(
            state = state,
            onToggleStemMode = onToggleStemMode,
            onToggleInEarAutoPause = onToggleInEarAutoPause,
            onToggleOneBudAnc = onToggleOneBudAnc,
            onToggleCaseSounds = onToggleCaseSounds
        )

        WidgetsAndQuickTilesCard(
            onPinWidgetPreset = onPinWidgetPreset,
            onAddQuickTile = onAddQuickTile
        )

        ConnectionAndDiagnosticsCard(
            state = state,
            onReconnectClick = onReconnectClick,
            onForceBleScan = onForceBleScan,
            onOpenHeadMotionTab = onOpenHeadMotionTab
        )

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SmartCallEnhancerCard(
    state: PodsUiState,
    onUpdateCallSettings: (CallEnhancerSettings) -> Unit,
    onOpenHeadMotionTab: () -> Unit,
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
                        title = "Telefonie (Smart Call Enhancer)",
                        subtitle = "Optimiert Mobilfunk- & WhatsApp/VoIP-Gespräche"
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
                description = "Schaltet beim Abheben auf Transparenz und danach wieder zurück",
                checked = cs.autoTransparencyOnCall,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(autoTransparencyOnCall = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.AutoAwesome,
                title = "Konversationserkennung im Call pausieren",
                description = "Verhindert Herunterregeln des Gesprächspartners beim Sprechen",
                checked = cs.pauseConversationAwarenessInCall,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(pauseConversationAwarenessInCall = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.SettingsVoice,
                title = "H2-Sprachklarheit (Headphone Accommodations)",
                description = "Präsenz-Anhebung (1–4 kHz) für klarere Stimmen trotz Bluetooth-HFP",
                checked = cs.enableCallVoiceBoost,
                onCheckedChange = {
                    onUpdateCallSettings(cs.copy(enableCallVoiceBoost = it))
                }
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.Headphones,
                title = "Kopfgesten bei eingehenden Anrufen",
                description = "Kopfnicken = Annehmen · Kopfschütteln = Ablehnen",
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

            Spacer(Modifier.height(12.dp))
            FilledTonalButton(
                onClick = onOpenHeadMotionTab,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.Sensors, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Kopfbewegung & AirPod-Sensoren live ansehen")
                Spacer(Modifier.weight(1f))
                Icon(Icons.Outlined.ChevronRight, contentDescription = null)
            }

            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onOpenPixelClearCalling,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Pixel „Klare Anrufe“ (Clear Calling) prüfen")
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
                title = "Stiel-Steuerung & Komfort",
                subtitle = "Modi für das Gedrückthalten (mindestens 2 auswählen)"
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
                description = "Pausiert Medien beim Herausnehmen · Links: ${state.primaryPlacement.labelDe}, Rechts: ${state.secondaryPlacement.labelDe}",
                checked = state.inEarAutoPauseEnabled,
                onCheckedChange = onToggleInEarAutoPause
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.Hearing,
                title = "ANC mit nur einem AirPod",
                description = "Erlaubt aktive Geräuschunterdrückung bei Einzelnutzung",
                checked = state.oneBudAncEnabled,
                onCheckedChange = onToggleOneBudAnc
            )

            Spacer(Modifier.height(10.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.BatteryChargingFull,
                title = "Ladecase-Töne aktivieren",
                description = "Signalton beim Laden (neuere Firmwares erfordern ggf. iCloud-Case-Auth)",
                checked = state.caseChargingSoundsEnabled,
                onCheckedChange = onToggleCaseSounds
            )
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
                subtitle = "Auf Homescreen oder Statusleiste platzieren"
            )

            Spacer(Modifier.height(12.dp))
            Text(
                text = "Homescreen-Widgets (1×1 bis 4×3 skalierbar):",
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
                text = "Schnelleinstellungen (Statusleiste):",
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
private fun ConnectionAndDiagnosticsCard(
    state: PodsUiState,
    onReconnectClick: () -> Unit,
    onForceBleScan: () -> Unit,
    onOpenHeadMotionTab: () -> Unit
) {
    val diag = state.bleDiagnostics
    Card(
        shape = RoundedCornerShape(24.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            SectionHeader(
                icon = Icons.Outlined.BluetoothConnected,
                title = "Verbindung, Closed-Case BLE & Diagnose",
                subtitle = "AAP-L2CAP-Kanal, Verschlüsselung und BLE-Scanner-Status"
            )

            Spacer(Modifier.height(14.dp))

            val aapDetail = when (val st = state.aapStatus) {
                is AapConnectionStatus.Connected -> "Verbunden (PSM 0x1001 · ${st.deviceAddress})"
                is AapConnectionStatus.Connecting -> "Verbinde L2CAP-Kanal…"
                is AapConnectionStatus.BleFallbackOnly -> "Nur BLE-Modus (${st.reason})"
                is AapConnectionStatus.Error -> "Fehler: ${st.message}"
                AapConnectionStatus.Disconnected -> "Getrennt"
            }
            DiagnosticRow(label = "AAP-Kanal", value = aapDetail)

            val deviceInfo = buildString {
                append("${state.metadata.name} (${state.metadata.modelNumber})")
                if (state.metadata.firmwareVersion.isNotBlank()) {
                    append(" · FW ${state.metadata.firmwareVersion}")
                }
                if (state.metadata.serialNumber.isNotBlank()) {
                    append(" · SN ${state.metadata.serialNumber}")
                }
            }
            DiagnosticRow(label = "Gerät & Firmware", value = deviceInfo)

            DiagnosticRow(
                label = "IRK & AES-1%-Schlüssel",
                value = if (state.hasBleKeys) {
                    "Aktiv (1%-Entschlüsselung & RPA-Filter)"
                } else {
                    "Nicht synchronisiert (einmal kurz aktiv verbinden)"
                }
            )

            val scannerModeLabel = buildString {
                append(if (diag.isPassiveRegistered) "Passiver HW-Scan aktiv" else "Passiv inaktiv")
                append(if (diag.isActiveScanning) " · Vordergrund-Scan aktiv" else "")
            }
            DiagnosticRow(label = "Closed-Case BLE-Monitor", value = scannerModeLabel)

            val beaconSummary = if (diag.lastBeaconEpochMs > 0L) {
                val timeStr = formatClockTime(diag.lastBeaconEpochMs)
                val prec = if (diag.lastBeaconExactOnePercent) "1% AES" else "10% Public"
                val irk = if (diag.lastBeaconVerifiedByIrk) "IRK ✓" else "RSSI-Filter"
                "$timeStr · $prec · $irk (${diag.totalBeaconsReceived} empfangen)"
            } else {
                "Noch kein BLE-Beacon empfangen"
            }
            DiagnosticRow(label = "Letztes BLE-Signal", value = beaconSummary)

            val signalAndLid = buildString {
                append(state.rssiDbm?.let { "$it dBm" } ?: "– dBm")
                append(" · ")
                append(state.lidState.labelDe.ifBlank { "Deckelstatus unbekannt" })
            }
            DiagnosticRow(label = "Signal & Deckel", value = signalAndLid)

            if (diag.lastScanErrorCode != null) {
                Text(
                    text = "BLE-Scan-Fehlercode: ${diag.lastScanErrorCode}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }

            Spacer(Modifier.height(14.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                FilledTonalButton(
                    onClick = onReconnectClick,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("AAP verbinden")
                }
                OutlinedButton(
                    onClick = onForceBleScan,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("BLE jetzt scannen")
                }
            }

            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = onOpenHeadMotionTab,
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Outlined.Sensors, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("Kopfbewegung live testen")
            }

            Spacer(Modifier.height(14.dp))

            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Hinweis zu geschlossenen AirPods: Wenn das Case geschlossen ist, " +
                            "schalten die AirPods Classic-Bluetooth (AAP/ANC-Steuerung) ab. PixelPods " +
                            "aktualisiert die 1%-Akkustände passiv über BLE-Continuity-Beacons beim " +
                            "Schließen, Laden oder kurzen Öffnen. Kontinuierliche Abfragen im Ruhezustand " +
                            "nutzen unter iOS einen iCloud-authentifizierten U1/Find-My-GATT-Kanal, der ohne " +
                            "Apple-Schlüssel auf Android nicht zugänglich ist.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRow(
    label: String,
    value: String
) {
    Column(modifier = Modifier.padding(vertical = 4.dp)) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.Medium
        )
    }
}

private fun formatClockTime(epochMs: Long): String {
    return runCatching {
        SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(Date(epochMs))
    }.getOrDefault("–")
}
