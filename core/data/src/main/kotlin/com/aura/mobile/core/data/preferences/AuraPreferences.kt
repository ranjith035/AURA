package com.aura.mobile.core.data.preferences

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.aura.mobile.core.domain.security.Capability
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.auraDataStore by preferencesDataStore(name = "aura_settings")

enum class ThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

data class AuraSettingsState(
    val activeModelName: String = "AURA Built-in Offline",
    val activeModelPath: String? = null,
    val activeModelSha256: String? = null,
    val requireApprovalForReversibleWrites: Boolean = false,
    val autoMemoryExtraction: Boolean = false,
    val voiceTtsEnabled: Boolean = true,
    val onlineToolsEnabled: Boolean = false,
    val customSystemPromptEnabled: Boolean = false,
    val customSystemPrompt: String = "",
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val grantedCapabilities: Set<Capability> = Capability.entries.toSet()
)

class AuraPreferences(private val context: Context) {

    private object Keys {
        val MODEL_NAME = stringPreferencesKey("active_model_name")
        val MODEL_PATH = stringPreferencesKey("active_model_path")
        val MODEL_SHA256 = stringPreferencesKey("active_model_sha256")
        val REQUIRE_APPROVAL_WRITES = booleanPreferencesKey("require_approval_writes")
        val AUTO_MEMORY = booleanPreferencesKey("auto_memory_extraction")
        val VOICE_TTS = booleanPreferencesKey("voice_tts_enabled")
        val ONLINE_TOOLS = booleanPreferencesKey("online_tools_enabled")
        val CUSTOM_PROMPT_ENABLED = booleanPreferencesKey("custom_system_prompt_enabled")
        val CUSTOM_PROMPT = stringPreferencesKey("custom_system_prompt")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CAPABILITIES = stringSetPreferencesKey("granted_capabilities")
    }

    val settingsFlow: Flow<AuraSettingsState> = context.auraDataStore.data.map { prefs ->
        val capNames = prefs[Keys.CAPABILITIES]
        val capabilities = if (capNames == null) {
            Capability.entries.toSet()
        } else {
            capNames.mapNotNull { name -> runCatching { Capability.valueOf(name) }.getOrNull() }.toSet()
        }

        AuraSettingsState(
            activeModelName = prefs[Keys.MODEL_NAME] ?: "AURA Built-in Offline",
            activeModelPath = prefs[Keys.MODEL_PATH],
            activeModelSha256 = prefs[Keys.MODEL_SHA256],
            requireApprovalForReversibleWrites = prefs[Keys.REQUIRE_APPROVAL_WRITES] ?: false,
            autoMemoryExtraction = prefs[Keys.AUTO_MEMORY] ?: false,
            voiceTtsEnabled = prefs[Keys.VOICE_TTS] ?: true,
            onlineToolsEnabled = prefs[Keys.ONLINE_TOOLS] ?: false,
            customSystemPromptEnabled = prefs[Keys.CUSTOM_PROMPT_ENABLED] ?: false,
            customSystemPrompt = prefs[Keys.CUSTOM_PROMPT] ?: "",
            themeMode = prefs[Keys.THEME_MODE]?.let { runCatching { ThemeMode.valueOf(it) }.getOrNull() } ?: ThemeMode.SYSTEM,
            grantedCapabilities = capabilities
        )
    }

    suspend fun setRequireApprovalForWrites(enabled: Boolean) {
        context.auraDataStore.edit { it[Keys.REQUIRE_APPROVAL_WRITES] = enabled }
    }

    suspend fun setAutoMemoryExtraction(enabled: Boolean) {
        context.auraDataStore.edit { it[Keys.AUTO_MEMORY] = enabled }
    }

    suspend fun setVoiceTtsEnabled(enabled: Boolean) {
        context.auraDataStore.edit { it[Keys.VOICE_TTS] = enabled }
    }

    suspend fun setOnlineToolsEnabled(enabled: Boolean) {
        context.auraDataStore.edit { it[Keys.ONLINE_TOOLS] = enabled }
    }

    suspend fun setCustomSystemPromptEnabled(enabled: Boolean) {
        context.auraDataStore.edit { it[Keys.CUSTOM_PROMPT_ENABLED] = enabled }
    }

    suspend fun setCustomSystemPrompt(prompt: String) {
        context.auraDataStore.edit { it[Keys.CUSTOM_PROMPT] = prompt }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.auraDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setCapabilityEnabled(capability: Capability, enabled: Boolean) {
        context.auraDataStore.edit { prefs ->
            val current = prefs[Keys.CAPABILITIES] ?: Capability.entries.map { it.name }.toSet()
            prefs[Keys.CAPABILITIES] = if (enabled) current + capability.name else current - capability.name
        }
    }

    suspend fun setImportedModel(name: String, path: String, sha256: String) {
        context.auraDataStore.edit { prefs ->
            prefs[Keys.MODEL_NAME] = name
            prefs[Keys.MODEL_PATH] = path
            prefs[Keys.MODEL_SHA256] = sha256
        }
    }

    suspend fun resetToBuiltinModel() {
        context.auraDataStore.edit { prefs ->
            prefs[Keys.MODEL_NAME] = "AURA Built-in Offline"
            prefs.remove(Keys.MODEL_PATH)
            prefs.remove(Keys.MODEL_SHA256)
        }
    }
}
