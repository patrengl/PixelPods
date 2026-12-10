package de.pixelpods.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.outlined.BatteryChargingFull
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.GraphicEq
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CaseLidState
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsUiState

@Composable
internal fun OverviewTab(
    state: PodsUiState,
    missingPermissions: List<String>,
    onRequestPermissions: () -> Unit,
    onReconnectClick: () -> Unit,
    onSelectNoiseMode: (NoiseControlMode) -> Unit,
    onAdaptiveStrengthChange: (Int) -> Unit,
    onToggleConversationAwareness: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (missingPermissions.isNotEmpty()) {
            PermissionsOnboardingCard(
                missingCount = missingPermissions.size,
                onGrantClick = onRequestPermissions
            )
        }

        CleanBatteryCard(
            state = state,
            onReconnectClick = onReconnectClick
        )

        BasicListeningSettingsCard(
            state = state,
            onSelectMode = onSelectNoiseMode,
            onAdaptiveStrengthChange = onAdaptiveStrengthChange,
            onToggleConversationAwareness = onToggleConversationAwareness
        )

        Spacer(modifier = Modifier.height(16.dp))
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
                text = "Für Akkustände, Steuerung der AirPods und Anruffunktionen benötigt PixelPods Bluetooth- und Telefonstatus-Zugriff.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onErrorContainer
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = onGrantClick) {
                Text("Berechtigungen freigeben")
            }
        }
    }
}

@Composable
private fun CleanBatteryCard(
    state: PodsUiState,
    onReconnectClick: () -> Unit
) {
    val statusLabel = when (state.aapStatus) {
        is AapConnectionStatus.Connected -> "Verbunden"
        is AapConnectionStatus.Connecting -> "Verbinde…"
        is AapConnectionStatus.BleFallbackOnly -> "BLE-Modus"
        is AapConnectionStatus.Error -> "Fehler"
        AapConnectionStatus.Disconnected -> when (state.lidState) {
            CaseLidState.OPEN -> "Case offen"
            CaseLidState.CLOSED -> "Case geschlossen"
            CaseLidState.NOT_IN_CASE -> "Bereit"
            CaseLidState.UNKNOWN -> "Getrennt"
        }
    }
    val statusContainer = if (state.aapStatus is AapConnectionStatus.Connected) {
        MaterialTheme.colorScheme.primaryContainer
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val statusContent = if (state.aapStatus is AapConnectionStatus.Connected) {
        MaterialTheme.colorScheme.onPrimaryContainer
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant
    }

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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(42.dp)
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
                    Text(
                        text = state.metadata.name,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                }

                Spacer(Modifier.width(8.dp))
                Surface(
                    color = statusContainer,
                    shape = RoundedCornerShape(12.dp)
                ) {
                    Text(
                        text = statusLabel,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Medium,
                        color = statusContent,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }

            Spacer(Modifier.height(22.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceEvenly
            ) {
                CleanBatteryGauge(title = "Links", battery = state.battery.left)
                CleanBatteryGauge(title = "Rechts", battery = state.battery.right)
                CleanBatteryGauge(title = "Case", battery = state.battery.case)
            }

            val allEmpty = state.battery.left.levelPercent == null &&
                state.battery.right.levelPercent == null &&
                state.battery.case.levelPercent == null
            if (state.aapStatus is AapConnectionStatus.Disconnected && allEmpty) {
                Spacer(Modifier.height(18.dp))
                FilledTonalButton(
                    onClick = onReconnectClick,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Outlined.BluetoothConnected, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text("Verbinden")
                }
            }
        }
    }
}

@Composable
private fun CleanBatteryGauge(
    title: String,
    battery: ComponentBattery
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.size(72.dp)) {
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
        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold
            )
            if (battery.status.isCharging) {
                Spacer(Modifier.width(2.dp))
                Icon(
                    imageVector = Icons.Outlined.BatteryChargingFull,
                    contentDescription = "Lädt",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(15.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BasicListeningSettingsCard(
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
                title = "Geräuschkontrolle",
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
                        text = "Adaptives Audio",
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
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider()
            Spacer(Modifier.height(14.dp))

            SettingSwitchRow(
                icon = Icons.Outlined.RecordVoiceOver,
                title = "Konversationserkennung",
                description = if (state.isSpeakingDetected) {
                    "Sprache erkannt – Medienlautstärke abgesenkt"
                } else {
                    "Senkt Medienlautstärke beim Sprechen automatisch ab"
                },
                checked = state.conversationAwarenessEnabled,
                onCheckedChange = onToggleConversationAwareness
            )
        }
    }
}
