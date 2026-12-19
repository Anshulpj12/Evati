"use strict";

const BASE32 = "0123456789bcdefghjkmnpqrstuvwxyz";
const BASE32_INDEX = Object.freeze(
  Object.fromEntries([...BASE32].map((ch, idx) => [ch, idx]))
);
const EARTH_RADIUS_KM = 6371.0;

/**
 * Validates that a value is a finite number.
 * @param {number} value
 * @param {string} name
 */
function assertFiniteNumber(value, name) {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    throw new TypeError(`${name} must be a finite number`);
  }
}

/**
 * Clamps latitude to [-90, 90] and normalizes longitude into [-180, 180].
 * @param {number} lat
 * @param {number} lon
 * @returns {{ lat: number, lon: number }}
 */
function normalizeCoordinates(lat, lon) {
  assertFiniteNumber(lat, "lat");
  assertFiniteNumber(lon, "lon");
  const clampedLat = Math.max(-90, Math.min(90, lat));
  let normLon = ((lon + 180) % 360 + 360) % 360 - 180;
  if (lon === 180 || (normLon === -180 && lon > 0)) {
    normLon = 180;
  }
  return { lat: clampedLat, lon: normLon };
}

/**
 * Encodes WGS84 coordinates into a base32 geohash string.
 * @param {number} lat Latitude in degrees [-90, 90].
 * @param {number} lon Longitude in degrees [-180, 180].
 * @param {number} [precision=9] Geohash length (1..12).
 * @returns {string}
 */
function encodeGeohash(lat, lon, precision = 9) {
  if (!Number.isInteger(precision) || precision < 1 || precision > 12) {
    throw new RangeError("precision must be an integer between 1 and 12");
  }
  const coords = normalizeCoordinates(lat, lon);
  let minLat = -90.0;
  let maxLat = 90.0;
  let minLon = -180.0;
  let maxLon = 180.0;

  let hash = "";
  let isEvenBit = true;
  let bit = 0;
  let charIdx = 0;

  while (hash.length < precision) {
    if (isEvenBit) {
      const midLon = (minLon + maxLon) / 2;
      if (coords.lon >= midLon) {
        charIdx = (charIdx << 1) | 1;
        minLon = midLon;
      } else {
        charIdx <<= 1;
        maxLon = midLon;
      }
    } else {
      const midLat = (minLat + maxLat) / 2;
      if (coords.lat >= midLat) {
        charIdx = (charIdx << 1) | 1;
        minLat = midLat;
      } else {
        charIdx <<= 1;
        maxLat = midLat;
      }
    }

    isEvenBit = !isEvenBit;
    bit += 1;

    if (bit === 5) {
      hash += BASE32[charIdx];
      bit = 0;
      charIdx = 0;
    }
  }

  return hash;
}

/**
 * Decodes a geohash string into its bounding box and center coordinates.
 * @param {string} geohash
 * @returns {{ minLat: number, maxLat: number, minLon: number, maxLon: number, lat: number, lon: number }}
 */
function decodeGeohashBounds(geohash) {
  if (typeof geohash !== "string" || geohash.length === 0) {
    throw new TypeError("geohash must be a non-empty string");
  }

  let minLat = -90.0;
  let maxLat = 90.0;
  let minLon = -180.0;
  let maxLon = 180.0;
  let isEvenBit = true;

  for (let i = 0; i < geohash.length; i += 1) {
    const ch = geohash[i].toLowerCase();
    const charVal = BASE32_INDEX[ch];
    if (charVal === undefined) {
      throw new RangeError(`Invalid geohash character: '${geohash[i]}'`);
    }

    for (let mask = 16; mask >= 1; mask >>= 1) {
      if (isEvenBit) {
        const midLon = (minLon + maxLon) / 2;
        if ((charVal & mask) !== 0) {
          minLon = midLon;
        } else {
          maxLon = midLon;
        }
      } else {
        const midLat = (minLat + maxLat) / 2;
        if ((charVal & mask) !== 0) {
          minLat = midLat;
        } else {
          maxLat = midLat;
        }
      }
      isEvenBit = !isEvenBit;
    }
  }

  return {
    minLat,
    maxLat,
    minLon,
    maxLon,
    lat: (minLat + maxLat) / 2,
    lon: (minLon + maxLon) / 2,
  };
}

/**
 * Computes the great-circle distance between two coordinates in kilometers.
 * @param {number} lat1
 * @param {number} lon1
 * @param {number} lat2
 * @param {number} lon2
 * @returns {number}
 */
function haversineDistanceKm(lat1, lon1, lat2, lon2) {
  assertFiniteNumber(lat1, "lat1");
  assertFiniteNumber(lon1, "lon1");
  assertFiniteNumber(lat2, "lat2");
  assertFiniteNumber(lon2, "lon2");

  const toRad = (deg) => (deg * Math.PI) / 180;
  const dLat = toRad(lat2 - lat1);
  const dLon = toRad(lon2 - lon1);
  const rLat1 = toRad(lat1);
  const rLat2 = toRad(lat2);

  const sinDLat = Math.sin(dLat / 2);
  const sinDLon = Math.sin(dLon / 2);
  const rawA =
    sinDLat * sinDLat +
    Math.cos(rLat1) * Math.cos(rLat2) * sinDLon * sinDLon;
  const a = Math.max(0, Math.min(1, rawA));
  const c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));

  return EARTH_RADIUS_KM * c;
}

/**
 * Selects geohash cell precision for a given search radius in km.
 * @param {number} radiusKm
 * @returns {number}
 */
function selectQueryPrecision(radiusKm) {
  if (radiusKm <= 2.0) return 5;
  if (radiusKm <= 25.0) return 4;
  if (radiusKm <= 150.0) return 3;
  return 2;
}

/**
 * Returns the immediate next string in base32 lexicographical order, or null on overflow.
 * @param {string} hash
 * @returns {string | null}
 */
function incrementBase32(hash) {
  const chars = hash.split("");
  for (let i = chars.length - 1; i >= 0; i -= 1) {
    const idx = BASE32_INDEX[chars[i]];
    if (idx === undefined) return null;
    if (idx < BASE32.length - 1) {
      chars[i] = BASE32[idx + 1];
      return chars.join("");
    }
    chars[i] = BASE32[0];
  }
  return null;
}

/**
 * Computes Firestore-ready geohash [startHash, endHash] query bounds covering a circle
 * via bounding-box geohash grid enumeration with polar clamping and antimeridian splitting.
 * @param {number} lat
 * @param {number} lon
 * @param {number} radiusKm
 * @returns {Array<[string, string]>}
 */
function geohashQueryBounds(lat, lon, radiusKm) {
  assertFiniteNumber(radiusKm, "radiusKm");
  if (radiusKm < 0) {
    throw new RangeError("radiusKm must be non-negative");
  }

  const center = normalizeCoordinates(lat, lon);
  const precision = selectQueryPrecision(radiusKm);

  const latDelta = radiusKm / 111.32;
  const cosLat = Math.max(Math.cos((center.lat * Math.PI) / 180), 0.01);
  const lonDelta = radiusKm / (111.32 * cosLat);

  const minLat = Math.max(-90, center.lat - latDelta);
  const maxLat = Math.min(90, center.lat + latDelta);

  /** @type {Array<[number, number]>} */
  const lonBoxes = [];
  if (lonDelta >= 180) {
    lonBoxes.push([-180, 180]);
  } else {
    const rawMinLon = center.lon - lonDelta;
    const rawMaxLon = center.lon + lonDelta;
    if (rawMinLon < -180) {
      lonBoxes.push([-180, rawMaxLon], [rawMinLon + 360, 180]);
    } else if (rawMaxLon > 180) {
      lonBoxes.push([rawMinLon, 180], [-180, rawMaxLon - 360]);
    } else {
      lonBoxes.push([rawMinLon, rawMaxLon]);
    }
  }

  const totalBits = precision * 5;
  const lonBits = Math.ceil(totalBits / 2);
  const latBits = Math.floor(totalBits / 2);
  const lonCellCount = 2 ** lonBits;
  const latCellCount = 2 ** latBits;
  const lonStep = 360 / lonCellCount;
  const latStep = 180 / latCellCount;

  const startLatIdx = Math.max(0, Math.floor((minLat + 90) / latStep));
  const endLatIdx = Math.min(latCellCount - 1, Math.floor((maxLat + 90) / latStep));

  const cells = new Set();
  for (const [boxMinLon, boxMaxLon] of lonBoxes) {
    const startLonIdx = Math.max(0, Math.floor((boxMinLon + 180) / lonStep));
    const endLonIdx = Math.min(lonCellCount - 1, Math.floor((boxMaxLon + 180) / lonStep));

    for (let iLat = startLatIdx; iLat <= endLatIdx; iLat += 1) {
      const cellLat = -90 + (iLat + 0.5) * latStep;
      for (let iLon = startLonIdx; iLon <= endLonIdx; iLon += 1) {
        const cellLon = -180 + (iLon + 0.5) * lonStep;
        cells.add(encodeGeohash(cellLat, cellLon, precision));
      }
    }
  }

  const sortedCells = Array.from(cells).sort();
  if (sortedCells.length === 0) {
    return [];
  }

  /** @type {Array<[string, string]>} */
  const ranges = [];
  let rangeStart = sortedCells[0];
  let rangeEnd = sortedCells[0];

  for (let i = 1; i < sortedCells.length; i += 1) {
    const current = sortedCells[i];
    if (incrementBase32(rangeEnd) === current) {
      rangeEnd = current;
    } else {
      ranges.push([rangeStart, `${rangeEnd}\uf8ff`]);
      rangeStart = current;
      rangeEnd = current;
    }
  }
  ranges.push([rangeStart, `${rangeEnd}\uf8ff`]);

  return ranges;
}

/**
 * Obfuscates coordinates to 3 decimal places (~111 m) for privacy-safe proximity alerts.
 * @param {number} lat
 * @param {number} lon
 * @returns {{ approxLatitude: number, approxLongitude: number }}
 */
function obfuscateCoordinates(lat, lon) {
  const coords = normalizeCoordinates(lat, lon);
  const approxLatitude = Math.round(coords.lat * 1000) / 1000 + 0;
  const approxLongitude = Math.round(coords.lon * 1000) / 1000 + 0;
  return { approxLatitude, approxLongitude };
}

/**
 * Finds the nearest verified 24x7 provider within maxRadiusKm, preferring HOSPITAL first
 * and falling back to any verified provider type if no hospital is within range.
 * @param {number} alertLat
 * @param {number} alertLon
 * @param {Array<object>} providers
 * @param {number} [maxRadiusKm=100]
 * @returns {{ provider: object, distanceKm: number } | null}
 */
function findNearestVerifiedHospital(alertLat, alertLon, providers, maxRadiusKm = 100) {
  assertFiniteNumber(alertLat, "alertLat");
  assertFiniteNumber(alertLon, "alertLon");
  assertFiniteNumber(maxRadiusKm, "maxRadiusKm");

  if (!Array.isArray(providers) || providers.length === 0) {
    return null;
  }

  let bestHospital = null;
  let bestFallback = null;

  for (const provider of providers) {
    if (!provider || provider.verificationStatus !== "VERIFIED") continue;
    if (provider.isAvailable24x7 === false) continue;
    if (!Number.isFinite(provider.latitude) || !Number.isFinite(provider.longitude)) continue;

    const distanceKm = haversineDistanceKm(
      alertLat,
      alertLon,
      provider.latitude,
      provider.longitude
    );
    if (distanceKm > maxRadiusKm) continue;

    if (provider.providerType === "HOSPITAL") {
      if (!bestHospital || distanceKm < bestHospital.distanceKm) {
        bestHospital = { provider, distanceKm };
      }
    } else if (!bestFallback || distanceKm < bestFallback.distanceKm) {
      bestFallback = { provider, distanceKm };
    }
  }

  return bestHospital || bestFallback;
}

/**
 * Filters nearby users who opted into proximity alerts within radiusKm, excluding driverUid,
 * and returns them sorted ascending by distance.
 * @param {number} alertLat
 * @param {number} alertLon
 * @param {string} driverUid
 * @param {Array<object>} users
 * @param {number} [radiusKm=10]
 * @returns {Array<object>}
 */
function findNearbyUsers(alertLat, alertLon, driverUid, users, radiusKm = 10) {
  assertFiniteNumber(alertLat, "alertLat");
  assertFiniteNumber(alertLon, "alertLon");
  assertFiniteNumber(radiusKm, "radiusKm");

  if (!Array.isArray(users) || users.length === 0) {
    return [];
  }

  const nearby = [];
  for (const user of users) {
    if (!user) continue;
    if (driverUid && user.uid === driverUid) continue;
    if (user.acceptsProximityAlerts !== true) continue;
    if (!Number.isFinite(user.latitude) || !Number.isFinite(user.longitude)) continue;

    const distanceKm = haversineDistanceKm(alertLat, alertLon, user.latitude, user.longitude);
    if (distanceKm <= radiusKm) {
      nearby.push({ ...user, distanceKm });
    }
  }

  nearby.sort((a, b) => a.distanceKm - b.distanceKm);
  return nearby;
}

/**
 * Filters alerts within radiusKm of center and within maxAgeMs of nowMs.
 * @param {number} centerLat
 * @param {number} centerLon
 * @param {Array<object>} alerts
 * @param {number} [radiusKm=2]
 * @param {number} [maxAgeMs=86400000]
 * @param {number} [nowMs=Date.now()]
 * @returns {Array<object>}
 */
function filterRecentIncidents(
  centerLat,
  centerLon,
  alerts,
  radiusKm = 2,
  maxAgeMs = 24 * 3600 * 1000,
  nowMs = Date.now()
) {
  assertFiniteNumber(centerLat, "centerLat");
  assertFiniteNumber(centerLon, "centerLon");
  assertFiniteNumber(radiusKm, "radiusKm");
  assertFiniteNumber(maxAgeMs, "maxAgeMs");
  assertFiniteNumber(nowMs, "nowMs");

  if (!Array.isArray(alerts) || alerts.length === 0) {
    return [];
  }

  const recent = [];
  for (const alert of alerts) {
    if (!alert) continue;
    if (alert.status === "CANCELLED") continue;
    if (!Number.isFinite(alert.latitude) || !Number.isFinite(alert.longitude)) continue;
    if (!Number.isFinite(alert.createdAtEpochMs)) continue;

    const ageMs = nowMs - alert.createdAtEpochMs;
    if (ageMs < 0 || ageMs > maxAgeMs) continue;

    const distanceKm = haversineDistanceKm(
      centerLat,
      centerLon,
      alert.latitude,
      alert.longitude
    );
    if (distanceKm <= radiusKm) {
      recent.push({ ...alert, distanceKm });
    }
  }

  recent.sort((a, b) => b.createdAtEpochMs - a.createdAtEpochMs);
  return recent;
}

/**
 * Computes categorical risk level and normalized risk score [0, 1] for a hotspot cell.
 * @param {number} incidentCount
 * @returns {{ riskLevel: "LOW" | "MODERATE" | "HIGH" | "CRITICAL", riskScore: number }}
 */
function computeHotspotRisk(incidentCount) {
  const count = Math.max(0, Math.floor(Number(incidentCount) || 0));
  let riskLevel = "LOW";
  if (count >= 10) {
    riskLevel = "CRITICAL";
  } else if (count >= 6) {
    riskLevel = "HIGH";
  } else if (count >= 3) {
    riskLevel = "MODERATE";
  }

  const riskScore = Math.min(1.0, count / 10);
  return { riskLevel, riskScore };
}

module.exports = {
  BASE32,
  EARTH_RADIUS_KM,
  encodeGeohash,
  decodeGeohashBounds,
  haversineDistanceKm,
  geohashQueryBounds,
  obfuscateCoordinates,
  findNearestVerifiedHospital,
  findNearbyUsers,
  filterRecentIncidents,
  computeHotspotRisk,
};
