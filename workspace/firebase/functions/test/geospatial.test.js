"use strict";

const { describe, it } = require("node:test");
const assert = require("node:assert/strict");

const {
  encodeGeohash,
  decodeGeohashBounds,
  haversineDistanceKm,
  geohashQueryBounds,
  obfuscateCoordinates,
  findNearestVerifiedHospital,
  findNearbyUsers,
  filterRecentIncidents,
  computeHotspotRisk,
} = require("../geospatial");

const { processEmergencyAlertDispatch } = require("../dispatchService");

/**
 * Checks whether a geohash string falls inside any [start, end] query bound.
 */
function matchesAnyBound(geohash, bounds) {
  return bounds.some(([start, end]) => geohash >= start && geohash <= end);
}

/**
 * Minimal in-memory Firestore mock supporting collections, subcollections, chained
 * `.where()` equality/range queries, `.doc().get()/set()`, and `.runTransaction()`.
 */
function createMockFirestore(initialData = {}) {
  const store = new Map();

  for (const [colPath, docs] of Object.entries(initialData)) {
    const colMap = new Map();
    for (const [docId, docData] of Object.entries(docs)) {
      colMap.set(docId, structuredClone(docData));
    }
    store.set(colPath, colMap);
  }

  function getCollectionMap(colPath) {
    if (!store.has(colPath)) {
      store.set(colPath, new Map());
    }
    return store.get(colPath);
  }

  function makeDocRef(colPath, docId) {
    return {
      id: docId,
      path: `${colPath}/${docId}`,
      async get() {
        const colMap = getCollectionMap(colPath);
        const data = colMap.get(docId);
        return {
          id: docId,
          exists: data !== undefined,
          data: () => (data !== undefined ? structuredClone(data) : undefined),
        };
      },
      async set(payload, options = {}) {
        const colMap = getCollectionMap(colPath);
        if (options.merge && colMap.has(docId)) {
          colMap.set(docId, { ...colMap.get(docId), ...structuredClone(payload) });
        } else {
          colMap.set(docId, structuredClone(payload));
        }
      },
      async update(payload) {
        const colMap = getCollectionMap(colPath);
        if (!colMap.has(docId)) {
          throw new Error(`Document ${colPath}/${docId} does not exist`);
        }
        colMap.set(docId, { ...colMap.get(docId), ...structuredClone(payload) });
      },
      collection(subName) {
        return makeCollectionRef(`${colPath}/${docId}/${subName}`);
      },
    };
  }

  function makeQuery(colPath, filters = []) {
    return {
      where(field, op, value) {
        return makeQuery(colPath, [...filters, { field, op, value }]);
      },
      async get() {
        const colMap = getCollectionMap(colPath);
        const docs = [];
        for (const [docId, data] of colMap.entries()) {
          const matches = filters.every(({ field, op, value }) => {
            const actual = data[field];
            if (op === "==") return actual === value;
            if (op === ">=") return actual >= value;
            if (op === "<=") return actual <= value;
            throw new Error(`Unsupported operator ${op}`);
          });
          if (matches) {
            docs.push({
              id: docId,
              exists: true,
              data: () => structuredClone(data),
            });
          }
        }
        return { docs };
      },
    };
  }

  function makeCollectionRef(colPath) {
    return {
      doc(docId) {
        return makeDocRef(colPath, docId);
      },
      where(field, op, value) {
        return makeQuery(colPath, [{ field, op, value }]);
      },
      async get() {
        return makeQuery(colPath, []).get();
      },
    };
  }

  let txQueue = Promise.resolve();

  return {
    collection(colName) {
      return makeCollectionRef(colName);
    },
    runTransaction(fn) {
      const run = txQueue.then(() => {
        const tx = {
          get: (docRef) => docRef.get(),
          set: (docRef, payload, options) => docRef.set(payload, options),
          update: (docRef, payload) => docRef.update(payload),
        };
        return fn(tx);
      });
      txQueue = run.catch(() => {});
      return run;
    },
    _getRaw(colPath, docId) {
      return store.get(colPath)?.get(docId);
    },
    _getCollectionRaw(colPath) {
      return store.get(colPath) ? Array.from(store.get(colPath).values()) : [];
    },
  };
}

describe("geospatial.js", () => {
  it("encodes and decodes geohash bounds accurately around Bengaluru", () => {
    const lat = 12.9716;
    const lon = 77.5946;
    const hash9 = encodeGeohash(lat, lon, 9);
    assert.equal(hash9.length, 9);
    assert.equal(hash9.slice(0, 5), "tdr1v");

    const bounds = decodeGeohashBounds(hash9);
    assert.ok(lat >= bounds.minLat && lat <= bounds.maxLat);
    assert.ok(lon >= bounds.minLon && lon <= bounds.maxLon);
    assert.ok(Math.abs(bounds.lat - lat) < 0.001);
    assert.ok(Math.abs(bounds.lon - lon) < 0.001);
  });

  it("computes haversine distances accurately", () => {
    assert.equal(haversineDistanceKm(12.9716, 77.5946, 12.9716, 77.5946), 0);
    // 1 degree latitude is ~111.19 km
    const oneDegLat = haversineDistanceKm(0, 0, 1, 0);
    assert.ok(oneDegLat > 111.0 && oneDegLat < 111.4);
  });

  it("selects required geohash precisions and covers all points in 2 km, 10 km, and 100 km radii", () => {
    const centerLat = 12.9716;
    const centerLon = 77.5946;

    const bounds2 = geohashQueryBounds(centerLat, centerLon, 2);
    const bounds10 = geohashQueryBounds(centerLat, centerLon, 10);
    const bounds100 = geohashQueryBounds(centerLat, centerLon, 100);

    assert.equal(bounds2[0][0].length, 5);
    assert.equal(bounds10[0][0].length, 4);
    assert.equal(bounds100[0][0].length, 3);

    // Sample points at N/S/E/W/NE/SW within each radius and assert full recall
    const offsets = [
      { radius: 2, bounds: bounds2, dLat: 0.015, dLon: 0.015 },
      { radius: 10, bounds: bounds10, dLat: 0.08, dLon: 0.08 },
      { radius: 100, bounds: bounds100, dLat: 0.7, dLon: 0.7 },
    ];

    for (const { radius, bounds, dLat, dLon } of offsets) {
      for (const sLat of [-1, 0, 1]) {
        for (const sLon of [-1, 0, 1]) {
          const pLat = centerLat + sLat * dLat;
          const pLon = centerLon + sLon * dLon;
          const dist = haversineDistanceKm(centerLat, centerLon, pLat, pLon);
          if (dist <= radius) {
            const pointHash = encodeGeohash(pLat, pLon, 9);
            assert.ok(
              matchesAnyBound(pointHash, bounds),
              `Point (${pLat}, ${pLon}) hash ${pointHash} missing from ${radius}km bounds`
            );
          }
        }
      }
    }
  });

  it("handles antimeridian splitting and polar clamping in geohashQueryBounds", () => {
    // Antimeridian crossing (Fiji / 180 deg)
    const antiBounds = geohashQueryBounds(-18.14, 179.95, 25);
    assert.ok(antiBounds.length >= 2);
    const eastPointHash = encodeGeohash(-18.14, 179.99, 9);
    const westPointHash = encodeGeohash(-18.14, -179.92, 9);
    assert.ok(matchesAnyBound(eastPointHash, antiBounds));
    assert.ok(matchesAnyBound(westPointHash, antiBounds));

    // Polar clamping near North Pole (lat clamped to 90; lon within lonDelta)
    const polarBounds = geohashQueryBounds(89.9, 10, 50);
    assert.ok(polarBounds.length >= 1);
    const nearPoleHash = encodeGeohash(89.99, 45, 9);
    assert.ok(matchesAnyBound(nearPoleHash, polarBounds));

    // Full longitude span when lonDelta >= 180
    const widePolarBounds = geohashQueryBounds(89.9, 10, 210);
    const oppositeSideHash = encodeGeohash(89.99, -150, 9);
    assert.ok(matchesAnyBound(oppositeSideHash, widePolarBounds));
  });

  it("obfuscates coordinates to 3 decimal places (~111 m)", () => {
    const { approxLatitude, approxLongitude } = obfuscateCoordinates(12.971642, -0.0001);
    assert.equal(approxLatitude, 12.972);
    assert.equal(Object.is(approxLongitude, -0), false);
    assert.equal(approxLongitude, 0);
  });

  it("prefers nearest verified HOSPITAL over closer non-hospital provider, and falls back when no hospital exists", () => {
    const alertLat = 12.9716;
    const alertLon = 77.5946;

    const providers = [
      {
        providerId: "p-unverified",
        providerType: "HOSPITAL",
        verificationStatus: "PENDING",
        isAvailable24x7: true,
        latitude: 12.972,
        longitude: 77.595,
      },
      {
        providerId: "p-closed",
        providerType: "HOSPITAL",
        verificationStatus: "VERIFIED",
        isAvailable24x7: false,
        latitude: 12.973,
        longitude: 77.596,
      },
      {
        providerId: "p-ambulance",
        providerType: "AMBULANCE",
        verificationStatus: "VERIFIED",
        isAvailable24x7: true,
        latitude: 12.975,
        longitude: 77.598,
      },
      {
        providerId: "p-hospital-far",
        providerType: "HOSPITAL",
        verificationStatus: "VERIFIED",
        isAvailable24x7: true,
        latitude: 13.05,
        longitude: 77.65,
      },
      {
        providerId: "p-hospital-out-of-range",
        providerType: "HOSPITAL",
        verificationStatus: "VERIFIED",
        isAvailable24x7: true,
        latitude: 14.5,
        longitude: 77.5946,
      },
    ];

    const preferred = findNearestVerifiedHospital(alertLat, alertLon, providers, 100);
    assert.ok(preferred);
    assert.equal(preferred.provider.providerId, "p-hospital-far");

    // Without hospitals in range, falls back to verified ambulance
    const fallbackOnly = findNearestVerifiedHospital(
      alertLat,
      alertLon,
      providers.filter((p) => p.providerId !== "p-hospital-far"),
      100
    );
    assert.ok(fallbackOnly);
    assert.equal(fallbackOnly.provider.providerId, "p-ambulance");

    // Nothing within 100 km
    assert.equal(
      findNearestVerifiedHospital(alertLat, alertLon, [providers[4]], 100),
      null
    );
  });

  it("filters nearby opted-in users within 10 km excluding driverUid and sorts ascending", () => {
    const alertLat = 12.9716;
    const alertLon = 77.5946;
    const users = [
      { uid: "driver-1", acceptsProximityAlerts: true, latitude: 12.9716, longitude: 77.5946 },
      { uid: "opted-out", acceptsProximityAlerts: false, latitude: 12.972, longitude: 77.595 },
      { uid: "user-far", acceptsProximityAlerts: true, latitude: 13.2, longitude: 77.5946 },
      { uid: "user-5km", acceptsProximityAlerts: true, latitude: 13.016, longitude: 77.5946 },
      { uid: "user-1km", acceptsProximityAlerts: true, latitude: 12.98, longitude: 77.5946 },
    ];

    const nearby = findNearbyUsers(alertLat, alertLon, "driver-1", users, 10);
    assert.deepEqual(
      nearby.map((u) => u.uid),
      ["user-1km", "user-5km"]
    );
    assert.ok(nearby[0].distanceKm < nearby[1].distanceKm);
  });

  it("filters recent non-cancelled incidents within 2 km and 24 hours", () => {
    const nowMs = 1_700_000_000_000;
    const alerts = [
      { alertId: "a-recent", latitude: 12.972, longitude: 77.595, status: "DISPATCHED", createdAtEpochMs: nowMs - 60_000 },
      { alertId: "a-stale", latitude: 12.972, longitude: 77.595, status: "RESOLVED", createdAtEpochMs: nowMs - 25 * 3600 * 1000 },
      { alertId: "a-cancelled", latitude: 12.972, longitude: 77.595, status: "CANCELLED", createdAtEpochMs: nowMs - 10_000 },
      { alertId: "a-outside", latitude: 13.02, longitude: 77.595, status: "DISPATCHED", createdAtEpochMs: nowMs - 10_000 },
    ];

    const recent = filterRecentIncidents(12.9716, 77.5946, alerts, 2, 24 * 3600 * 1000, nowMs);
    assert.deepEqual(
      recent.map((a) => a.alertId),
      ["a-recent"]
    );
  });

  it("computes hotspot risk levels and clamped scores across all tiers", () => {
    assert.deepEqual(computeHotspotRisk(1), { riskLevel: "LOW", riskScore: 0.1 });
    assert.deepEqual(computeHotspotRisk(2), { riskLevel: "LOW", riskScore: 0.2 });
    assert.deepEqual(computeHotspotRisk(3), { riskLevel: "MODERATE", riskScore: 0.3 });
    assert.deepEqual(computeHotspotRisk(5), { riskLevel: "MODERATE", riskScore: 0.5 });
    assert.deepEqual(computeHotspotRisk(6), { riskLevel: "HIGH", riskScore: 0.6 });
    assert.deepEqual(computeHotspotRisk(9), { riskLevel: "HIGH", riskScore: 0.9 });
    assert.deepEqual(computeHotspotRisk(10), { riskLevel: "CRITICAL", riskScore: 1.0 });
    assert.deepEqual(computeHotspotRisk(24), { riskLevel: "CRITICAL", riskScore: 1.0 });
  });
});

describe("dispatchService.js", () => {
  it("dispatches nearest verified hospital, broadcasts obfuscated proximity FCM, writes logs, and upserts hotspot", async () => {
    const alertLat = 12.9716;
    const alertLon = 77.5946;
    const hospLat = 12.985;
    const hospLon = 77.61;
    const user1Lat = 12.98;
    const user1Lon = 77.6;
    const farUserLat = 13.4;
    const farUserLon = 77.6;

    const db = createMockFirestore({
      emergency_providers: {
        "hosp-1": {
          providerId: "hosp-1",
          ownerUid: "owner-hosp-1",
          name: "St. Martha Trauma Center",
          providerType: "HOSPITAL",
          verificationStatus: "VERIFIED",
          isAvailable24x7: true,
          latitude: hospLat,
          longitude: hospLon,
          geohash: encodeGeohash(hospLat, hospLon, 9),
          fcmToken: "token-hosp-1",
        },
        "hosp-pending": {
          providerId: "hosp-pending",
          ownerUid: "owner-pending",
          name: "Unverified Clinic",
          providerType: "HOSPITAL",
          verificationStatus: "PENDING",
          isAvailable24x7: true,
          latitude: 12.972,
          longitude: 77.595,
          geohash: encodeGeohash(12.972, 77.595, 9),
          fcmToken: "token-pending",
        },
      },
      user_locations: {
        "driver-1": {
          uid: "driver-1",
          acceptsProximityAlerts: true,
          latitude: alertLat,
          longitude: alertLon,
          geohash: encodeGeohash(alertLat, alertLon, 9),
          fcmToken: "token-driver-1",
        },
        "nearby-user-1": {
          uid: "nearby-user-1",
          acceptsProximityAlerts: true,
          latitude: user1Lat,
          longitude: user1Lon,
          geohash: encodeGeohash(user1Lat, user1Lon, 9),
          fcmToken: "token-user-1",
        },
        "far-user": {
          uid: "far-user",
          acceptsProximityAlerts: true,
          latitude: farUserLat,
          longitude: farUserLon,
          geohash: encodeGeohash(farUserLat, farUserLon, 9),
          fcmToken: "token-far",
        },
      },
      emergency_alerts: {
        "alert-101": {
          alertId: "alert-101",
          driverUid: "driver-1",
          driverName: "Aarav Rao",
          driverPhone: "+919876543210",
          emergencyContactPhone: "+919811111111",
          bloodGroup: "O+",
          vehicleId: "veh-1",
          vehicleModel: "Hyundai Creta",
          vehiclePlate: "KA01AB1234",
          vehicleType: "SUV",
          vehicleColor: "White",
          triggerSource: "AUTO_TIMER_EXPIRED",
          latitude: alertLat,
          longitude: alertLon,
          status: "CREATED",
          createdAtEpochMs: 1_700_000_000_000,
        },
      },
    });

    const sentSingles = [];
    const sentMulticasts = [];
    const messaging = {
      async send(msg) {
        sentSingles.push(msg);
        return "msg-single-1";
      },
      async sendEachForMulticast(msg) {
        sentMulticasts.push(msg);
        return { successCount: msg.tokens.length, failureCount: 0 };
      },
    };

    const result = await processEmergencyAlertDispatch({
      alertId: "alert-101",
      alertData: db._getRaw("emergency_alerts", "alert-101"),
      db,
      messaging,
      nowMs: 1_700_000_005_000,
    });

    assert.equal(result.status, "DISPATCHED");
    assert.equal(result.assignedHospitalId, "hosp-1");
    assert.equal(result.assignedHospitalName, "St. Martha Trauma Center");
    assert.ok(result.assignedHospitalDistanceKm > 0 && result.assignedHospitalDistanceKm < 5);
    assert.equal(result.notifiedUserCount, 1);
    assert.equal(result.approxLatitude, 12.972);
    assert.equal(result.approxLongitude, 77.595);
    assert.equal(result.hotspotId, encodeGeohash(alertLat, alertLon, 6));
    assert.equal(result.hotspotIncidentCount, 1);
    assert.equal(result.hotspotRiskLevel, "LOW");
    assert.equal(result.hotspotRiskScore, 0.1);

    // Verify hospital FCM payload contains exact coords & dispatch type
    assert.equal(sentSingles.length, 1);
    assert.equal(sentSingles[0].token, "token-hosp-1");
    assert.equal(sentSingles[0].data.type, "HOSPITAL_EMERGENCY_DISPATCH");
    assert.equal(sentSingles[0].data.latitude, String(alertLat));
    assert.equal(sentSingles[0].data.longitude, String(alertLon));

    // Verify proximity FCM payload uses obfuscated coords ONLY (no exact coords or driver PII)
    assert.equal(sentMulticasts.length, 1);
    assert.deepEqual(sentMulticasts[0].tokens, ["token-user-1"]);
    assert.equal(sentMulticasts[0].data.type, "PROXIMITY_EMERGENCY_ALERT");
    assert.equal(sentMulticasts[0].data.approxLatitude, "12.972");
    assert.equal(sentMulticasts[0].data.approxLongitude, "77.595");
    assert.equal(sentMulticasts[0].data.latitude, undefined);
    assert.equal(sentMulticasts[0].data.driverPhone, undefined);

    // Verify updated alert document & dispatch logs
    const storedAlert = db._getRaw("emergency_alerts", "alert-101");
    assert.equal(storedAlert.status, "DISPATCHED");
    assert.equal(storedAlert.assignedHospitalId, "hosp-1");

    const logs = db._getCollectionRaw("emergency_alerts/alert-101/dispatch_logs");
    assert.equal(logs.length, 2);
    assert.deepEqual(
      logs.map((l) => l.eventType).sort(),
      ["HOSPITAL_DISPATCHED", "PROXIMITY_BROADCAST"]
    );
  });

  it("logs NO_HOSPITAL_FOUND and escalates hotspot risk across repeated incidents", async () => {
    const hotspotHash = encodeGeohash(12.9716, 77.5946, 6);
    const db = createMockFirestore({
      accident_hotspots: {
        [hotspotHash]: {
          hotspotId: hotspotHash,
          geohash: hotspotHash,
          incidentCount: 2,
          riskLevel: "LOW",
          riskScore: 0.2,
        },
      },
      emergency_alerts: {
        "alert-202": {
          alertId: "alert-202",
          driverUid: "driver-2",
          triggerSource: "MANUAL_SOS",
          latitude: 12.9716,
          longitude: 77.5946,
          status: "CREATED",
        },
      },
    });

    const result = await processEmergencyAlertDispatch({
      alertId: "alert-202",
      alertData: db._getRaw("emergency_alerts", "alert-202"),
      db,
      messaging: null,
      nowMs: 1_700_000_010_000,
    });

    assert.equal(result.assignedHospitalId, null);
    assert.equal(result.notifiedUserCount, 0);
    assert.equal(result.hotspotIncidentCount, 3);
    assert.equal(result.hotspotRiskLevel, "MODERATE");
    assert.equal(result.hotspotRiskScore, 0.3);

    const logs = db._getCollectionRaw("emergency_alerts/alert-202/dispatch_logs");
    assert.deepEqual(
      logs.map((l) => l.eventType).sort(),
      ["NO_HOSPITAL_FOUND", "PROXIMITY_BROADCAST"]
    );
  });

  it("enforces atomic transaction lock so duplicate or concurrent dispatches do not double-notify or double-increment hotspots", async () => {
    const alertLat = 12.9716;
    const alertLon = 77.5946;
    const hotspotHash = encodeGeohash(alertLat, alertLon, 6);

    const db = createMockFirestore({
      emergency_providers: {
        "hosp-1": {
          providerId: "hosp-1",
          ownerUid: "owner-1",
          name: "City Hospital",
          providerType: "HOSPITAL",
          verificationStatus: "VERIFIED",
          isAvailable24x7: true,
          latitude: 12.98,
          longitude: 77.6,
          geohash: encodeGeohash(12.98, 77.6, 9),
          fcmToken: "hosp-token",
        },
      },
      user_locations: {
        "u-1": {
          uid: "u-1",
          acceptsProximityAlerts: true,
          latitude: 12.975,
          longitude: 77.598,
          geohash: encodeGeohash(12.975, 77.598, 9),
          fcmToken: "user-token-1",
        },
      },
      emergency_alerts: {
        "alert-race": {
          alertId: "alert-race",
          driverUid: "driver-1",
          triggerSource: "AUTO_TIMER_EXPIRED",
          latitude: alertLat,
          longitude: alertLon,
          status: "CREATED",
          createdAtEpochMs: 1_700_000_000_000,
        },
        "alert-already-dispatching": {
          alertId: "alert-already-dispatching",
          driverUid: "driver-2",
          triggerSource: "MANUAL_SOS",
          latitude: alertLat,
          longitude: alertLon,
          status: "DISPATCHING",
          createdAtEpochMs: 1_700_000_000_000,
        },
      },
    });

    let hospitalFcmCalls = 0;
    let proximityFcmCalls = 0;
    const messaging = {
      async send() {
        hospitalFcmCalls += 1;
        return "msg-h";
      },
      async sendEachForMulticast(msg) {
        proximityFcmCalls += 1;
        return { successCount: msg.tokens.length, failureCount: 0 };
      },
    };

    // Concurrent race on the same CREATED alert
    const [res1, res2] = await Promise.all([
      processEmergencyAlertDispatch({
        alertId: "alert-race",
        alertData: db._getRaw("emergency_alerts", "alert-race"),
        db,
        messaging,
        nowMs: 1_700_000_020_000,
      }),
      processEmergencyAlertDispatch({
        alertId: "alert-race",
        alertData: db._getRaw("emergency_alerts", "alert-race"),
        db,
        messaging,
        nowMs: 1_700_000_020_001,
      }),
    ]);

    // Subsequent retry after DISPATCHED
    const res3 = await processEmergencyAlertDispatch({
      alertId: "alert-race",
      alertData: db._getRaw("emergency_alerts", "alert-race"),
      db,
      messaging,
      nowMs: 1_700_000_025_000,
    });

    // Alert already in DISPATCHING state
    const res4 = await processEmergencyAlertDispatch({
      alertId: "alert-already-dispatching",
      alertData: db._getRaw("emergency_alerts", "alert-already-dispatching"),
      db,
      messaging,
      nowMs: 1_700_000_030_000,
    });

    // Verify alert-race triggered exactly 1 hospital FCM, 1 proximity FCM, 1 hotspot count, 2 logs
    assert.equal(hospitalFcmCalls, 1);
    assert.equal(proximityFcmCalls, 1);
    assert.equal(db._getRaw("accident_hotspots", hotspotHash).incidentCount, 1);
    assert.equal(db._getCollectionRaw("emergency_alerts/alert-race/dispatch_logs").length, 2);

    // Callable creating a missing alert atomically (out of hosp-1 100 km range) + trigger firing afterward
    const resCreate = await processEmergencyAlertDispatch({
      alertId: "alert-callable-created",
      alertData: {
        driverUid: "driver-3",
        triggerSource: "MANUAL_SOS",
        latitude: 28.6139,
        longitude: 77.209,
      },
      db,
      messaging,
      nowMs: 1_700_000_040_000,
      allowCreateIfMissing: true,
    });
    const resTriggerAfterCreate = await processEmergencyAlertDispatch({
      alertId: "alert-callable-created",
      alertData: db._getRaw("emergency_alerts", "alert-callable-created"),
      db,
      messaging,
      nowMs: 1_700_000_040_500,
      allowCreateIfMissing: false,
    });

    assert.equal(res1.status, "DISPATCHED");
    assert.equal(res1.skipped, undefined);
    assert.deepEqual(res2, {
      alertId: "alert-race",
      skipped: true,
      reason: "ALREADY_DISPATCHED",
      status: "DISPATCHING",
    });
    assert.deepEqual(res3, {
      alertId: "alert-race",
      skipped: true,
      reason: "ALREADY_DISPATCHED",
      status: "DISPATCHED",
    });
    assert.deepEqual(res4, {
      alertId: "alert-already-dispatching",
      skipped: true,
      reason: "ALREADY_DISPATCHED",
      status: "DISPATCHING",
    });
    assert.equal(resCreate.status, "DISPATCHED");
    assert.deepEqual(resTriggerAfterCreate, {
      alertId: "alert-callable-created",
      skipped: true,
      reason: "ALREADY_DISPATCHED",
      status: "DISPATCHED",
    });

    assert.equal(hospitalFcmCalls, 1);
    assert.equal(proximityFcmCalls, 1);
  });
});
