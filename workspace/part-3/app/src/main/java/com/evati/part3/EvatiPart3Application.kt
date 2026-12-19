package com.evati.part3

import android.app.Application
import com.evati.part3.alerts.EmergencyDispatchRepository
import com.evati.part3.alerts.EvatiNotificationChannels
import com.evati.part3.alerts.FirebaseEmergencyDispatchRepository
import com.evati.part3.portal.FirebaseProviderVerificationRepository
import com.evati.part3.portal.ProviderVerificationRepository

/**
 * Application class for Evati Part 3 that initializes notification channels, the emergency
 * dispatch repository, and the hospital/service provider verification repository.
 */
class EvatiPart3Application : Application() {

    lateinit var dispatchRepository: EmergencyDispatchRepository
        private set

    lateinit var providerRepository: ProviderVerificationRepository
        private set

    override fun onCreate() {
        super.onCreate()
        EvatiNotificationChannels.ensureChannels(this)
        dispatchRepository = FirebaseEmergencyDispatchRepository(this)
        providerRepository = FirebaseProviderVerificationRepository(this, dispatchRepository)
    }
}
