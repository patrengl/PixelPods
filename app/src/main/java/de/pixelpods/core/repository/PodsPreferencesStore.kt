package de.pixelpods.core.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.ChargingStatus
import de.pixelpods.core.model.ComponentBattery
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
import de.pixelpods.core.model.PodsBatteryState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "pixelpods_prefs")

data class PersistedPodsConfig(
    val lastNoiseMode: NoiseControlMode = NoiseControlMode.ANC,
    val adaptiveNoiseStrength: Int = 50,
    val conversationAwarenessEnabled: Boolean = true,
    val stemCycleMask: Int = NoiseControlMode.toStemMask(
        setOf(NoiseControlMode.ANC, NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY)
    ),
    val inEarAutoPauseEnabled: Boolean = true,
    val oneBudAncEnabled: Boolean = true,
    val caseChargingSoundsEnabled: Boolean = true,
    val callSettings: CallEnhancerSettings = CallEnhancerSettings(),
    val useAlternateHeadTrackingPacket: Boolean = false,
    val irkBytes: ByteArray? = null,
    val encKeyBytes: ByteArray? = null,
    val cachedBattery: PodsBatteryState = PodsBatteryState(),
    val lastBatteryEpochMs: Long = 0L
)

class PodsPreferencesStore(private val context: Context) {

    private object Keys {
        val LAST_NOISE_MODE = intPreferencesKey("last_noise_mode")
        val ADAPTIVE_STRENGTH = intPreferencesKey("adaptive_strength")
        val CONVERSATION_AWARENESS = booleanPreferencesKey("conversation_awareness")
        val STEM_CYCLE_MASK = intPreferencesKey("stem_cycle_mask")
        val IN_EAR_AUTO_PAUSE = booleanPreferencesKey("in_ear_auto_pause")
        val ONE_BUD_ANC = booleanPreferencesKey("one_bud_anc")
        val CASE_CHARGING_SOUNDS = booleanPreferencesKey("case_charging_sounds")

        val CALL_AUTO_TRANSPARENCY = booleanPreferencesKey("call_auto_transparency")
        val CALL_TARGET_MODE = intPreferencesKey("call_target_mode")
        val CALL_PAUSE_CA = booleanPreferencesKey("call_pause_ca")
        val CALL_VOICE_BOOST = booleanPreferencesKey("call_voice_boost")
        val CALL_HEAD_GESTURES = booleanPreferencesKey("call_head_gestures")
        val CALL_MIC_MODE = intPreferencesKey("call_mic_mode")
        val CALL_SINGLE_PRESS_MUTE = booleanPreferencesKey("call_single_press_mute")
        val USE_ALT_HEAD_TRACKING = booleanPreferencesKey("use_alt_head_tracking")

        // BLE Identity Resolving Key & MagicAccEncKey (für 1%-Akku auch bei geschlossenem Case)
        val BLE_IRK_HEX = stringPreferencesKey("ble_irk_hex")
        val BLE_ENC_KEY_HEX = stringPreferencesKey("ble_enc_key_hex")

        // Persistenter Akku-Cache gegen Springen / Verschwinden nach Trennung
        val BAT_LEFT_LEVEL = intPreferencesKey("bat_left_level")
        val BAT_LEFT_CHARGING = booleanPreferencesKey("bat_left_charging")
        val BAT_RIGHT_LEVEL = intPreferencesKey("bat_right_level")
        val BAT_RIGHT_CHARGING = booleanPreferencesKey("bat_right_charging")
        val BAT_CASE_LEVEL = intPreferencesKey("bat_case_level")
        val BAT_CASE_CHARGING = booleanPreferencesKey("bat_case_charging")
        val BAT_IS_EXACT = booleanPreferencesKey("bat_is_exact")
        val BAT_UPDATED_EPOCH_MS = longPreferencesKey("bat_updated_epoch_ms")
    }

    val configFlow: Flow<PersistedPodsConfig> = context.dataStore.data.map { prefs ->
        val modeByte = (prefs[Keys.LAST_NOISE_MODE] ?: NoiseControlMode.ANC.aapValue.toInt()).toByte()
        val callModeByte = (prefs[Keys.CALL_TARGET_MODE] ?: NoiseControlMode.TRANSPARENCY.aapValue.toInt()).toByte()
        val micByte = (prefs[Keys.CALL_MIC_MODE] ?: MicrophoneMode.AUTO.aapValue.toInt()).toByte()
        val defaultMask = NoiseControlMode.toStemMask(
            setOf(NoiseControlMode.ANC, NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY)
        )

        val cachedBat = PodsBatteryState(
            left = restoreBattery(prefs[Keys.BAT_LEFT_LEVEL], prefs[Keys.BAT_LEFT_CHARGING] ?: false),
            right = restoreBattery(prefs[Keys.BAT_RIGHT_LEVEL], prefs[Keys.BAT_RIGHT_CHARGING] ?: false),
            case = restoreBattery(prefs[Keys.BAT_CASE_LEVEL], prefs[Keys.BAT_CASE_CHARGING] ?: false),
            isExactOnePercent = prefs[Keys.BAT_IS_EXACT] ?: false
        )

        PersistedPodsConfig(
            lastNoiseMode = NoiseControlMode.fromAapByte(modeByte) ?: NoiseControlMode.ANC,
            adaptiveNoiseStrength = (prefs[Keys.ADAPTIVE_STRENGTH] ?: 50).coerceIn(0, 100),
            conversationAwarenessEnabled = prefs[Keys.CONVERSATION_AWARENESS] ?: true,
            stemCycleMask = prefs[Keys.STEM_CYCLE_MASK] ?: defaultMask,
            inEarAutoPauseEnabled = prefs[Keys.IN_EAR_AUTO_PAUSE] ?: true,
            oneBudAncEnabled = prefs[Keys.ONE_BUD_ANC] ?: true,
            caseChargingSoundsEnabled = prefs[Keys.CASE_CHARGING_SOUNDS] ?: true,
            callSettings = CallEnhancerSettings(
                autoTransparencyOnCall = prefs[Keys.CALL_AUTO_TRANSPARENCY] ?: true,
                callListeningMode = NoiseControlMode.fromAapByte(callModeByte)
                    ?: NoiseControlMode.TRANSPARENCY,
                pauseConversationAwarenessInCall = prefs[Keys.CALL_PAUSE_CA] ?: true,
                enableCallVoiceBoost = prefs[Keys.CALL_VOICE_BOOST] ?: true,
                headGesturesForCalls = prefs[Keys.CALL_HEAD_GESTURES] ?: true,
                preferredMicMode = MicrophoneMode.fromAapByte(micByte),
                singlePressMuteInCall = prefs[Keys.CALL_SINGLE_PRESS_MUTE] ?: true
            ),
            useAlternateHeadTrackingPacket = prefs[Keys.USE_ALT_HEAD_TRACKING] ?: false,
            irkBytes = prefs[Keys.BLE_IRK_HEX]?.let(::decodeHexBytes)?.takeIf { it.size == 16 },
            encKeyBytes = prefs[Keys.BLE_ENC_KEY_HEX]?.let(::decodeHexBytes)?.takeIf { it.size == 16 },
            cachedBattery = cachedBat,
            lastBatteryEpochMs = prefs[Keys.BAT_UPDATED_EPOCH_MS] ?: 0L
        )
    }

    suspend fun saveBleKeys(irk: ByteArray?, encKey: ByteArray?) {
        context.dataStore.edit { prefs ->
            if (irk != null && irk.size == 16) {
                prefs[Keys.BLE_IRK_HEX] = encodeHexBytes(irk)
            }
            if (encKey != null && encKey.size == 16) {
                prefs[Keys.BLE_ENC_KEY_HEX] = encodeHexBytes(encKey)
            }
        }
    }

    suspend fun saveCachedBattery(battery: PodsBatteryState, updatedEpochMs: Long) {
        context.dataStore.edit { prefs ->
            battery.left.levelPercent?.let {
                prefs[Keys.BAT_LEFT_LEVEL] = it
                prefs[Keys.BAT_LEFT_CHARGING] = battery.left.status.isCharging
            }
            battery.right.levelPercent?.let {
                prefs[Keys.BAT_RIGHT_LEVEL] = it
                prefs[Keys.BAT_RIGHT_CHARGING] = battery.right.status.isCharging
            }
            battery.case.levelPercent?.let {
                prefs[Keys.BAT_CASE_LEVEL] = it
                prefs[Keys.BAT_CASE_CHARGING] = battery.case.status.isCharging
            }
            prefs[Keys.BAT_IS_EXACT] = battery.isExactOnePercent
            prefs[Keys.BAT_UPDATED_EPOCH_MS] = updatedEpochMs
        }
    }

    suspend fun saveLastNoiseMode(mode: NoiseControlMode) {
        context.dataStore.edit { it[Keys.LAST_NOISE_MODE] = mode.aapValue.toInt() }
    }

    suspend fun saveAdaptiveStrength(strength: Int) {
        context.dataStore.edit { it[Keys.ADAPTIVE_STRENGTH] = strength.coerceIn(0, 100) }
    }

    suspend fun saveConversationAwareness(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CONVERSATION_AWARENESS] = enabled }
    }

    suspend fun saveStemCycleModes(modes: Set<NoiseControlMode>) {
        context.dataStore.edit { it[Keys.STEM_CYCLE_MASK] = NoiseControlMode.toStemMask(modes) }
    }

    suspend fun saveInEarAutoPause(enabled: Boolean) {
        context.dataStore.edit { it[Keys.IN_EAR_AUTO_PAUSE] = enabled }
    }

    suspend fun saveOneBudAnc(enabled: Boolean) {
        context.dataStore.edit { it[Keys.ONE_BUD_ANC] = enabled }
    }

    suspend fun saveCaseChargingSounds(enabled: Boolean) {
        context.dataStore.edit { it[Keys.CASE_CHARGING_SOUNDS] = enabled }
    }

    suspend fun saveUseAlternateHeadTrackingPacket(enabled: Boolean) {
        context.dataStore.edit { it[Keys.USE_ALT_HEAD_TRACKING] = enabled }
    }

    suspend fun saveCallSettings(settings: CallEnhancerSettings) {
        context.dataStore.edit { prefs ->
            prefs[Keys.CALL_AUTO_TRANSPARENCY] = settings.autoTransparencyOnCall
            prefs[Keys.CALL_TARGET_MODE] = settings.callListeningMode.aapValue.toInt()
            prefs[Keys.CALL_PAUSE_CA] = settings.pauseConversationAwarenessInCall
            prefs[Keys.CALL_VOICE_BOOST] = settings.enableCallVoiceBoost
            prefs[Keys.CALL_HEAD_GESTURES] = settings.headGesturesForCalls
            prefs[Keys.CALL_MIC_MODE] = settings.preferredMicMode.aapValue.toInt()
            prefs[Keys.CALL_SINGLE_PRESS_MUTE] = settings.singlePressMuteInCall
        }
    }

    private fun restoreBattery(level: Int?, isCharging: Boolean): ComponentBattery {
        if (level == null || level !in 0..100) return ComponentBattery()
        return ComponentBattery(
            levelPercent = level,
            status = if (isCharging) ChargingStatus.CHARGING else ChargingStatus.DISCHARGING
        )
    }

    private fun encodeHexBytes(bytes: ByteArray): String =
        bytes.joinToString("") { "%02X".format(it.toInt() and 0xFF) }

    private fun decodeHexBytes(hex: String): ByteArray? {
        val clean = hex.trim()
        if (clean.length % 2 != 0) return null
        return runCatching {
            ByteArray(clean.length / 2) { idx ->
                clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
            }
        }.getOrNull()
    }
}
