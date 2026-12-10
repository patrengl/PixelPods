package de.pixelpods.ui.screens

import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.outlined.BluetoothConnected
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.CenterFocusStrong
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Headphones
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.PodsUiState
import de.pixelpods.core.telephony.HeadGestureType
import kotlin.math.abs
import kotlin.math.max

@Composable
internal fun HeadMotionTab(
    state: PodsUiState,
    isUserPaused: Boolean,
    onTogglePause: () -> Unit,
    onRecalibrate: () -> Unit,
    onReconnectClick: () -> Unit,
    onUpdateCallSettings: (CallEnhancerSettings) -> Unit,
    onToggleAlternatePacket: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val isConnected = state.aapStatus is AapConnectionStatus.Connected
    val hm = state.headMotion

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        if (!isConnected) {
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.secondaryContainer
                ),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp)) {
                    Text(
                        text = "AirPods nicht über AAP verbunden",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "Setze die AirPods ein und verbinde sie mit dem Pixel 8 Pro, um den 50-Hz-Bewegungssensor live zu sehen.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Spacer(Modifier.height(12.dp))
                    FilledTonalButton(onClick = onReconnectClick) {
                        Icon(Icons.Outlined.BluetoothConnected, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text("Verbinden")
                    }
                }
            }
        }

        // Karte 1: Live Orientierungs-Visualisierer
        Card(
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
                            icon = Icons.Outlined.Explore,
                            title = "Kopf- & AirPod-Ausrichtung",
                            subtitle = "Echtzeit-Orientierung (Pitch / Yaw / Roll)"
                        )
                    }
                    val chipText = when {
                        !isConnected -> "Getrennt"
                        isUserPaused -> "Pausiert"
                        !hm.isStreaming -> "Warte…"
                        !hm.isCalibrated -> "Kalibriere…"
                        else -> "Live · 50 Hz"
                    }
                    Surface(
                        color = if (isConnected && hm.isStreaming && !isUserPaused && hm.isCalibrated) {
                            MaterialTheme.colorScheme.primaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant
                        },
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Text(
                            text = chipText,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                Spacer(Modifier.height(16.dp))

                OrientationReticleVisualizer(
                    pitchDeg = hm.pitchDeg,
                    yawDeg = hm.yawDeg,
                    rollDeg = hm.rollDeg,
                    isActive = isConnected && hm.isStreaming && !isUserPaused && hm.isCalibrated
                )

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    AngleMetricPill(
                        label = "Nicken (Pitch)",
                        valueDeg = hm.pitchDeg,
                        modifier = Modifier.weight(1f)
                    )
                    AngleMetricPill(
                        label = "Drehen (Yaw)",
                        valueDeg = hm.yawDeg,
                        modifier = Modifier.weight(1f)
                    )
                    AngleMetricPill(
                        label = "Neigen (Roll)",
                        valueDeg = hm.rollDeg,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(14.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilledTonalButton(
                        onClick = onRecalibrate,
                        enabled = isConnected && !isUserPaused,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.CenterFocusStrong,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Nullpunkt kalibrieren", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = onTogglePause,
                        enabled = isConnected
                    ) {
                        Icon(
                            imageVector = if (isUserPaused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(if (isUserPaused) "Start" else "Pause")
                    }
                }
            }
        }

        // Karte 2: Live Beschleunigungskurve
        Card(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                SectionHeader(
                    icon = Icons.Outlined.Sensors,
                    title = "Bewegungskurve (Beschleunigung)",
                    subtitle = "Horizontale & vertikale Sensorwerte im Zeitverlauf"
                )

                Spacer(Modifier.height(12.dp))

                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LegendDotLabel(
                        color = MaterialTheme.colorScheme.primary,
                        label = "Horizontal (Schütteln)"
                    )
                    LegendDotLabel(
                        color = MaterialTheme.colorScheme.tertiary,
                        label = "Vertikal (Nicken)"
                    )
                }

                Spacer(Modifier.height(10.dp))

                AccelerationWaveformCanvas(history = hm.accelHistory)

                Spacer(Modifier.height(8.dp))
                Text(
                    text = "Samples: ${hm.sampleCount}  ·  H: ${hm.horizontalAccel.toInt()}  ·  V: ${hm.verticalAccel.toInt()}",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        // Karte 3: Kopfgesten-Test & Optionen
        Card(
            shape = RoundedCornerShape(24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(18.dp)) {
                Text(
                    text = "Kopfgesten-Test",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(8.dp))

                val gestureBannerColor = when (hm.lastGesture) {
                    HeadGestureType.NOD_ACCEPT -> MaterialTheme.colorScheme.primaryContainer
                    HeadGestureType.SHAKE_REJECT -> MaterialTheme.colorScheme.tertiaryContainer
                    null -> MaterialTheme.colorScheme.surfaceVariant
                }
                val gestureTextColor = when (hm.lastGesture) {
                    HeadGestureType.NOD_ACCEPT -> MaterialTheme.colorScheme.onPrimaryContainer
                    HeadGestureType.SHAKE_REJECT -> MaterialTheme.colorScheme.onTertiaryContainer
                    null -> MaterialTheme.colorScheme.onSurfaceVariant
                }
                val gestureIcon = when (hm.lastGesture) {
                    HeadGestureType.NOD_ACCEPT -> Icons.Outlined.CheckCircle
                    HeadGestureType.SHAKE_REJECT -> Icons.Outlined.Cancel
                    null -> Icons.Outlined.Sensors
                }
                val gestureLabel = when (hm.lastGesture) {
                    HeadGestureType.NOD_ACCEPT -> "Kopfnicken erkannt (Ja / Anruf annehmen)"
                    HeadGestureType.SHAKE_REJECT -> "Kopfschütteln erkannt (Nein / Anruf ablehnen)"
                    null -> "Nicke (Ja) oder schüttle den Kopf (Nein) zum Testen"
                }

                Surface(
                    color = gestureBannerColor,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = gestureIcon,
                            contentDescription = null,
                            tint = gestureTextColor
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = gestureLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = gestureTextColor
                        )
                    }
                }

                Spacer(Modifier.height(14.dp))
                HorizontalDivider()
                Spacer(Modifier.height(14.dp))

                SettingSwitchRow(
                    icon = Icons.Outlined.Headphones,
                    title = "Kopfgesten bei eingehenden Anrufen",
                    description = "Kopfnicken = Anruf annehmen · Kopfschütteln = Anruf ablehnen",
                    checked = state.callSettings.headGesturesForCalls,
                    onCheckedChange = {
                        onUpdateCallSettings(state.callSettings.copy(headGesturesForCalls = it))
                    }
                )

                Spacer(Modifier.height(12.dp))

                SettingSwitchRow(
                    icon = Icons.Outlined.Sensors,
                    title = "Alternatives Sensor-Paket",
                    description = "Nutzt alternatives AAP-0x17-Format, falls die Kurven flach auf 0 bleiben",
                    checked = hm.useAlternatePacket,
                    onCheckedChange = onToggleAlternatePacket
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun OrientationReticleVisualizer(
    pitchDeg: Float,
    yawDeg: Float,
    rollDeg: Float,
    isActive: Boolean
) {
    val ringColor = MaterialTheme.colorScheme.outlineVariant
    val axisColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)
    val primaryColor = MaterialTheme.colorScheme.primary
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val trackBg = MaterialTheme.colorScheme.surfaceContainerLow

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = "Oben",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Text(
                text = "Links",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(end = 8.dp)
            )
            Box(
                modifier = Modifier
                    .size(210.dp)
                    .clip(CircleShape)
                    .background(trackBg),
                contentAlignment = Alignment.Center
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val radius = size.minDimension * 0.42f
                    val center = Offset(size.width / 2f, size.height / 2f)

                    drawCircle(
                        color = ringColor,
                        radius = radius,
                        center = center,
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = ringColor.copy(alpha = 0.6f),
                        radius = radius * 0.5f,
                        center = center,
                        style = Stroke(width = 1.dp.toPx())
                    )

                    drawLine(
                        color = axisColor,
                        start = Offset(center.x - radius, center.y),
                        end = Offset(center.x + radius, center.y),
                        strokeWidth = 1.dp.toPx()
                    )
                    drawLine(
                        color = axisColor,
                        start = Offset(center.x, center.y - radius),
                        end = Offset(center.x, center.y + radius),
                        strokeWidth = 1.dp.toPx()
                    )

                    val normX = (yawDeg.coerceIn(-60f, 60f) / 60f)
                    val normY = (-pitchDeg.coerceIn(-60f, 60f) / 60f)
                    val puckCenter = Offset(
                        x = center.x + normX * radius,
                        y = center.y + normY * radius
                    )

                    val activeTint = if (isActive) primaryColor else ringColor
                    drawLine(
                        color = activeTint.copy(alpha = 0.6f),
                        start = center,
                        end = puckCenter,
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    rotate(degrees = rollDeg.coerceIn(-90f, 90f), pivot = puckCenter) {
                        val barHalf = 18.dp.toPx()
                        drawLine(
                            color = activeTint,
                            start = Offset(puckCenter.x - barHalf, puckCenter.y),
                            end = Offset(puckCenter.x + barHalf, puckCenter.y),
                            strokeWidth = 3.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }

                    drawCircle(
                        color = activeTint,
                        radius = 10.dp.toPx(),
                        center = puckCenter
                    )
                    drawCircle(
                        color = onPrimaryColor,
                        radius = 4.dp.toPx(),
                        center = puckCenter
                    )
                }
            }
            Text(
                text = "Rechts",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(
            text = "Unten",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AngleMetricPill(
    label: String,
    valueDeg: Float,
    modifier: Modifier = Modifier
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(14.dp),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(
                text = "%+.1f°".format(valueDeg),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun LegendDotLabel(
    color: androidx.compose.ui.graphics.Color,
    label: String
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            modifier = Modifier
                .size(10.dp)
                .clip(CircleShape)
                .background(color)
        )
        Spacer(Modifier.width(6.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AccelerationWaveformCanvas(
    history: List<Pair<Float, Float>>
) {
    val gridColor = MaterialTheme.colorScheme.outlineVariant
    val zeroColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.55f)
    val horizontalColor = MaterialTheme.colorScheme.primary
    val verticalColor = MaterialTheme.colorScheme.tertiary
    val bgColor = MaterialTheme.colorScheme.surfaceContainerLow

    val maxAbs = max(
        1000f,
        (history.maxOfOrNull { max(abs(it.first), abs(it.second)) } ?: 0f) * 1.2f
    )

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(bgColor)
            .padding(8.dp)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val w = size.width
            val h = size.height
            val zeroY = h / 2f
            val yScale = (h * 0.44f) / maxAbs

            for (fraction in listOf(0.25f, 0.75f)) {
                drawLine(
                    color = gridColor.copy(alpha = 0.5f),
                    start = Offset(0f, h * fraction),
                    end = Offset(w, h * fraction),
                    strokeWidth = 1.dp.toPx()
                )
            }

            drawLine(
                color = zeroColor,
                start = Offset(0f, zeroY),
                end = Offset(w, zeroY),
                strokeWidth = 1.5.dp.toPx()
            )

            if (history.size > 1) {
                val maxSteps = max(history.size - 1, 1)
                val xStep = w / maxSteps.toFloat()

                for (i in 0 until history.size - 1) {
                    val x1 = i * xStep
                    val x2 = (i + 1) * xStep

                    val hY1 = (zeroY - history[i].first * yScale).coerceIn(0f, h)
                    val hY2 = (zeroY - history[i + 1].first * yScale).coerceIn(0f, h)
                    drawLine(
                        color = horizontalColor,
                        start = Offset(x1, hY1),
                        end = Offset(x2, hY2),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )

                    val vY1 = (zeroY - history[i].second * yScale).coerceIn(0f, h)
                    val vY2 = (zeroY - history[i + 1].second * yScale).coerceIn(0f, h)
                    drawLine(
                        color = verticalColor,
                        start = Offset(x1, vY1),
                        end = Offset(x2, vY2),
                        strokeWidth = 2.dp.toPx(),
                        cap = StrokeCap.Round
                    )
                }
            }
        }
    }
}
