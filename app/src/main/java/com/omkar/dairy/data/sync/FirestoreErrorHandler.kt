package com.omkar.dairy.data.sync

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import com.omkar.dairy.domain.usecase.SecurityInputValidator
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

enum class SyncFirestoreOperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write")
}

object FirestoreErrorHandler {

    fun handleFirestoreError(
        exception: Throwable,
        operationType: SyncFirestoreOperationType,
        path: String?,
        auth: FirebaseAuth? = runCatching { FirebaseAuth.getInstance() }.getOrNull()
    ): String {
        val causes = generateSequence(exception) { it.cause }
        val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
            ?: causes.firstOrNull { it !is CancellationException }
            ?: exception

        val currentUser = runCatching { auth?.currentUser }.getOrNull()
        val scrubbedErr = SecurityInputValidator.scrubSensitiveError(rootError.message ?: rootError.javaClass.simpleName)
        val scrubbedPath = SecurityInputValidator.scrubSensitiveError(path ?: "unknown", 180)
        val errorInfoJson = JSONObject().apply {
            put("error", scrubbedErr)
            put("operationType", operationType.value)
            put("path", scrubbedPath)
            put("isSignedIn", currentUser != null)
        }

        val jsonString = errorInfoJson.toString()
        Log.e("FirestoreError", "Firestore Error: $jsonString")
        return jsonString
    }
}
