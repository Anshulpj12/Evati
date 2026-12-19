package com.evati.part4.offline

import android.content.Context
import com.evati.part4.contract.Part4Constants
import com.evati.part4.model.CachedRegionSummary
import com.evati.part4.model.OfflineCacheStatus
import kotlin.math.cos
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.offline.OfflineManager
import org.maplibre.android.offline.OfflineRegion
import org.maplibre.android.offline.OfflineRegionError
import org.maplibre.android.offline.OfflineRegionStatus
import org.maplibre.android.offline.OfflineTilePyramidRegionDefinition

/**
 * Manages 100 km offline MapLibre vector tile caching around the driver's position.
 *
 * Uses zoom range [MIN_ZOOM]..[MAX_ZOOM] (6.0..12.0) so a 100 km radius bounding box stays safely
 * under MapLibre's default 6,000-tile cap while preserving road-level emergency navigation detail.
 */
class OfflineMapCacheManager(
    context: Context,
    private val styleUrl: String = Part4Constants.OPENFREEMAP_STYLE_URL,
    private val dao: SafetyCacheDao? = null
) {

    private val appContext = context.applicationContext
    private val mainScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private val _cacheState = MutableStateFlow(OfflineCacheStatus.IDLE)
    val cacheState: StateFlow<OfflineCacheStatus> = _cacheState.asStateFlow()

    private val _downloadProgress = MutableStateFlow(0)
    val downloadProgress: StateFlow<Int> = _downloadProgress.asStateFlow()

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _cachedRegions = MutableStateFlow<List<CachedRegionSummary>>(emptyList())
    val cachedRegions: StateFlow<List<CachedRegionSummary>> = _cachedRegions.asStateFlow()

    /**
     * Computes a geographic [LatLngBounds] centered at ([centerLat], [centerLng]) spanning
     * [radiusKm] in each cardinal direction, clamped to valid Web Mercator bounds.
     */
    fun computeBoundingBox(
        centerLat: Double,
        centerLng: Double,
        radiusKm: Double = Part4Constants.SAFETY_MAP_COVERAGE_KM
    ): LatLngBounds {
        val safeRadiusKm = radiusKm.coerceAtLeast(1.0)
        val clampedLat = centerLat.coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val latDeltaDeg = Math.toDegrees(safeRadiusKm / EARTH_RADIUS_KM)
        val cosLat = cos(Math.toRadians(clampedLat)).coerceAtLeast(0.01)
        val lngDeltaDeg = Math.toDegrees(safeRadiusKm / (EARTH_RADIUS_KM * cosLat))

        val north = (clampedLat + latDeltaDeg).coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val south = (clampedLat - latDeltaDeg).coerceIn(-MAX_MERCATOR_LAT, MAX_MERCATOR_LAT)
        val east = (centerLng + lngDeltaDeg).coerceIn(-180.0, 180.0)
        val west = (centerLng - lngDeltaDeg).coerceIn(-180.0, 180.0)

        return LatLngBounds.Builder()
            .include(LatLng(north, east))
            .include(LatLng(south, west))
            .build()
    }

    /**
     * Downloads and persists an offline MapLibre tile pyramid covering a 100 km radius around
     * ([centerLat], [centerLng]).
     */
    fun cache100KmSafetyRegion(
        centerLat: Double,
        centerLng: Double,
        regionName: String = DEFAULT_REGION_NAME
    ) {
        _cacheState.value = OfflineCacheStatus.DOWNLOADING
        _downloadProgress.value = 0
        _statusMessage.value = "Preparing 100 km offline map cache..."

        mainScope.launch {
            val offlineManager = getOfflineManagerOrNull()
            if (offlineManager == null) {
                _cacheState.value = OfflineCacheStatus.ERROR
                _statusMessage.value = "Offline map engine unavailable on this device."
                return@launch
            }

            val bounds = computeBoundingBox(centerLat, centerLng, Part4Constants.SAFETY_MAP_COVERAGE_KM)
            val pixelRatio = appContext.resources.displayMetrics.density.coerceAtLeast(1.0f)
            val definition = OfflineTilePyramidRegionDefinition(
                styleUrl,
                bounds,
                MIN_ZOOM,
                MAX_ZOOM,
                pixelRatio
            )
            val metadata = encodeRegionName(regionName)

            offlineManager.createOfflineRegion(
                definition,
                metadata,
                object : OfflineManager.CreateOfflineRegionCallback {
                    override fun onCreate(offlineRegion: OfflineRegion) {
                        observeAndStartDownload(
                            offlineRegion = offlineRegion,
                            regionName = regionName,
                            centerLat = centerLat,
                            centerLng = centerLng
                        )
                    }

                    override fun onError(error: String) {
                        _cacheState.value = OfflineCacheStatus.ERROR
                        _statusMessage.value = "Failed to initialize offline cache: $error"
                    }
                }
            )
        }
    }

    /**
     * Queries MapLibre's offline database and refreshes [cachedRegions] with current status metrics.
     */
    fun refreshCachedRegions() {
        mainScope.launch {
            val offlineManager = getOfflineManagerOrNull() ?: return@launch
            offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val regions = offlineRegions?.toList().orEmpty()
                    if (regions.isEmpty()) {
                        _cachedRegions.value = emptyList()
                        if (_cacheState.value == OfflineCacheStatus.READY) {
                            _cacheState.value = OfflineCacheStatus.IDLE
                        }
                        return
                    }

                    val collected = mutableListOf<CachedRegionSummary>()
                    var remaining = regions.size

                    regions.forEach { region ->
                        val name = decodeRegionName(region.metadata)
                        region.getStatus(object : OfflineRegion.OfflineRegionStatusCallback {
                            override fun onStatus(status: OfflineRegionStatus?) {
                                if (status != null) {
                                    collected += CachedRegionSummary(
                                        regionId = region.id,
                                        regionName = name,
                                        completedResources = status.completedResourceCount,
                                        requiredResources = status.requiredResourceCount,
                                        completedBytes = status.completedResourceSize,
                                        isComplete = status.isComplete
                                    )
                                }
                                remaining -= 1
                                if (remaining <= 0) {
                                    val sorted = collected.sortedByDescending { it.regionId }
                                    _cachedRegions.value = sorted
                                    if (sorted.any { it.isComplete } &&
                                        _cacheState.value != OfflineCacheStatus.DOWNLOADING
                                    ) {
                                        _cacheState.value = OfflineCacheStatus.READY
                                        _downloadProgress.value = 100
                                    }
                                }
                            }

                            override fun onError(error: String?) {
                                remaining -= 1
                                if (remaining <= 0) {
                                    _cachedRegions.value = collected.sortedByDescending { it.regionId }
                                }
                            }
                        })
                    }
                }

                override fun onError(error: String) {
                    _statusMessage.value = "Unable to inspect offline regions: $error"
                }
            })
        }
    }

    /**
     * Deletes the offline MapLibre region matching [regionId] and updates [cachedRegions].
     */
    fun deleteCachedRegion(regionId: Long) {
        mainScope.launch {
            val offlineManager = getOfflineManagerOrNull() ?: return@launch
            offlineManager.listOfflineRegions(object : OfflineManager.ListOfflineRegionsCallback {
                override fun onList(offlineRegions: Array<OfflineRegion>?) {
                    val target = offlineRegions?.firstOrNull { it.id == regionId }
                    if (target == null) {
                        _statusMessage.value = "Cached region #$regionId was not found."
                        return
                    }
                    target.delete(object : OfflineRegion.OfflineRegionDeleteCallback {
                        override fun onDelete() {
                            persistRegionDeletion(regionId)
                            _statusMessage.value = "Deleted offline region #$regionId."
                            if (_cachedRegions.value.none { it.regionId != regionId && it.isComplete }) {
                                _cacheState.value = OfflineCacheStatus.IDLE
                                _downloadProgress.value = 0
                            }
                            refreshCachedRegions()
                        }

                        override fun onError(error: String) {
                            _cacheState.value = OfflineCacheStatus.ERROR
                            _statusMessage.value = "Could not delete region #$regionId: $error"
                        }
                    })
                }

                override fun onError(error: String) {
                    _cacheState.value = OfflineCacheStatus.ERROR
                    _statusMessage.value = "Could not list offline regions: $error"
                }
            })
        }
    }

    private fun observeAndStartDownload(
        offlineRegion: OfflineRegion,
        regionName: String,
        centerLat: Double,
        centerLng: Double
    ) {
        offlineRegion.setObserver(object : OfflineRegion.OfflineRegionObserver {
            override fun onStatusChanged(status: OfflineRegionStatus) {
                val required = status.requiredResourceCount
                val completed = status.completedResourceCount
                val progress = when {
                    status.isComplete -> 100
                    required > 0 -> ((completed * 100.0) / required).toInt().coerceIn(0, 99)
                    else -> 0
                }
                _downloadProgress.value = progress

                if (status.isComplete) {
                    offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                    _cacheState.value = OfflineCacheStatus.READY
                    _statusMessage.value = "$regionName cached (${status.completedResourceSize / 1024} KB)"
                    persistRegionMeta(
                        regionId = offlineRegion.id,
                        regionName = regionName,
                        centerLat = centerLat,
                        centerLng = centerLng,
                        status = status
                    )
                    refreshCachedRegions()
                } else {
                    _cacheState.value = OfflineCacheStatus.DOWNLOADING
                    _statusMessage.value = "Downloading $regionName ($progress%)"
                }
            }

            override fun onError(error: OfflineRegionError) {
                _cacheState.value = OfflineCacheStatus.ERROR
                _statusMessage.value = "Offline download error (${error.reason}): ${error.message}"
            }

            override fun mapboxTileCountLimitExceeded(limit: Long) {
                offlineRegion.setDownloadState(OfflineRegion.STATE_INACTIVE)
                _cacheState.value = OfflineCacheStatus.ERROR
                _statusMessage.value =
                    "MapLibre tile limit ($limit tiles) exceeded. Delete older offline regions or lower zoom."
            }
        })

        offlineRegion.setDownloadState(OfflineRegion.STATE_ACTIVE)
    }

    private fun getOfflineManagerOrNull(): OfflineManager? {
        return runCatching {
            MapLibre.getInstance(appContext)
            OfflineManager.getInstance(appContext)
        }.onFailure { throwable ->
            _statusMessage.value = throwable.message ?: "Failed to initialize MapLibre OfflineManager."
        }.getOrNull()
    }

    private fun persistRegionMeta(
        regionId: Long,
        regionName: String,
        centerLat: Double,
        centerLng: Double,
        status: OfflineRegionStatus
    ) {
        val cacheDao = dao ?: return
        ioScope.launch {
            cacheDao.upsertRegionMeta(
                OfflineRegionMetaEntity(
                    regionId = regionId,
                    regionName = regionName,
                    centerLatitude = centerLat,
                    centerLongitude = centerLng,
                    radiusKm = Part4Constants.SAFETY_MAP_COVERAGE_KM,
                    minZoom = MIN_ZOOM,
                    maxZoom = MAX_ZOOM,
                    completedResources = status.completedResourceCount,
                    requiredResources = status.requiredResourceCount,
                    completedBytes = status.completedResourceSize,
                    isComplete = status.isComplete,
                    updatedAtMs = System.currentTimeMillis()
                )
            )
        }
    }

    private fun persistRegionDeletion(regionId: Long) {
        val cacheDao = dao ?: return
        ioScope.launch {
            cacheDao.deleteRegionMeta(regionId)
        }
    }

    private fun encodeRegionName(regionName: String): ByteArray {
        val json = JSONObject().apply {
            put(META_FIELD_REGION_NAME, regionName)
        }
        return json.toString().toByteArray(Charsets.UTF_8)
    }

    private fun decodeRegionName(metadata: ByteArray?): String {
        if (metadata == null || metadata.isEmpty()) return DEFAULT_REGION_NAME
        return runCatching {
            val json = JSONObject(String(metadata, Charsets.UTF_8))
            json.optString(META_FIELD_REGION_NAME).ifBlank { DEFAULT_REGION_NAME }
        }.getOrDefault(DEFAULT_REGION_NAME)
    }

    companion object {
        const val MIN_ZOOM = 6.0
        const val MAX_ZOOM = 12.0
        const val DEFAULT_REGION_NAME = "Evati 100km Safety Zone"
        private const val EARTH_RADIUS_KM = 6371.0088
        private const val MAX_MERCATOR_LAT = 85.0511
        private const val META_FIELD_REGION_NAME = "FIELD_REGION_NAME"
    }
}
