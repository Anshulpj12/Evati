package com.evati.part4

import android.app.Application
import com.evati.part4.contract.Part4Constants
import com.evati.part4.offline.LocalSafetyDataCache
import com.evati.part4.offline.OfflineMapCacheManager
import com.evati.part4.offline.SafetyCacheDatabase
import org.maplibre.android.MapLibre

/**
 * Application entry point for Evati Part 4.
 *
 * Initializes MapLibre before any MapView or OfflineManager is created, and wires the
 * singleton Room cache and 100 km offline vector tile manager.
 */
class EvatiPart4Application : Application() {

    lateinit var cacheDatabase: SafetyCacheDatabase
        private set

    lateinit var localSafetyDataCache: LocalSafetyDataCache
        private set

    lateinit var offlineMapCacheManager: OfflineMapCacheManager
        private set

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        cacheDatabase = SafetyCacheDatabase.getInstance(this)
        localSafetyDataCache = LocalSafetyDataCache(cacheDatabase.safetyCacheDao())
        offlineMapCacheManager = OfflineMapCacheManager(
            context = this,
            styleUrl = Part4Constants.OPENFREEMAP_STYLE_URL,
            dao = cacheDatabase.safetyCacheDao()
        )
    }
}
