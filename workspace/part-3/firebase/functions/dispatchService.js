"use strict";

const {
  encodeGeohash,
  decodeGeohashBounds,
  geohashQueryBounds,
  obfuscateCoordinates,
  findNearestVerifiedHospital,
  findNearbyUsers,
  computeHotspotRisk,
} = require("./geospatial");

const PROVIDER_SEARCH_RADIUS_KM = 100;
const USER_PROXIMITY_RADIUS_KM = 10;
const FCM_MULTICAST_BATCH_SIZE = 500;

/**
 * Executes parallel Firestore geohash range queries and deduplicates docs by ID.
 * @param {object} collectionRef
 * @param {Array<[string, string]>} bounds
 * @param {Array<[string, string, unknown]>} extraFilters
 * @param {string} idField
 * @returns {Promise<Array<object>>}
 */
async function queryByGeohashBounds(collectionRef, bounds, extraFilters, idField) {
  const snapshots = await Promise.all(
    bounds.map(([startHash, endHash]) => {
      let query = collectionRef;
      for (const [field, op, value] of extraFilters) {
        query = query.where(field, op, value);
      }
      return query
        .where("geohash", ">=", startHash)
        .where("geohash", "<=", endHash)
        .get();
    })
  );

  const byId = new Map();
  for (const snapshot of snapshots) {
    if (!snapshot || !Array.isArray(snapshot.docs)) continue;
    for (const doc of snapshot.docs) {
      const data = typeof doc.data === "function" ? doc.data() : doc;
      if (!data) continue;
      const docId = data[idField] || doc.id;
      if (docId && !byId.has(docId)) {
        byId.set(docId, { ...data, [idField]: docId });
      }
    }
  }
  return Array.from(byId.values());
}

/**
 * Sends high-priority FCM dispatch notification to the assigned hospital/provider.
 * @param {object | null | undefined} messaging
 * @param {string} alertId
 * @param {object} alertData
 * @param {{ provider: object, distanceKm: number }} nearest
 * @param {number} distanceKmRounded
 * @param {number} nowMs
 * @returns {Promise<boolean>}
 */
async function sendHospitalNotification(
  messaging,
  alertId,
  alertData,
  nearest,
  distanceKmRounded,
  nowMs
) {
  const token = nearest?.provider?.fcmToken;
  if (!messaging || typeof messaging.send !== "function" || !token) {
    return false;
  }

  const message = {
    token,
    notification: {
      title: "Emergency Crash Dispatch",
      body: `${alertData.driverName || "Driver"} (${alertData.vehicleModel || "Vehicle"}) requires urgent aid ${distanceKmRounded} km away.`,
    },
    data: {
      type: "HOSPITAL_EMERGENCY_DISPATCH",
      alertId: String(alertId),
      driverName: String(alertData.driverName || ""),
      driverPhone: String(alertData.driverPhone || ""),
      emergencyContactPhone: String(alertData.emergencyContactPhone || ""),
      bloodGroup: String(alertData.bloodGroup || ""),
      vehicleModel: String(alertData.vehicleModel || ""),
      vehiclePlate: String(alertData.vehiclePlate || ""),
      vehicleType: String(alertData.vehicleType || ""),
      vehicleColor: String(alertData.vehicleColor || ""),
      triggerSource: String(alertData.triggerSource || ""),
      latitude: String(alertData.latitude),
      longitude: String(alertData.longitude),
      distanceKm: String(distanceKmRounded),
      createdAtEpochMs: String(nowMs),
    },
    android: { priority: "high" },
  };

  try {
    await messaging.send(message);
    return true;
  } catch (_err) {
    return false;
  }
}

/**
 * Broadcasts privacy-obfuscated proximity alerts to nearby opted-in users via FCM.
 * @param {object | null | undefined} messaging
 * @param {string} alertId
 * @param {object} alertData
 * @param {Array<object>} nearbyUsers
 * @param {number} approxLatitude
 * @param {number} approxLongitude
 * @param {string} hotspotGeohash
 * @param {number} nowMs
 * @returns {Promise<number>} Count of successfully notified users.
 */
async function sendProximityBroadcast(
  messaging,
  alertId,
  alertData,
  nearbyUsers,
  approxLatitude,
  approxLongitude,
  hotspotGeohash,
  nowMs
) {
  if (!messaging || nearbyUsers.length === 0) {
    return 0;
  }

  const tokens = Array.from(
    new Set(
      nearbyUsers
        .map((u) => u.fcmToken)
        .filter((t) => typeof t === "string" && t.trim().length > 0)
    )
  );
  if (tokens.length === 0) {
    return 0;
  }

  const basePayload = {
    notification: {
      title: "Nearby Road Emergency",
      body: "An accident was detected within 10 km. Please drive cautiously and yield to responders.",
    },
    data: {
      type: "PROXIMITY_EMERGENCY_ALERT",
      alertId: String(alertId),
      approxLatitude: String(approxLatitude),
      approxLongitude: String(approxLongitude),
      geohash: hotspotGeohash,
      vehicleType: String(alertData.vehicleType || ""),
      triggerSource: String(alertData.triggerSource || ""),
      createdAtEpochMs: String(nowMs),
    },
    android: { priority: "high" },
  };

  let notifiedCount = 0;

  if (typeof messaging.sendEachForMulticast === "function") {
    for (let i = 0; i < tokens.length; i += FCM_MULTICAST_BATCH_SIZE) {
      const chunk = tokens.slice(i, i + FCM_MULTICAST_BATCH_SIZE);
      try {
        const response = await messaging.sendEachForMulticast({
          tokens: chunk,
          ...basePayload,
        });
        notifiedCount += Number(response?.successCount || 0);
      } catch (_err) {
        // Continue remaining chunks if a batch fails
      }
    }
    return notifiedCount;
  }

  if (typeof messaging.send === "function") {
    const results = await Promise.allSettled(
      tokens.map((token) => messaging.send({ token, ...basePayload }))
    );
    notifiedCount = results.filter((r) => r.status === "fulfilled").length;
  }

  return notifiedCount;
}

/**
 * Atomically increments the precision-6 accident hotspot cell and recomputes risk metrics.
 * @param {object} db
 * @param {string} hotspotGeohash
 * @param {number} nowMs
 * @returns {Promise<{ hotspotId: string, incidentCount: number, riskLevel: string, riskScore: number }>}
 */
async function upsertAccidentHotspot(db, hotspotGeohash, nowMs) {
  const hotspotRef = db.collection("accident_hotspots").doc(hotspotGeohash);
  const bounds = decodeGeohashBounds(hotspotGeohash);

  const buildPayload = (existingData) => {
    const prevCount = Number(existingData?.incidentCount || 0);
    const incidentCount = prevCount + 1;
    const { riskLevel, riskScore } = computeHotspotRisk(incidentCount);
    return {
      hotspotId: hotspotGeohash,
      geohash: hotspotGeohash,
      centerLatitude: bounds.lat,
      centerLongitude: bounds.lon,
      incidentCount,
      riskLevel,
      riskScore,
      lastIncidentAtEpochMs: nowMs,
      updatedAtEpochMs: nowMs,
    };
  };

  if (typeof db.runTransaction === "function") {
    return db.runTransaction(async (tx) => {
      const snap = await tx.get(hotspotRef);
      const existingData = snap && snap.exists ? snap.data() : null;
      const payload = buildPayload(existingData);
      tx.set(hotspotRef, payload, { merge: true });
      return payload;
    });
  }

  const snap = await hotspotRef.get();
  const existingData = snap && snap.exists ? snap.data() : null;
  const payload = buildPayload(existingData);
  await hotspotRef.set(payload, { merge: true });
  return payload;
}

/**
 * Atomically acquires an exclusive dispatch lock on emergency_alerts/{alertId}
 * by transitioning status from "CREATED" (or creating when allowCreateIfMissing is true)
 * to "DISPATCHING" inside a Firestore transaction.
 * @param {object} db
 * @param {string} alertId
 * @param {object} alertData
 * @param {number} nowMs
 * @param {boolean} allowCreateIfMissing
 * @returns {Promise<{ acquired: boolean, reason?: string, status?: string | null, data: object | null }>}
 */
async function acquireDispatchLock(db, alertId, alertData, nowMs, allowCreateIfMissing) {
  const alertRef = db.collection("emergency_alerts").doc(alertId);

  const runLock = async (txOrRefGet, txOrRefSet) => {
    const snap = await txOrRefGet();
    if (!snap || !snap.exists) {
      if (!allowCreateIfMissing) {
        return { acquired: false, reason: "NOT_FOUND", status: null, data: null };
      }
      const { latitude, longitude } = alertData || {};
      if (!Number.isFinite(latitude) || !Number.isFinite(longitude)) {
        throw new RangeError("alertData.latitude and alertData.longitude must be finite numbers");
      }
      const geohash = encodeGeohash(latitude, longitude, 9);
      const { approxLatitude, approxLongitude } = obfuscateCoordinates(latitude, longitude);
      const initialDoc = {
        ...alertData,
        alertId,
        geohash,
        approxLatitude,
        approxLongitude,
        status: "DISPATCHING",
        createdAtEpochMs: Number.isFinite(alertData.createdAtEpochMs)
          ? alertData.createdAtEpochMs
          : nowMs,
        updatedAtEpochMs: nowMs,
      };
      await txOrRefSet(initialDoc, { merge: false });
      return { acquired: true, status: "DISPATCHING", data: initialDoc };
    }

    const existing = (typeof snap.data === "function" ? snap.data() : snap) || {};
    if (existing.status !== "CREATED") {
      return {
        acquired: false,
        reason: "ALREADY_DISPATCHED",
        status: existing.status || null,
        data: existing,
      };
    }

    const mergedData = { ...(alertData || {}), ...existing, alertId };
    if (!Number.isFinite(mergedData.latitude) || !Number.isFinite(mergedData.longitude)) {
      throw new RangeError("alertData.latitude and alertData.longitude must be finite numbers");
    }

    await txOrRefSet(
      {
        status: "DISPATCHING",
        updatedAtEpochMs: nowMs,
      },
      { merge: true }
    );

    return {
      acquired: true,
      status: "DISPATCHING",
      data: { ...mergedData, status: "DISPATCHING" },
    };
  };

  if (typeof db.runTransaction === "function") {
    return db.runTransaction((tx) =>
      runLock(
        () => tx.get(alertRef),
        (payload, options) => tx.set(alertRef, payload, options)
      )
    );
  }

  return runLock(
    () => alertRef.get(),
    (payload, options) => alertRef.set(payload, options)
  );
}

/**
 * Orchestrates full emergency alert dispatch: atomic transaction lock, geohashing,
 * 100 km verified hospital lookup, 10 km privacy-obfuscated user broadcast, dispatch audit logging,
 * and hotspot aggregation.
 * @param {{ alertId: string, alertData?: object, db: object, messaging?: object | null, nowMs?: number, allowCreateIfMissing?: boolean }} params
 * @returns {Promise<object>}
 */
async function processEmergencyAlertDispatch({
  alertId,
  alertData = {},
  db,
  messaging = null,
  nowMs = Date.now(),
  allowCreateIfMissing = false,
}) {
  if (!alertId || typeof alertId !== "string") {
    throw new TypeError("alertId must be a non-empty string");
  }
  if (!alertData || typeof alertData !== "object") {
    throw new TypeError("alertData must be an object");
  }
  if (!db || typeof db.collection !== "function") {
    throw new TypeError("db must be a Firestore instance");
  }

  const lockResult = await acquireDispatchLock(
    db,
    alertId,
    alertData,
    nowMs,
    allowCreateIfMissing
  );
  if (!lockResult.acquired) {
    return {
      alertId,
      skipped: true,
      reason: lockResult.reason || "ALREADY_DISPATCHED",
      status: lockResult.status || null,
    };
  }

  const lockedAlertData = lockResult.data;
  const { latitude, longitude } = lockedAlertData;

  const geohash = encodeGeohash(latitude, longitude, 9);
  const hotspotGeohash = encodeGeohash(latitude, longitude, 6);
  const { approxLatitude, approxLongitude } = obfuscateCoordinates(latitude, longitude);

  const providerBounds = geohashQueryBounds(latitude, longitude, PROVIDER_SEARCH_RADIUS_KM);
  const userBounds = geohashQueryBounds(latitude, longitude, USER_PROXIMITY_RADIUS_KM);

  const [candidateProviders, candidateUsers] = await Promise.all([
    queryByGeohashBounds(
      db.collection("emergency_providers"),
      providerBounds,
      [["verificationStatus", "==", "VERIFIED"]],
      "providerId"
    ),
    queryByGeohashBounds(
      db.collection("user_locations"),
      userBounds,
      [["acceptsProximityAlerts", "==", true]],
      "uid"
    ),
  ]);

  const nearest = findNearestVerifiedHospital(
    latitude,
    longitude,
    candidateProviders,
    PROVIDER_SEARCH_RADIUS_KM
  );
  const nearbyUsers = findNearbyUsers(
    latitude,
    longitude,
    lockedAlertData.driverUid || "",
    candidateUsers,
    USER_PROXIMITY_RADIUS_KM
  );

  const assignedHospitalId = nearest ? nearest.provider.providerId : null;
  const assignedHospitalName = nearest ? nearest.provider.name || "" : null;
  const assignedHospitalDistanceKm = nearest
    ? Number(nearest.distanceKm.toFixed(3))
    : null;

  const [hospitalNotified, notifiedUserCount] = await Promise.all([
    nearest
      ? sendHospitalNotification(
          messaging,
          alertId,
          lockedAlertData,
          nearest,
          assignedHospitalDistanceKm,
          nowMs
        )
      : Promise.resolve(false),
    sendProximityBroadcast(
      messaging,
      alertId,
      lockedAlertData,
      nearbyUsers,
      approxLatitude,
      approxLongitude,
      hotspotGeohash,
      nowMs
    ),
  ]);

  const alertRef = db.collection("emergency_alerts").doc(alertId);
  const alertUpdate = {
    alertId,
    geohash,
    approxLatitude,
    approxLongitude,
    status: "DISPATCHED",
    assignedHospitalId,
    assignedHospitalName,
    assignedHospitalDistanceKm,
    notifiedUserCount,
    createdAtEpochMs: Number.isFinite(lockedAlertData.createdAtEpochMs)
      ? lockedAlertData.createdAtEpochMs
      : nowMs,
    updatedAtEpochMs: nowMs,
  };

  const logsRef = alertRef.collection("dispatch_logs");
  const hospitalLogId = `${alertId}_hospital_${nowMs}`;
  const proximityLogId = `${alertId}_proximity_${nowMs}`;

  const hospitalLog = nearest
    ? {
        logId: hospitalLogId,
        alertId,
        eventType: "HOSPITAL_DISPATCHED",
        targetProviderId: assignedHospitalId,
        targetProviderName: assignedHospitalName,
        distanceKm: assignedHospitalDistanceKm,
        notifiedUserCount: 0,
        actorUid: "SYSTEM",
        details: hospitalNotified
          ? `Dispatched nearest verified provider ${assignedHospitalName} (${assignedHospitalDistanceKm} km)`
          : `Assigned nearest verified provider ${assignedHospitalName} (${assignedHospitalDistanceKm} km); FCM token unavailable or delivery skipped`,
        createdAtEpochMs: nowMs,
      }
    : {
        logId: hospitalLogId,
        alertId,
        eventType: "NO_HOSPITAL_FOUND",
        targetProviderId: null,
        targetProviderName: null,
        distanceKm: PROVIDER_SEARCH_RADIUS_KM,
        notifiedUserCount: 0,
        actorUid: "SYSTEM",
        details: `No verified 24x7 provider found within ${PROVIDER_SEARCH_RADIUS_KM} km`,
        createdAtEpochMs: nowMs,
      };

  const proximityLog = {
    logId: proximityLogId,
    alertId,
    eventType: "PROXIMITY_BROADCAST",
    targetProviderId: null,
    targetProviderName: null,
    distanceKm: USER_PROXIMITY_RADIUS_KM,
    notifiedUserCount,
    actorUid: "SYSTEM",
    details: `Broadcasted obfuscated proximity alert to ${notifiedUserCount} nearby user(s) within ${USER_PROXIMITY_RADIUS_KM} km`,
    createdAtEpochMs: nowMs,
  };

  const [, , , hotspot] = await Promise.all([
    alertRef.set(alertUpdate, { merge: true }),
    logsRef.doc(hospitalLogId).set(hospitalLog),
    logsRef.doc(proximityLogId).set(proximityLog),
    upsertAccidentHotspot(db, hotspotGeohash, nowMs),
  ]);

  return {
    alertId,
    status: "DISPATCHED",
    geohash,
    approxLatitude,
    approxLongitude,
    assignedHospitalId,
    assignedHospitalName,
    assignedHospitalDistanceKm,
    hospitalNotified,
    notifiedUserCount,
    hotspotId: hotspot.hotspotId,
    hotspotIncidentCount: hotspot.incidentCount,
    hotspotRiskLevel: hotspot.riskLevel,
    hotspotRiskScore: hotspot.riskScore,
  };
}

module.exports = {
  PROVIDER_SEARCH_RADIUS_KM,
  USER_PROXIMITY_RADIUS_KM,
  processEmergencyAlertDispatch,
  upsertAccidentHotspot,
};
