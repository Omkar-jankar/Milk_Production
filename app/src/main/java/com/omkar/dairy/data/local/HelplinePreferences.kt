package com.omkar.dairy.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.omkar.dairy.domain.repository.HelplineConfig
import com.omkar.dairy.domain.usecase.ValidationUseCases
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.appConfigDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "dairysphere_app_config"
)

/**
 * Local DataStore cache for global non-tenant configuration such as the Admin-managed
 * support helpline number.
 *
 * - Keeps Room schema v16 untouched (no migration required).
 * - Never bundled into per-owner Room backups.
 * - Never falls back to any hardcoded default phone number.
 */
class HelplinePreferences(
    private val context: Context
) {
    private object Keys {
        val HELPLINE_NUMBER = stringPreferencesKey("helpline_number")
        val HELPLINE_UPDATED_AT = longPreferencesKey("helpline_updated_at")
        val HELPLINE_UPDATED_BY = stringPreferencesKey("helpline_updated_by")
    }

    val helplineFlow: Flow<HelplineConfig?> = context.appConfigDataStore.data.map { prefs ->
        val raw = prefs[Keys.HELPLINE_NUMBER]?.trim().orEmpty()
        if (raw.isEmpty() || !ValidationUseCases.validateMobileNumber(raw)) {
            null
        } else {
            HelplineConfig(
                number = ValidationUseCases.normalizeMobileNumber(raw),
                updatedAtMillis = prefs[Keys.HELPLINE_UPDATED_AT] ?: 0L,
                updatedByAdminCode = prefs[Keys.HELPLINE_UPDATED_BY].orEmpty()
            )
        }
    }

    suspend fun getHelpline(): HelplineConfig? = helplineFlow.first()

    suspend fun setHelpline(config: HelplineConfig) {
        val normalized = ValidationUseCases.normalizeMobileNumber(config.number)
        require(ValidationUseCases.validateMobileNumber(normalized)) {
            "Invalid helpline number"
        }
        context.appConfigDataStore.edit { prefs ->
            prefs[Keys.HELPLINE_NUMBER] = normalized
            prefs[Keys.HELPLINE_UPDATED_AT] = config.updatedAtMillis
            prefs[Keys.HELPLINE_UPDATED_BY] = config.updatedByAdminCode.trim()
        }
    }

    suspend fun clearHelpline() {
        context.appConfigDataStore.edit { prefs ->
            prefs.remove(Keys.HELPLINE_NUMBER)
            prefs.remove(Keys.HELPLINE_UPDATED_AT)
            prefs.remove(Keys.HELPLINE_UPDATED_BY)
        }
    }
}
