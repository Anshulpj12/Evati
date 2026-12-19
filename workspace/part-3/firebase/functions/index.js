"use strict";

const { initializeApp, getApps } = require("firebase-admin/app");
const { getFirestore } = require("firebase-admin/firestore");
const { getMessaging } = require("firebase-admin/messaging");
const { onDocumentCreated } = require("firebase-functions/v2/firestore");
const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { processEmergencyAlertDispatch } = require("./dispatchService");

if (getApps().length === 0) {
  initializeApp();
}

const VALID_VERIFICATION_STATUSES = new Set([
  "PENDING",
  "VERIFIED",
  "REJECTED",
  "SUSPENDED",
]);

const VALID_ALERT_STATUSES = new Set([
  "CREATED",
  "DISPATCHED",
  "ACKNOWLEDGED",
  "EN_ROUTE",
  "RESOLVED",
  "CANCELLED",
]);

/**
 * Firestore trigger: dispatches nearest verified hospital and nearby user proximity
 * alerts automatically when a new emergency alert document is created.
 */
exports.onEmergencyAlertCreated = onDocumentCreated(
  "emergency_alerts/{alertId}",
  async (event) => {
    const snapshot = event.data;
    if (!snapshot) return null;

    const alertId = event.params.alertId;
    const alertData = snapshot.data();
    if (!alertData) return null;

    if (alertData.status !== "CREATED") {
      return {
        alertId,
        skipped: true,
        reason: "ALREADY_DISPATCHED",
        status: alertData.status || null,
      };
    }

    const db = getFirestore();
    const messaging = getMessaging();

    return processEmergencyAlertDispatch({
      alertId,
      alertData,
      db,
      messaging,
      nowMs: Date.now(),
      allowCreateIfMissing: false,
    });
  }
);

/**
 * Callable Cloud Function: creates (if absent) and dispatches an emergency alert
 * atomically via transaction lock so concurrent triggers cannot double-dispatch.
 * Allowed for the alert's owning driver or an admin.
 */
exports.dispatchEmergencyAlert = onCall(async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }

  const alertId = request.data?.alertId;
  if (typeof alertId !== "string" || alertId.trim().length === 0) {
    throw new HttpsError("invalid-argument", "alertId is required.");
  }

  const db = getFirestore();
  const alertRef = db.collection("emergency_alerts").doc(alertId);
  const alertSnap = await alertRef.get();
  const isAdmin = request.auth.token?.admin === true;

  let alertData;
  if (alertSnap.exists) {
    alertData = alertSnap.data();
    if (!isAdmin && alertData.driverUid !== request.auth.uid) {
      throw new HttpsError(
        "permission-denied",
        "Only the owning driver or an admin may dispatch this alert."
      );
    }
  } else {
    const rawPayload =
      request.data?.alertData && typeof request.data.alertData === "object"
        ? request.data.alertData
        : request.data;
    if (
      !Number.isFinite(rawPayload?.latitude) ||
      !Number.isFinite(rawPayload?.longitude)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Valid latitude and longitude are required when creating an alert."
      );
    }
    const payloadDriverUid = rawPayload.driverUid || request.auth.uid;
    if (!isAdmin && payloadDriverUid !== request.auth.uid) {
      throw new HttpsError(
        "permission-denied",
        "driverUid must match the authenticated user."
      );
    }
    alertData = {
      ...rawPayload,
      alertId,
      driverUid: payloadDriverUid,
    };
  }

  const messaging = getMessaging();
  return processEmergencyAlertDispatch({
    alertId,
    alertData,
    db,
    messaging,
    nowMs: Date.now(),
    allowCreateIfMissing: true,
  });
});

/**
 * Callable Cloud Function: updates an emergency provider's verificationStatus.
 * Restricted strictly to callers with custom claim `admin === true`.
 */
exports.verifyProvider = onCall(async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }
  if (request.auth.token?.admin !== true) {
    throw new HttpsError(
      "permission-denied",
      "Admin privileges are required to verify providers."
    );
  }

  const providerId = request.data?.providerId;
  const verificationStatus = request.data?.verificationStatus;

  if (typeof providerId !== "string" || providerId.trim().length === 0) {
    throw new HttpsError("invalid-argument", "providerId is required.");
  }
  if (!VALID_VERIFICATION_STATUSES.has(verificationStatus)) {
    throw new HttpsError(
      "invalid-argument",
      "verificationStatus must be one of PENDING, VERIFIED, REJECTED, SUSPENDED."
    );
  }

  const db = getFirestore();
  const providerRef = db.collection("emergency_providers").doc(providerId);
  const providerSnap = await providerRef.get();
  if (!providerSnap.exists) {
    throw new HttpsError("not-found", `Provider '${providerId}' not found.`);
  }

  const nowMs = Date.now();
  await providerRef.update({
    verificationStatus,
    updatedAtEpochMs: nowMs,
  });

  return {
    providerId,
    verificationStatus,
    updatedAtEpochMs: nowMs,
  };
});

/**
 * Callable Cloud Function: transitions emergency alert status and records an audit log.
 * Allowed for the assigned hospital's ownerUid, the alert's driverUid, or an admin.
 */
exports.updateAlertStatus = onCall(async (request) => {
  if (!request.auth) {
    throw new HttpsError("unauthenticated", "Authentication is required.");
  }

  const alertId = request.data?.alertId;
  const status = request.data?.status;
  const details = typeof request.data?.details === "string" ? request.data.details : "";

  if (typeof alertId !== "string" || alertId.trim().length === 0) {
    throw new HttpsError("invalid-argument", "alertId is required.");
  }
  if (!VALID_ALERT_STATUSES.has(status)) {
    throw new HttpsError(
      "invalid-argument",
      "status must be one of CREATED, DISPATCHED, ACKNOWLEDGED, EN_ROUTE, RESOLVED, CANCELLED."
    );
  }

  const db = getFirestore();
  const alertRef = db.collection("emergency_alerts").doc(alertId);
  const alertSnap = await alertRef.get();
  if (!alertSnap.exists) {
    throw new HttpsError("not-found", `Emergency alert '${alertId}' not found.`);
  }

  const alertData = alertSnap.data();
  const callerUid = request.auth.uid;
  const isAdmin = request.auth.token?.admin === true;
  const isDriver = alertData.driverUid === callerUid;

  let isAssignedHospitalOwner = false;
  let assignedProviderName = alertData.assignedHospitalName || null;
  if (!isAdmin && !isDriver && alertData.assignedHospitalId) {
    const providerSnap = await db
      .collection("emergency_providers")
      .doc(alertData.assignedHospitalId)
      .get();
    if (providerSnap.exists) {
      const providerData = providerSnap.data();
      isAssignedHospitalOwner = providerData?.ownerUid === callerUid;
      if (!assignedProviderName && providerData?.name) {
        assignedProviderName = providerData.name;
      }
    }
  }

  if (!isAdmin && !isDriver && !isAssignedHospitalOwner) {
    throw new HttpsError(
      "permission-denied",
      "Only the assigned hospital owner, owning driver, or admin may update alert status."
    );
  }

  const nowMs = Date.now();
  const logId = `${alertId}_status_${nowMs}`;

  await Promise.all([
    alertRef.update({
      status,
      updatedAtEpochMs: nowMs,
    }),
    alertRef.collection("dispatch_logs").doc(logId).set({
      logId,
      alertId,
      eventType: "STATUS_UPDATED",
      targetProviderId: alertData.assignedHospitalId || null,
      targetProviderName: assignedProviderName,
      distanceKm: alertData.assignedHospitalDistanceKm ?? null,
      notifiedUserCount: 0,
      actorUid: callerUid,
      details: details || `Alert status updated from ${alertData.status} to ${status}`,
      createdAtEpochMs: nowMs,
    }),
  ]);

  return {
    alertId,
    status,
    updatedAtEpochMs: nowMs,
  };
});
