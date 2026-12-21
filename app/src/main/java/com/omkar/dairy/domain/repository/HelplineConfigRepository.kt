package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.DomainResult
import kotlinx.coroutines.flow.Flow

/**
 * Globally configured support helpline metadata managed exclusively by Global Admin.
 * No hardcoded default number is ever supplied.
 */
data class HelplineConfig(
    val number: String,
    val updatedAtMillis: Long = 0L,
    val updatedByAdminCode: String = ""
)

interface HelplineConfigRepository {
    /**
     * Live read-only stream of the configured helpline number, or null if not configured.
     */
    fun observeHelpline(): Flow<HelplineConfig?>

    /**
     * Returns the currently cached/configured helpline, or null if none is set.
     */
    suspend fun getHelpline(): HelplineConfig?

    /**
     * Adds or updates the global helpline number.
     * Enforces verified Global Admin authorization in the data layer, validates & normalizes
     * the mobile number, records an immutable audit trail entry, and syncs to Firestore when available.
     */
    suspend fun saveHelpline(rawNumber: String): DomainResult<HelplineConfig>

    /**
     * Deletes the configured helpline number.
     * Enforces verified Global Admin authorization in the data layer, records an immutable
     * audit trail entry, and deletes the remote Firestore document when available.
     */
    suspend fun deleteHelpline(): DomainResult<Unit>

    /**
     * Attempts to pull the latest helpline configuration from Firestore into local cache.
     */
    suspend fun refreshFromCloud(): DomainResult<HelplineConfig?>
}
