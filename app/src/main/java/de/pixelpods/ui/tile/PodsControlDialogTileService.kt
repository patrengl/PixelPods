package de.pixelpods.ui.tile

import android.app.AlertDialog
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import de.pixelpods.MainActivity
import de.pixelpods.PixelPodsApp
import de.pixelpods.R
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.service.PodsForegroundService

/**
 * Kachel 2: „AirPods Control“ – Öffnet direkt über der aktuellen App ein Schnellauswahl-Menü
 * (wie das Lautstärke-Long-Press-Panel im iOS Control Center) mit:
 * - Live L / R / Case Akkustand im Dialogtitel
 * - Gezielter Auswahl: ANC, Adaptiv, Transparenz, Aus
 * - Konversationserkennung Ein/Aus & Mikrofon-Wahl (Auto / Links / Rechts)
 */
class PodsControlDialogTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        PodsForegroundService.startOrConnect(this)
        if (isLocked) {
            unlockAndRun { showControlCenterDialog() }
        } else {
            showControlCenterDialog()
        }
    }

    private fun showControlCenterDialog() {
        val repo = (application as PixelPodsApp).repository
        val s = repo.state.value

        val l = s.battery.left.levelPercent?.let { "L $it%" } ?: "L –"
        val r = s.battery.right.levelPercent?.let { "R $it%" } ?: "R –"
        val c = s.battery.case.levelPercent?.let { "Case $it%" } ?: "Case –"

        val check = { active: Boolean -> if (active) "✓ " else "    " }
        val micLabel = when (s.callSettings.preferredMicMode) {
            MicrophoneMode.AUTO -> "Auto"
            MicrophoneMode.ALWAYS_LEFT -> "Links"
            MicrophoneMode.ALWAYS_RIGHT -> "Rechts"
        }

        val items = arrayOf(
            "${check(s.noiseMode == NoiseControlMode.ANC)}Geräuschunterdrückung (ANC)",
            "${check(s.noiseMode == NoiseControlMode.ADAPTIVE)}Adaptives Audio (${s.adaptiveNoiseStrength}%)",
            "${check(s.noiseMode == NoiseControlMode.TRANSPARENCY)}Transparenzmodus",
            "${check(s.noiseMode == NoiseControlMode.OFF)}Geräuschkontrolle Aus",
            "${check(s.conversationAwarenessEnabled)}Konversationserkennung (${if (s.conversationAwarenessEnabled) "Ein" else "Aus"})",
            "    Mikrofon wechseln (Aktuell: $micLabel)"
        )

        val dialog = AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setTitle("${s.metadata.name}  ·  $l · $r · $c")
            .setItems(items) { d, which ->
                when (which) {
                    0 -> repo.setNoiseControlMode(NoiseControlMode.ANC)
                    1 -> repo.setNoiseControlMode(NoiseControlMode.ADAPTIVE)
                    2 -> repo.setNoiseControlMode(NoiseControlMode.TRANSPARENCY)
                    3 -> repo.setNoiseControlMode(NoiseControlMode.OFF)
                    4 -> repo.setConversationAwareness(!s.conversationAwarenessEnabled)
                    5 -> {
                        val nextMic = when (s.callSettings.preferredMicMode) {
                            MicrophoneMode.AUTO -> MicrophoneMode.ALWAYS_LEFT
                            MicrophoneMode.ALWAYS_LEFT -> MicrophoneMode.ALWAYS_RIGHT
                            MicrophoneMode.ALWAYS_RIGHT -> MicrophoneMode.AUTO
                        }
                        repo.setPreferredMicrophone(nextMic)
                    }
                }
                syncTile()
                d.dismiss()
            }
            .setNeutralButton("App öffnen") { d, _ ->
                d.dismiss()
                val intent = Intent(this, MainActivity::class.java).apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { startActivity(intent) }
            }
            .setNegativeButton("Schließen", null)
            .create()

        runCatching {
            showDialog(dialog)
        }.onFailure {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            runCatching { startActivity(intent) }
        }
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val state = (application as PixelPodsApp).repository.state.value
        val connected = state.aapStatus is AapConnectionStatus.Connected

        val lowest = state.battery.lowestPodLevel
        val caseBat = state.battery.case.levelPercent
        val batSummary = when {
            lowest != null && caseBat != null -> "$lowest% · C$caseBat%"
            lowest != null -> "$lowest%"
            caseBat != null -> "Case $caseBat%"
            else -> state.noiseMode.shortLabelDe
        }

        tile.icon = Icon.createWithResource(this, R.drawable.ic_pods_panel)
        tile.label = getString(R.string.tile_panel_label)
        tile.subtitle = "${state.noiseMode.shortLabelDe} · $batSummary"
        tile.state = if (connected) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.updateTile()
    }
}
