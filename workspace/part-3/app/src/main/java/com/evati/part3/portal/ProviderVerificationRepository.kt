package com.evati.part3.portal

import android.content.Context
import com.evati.part3.alerts.EmergencyDispatchRepository
import com.evati.part3.alerts.GeoHashHelper
import com.evati.part3.model.EmergencyProvider
import com.evati.part3.model.ProviderType
import com.evati.part3.model.VerificationStatus
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.tasks.await
import java.util.UUID

/**
 * Pure-Kotlin validator for the Hospital & Emergency Service Provider registration form.
 */
object ProviderFormValidator {

    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateName(name: String): String? {
        val trimmed = name.trim()
        return when {
            trimmed.isEmpty() -> "Provider / facility name is required."
            trimmed.length < 3 -> "Provider name must be at least 3 characters."
            else -> null
        }
    }

    fun validateContactNumber(contactNumber: String): String? {
        val digitCount = contactNumber.count(Char::isDigit)
        return when {
            contactNumber.isBlank() -> "Emergency contact number is required."
            digitCount < 7 -> "Contact number must contain at least 7 digits."
            else -> null
        }
    }

    fun validateEmail(email: String): String? {
        val trimmed = email.trim()
        return when {
            trimmed.isEmpty() -> "Contact email is required."
            !EMAIL_REGEX.matches(trimmed) -> "Enter a valid contact email address."
            else -> null
        }
    }

    fun validateAddress(address: String): String? {
        val trimmed = address.trim()
        return when {
            trimmed.isEmpty() -> "Street address / location description is required."
            trimmed.length < 5 -> "Address must be at least 5 characters."
            else -> null
        }
    }

    fun validateLatitude(latitude: Double?): String? {
        return when {
            latitude == null || latitude.isNaN() -> "Enter a valid numeric latitude."
            latitude < -90.0 || latitude > 90.0 -> "Latitude must be between -90.0 and 90.0."
            else -> null
        }
    }

    fun validateLongitude(longitude: Double?): String? {
        return when {
            longitude == null || longitude.isNaN() -> "Enter a valid numeric longitude."
            longitude < -180.0 || longitude > 180.0 -> "Longitude must be between -180.0 and 180.0."
            else -> null
        }
    }

    fun validateAvailableServices(services: Collection<String>): String? {
        return if (services.none { it.isNotBlank() }) {
            "Select at least one emergency or roadside service."
        } else {
            null
        }
    }

    /**
     * Validates all provider registration inputs, returning the first validation error or `null` if valid.
     */
    fun validateAll(
        name: String,
        contactNumber: String,
        email: String,
        address: String,
        latitude: Double?,
        longitude: Double?,
        availableServices: Collection<String>,
    ): String? {
        return validateName(name)
            ?: validateContactNumber(contactNumber)
            ?: validateEmail(email)
            ?: validateAddress(address)
            ?: validateLatitude(latitude)
            ?: validateLongitude(longitude)
            ?: validateAvailableServices(availableServices)
    }
}

/**
 * Repository managing emergency provider registration, verification status, 24x7 availability,
 * and directory synchronization with Firestore or Offline Preview Demo Mode.
 */
interface ProviderVerificationRepository {
    val isFirebaseConfigured: Boolean
    val currentProviderState: StateFlow<EmergencyProvider?>
    val providersDirectoryState: StateFlow<List<EmergencyProvider>>

    suspend fun registerProvider(
        name: String,
        providerType: ProviderType,
        contactNumber: String,
        email: String,
        address: String,
        latitude: Double,
        longitude: Double,
        availableServices: List<String>,
        isAvailable24x7: Boolean,
    ): Result<EmergencyProvider>

    suspend fun setAvailability24x7(providerId: String, available: Boolean): Result<Unit>

    suspend fun simulateDemoVerification(providerId: String, status: VerificationStatus): Result<Unit>

    suspend fun loadInitialDemoOrCloudState()
}

/**
 * Firestore-backed implementation of [ProviderVerificationRepository] with an Offline Preview
 * Demo fallback when `google-services.json` is not configured.
 */
class FirebaseProviderVerificationRepository(
    context: Context,
    private val dispatchRepository: EmergencyDispatchRepository,
) : ProviderVerificationRepository {

    override val isFirebaseConfigured: Boolean = FirebaseApp.getApps(context).isNotEmpty()

    private val auth: FirebaseAuth? =
        if (isFirebaseConfigured) FirebaseAuth.getInstance() else null
    private val firestore: FirebaseFirestore? =
        if (isFirebaseConfigured) FirebaseFirestore.getInstance() else null

    private val _currentProviderState = MutableStateFlow<EmergencyProvider?>(null)
    override val currentProviderState: StateFlow<EmergencyProvider?> =
        _currentProviderState.asStateFlow()

    private val _providersDirectoryState = MutableStateFlow<List<EmergencyProvider>>(emptyList())
    override val providersDirectoryState: StateFlow<List<EmergencyProvider>> =
        _providersDirectoryState.asStateFlow()

    private var seededDemo = false

    override suspend fun registerProvider(
        name: String,
        providerType: ProviderType,
        contactNumber: String,
        email: String,
        address: String,
        latitude: Double,
        longitude: Double,
        availableServices: List<String>,
        isAvailable24x7: Boolean,
    ): Result<EmergencyProvider> {
        val cleanedServices = availableServices.map { it.trim() }.filter { it.isNotEmpty() }.distinct()
        val validationError = ProviderFormValidator.validateAll(
            name = name,
            contactNumber = contactNumber,
            email = email,
            address = address,
            latitude = latitude,
            longitude = longitude,
            availableServices = cleanedServices,
        )
        if (validationError != null) {
            return Result.failure(IllegalArgumentException(validationError))
        }

        return runCatching {
            val now = System.currentTimeMillis()
            val geohash = GeoHashHelper.encode(latitude, longitude, 9)
            val ownerUid = auth?.currentUser?.uid ?: DEMO_OWNER_UID
            val db = firestore

            val providerId = if (db != null && isFirebaseConfigured) {
                db.collection(COLLECTION_PROVIDERS).document().id
            } else {
                "demo-provider-${UUID.randomUUID().toString().take(8)}"
            }

            val provider = EmergencyProvider(
                providerId = providerId,
                ownerUid = ownerUid,
                name = name.trim(),
                providerType = providerType.name,
                contactNumber = contactNumber.trim(),
                email = email.trim(),
                address = address.trim(),
                latitude = latitude,
                longitude = longitude,
                geohash = geohash,
                availableServices = cleanedServices,
                verificationStatus = VerificationStatus.PENDING.name,
                isAvailable24x7 = isAvailable24x7,
                fcmToken = "",
                createdAtEpochMs = now,
                updatedAtEpochMs = now,
            )

            if (db != null && isFirebaseConfigured) {
                db.collection(COLLECTION_PROVIDERS)
                    .document(providerId)
                    .set(provider.toFirestoreMap())
                    .await()
            }

            _currentProviderState.value = provider
            upsertDirectoryProvider(provider)
            if (!isFirebaseConfigured || provider.providerId.startsWith("demo-")) {
                dispatchRepository.upsertDemoProvider(provider)
            }
            provider
        }
    }

    override suspend fun setAvailability24x7(providerId: String, available: Boolean): Result<Unit> {
        if (providerId.isBlank()) {
            return Result.failure(IllegalArgumentException("Provider ID is missing."))
        }
        return runCatching {
            val now = System.currentTimeMillis()
            val db = firestore
            if (db != null && isFirebaseConfigured && !providerId.startsWith("demo-")) {
                db.collection(COLLECTION_PROVIDERS)
                    .document(providerId)
                    .update(
                        mapOf(
                            "isAvailable24x7" to available,
                            "updatedAtEpochMs" to now,
                        ),
                    )
                    .await()
            }

            var updatedProvider: EmergencyProvider? = null
            _currentProviderState.value = _currentProviderState.value?.let { current ->
                if (current.providerId == providerId) {
                    current.copy(isAvailable24x7 = available, updatedAtEpochMs = now).also {
                        updatedProvider = it
                    }
                } else {
                    current
                }
            }
            _providersDirectoryState.value = _providersDirectoryState.value.map { provider ->
                if (provider.providerId == providerId) {
                    provider.copy(isAvailable24x7 = available, updatedAtEpochMs = now).also {
                        if (updatedProvider == null) updatedProvider = it
                    }
                } else {
                    provider
                }
            }
            if (!isFirebaseConfigured || providerId.startsWith("demo-")) {
                updatedProvider?.let { dispatchRepository.upsertDemoProvider(it) }
            }
            Unit
        }
    }

    override suspend fun simulateDemoVerification(
        providerId: String,
        status: VerificationStatus,
    ): Result<Unit> {
        if (providerId.isBlank()) {
            return Result.failure(IllegalArgumentException("Provider ID is missing."))
        }
        if (isFirebaseConfigured && !providerId.startsWith("demo-")) {
            return Result.failure(
                IllegalStateException(
                    "Live verification is controlled by the `verifyProvider` admin Cloud Function.",
                ),
            )
        }

        val now = System.currentTimeMillis()
        var updatedProvider: EmergencyProvider? = null
        _currentProviderState.value = _currentProviderState.value?.let { current ->
            if (current.providerId == providerId) {
                current.copy(verificationStatus = status.name, updatedAtEpochMs = now).also {
                    updatedProvider = it
                }
            } else {
                current
            }
        }
        _providersDirectoryState.value = _providersDirectoryState.value.map { provider ->
            if (provider.providerId == providerId) {
                provider.copy(verificationStatus = status.name, updatedAtEpochMs = now).also {
                    if (updatedProvider == null) updatedProvider = it
                }
            } else {
                provider
            }
        }
        updatedProvider?.let { dispatchRepository.upsertDemoProvider(it) }
        return Result.success(Unit)
    }

    override suspend fun loadInitialDemoOrCloudState() {
        val db = firestore
        if (db != null && isFirebaseConfigured) {
            runCatching {
                val snapshot = db.collection(COLLECTION_PROVIDERS)
                    .limit(50)
                    .get()
                    .await()
                val providers = snapshot.documents.mapNotNull { doc ->
                    doc.data?.let { data ->
                        val parsed = EmergencyProvider.fromMap(data)
                        parsed.copy(providerId = parsed.providerId.ifBlank { doc.id })
                    }
                }
                _providersDirectoryState.value = providers

                val uid = auth?.currentUser?.uid
                if (uid != null) {
                    _currentProviderState.value =
                        providers.firstOrNull { it.ownerUid == uid }
                            ?: _currentProviderState.value
                }
            }
            return
        }

        if (seededDemo) return
        seededDemo = true

        val seeded = dispatchRepository.getSeededDemoProviders()
        val pendingDemo = seeded.firstOrNull {
            it.verificationStatusEnum() == VerificationStatus.PENDING
        } ?: seeded.firstOrNull()

        _currentProviderState.value = pendingDemo
        _providersDirectoryState.value = seeded
    }

    private fun upsertDirectoryProvider(provider: EmergencyProvider) {
        val current = _providersDirectoryState.value.toMutableList()
        val index = current.indexOfFirst { it.providerId == provider.providerId }
        if (index >= 0) {
            current[index] = provider
        } else {
            current.add(0, provider)
        }
        _providersDirectoryState.value = current
    }

    companion object {
        private const val COLLECTION_PROVIDERS = "emergency_providers"
        private const val DEMO_OWNER_UID = "demo-provider-owner-01"
    }
}
