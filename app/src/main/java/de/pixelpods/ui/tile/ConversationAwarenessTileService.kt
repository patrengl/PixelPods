package de.pixelpods.ui.tile

import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import de.pixelpods.PixelPodsApp
import de.pixelpods.R
import de.pixelpods.core.model.AapConnectionStatus
import de.pixelpods.core.service.PodsForegroundService

/**
 * Kachel 3: „AirPods Gespräch“ – 1-Tap Schnellschalter für Konversationserkennung
 * (Conversation Awareness) in den Pixel-Schnelleinstellungen.
 */
class ConversationAwarenessTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        syncTile()
    }

    override fun onClick() {
        super.onClick()
        val repo = (application as PixelPodsApp).repository
        PodsForegroundService.startOrConnect(this)
        repo.setConversationAwareness(!repo.state.value.conversationAwarenessEnabled)
        syncTile()
    }

    private fun syncTile() {
        val tile = qsTile ?: return
        val state = (application as PixelPodsApp).repository.state.value
        val connected = state.aapStatus is AapConnectionStatus.Connected

        tile.icon = Icon.createWithResource(this, R.drawable.ic_pods_ca)
        tile.label = getString(R.string.tile_ca_label)
        tile.subtitle = if (state.conversationAwarenessEnabled) "Aktiv" else "Aus"
        tile.state = if (connected && state.conversationAwarenessEnabled) {
            Tile.STATE_ACTIVE
        } else {
            Tile.STATE_INACTIVE
        }
        tile.updateTile()
    }
}
