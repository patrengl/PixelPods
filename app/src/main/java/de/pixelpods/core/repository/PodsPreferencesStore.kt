package de.pixelpods.core.repository

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import de.pixelpods.core.model.CallEnhancerSettings
import de.pixelpods.core.model.MicrophoneMode
import de.pixelpods.core.model.NoiseControlMode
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
    val callSettings: CallEnhancerSettings = CallEnhancerSettings()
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
    }

    val configFlow: Flow<PersistedPodsConfig> = context.dataStore.data.map { prefs ->
        val modeByte = (prefs[Keys.LAST_NOISE_MODE] ?: NoiseControlMode.ANC.aapValue.toInt()).toByte()
        val callModeByte = (prefs[Keys.CALL_TARGET_MODE] ?: NoiseControlMode.TRANSPARENCY.aapValue.toInt()).toByte()
        val micByte = (prefs[Keys.CALL_MIC_MODE] ?: MicrophoneMode.AUTO.aapValue.toInt()).toByte()
        val defaultMask = NoiseControlMode.toStemMask(
            setOf(NoiseControlMode.ANC, NoiseControlMode.ADAPTIVE, NoiseControlMode.TRANSPARENCY)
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
            )
        )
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
}
