package com.omkar.dairy.debug

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Release no-op stub. Contains zero token readers, SharedPreferences access,
 * diagnostic state, or UI code.
 */
object DebugAuthDiagnostics {
    fun recordStage(
        stage: String,
        errorCode: String? = null,
        exceptionClass: String? = null,
        status: String? = null
    ) = Unit

    fun recordInitDiagnostic(
        component: String,
        status: String,
        errorCode: String? = null,
        exceptionClass: String? = null
    ) = Unit
}

@Composable
fun DebugAuthDiagnosticsTrigger(
    modifier: Modifier = Modifier
) = Unit
