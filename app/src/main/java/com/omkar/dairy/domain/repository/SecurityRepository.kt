package com.omkar.dairy.domain.repository

import com.omkar.dairy.domain.model.AuditActionType
import com.omkar.dairy.domain.model.AuditModule
import com.omkar.dairy.domain.model.SecurityDashboardData
import com.omkar.dairy.domain.model.SecurityResult
import com.omkar.dairy.domain.model.SecuritySessionItem
import com.omkar.dairy.domain.model.SessionRole
import kotlinx.coroutines.flow.Flow

interface SecurityRepository {

    fun observeSecurityDashboard(limit: Int = 100): Flow<SecurityDashboardData>

    fun observeMyActiveSessions(): Flow<List<SecuritySessionItem>>

    suspend fun revokeSession(sessionId: String): SecurityResult<Unit>

    suspend fun logoutCurrentSession(): SecurityResult<Unit>

    suspend fun revokeAllOtherSessions(): SecurityResult<Int>

    suspend fun toggleDeviceTrust(deviceId: String, trusted: Boolean): SecurityResult<Unit>

    suspend fun recordSecurityAudit(
        module: AuditModule,
        action: AuditActionType,
        recordId: String,
        recordTitle: String?,
        diffSummary: String,
        performedBy: String,
        reasonOrRemark: String? = null
    )

    suspend fun assertRoleAuthorized(
        allowedRoles: Set<SessionRole>,
        featureName: String
    ): Boolean
}
