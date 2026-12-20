package com.evati

import android.app.Application
import com.evati.alerts.EmergencyDispatchRepository
import com.evati.alerts.EvatiNotificationChannels
import com.evati.alerts.FirebaseEmergencyDispatchRepository
import com.evati.auth.AuthRepository
import com.evati.auth.FirebaseAuthRepository
import com.evati.contract.JourneyLifecycleListener
import com.evati.contract.SafetyMapConstants
import com.evati.contract.SosDispatchListener
import com.evati.dashboard.DriverRepository
import com.evati.dashboard.FirebaseDriverRepository
import com.evati.history.EvatiLocalDatabase
import com.evati.history.HybridJourneyRepository
import com.evati.history.JourneyRepository
import com.evati.map.FirestoreSafetyMapDataFeed
import com.evati.map.LiveDriverLocationAdapter
import com.evati.offline.LocalSafetyDataCache
import com.evati.offline.OfflineMapCacheManager
import com.evati.offline.SafetyCacheDatabase
import com.evati.portal.FirebaseProviderVerificationRepository
import com.evati.portal.ProviderVerificationRepository
import com.evati.service.JourneyMonitoringService
import com.evati.service.ServiceJourneyLifecycleListener
import org.maplibre.android.MapLibre

/**
 * Unified Evati Application initializing MapLibre, notification channels,
 * all domain repositories/caches/adapters, and [JourneyMonitoringService] integration hooks.
 */
class EvatiApplication : Application() {

    lateinit var authRepository: AuthRepository
        private set

    lateinit var driverRepository: DriverRepository
        private set

    lateinit var journeyRepository: JourneyRepository
        private set

    lateinit var dispatchRepository: EmergencyDispatchRepository
        private set

    lateinit var providerRepository: ProviderVerificationRepository
        private set

    lateinit var cacheDatabase: SafetyCacheDatabase
        private set

    lateinit var localSafetyDataCache: LocalSafetyDataCache
        private set

    lateinit var offlineMapCacheManager: OfflineMapCacheManager
        private set

    lateinit var liveDriverLocationAdapter: LiveDriverLocationAdapter
        private set

    lateinit var safetyMapDataFeed: FirestoreSafetyMapDataFeed
        private set

    lateinit var journeyLifecycleListener: JourneyLifecycleListener
        private set

    override fun onCreate() {
        super.onCreate()

        // Initialize MapLibre before any MapView or OfflineManager invocation.
        MapLibre.getInstance(this)
        EvatiNotificationChannels.ensureChannels(this)

        authRepository = FirebaseAuthRepository(this)
        driverRepository = FirebaseDriverRepository(this)

        val historyDb = EvatiLocalDatabase.getInstance(this)
        journeyRepository = HybridJourneyRepository(this, historyDb.journeyDao())

        dispatchRepository = FirebaseEmergencyDispatchRepository(this)
        providerRepository = FirebaseProviderVerificationRepository(this, dispatchRepository)

        cacheDatabase = SafetyCacheDatabase.getInstance(this)
        val cacheDao = cacheDatabase.safetyCacheDao()
        localSafetyDataCache = LocalSafetyDataCache(cacheDao)
        offlineMapCacheManager = OfflineMapCacheManager(
            context = this,
            styleUrl = SafetyMapConstants.OPENFREEMAP_STYLE_URL,
            dao = cacheDao,
        )

        liveDriverLocationAdapter = LiveDriverLocationAdapter(
            telemetryFlow = JourneyMonitoringService.telemetrySnapshot,
        )
        safetyMapDataFeed = FirestoreSafetyMapDataFeed(
            dispatchGateway = dispatchRepository,
            locationFeed = liveDriverLocationAdapter,
        )
        journeyLifecycleListener = ServiceJourneyLifecycleListener(this)

        // Bind foreground monitoring service integration hooks.
        JourneyMonitoringService.driverContextProvider = driverRepository
        JourneyMonitoringService.sosDispatchListener = SosDispatchListener { request ->
            dispatchRepository.dispatchEmergencyAlert(request).map { }
        }
        JourneyMonitoringService.journeyHistorySink = journeyRepository
        JourneyMonitoringService.userLocationSyncGateway = dispatchRepository
    }
}
