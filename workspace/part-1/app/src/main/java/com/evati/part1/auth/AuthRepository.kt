package com.evati.part1.auth

import android.content.Context
import com.evati.part1.model.DriverProfile
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.UserProfileChangeRequest
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await

data class AuthSession(
    val uid: String,
    val email: String,
    val displayName: String,
    val isPreviewDemo: Boolean = false,
)

interface AuthRepository {
    val isFirebaseConfigured: Boolean
    fun observeSession(): Flow<AuthSession?>
    suspend fun signIn(email: String, password: String): Result<AuthSession>
    suspend fun registerDriver(
        fullName: String,
        email: String,
        phoneNumber: String,
        password: String,
    ): Result<AuthSession>
    suspend fun sendPasswordReset(email: String): Result<Unit>
    fun enterPreviewDemoSession(): AuthSession
    fun signOut()
}

/**
 * Firebase-backed authentication repository with a safe preview fallback when
 * `google-services.json` has not yet been added to the Android Studio project.
 */
class FirebaseAuthRepository(
    context: Context,
) : AuthRepository {

    override val isFirebaseConfigured: Boolean = FirebaseApp.getApps(context).isNotEmpty()

    private val auth: FirebaseAuth? = if (isFirebaseConfigured) FirebaseAuth.getInstance() else null
    private val firestore: FirebaseFirestore? =
        if (isFirebaseConfigured) FirebaseFirestore.getInstance() else null

    private val demoSessionFlow = MutableStateFlow<AuthSession?>(null)
    val previewSessionState: StateFlow<AuthSession?> = demoSessionFlow.asStateFlow()

    override fun observeSession(): Flow<AuthSession?> {
        val firebaseAuth = auth ?: return demoSessionFlow
        return callbackFlow {
            val listener = FirebaseAuth.AuthStateListener { fa ->
                val user = fa.currentUser
                if (user != null) {
                    trySend(
                        AuthSession(
                            uid = user.uid,
                            email = user.email.orEmpty(),
                            displayName = user.displayName.orEmpty(),
                            isPreviewDemo = false,
                        ),
                    )
                } else {
                    trySend(demoSessionFlow.value)
                }
            }
            firebaseAuth.addAuthStateListener(listener)
            awaitClose { firebaseAuth.removeAuthStateListener(listener) }
        }
    }

    override suspend fun signIn(email: String, password: String): Result<AuthSession> {
        val firebaseAuth = auth
            ?: return Result.failure(
                IllegalStateException("Firebase is not configured yet. Add app/google-services.json or use Preview Mode."),
            )
        return runCatching {
            val result = firebaseAuth.signInWithEmailAndPassword(email.trim(), password).await()
            val user = result.user ?: error("Authentication succeeded but user record is missing.")
            demoSessionFlow.value = null
            AuthSession(
                uid = user.uid,
                email = user.email.orEmpty(),
                displayName = user.displayName.orEmpty(),
            )
        }
    }

    override suspend fun registerDriver(
        fullName: String,
        email: String,
        phoneNumber: String,
        password: String,
    ): Result<AuthSession> {
        val firebaseAuth = auth
            ?: return Result.failure(
                IllegalStateException("Firebase is not configured yet. Add app/google-services.json or use Preview Mode."),
            )
        return runCatching {
            val trimmedName = fullName.trim()
            val trimmedEmail = email.trim()
            val result = firebaseAuth.createUserWithEmailAndPassword(trimmedEmail, password).await()
            val user = result.user ?: error("Account creation failed.")

            user.updateProfile(
                UserProfileChangeRequest.Builder()
                    .setDisplayName(trimmedName)
                    .build(),
            ).await()

            val now = System.currentTimeMillis()
            val initialProfile = DriverProfile(
                uid = user.uid,
                fullName = trimmedName,
                email = trimmedEmail,
                phoneNumber = phoneNumber.trim(),
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )
            firestore?.collection("drivers")?.document(user.uid)?.set(initialProfile)?.await()

            demoSessionFlow.value = null
            AuthSession(
                uid = user.uid,
                email = trimmedEmail,
                displayName = trimmedName,
            )
        }
    }

    override suspend fun sendPasswordReset(email: String): Result<Unit> {
        val firebaseAuth = auth
            ?: return Result.failure(
                IllegalStateException("Firebase is not configured yet. Add app/google-services.json."),
            )
        return runCatching {
            firebaseAuth.sendPasswordResetEmail(email.trim()).await()
            Unit
        }
    }

    override fun enterPreviewDemoSession(): AuthSession {
        val session = AuthSession(
            uid = "demo-driver-01",
            email = "driver.demo@evati.app",
            displayName = "Demo Driver",
            isPreviewDemo = true,
        )
        demoSessionFlow.value = session
        return session
    }

    override fun signOut() {
        demoSessionFlow.value = null
        auth?.signOut()
    }
}
