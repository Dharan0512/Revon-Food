import {createHash, createHmac, randomInt, timingSafeEqual} from "node:crypto";
import {defineSecret} from "firebase-functions/params";
import {onCall, HttpsError} from "firebase-functions/v2/https";
import {onDocumentCreated, onDocumentUpdated} from "firebase-functions/v2/firestore";
import {onSchedule} from "firebase-functions/v2/scheduler";
import {onTaskDispatched} from "firebase-functions/v2/tasks";
import {setGlobalOptions} from "firebase-functions/v2";
import * as admin from "firebase-admin";
admin.initializeApp();
setGlobalOptions({
  maxInstances: 2,
  region: "asia-south1",
});
const db = admin.firestore();
const otpSigningKey = defineSecret("REVON_OTP_SIGNING_KEY");
const routesApiKey = defineSecret("REVON_ROUTES_API_KEY");
type OrderItem = {
  itemId: string;
  name: string;
  quantity: number;
  unitPrice: number;
  lineTotal: number;
};
export const placeOrder = onCall(
  {
    enforceAppCheck: false,
    maxInstances: 2,
    secrets: [routesApiKey],
  },
  async (request) => {
    const customerId = request.auth?.uid;
    if (!customerId) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in before placing an order."
      );
    }
    const data = request.data;
    if (!data || typeof data !== "object") {
      throw new HttpsError(
        "invalid-argument",
        "Invalid order request."
      );
    }
    const restaurantId = data.restaurantId;
    const deliveryAddress = data.deliveryAddress;
    const submissionId = data.submissionId;
    const requestedItems = data.items;
    const deliveryLocation = data.deliveryLocation;
    if (!deliveryLocation || typeof deliveryLocation !== "object" ||
        Array.isArray(deliveryLocation)) {
      throw new HttpsError("invalid-argument", "Choose a delivery map location.");
    }
    const latitude = deliveryLocation.latitude;
    const longitude = deliveryLocation.longitude;
    const nickname = deliveryLocation.nickname;
    const area = deliveryLocation.area;
    if (typeof latitude !== "number" || !Number.isFinite(latitude) ||
        latitude < -90 || latitude > 90 ||
        typeof longitude !== "number" || !Number.isFinite(longitude) ||
        longitude < -180 || longitude > 180 ||
        typeof nickname !== "string" || nickname.trim().length < 2 ||
        nickname.trim().length > 40 ||
        typeof area !== "string" || area.trim().length < 2 ||
        area.trim().length > 250) {
      throw new HttpsError("invalid-argument", "Invalid delivery location.");
    }
    if (
      typeof restaurantId !== "string" ||
      !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid restaurant."
      );
    }
    if (
      typeof deliveryAddress !== "string" ||
      deliveryAddress.trim().length < 10 ||
      deliveryAddress.trim().length > 500
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Enter a valid delivery address."
      );
    }
    if (
      typeof submissionId !== "string" ||
      !/^[A-Za-z0-9_-]{8,100}$/.test(submissionId)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid submission ID."
      );
    }
    if (
      !Array.isArray(requestedItems) ||
      requestedItems.length === 0 ||
      requestedItems.length > 30
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid order items."
      );
    }
    const seenIds = new Set<string>();
    for (const item of requestedItems) {
      if (
        !item ||
        typeof item !== "object" ||
        typeof item.itemId !== "string" ||
        !/^[A-Za-z0-9_-]{1,100}$/.test(item.itemId) ||
        !Number.isInteger(item.quantity) ||
        item.quantity < 1 ||
        item.quantity > 50 ||
        seenIds.has(item.itemId)
      ) {
        throw new HttpsError(
          "invalid-argument",
          "Invalid item or quantity."
        );
      }
      seenIds.add(item.itemId);
    }
const normalizedAddress = deliveryAddress.trim();
const normalizedItems = requestedItems
  .map((item) => ({
    itemId: item.itemId as string,
    quantity: item.quantity as number,
  }))
  .sort((a, b) => a.itemId.localeCompare(b.itemId));
const submissionFingerprint = createHash("sha256")
  .update(JSON.stringify({
    restaurantId,
    deliveryAddress: normalizedAddress,
    deliveryLocation: {latitude, longitude, nickname: nickname.trim(), area: area.trim()},
    items: normalizedItems,
  }))
  .digest("hex");
    const restaurantRef = db
      .collection("restaurants")
      .doc(restaurantId);
    // Deterministic ID makes retries idempotent for this customer.
    const orderId = `${customerId}_${submissionId}`;
    const orderRef = db.collection("orders").doc(orderId);
    // Route lookup happens before Firestore transaction (no external I/O in transaction).
    // A fresh server calculation is authoritative; never trust client-supplied fees.
    // Idempotent retries are handled by the existing order fingerprint inside transaction.
    const pickupDoc = await restaurantRef.get();
    if (!pickupDoc.exists || pickupDoc.get("isApproved") !== true ||
        pickupDoc.get("isOpen") !== true) {
      throw new HttpsError("failed-precondition", "Restaurant is unavailable.");
    }
    const pickupLat = pickupDoc.get("latitude");
    const pickupLng = pickupDoc.get("longitude");
    if (typeof pickupLat !== "number" || typeof pickupLng !== "number" ||
        !Number.isFinite(pickupLat) || !Number.isFinite(pickupLng) ||
        Math.abs(pickupLat) > 90 || Math.abs(pickupLng) > 180) {
      throw new HttpsError("failed-precondition", "Restaurant pickup pin is missing.");
    }
    const roadQuote = await calculateRoadQuote(pickupLat, pickupLng, latitude, longitude);
    const result = await db.runTransaction(async (transaction) => {
      const existingOrder = await transaction.get(orderRef);
if (existingOrder.exists) {
  if (
    existingOrder.get("customerId") !== customerId ||
    existingOrder.get("submissionFingerprint") !==
      submissionFingerprint
  ) {
    throw new HttpsError(
      "already-exists",
      "This submission ID was already used for another order."
    );
  }
  return {
    orderId,
    alreadyCreated: true,
    total: existingOrder.get("total"),
    deliveryFee: existingOrder.get("deliveryFee"),
  };
}
      const restaurant = await transaction.get(restaurantRef);
      if (
        !restaurant.exists ||
        restaurant.get("isApproved") !== true ||
        restaurant.get("isOpen") !== true
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Restaurant is not accepting orders."
        );
      }
      const menuRefs = requestedItems.map((item) =>
        restaurantRef
          .collection("menuItems")
          .doc(item.itemId)
      );
      const menuSnapshots = await transaction.getAll(...menuRefs);
      const orderItems: OrderItem[] = [];
      let subtotalPaise = 0;
      for (let i = 0; i < requestedItems.length; i++) {
        const requested = requestedItems[i];
        const menu = menuSnapshots[i];
        if (!menu.exists || menu.get("isAvailable") !== true) {
          throw new HttpsError(
            "failed-precondition",
            "One or more items are unavailable."
          );
        }
        const name = menu.get("name");
        const price = menu.get("price");
        if (
          typeof name !== "string" ||
          name.trim().length === 0 ||
          typeof price !== "number" ||
          !Number.isFinite(price) ||
          price < 0 ||
          !Number.isSafeInteger(Math.round(price * 100))
        ) {
          throw new HttpsError(
            "failed-precondition",
            "Invalid menu price."
          );
        }
        const pricePaise = Math.round(price * 100);
        if (Math.abs(price * 100 - pricePaise) > 0.000001) {
          throw new HttpsError(
            "failed-precondition",
            "Invalid price precision."
          );
        }
        const linePaise = pricePaise * requested.quantity;
        if (!Number.isSafeInteger(linePaise)) {
          throw new HttpsError(
            "failed-precondition",
            "Order total is too large."
          );
        }
        subtotalPaise += linePaise;
        if (!Number.isSafeInteger(subtotalPaise)) {
          throw new HttpsError(
            "failed-precondition",
            "Order total is too large."
          );
        }
        orderItems.push({
          itemId: requested.itemId,
          name: name.trim(),
          quantity: requested.quantity,
          unitPrice: pricePaise / 100,
          lineTotal: linePaise / 100,
        });
      }
      const deliveryFeePaise = roadQuote.deliveryFee * 100;
      const platformFeePaise = 0;
      const totalPaise =
        subtotalPaise + deliveryFeePaise + platformFeePaise;
      transaction.create(orderRef, {
        customerId,
        restaurantId,
        restaurantName: restaurant.get("name") || "",
        items: orderItems,
        subtotal: subtotalPaise / 100,
        deliveryFee: deliveryFeePaise / 100,
        roadDistanceMeters: roadQuote.roadDistanceMeters,
        platformFee: platformFeePaise / 100,
        total: totalPaise / 100,
        currency: "INR",
        deliveryAddress: deliveryAddress.trim(),
        deliveryLocation: {
          latitude,
          longitude,
          nickname: nickname.trim(),
          area: area.trim(),
        },
        // Fee and distance are calculated by the server, not the client.
        paymentMethod: "COD",
        paymentStatus: "pending",
        orderStatus: "placed",
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        submissionId,
        submissionFingerprint,
      });
      return {
        orderId,
        alreadyCreated: false,
        total: totalPaise / 100,
        deliveryFee: roadQuote.deliveryFee,
        roadDistanceMeters: roadQuote.roadDistanceMeters,
      };
    });
    return result;
  }
);
export const getRestaurantOrders = onCall(
  {
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const partnerUid = request.auth?.uid;
    if (!partnerUid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in as a restaurant partner."
      );
    }
    const restaurantId = request.data?.restaurantId;
    if (
      typeof restaurantId !== "string" ||
      !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid restaurant ID."
      );
    }
    // Check ownership using trusted Firestore data.
    const restaurantDoc = await db
      .collection("restaurants")
      .doc(restaurantId)
      .get();
    if (
      !restaurantDoc.exists ||
      restaurantDoc.get("ownerUid") !== partnerUid ||
      restaurantDoc.get("isApproved") !== true
    ) {
      throw new HttpsError(
        "permission-denied",
        "You are not authorized to access this restaurant."
      );
    }
    // Retrieve orders belonging only to this restaurant.
    const ordersSnapshot = await db
      .collection("orders")
      .where("restaurantId", "==", restaurantId)
      .orderBy("createdAt", "desc")
      .limit(50)
      .get();
    const orders = ordersSnapshot.docs.map((doc) => {
      const data = doc.data();
      return {
        orderId: doc.id,
        restaurantId: data.restaurantId,
        restaurantName: data.restaurantName || "",
        items: data.items || [],
        total: data.total || 0,
        currency: data.currency || "INR",
        orderStatus: data.orderStatus || "placed",
        paymentMethod: data.paymentMethod || "COD",
        paymentStatus: data.paymentStatus || "pending",
        deliveryAddress: data.deliveryAddress || "",
        createdAt:
          data.createdAt?.toDate()?.toISOString() || null,
      };
    });
    return {
      restaurantId,
      restaurantName: restaurantDoc.get("name") || "",
      orders,
    };
  }
);
export const acceptRestaurantOrder = onCall(
  {
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const partnerUid = request.auth?.uid;
    if (!partnerUid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in as a restaurant partner."
      );
    }
    const restaurantId = request.data?.restaurantId;
    const orderId = request.data?.orderId;
    if (
      typeof restaurantId !== "string" ||
      !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
      typeof orderId !== "string" ||
      !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid restaurant or order ID."
      );
    }
    const restaurantRef = db
      .collection("restaurants")
      .doc(restaurantId);
    const orderRef = db
      .collection("orders")
      .doc(orderId);
    // Transaction prevents two simultaneous requests
    // from accepting the same order incorrectly.
    return await db.runTransaction(async (transaction) => {
      const restaurantDoc =
        await transaction.get(restaurantRef);
      if (
        !restaurantDoc.exists ||
        restaurantDoc.get("ownerUid") !== partnerUid ||
        restaurantDoc.get("isApproved") !== true
      ) {
        throw new HttpsError(
          "permission-denied",
          "You are not authorized to manage this restaurant."
        );
      }
      const orderDoc = await transaction.get(orderRef);
      if (
        !orderDoc.exists ||
        orderDoc.get("restaurantId") !== restaurantId
      ) {
        throw new HttpsError(
          "not-found",
          "Order not found for this restaurant."
        );
      }
      const currentStatus = orderDoc.get("orderStatus");
      if (currentStatus !== "placed") {
        throw new HttpsError(
          "failed-precondition",
          "Only newly placed orders can be accepted."
        );
      }
      transaction.update(orderRef, {
        orderStatus: "accepted",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {
        orderId,
        orderStatus: "accepted",
        success: true,
      };
    });
  }
);
export const startPreparingOrder = onCall(
  {
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const partnerUid = request.auth?.uid;
    if (!partnerUid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in as a restaurant partner."
      );
    }
    const restaurantId = request.data?.restaurantId;
    const orderId = request.data?.orderId;
    if (
      typeof restaurantId !== "string" ||
      !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
      typeof orderId !== "string" ||
      !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid restaurant or order ID."
      );
    }
    const restaurantRef = db
      .collection("restaurants")
      .doc(restaurantId);
    const orderRef = db
      .collection("orders")
      .doc(orderId);
    return await db.runTransaction(async (transaction) => {
      const restaurantDoc =
        await transaction.get(restaurantRef);
      if (
        !restaurantDoc.exists ||
        restaurantDoc.get("ownerUid") !== partnerUid ||
        restaurantDoc.get("isApproved") !== true
      ) {
        throw new HttpsError(
          "permission-denied",
          "You are not authorized to manage this restaurant."
        );
      }
      const orderDoc = await transaction.get(orderRef);
      if (
        !orderDoc.exists ||
        orderDoc.get("restaurantId") !== restaurantId
      ) {
        throw new HttpsError(
          "not-found",
          "Order not found for this restaurant."
        );
      }
      if (orderDoc.get("orderStatus") !== "accepted") {
        throw new HttpsError(
          "failed-precondition",
          "Only accepted orders can start preparing."
        );
      }
      transaction.update(orderRef, {
        orderStatus: "preparing",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {
        orderId,
        orderStatus: "preparing",
        success: true,
      };
    });
  }
);
export const markOrderReadyForPickup = onCall(
  {
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const partnerUid = request.auth?.uid;
    if (!partnerUid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in as a restaurant partner."
      );
    }
    const restaurantId = request.data?.restaurantId;
    const orderId = request.data?.orderId;
    if (
      typeof restaurantId !== "string" ||
      !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
      typeof orderId !== "string" ||
      !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Invalid restaurant or order ID."
      );
    }
    const restaurantRef = db
      .collection("restaurants")
      .doc(restaurantId);
    const orderRef = db
      .collection("orders")
      .doc(orderId);
    return await db.runTransaction(async (transaction) => {
      const restaurantDoc =
        await transaction.get(restaurantRef);
      if (
        !restaurantDoc.exists ||
        restaurantDoc.get("ownerUid") !== partnerUid ||
        restaurantDoc.get("isApproved") !== true
      ) {
        throw new HttpsError(
          "permission-denied",
          "You are not authorized to manage this restaurant."
        );
      }
      const orderDoc =
        await transaction.get(orderRef);
      if (
        !orderDoc.exists ||
        orderDoc.get("restaurantId") !== restaurantId
      ) {
        throw new HttpsError(
          "not-found",
          "Order not found for this restaurant."
        );
      }
      if (orderDoc.get("orderStatus") !== "preparing") {
        throw new HttpsError(
          "failed-precondition",
          "Only preparing orders can be marked ready."
        );
      }
      transaction.update(orderRef, {
        orderStatus: "ready_for_pickup",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        readyForPickupAt:
          admin.firestore.FieldValue.serverTimestamp(),
      });
      return {
        orderId,
        orderStatus: "ready_for_pickup",
        success: true,
      };
    });
  }
);
/** REVON dispatch: daily rejection quota uses the Asia/Kolkata calendar. */
const dispatchLimit = 3;
const dispatchMissLimit = 10;
function dispatchDay(): string {
  return new Intl.DateTimeFormat("en-CA", {
    timeZone: "Asia/Kolkata", year: "numeric", month: "2-digit", day: "2-digit",
  }).format(new Date());
}
function rejectionCount(data: FirebaseFirestore.DocumentData): number {
  return data.dispatchRejectionDay === dispatchDay() ?
    Number(data.dispatchRejectionCount || 0) : 0;
}
function missedCount(data: FirebaseFirestore.DocumentData): number {
  return data.dispatchMissDay === dispatchDay() ?
    Number(data.dispatchMissCount || 0) : 0;
}
function quotaExceeded(data: FirebaseFirestore.DocumentData): boolean {
  return rejectionCount(data) >= dispatchLimit || missedCount(data) >= dispatchMissLimit;
}
function offeredRiders(data: FirebaseFirestore.DocumentData): string[] {
  return Array.isArray(data.dispatchOfferRiderIds) ?
    (data.dispatchOfferRiderIds as unknown[]).filter((x): x is string => typeof x === "string") :
    typeof data.dispatchOfferRiderId === "string" ? [data.dispatchOfferRiderId] : [];
}
function activeOffer(data: FirebaseFirestore.DocumentData, now = Date.now()): boolean {
  return offeredRiders(data).length > 0 && Number(data.dispatchOfferExpiresAtMs || 0) > now;
}
function eligibleRider(data: FirebaseFirestore.DocumentData): boolean {
  return data.isApproved === true && data.accountStatus !== "blocked" &&
    data.accountStatus !== "suspended" && data.isOnline === true &&
    data.isAvailable === true && !quotaExceeded(data) && !data.dispatchOfferOrderId;
}

/** GPS freshness is based on server-received heartbeat, not the phone clock. */
const gpsFreshMs = 30_000;
function freshGps(data: FirebaseFirestore.DocumentData, now: number): boolean {
  const stamp = data.gpsUpdatedAt as FirebaseFirestore.Timestamp | undefined;
  return typeof stamp?.toMillis === "function" &&
    now - stamp.toMillis() >= 0 && now - stamp.toMillis() < gpsFreshMs &&
    Number.isFinite(data.latitude) && Math.abs(data.latitude) <= 90 &&
    Number.isFinite(data.longitude) && Math.abs(data.longitude) <= 180 &&
    Number.isFinite(data.gpsAccuracy) && data.gpsAccuracy <= 100;
}
function distanceKm(a: number, b: number, c: number, d: number): number {
  const r = Math.PI / 180;
  const x = Math.sin((c-a)*r/2)**2 + Math.cos(a*r)*Math.cos(c*r)*Math.sin((d-b)*r/2)**2;
  return 12742 * Math.asin(Math.sqrt(Math.min(1, x)));
}
/** Assign exactly one nearest rider atomically. Never offer to several riders. */
async function dispatchOrder(orderId: string): Promise<void> {
  const orderRef = db.collection("orders").doc(orderId);
  const order = await orderRef.get();
  if (!order.exists || order.get("orderStatus") !== "ready_for_pickup" ||
      order.get("deliveryPartnerId")) return;
  const restaurantId = order.get("restaurantId");
  if (typeof restaurantId !== "string") return;
  const restaurant = await db.collection("restaurants").doc(restaurantId).get();
  const lat = restaurant.get("latitude");
  const lng = restaurant.get("longitude");
  if (typeof lat !== "number" || typeof lng !== "number" ||
      !Number.isFinite(lat) || !Number.isFinite(lng)) {
    console.error("REVON dispatch: restaurant coordinates missing", restaurantId);
    return;
  }
  const now = Date.now();
  const riders = await db.collection("deliveryPartners")
    .where("isApproved", "==", true).where("isOnline", "==", true)
    .where("isAvailable", "==", true).limit(300).get();
  const excluded = Array.isArray(order.get("dispatchRejectedRiders")) ?
    order.get("dispatchRejectedRiders") as string[] : [];
  const candidates = riders.docs.filter((r) =>
    eligibleRider(r.data()) && freshGps(r.data(), now) && !excluded.includes(r.id))
    .map((r) => ({ref: r.ref, km: distanceKm(lat, lng,
      r.get("latitude") as number, r.get("longitude") as number)}))
    .sort((a, b) => a.km - b.km);
  for (const candidate of candidates) {
    const assigned = await db.runTransaction(async (tx) => {
      const [o, rider] = await Promise.all([tx.get(orderRef), tx.get(candidate.ref)]);
      if (!o.exists || o.get("orderStatus") !== "ready_for_pickup" ||
          o.get("deliveryPartnerId")) return "done";
      const blocked = Array.isArray(o.get("dispatchRejectedRiders")) ?
        o.get("dispatchRejectedRiders") as string[] : [];
      if (blocked.includes(candidate.ref.id) || !rider.exists ||
          !eligibleRider(rider.data() || {}) || !freshGps(rider.data() || {}, Date.now())) return "skip";
      // Rider document is the concurrency lock across simultaneous order dispatches.
      tx.update(candidate.ref, {isAvailable: false,
        updatedAt: admin.firestore.FieldValue.serverTimestamp()});
      tx.update(orderRef, {
        deliveryPartnerId: candidate.ref.id, deliveryStatus: "assigned",
        dispatchOfferRiderIds: admin.firestore.FieldValue.delete(),
        dispatchOfferRiderId: admin.firestore.FieldValue.delete(),
        dispatchOfferExpiresAtMs: admin.firestore.FieldValue.delete(),
        deliveryAssignedAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return "assigned";
    });
    if (assigned === "assigned" || assigned === "done") return;
  }
  console.log("REVON dispatch: no fresh eligible GPS rider", orderId);
}

/** Authenticated GPS heartbeat; timestamp comes from Firebase server. */
export const updateDeliveryGps = onCall(
  {region: "asia-south1", enforceAppCheck: false, maxInstances: 4}, async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    const latitude = request.data?.latitude;
    const longitude = request.data?.longitude;
    const accuracy = request.data?.accuracy;
    if (typeof latitude !== "number" || !Number.isFinite(latitude) || Math.abs(latitude) > 90 ||
        typeof longitude !== "number" || !Number.isFinite(longitude) || Math.abs(longitude) > 180 ||
        typeof accuracy !== "number" || !Number.isFinite(accuracy) || accuracy < 0 || accuracy > 100) {
      throw new HttpsError("invalid-argument", "Accurate GPS fix (100m or better) required.");
    }
    const ref = db.collection("deliveryPartners").doc(uid);
    const rider = await ref.get();
    if (!rider.exists || rider.get("uid") !== uid || rider.get("isApproved") !== true) {
      throw new HttpsError("permission-denied", "Approved rider required.");
    }
    await ref.update({latitude, longitude, gpsAccuracy: accuracy,
      gpsUpdatedAt: admin.firestore.FieldValue.serverTimestamp()});
    return {success: true};
  });

/** Expire an entire batch once; charge only genuine unanswered offers. */
async function expireBatch(orderId: string, expectedVersion?: number): Promise<boolean> {
  const orderRef = db.collection("orders").doc(orderId);
  const snap = await orderRef.get();
  if (!snap.exists || snap.get("deliveryPartnerId") ||
      snap.get("orderStatus") !== "ready_for_pickup") return false;
  const ids = offeredRiders(snap.data() || {});
  if (!ids.length || Number(snap.get("dispatchOfferExpiresAtMs") || 0) > Date.now()) return false;
  const refs = ids.map((id) => db.collection("deliveryPartners").doc(id));
  return db.runTransaction(async (tx) => {
    const [o, ...riders] = await Promise.all([tx.get(orderRef), ...refs.map((r) => tx.get(r))]);
    if (!o.exists || o.get("deliveryPartnerId") ||
        Number(o.get("dispatchOfferExpiresAtMs") || 0) > Date.now() ||
        (expectedVersion !== undefined && Number(o.get("dispatchOfferVersion") || 0) !== expectedVersion) ||
        JSON.stringify(offeredRiders(o.data() || {})) !== JSON.stringify(ids)) return false;
    const excluded = Array.isArray(o.get("dispatchRejectedRiders")) ?
      o.get("dispatchRejectedRiders") as string[] : [];
    tx.update(orderRef, {
      dispatchOfferRiderIds: admin.firestore.FieldValue.delete(),
      dispatchOfferRiderId: admin.firestore.FieldValue.delete(),
      dispatchOfferExpiresAtMs: admin.firestore.FieldValue.delete(),
      dispatchRejectedRiders: [...new Set([...excluded, ...ids])],
    });
    for (let i = 0; i < ids.length; i++) {
      if (!riders[i].exists || riders[i].get("dispatchOfferOrderId") !== orderId) continue;
      const data = riders[i].data() || {};
      const misses = Math.min(dispatchMissLimit, missedCount(data) + 1);
      tx.update(refs[i], {
        dispatchOfferOrderId: admin.firestore.FieldValue.delete(),
        dispatchOfferExpiresAtMs: admin.firestore.FieldValue.delete(),
        dispatchMissDay: dispatchDay(), dispatchMissCount: misses,
        ...(misses >= dispatchMissLimit ? {isOnline: false, isAvailable: false} : {}),
      });
    }
    return true;
  });
}

/** Per-batch delayed Cloud Task, protected against retries and stale versions. */
export const dispatchOfferDeadline = onTaskDispatched(
  {region: "asia-south1", retryConfig: {maxAttempts: 1}}, async () => {
    // Legacy queued offer-expiry tasks are intentionally ignored after migration.
  });

/** Safety-net recovery for failed Cloud Tasks and queued orders. */
export const runDeliveryDispatch = onSchedule(
  {schedule: "every 1 minutes", timeZone: "Asia/Kolkata", region: "asia-south1",
    maxInstances: 1, timeoutSeconds: 120}, async () => {
    const ready = await db.collection("orders")
      .where("orderStatus", "==", "ready_for_pickup").limit(100).get();
    for (const order of ready.docs) {
      if (order.get("deliveryPartnerId")) continue;
      await expireBatch(order.id);
      await dispatchOrder(order.id);
    }
  });

/** Reject only the rider's own live offer, without cancelling other offers. */
export const rejectDeliveryOffer = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    const uid = request.auth?.uid;
    const orderId = request.data?.orderId;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    if (typeof orderId !== "string" || !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)) {
      throw new HttpsError("invalid-argument", "Invalid order ID.");
    }
    const orderRef = db.collection("orders").doc(orderId);
    const riderRef = db.collection("deliveryPartners").doc(uid);
    const result = await db.runTransaction(async (tx) => {
      const [o, r] = await Promise.all([tx.get(orderRef), tx.get(riderRef)]);
      if (!o.exists || !r.exists || !offeredRiders(o.data() || {}).includes(uid) ||
          !activeOffer(o.data() || {}) || r.get("dispatchOfferOrderId") !== orderId) {
        throw new HttpsError("failed-precondition", "This offer is no longer active.");
      }
      const count = Math.min(dispatchLimit, rejectionCount(r.data() || {}) + 1);
      const rejected = Array.isArray(o.get("dispatchRejectedRiders")) ?
        o.get("dispatchRejectedRiders") as string[] : [];
      const remaining = offeredRiders(o.data() || {}).filter((id) => id !== uid);
      tx.update(orderRef, {
        dispatchOfferRiderIds: remaining,
        dispatchRejectedRiders: [...new Set([...rejected, uid])],
      });
      tx.update(riderRef, {
        dispatchOfferOrderId: admin.firestore.FieldValue.delete(),
        dispatchOfferExpiresAtMs: admin.firestore.FieldValue.delete(),
        dispatchRejectionDay: dispatchDay(), dispatchRejectionCount: count,
        ...(count >= dispatchLimit ? {isOnline: false, isAvailable: false} : {}),
      });
      return {success: true, rejectedToday: count, remaining: dispatchLimit - count,
        blockedToday: count >= dispatchLimit, batchEmpty: remaining.length === 0};
    });
    if (result.batchEmpty) await dispatchOrder(orderId);
    return result;
  });

/** Rider releases only their own assigned, unpicked order. Rider stays online. */
export const unableToPickupDelivery = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    const uid = request.auth?.uid;
    const orderId = request.data?.orderId;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    if (typeof orderId !== "string" || !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)) {
      throw new HttpsError("invalid-argument", "Invalid order ID.");
    }
    const orderRef = db.collection("orders").doc(orderId);
    const riderRef = db.collection("deliveryPartners").doc(uid);
    await db.runTransaction(async (tx) => {
      const [order, rider] = await Promise.all([tx.get(orderRef), tx.get(riderRef)]);
      if (!rider.exists || rider.get("uid") !== uid || rider.get("isApproved") !== true) {
        throw new HttpsError("permission-denied", "Invalid delivery partner.");
      }
      if (!order.exists || order.get("deliveryPartnerId") !== uid ||
          order.get("orderStatus") !== "ready_for_pickup" ||
          order.get("deliveryStatus") !== "assigned") {
        throw new HttpsError("failed-precondition", "Order is not releasable.");
      }
      const excluded = Array.isArray(order.get("dispatchRejectedRiders")) ?
        order.get("dispatchRejectedRiders") as string[] : [];
      tx.update(orderRef, {
        deliveryPartnerId: admin.firestore.FieldValue.delete(),
        deliveryStatus: "awaiting_partner",
        dispatchRejectedRiders: [...new Set([...excluded, uid])],
        deliveryReleasedAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      tx.update(riderRef, {
        isAvailable: rider.get("isOnline") === true && freshGps(rider.data() || {}, Date.now()),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    });
    // The scheduled dispatcher will recover if this immediate attempt fails.
    await dispatchOrder(orderId);
    return {success: true, orderId, deliveryStatus: "awaiting_partner"};
  });

/** Release losing riders without charging a rejection or missed-offer penalty. */
export const releaseLosingOffers = onDocumentUpdated(
  {document: "orders/{orderId}", region: "asia-south1", maxInstances: 2},
  async (event) => {
    const before = event.data?.before.data() || {};
    const after = event.data?.after.data() || {};
    if (!after.deliveryPartnerId || before.deliveryPartnerId === after.deliveryPartnerId) return;
    const cancelled = Array.isArray(after.dispatchCancelledRiderIds) ?
      after.dispatchCancelledRiderIds.filter((id: unknown): id is string =>
        typeof id === "string") : [];
    const ids = [...new Set([...offeredRiders(before), ...cancelled])]
      .filter((id) => id !== after.deliveryPartnerId);
    await Promise.all(ids.map(async (id) => {
      const ref = db.collection("deliveryPartners").doc(id);
      await db.runTransaction(async (tx) => {
        const r = await tx.get(ref);
        if (r.exists && r.get("dispatchOfferOrderId") === event.params.orderId) {
          tx.update(ref, {dispatchOfferOrderId: admin.firestore.FieldValue.delete(),
            dispatchOfferExpiresAtMs: admin.firestore.FieldValue.delete()});
        }
      });
    }));
  });

/** Ready orders are queued automatically; notification is sent to the offered rider. */
export const queueReadyDelivery = onDocumentUpdated(
  {document: "orders/{orderId}", region: "asia-south1", maxInstances: 2},
  async (event) => {
    if (event.data?.before.get("orderStatus") !== "ready_for_pickup" &&
        event.data?.after.get("orderStatus") === "ready_for_pickup") {
      await dispatchOrder(event.params.orderId);
    }
  });

/**
 * REVON Delivery Partner
 * Secure Online / Offline Status
 */
export const setDeliveryPartnerOnlineStatus = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    // 1. Require Firebase Authentication.
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in first."
      );
    }
    // 2. Validate the requested status.
    const isOnline = request.data?.isOnline;
    if (typeof isOnline !== "boolean") {
      throw new HttpsError(
        "invalid-argument",
        "isOnline must be true or false."
      );
    }
    // 3. Use authenticated UID only.
    // Never accept a partner UID from the client.
    const partnerRef = db
      .collection("deliveryPartners")
      .doc(uid);
    // 4. Verify and update atomically.
    const result = await db.runTransaction(
      async (transaction) => {
        const partnerDoc =
          await transaction.get(partnerRef);
        if (!partnerDoc.exists) {
          throw new HttpsError(
            "not-found",
            "Delivery Partner profile not found."
          );
        }
        const partner = partnerDoc.data();
        if (partner?.uid !== uid) {
          throw new HttpsError(
            "permission-denied",
            "Delivery Partner identity mismatch."
          );
        }
        if (partner?.isApproved !== true || ["blocked", "suspended"].includes(partner?.accountStatus)) {
          throw new HttpsError(
            "permission-denied",
            "Delivery Partner is not approved."
          );
        }
        if (isOnline && !freshGps(partner || {}, Date.now())) {
          throw new HttpsError("failed-precondition", "Wait for a fresh GPS update before going Online.");
        }
        if (isOnline && quotaExceeded(partner || {})) {
          throw new HttpsError("failed-precondition", "Daily rejection limit reached. Try tomorrow.");
        }
        const busy = await transaction.get(db.collection("orders")
          .where("deliveryPartnerId", "==", uid));
        const hasActive = busy.docs.some((o) =>
          ["assigned", "picked_up", "out_for_delivery"].includes(o.get("deliveryStatus")));
        transaction.update(partnerRef, {
          isOnline: isOnline,
          isAvailable: isOnline && !hasActive,
          updatedAt:
            admin.firestore.FieldValue.serverTimestamp(),
        });
        return {
          success: true,
          isOnline: isOnline,
          isAvailable: isOnline,
        };
      }
    );
    return result;
  }
);
/**
 * REVON Delivery Partner
 * Get Available Delivery Orders
 *
 * Discovery only. Does not assign an order.
 */
export const getAvailableDeliveryOrders = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    // 1. Require authentication.
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in first."
      );
    }
    // 2. Verify the Delivery Partner.
    const partnerDoc = await db
      .collection("deliveryPartners")
      .doc(uid)
      .get();
    if (!partnerDoc.exists) {
      throw new HttpsError(
        "permission-denied",
        "Delivery Partner profile not found."
      );
    }
    const partner = partnerDoc.data();
    if (
      partner?.uid !== uid ||
      partner?.isApproved !== true
    ) {
      throw new HttpsError(
        "permission-denied",
        "Delivery Partner is not approved."
      );
    }
    if (
      partner?.isOnline !== true ||
      partner?.isAvailable !== true
    ) {
      throw new HttpsError(
        "failed-precondition",
        "Go online to view delivery opportunities."
      );
    }
    if (quotaExceeded(partner || {})) {
      throw new HttpsError("failed-precondition", "Daily rejection limit reached. Try tomorrow.");
    }
    // 3. Read the rider's own reserved offer directly. A global limit(30)
    // can hide a legitimate offer when more than 30 orders are ready.
    const reservedOrderId = partner?.dispatchOfferOrderId;
    if (typeof reservedOrderId !== "string" ||
        !/^[A-Za-z0-9_-]{1,250}$/.test(reservedOrderId)) {
      return {success: true, count: 0, orders: []};
    }
    const reservedOrder = await db.collection("orders").doc(reservedOrderId).get();
    const reservedOrders = reservedOrder.exists ? [reservedOrder] : [];
    const availableOrders: Array<{
      orderId: string;
      restaurantId: string;
      restaurantName: string;
      itemCount: number;
      orderStatus: string;
      pickupStatus: string;
      offerExpiresAtMs: number;
    }> = [];
    // 4. Return only unassigned orders.
    for (const orderDoc of reservedOrders) {
      const order = orderDoc.data() || {};
      // Only the reserved rider can see an active offer.
      if (!offeredRiders(order).includes(uid) || !activeOffer(order)) continue;
      // Never offer an already-assigned order.
      if (
        order.deliveryPartnerId != null &&
        order.deliveryPartnerId !== ""
      ) {
        continue;
      }
      const items = Array.isArray(order.items)
        ? order.items
        : [];
      const itemCount = items.reduce(
        (sum: number, item: any) => {
          const quantity = Number(item?.quantity);
          return sum + (
            Number.isFinite(quantity) &&
            quantity > 0
              ? quantity
              : 0
          );
        },
        0
      );
      availableOrders.push({
        orderId: orderDoc.id,
        restaurantId:
          typeof order.restaurantId === "string"
            ? order.restaurantId
            : "",
        restaurantName:
          typeof order.restaurantName === "string"
            ? order.restaurantName
            : "Restaurant",
        itemCount,
        orderStatus: "ready_for_pickup",
        pickupStatus: "awaiting_partner",
        offerExpiresAtMs: Number(order.dispatchOfferExpiresAtMs || 0),
      });
    }
    return {
      success: true,
      count: availableOrders.length,
      orders: availableOrders,
    };
  }
);
/**
 * REVON Delivery Partner
 * Securely accept an available delivery order.
 */
export const acceptDeliveryOrder = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async () => {
    throw new HttpsError(
      "failed-precondition",
      "REVON now assigns the nearest rider automatically."
    );
  }
);
/**
 * REVON Delivery Partner
 * Retrieve deliveries assigned to the signed-in rider.
 */
export const getMyDeliveryOrders = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in first."
      );
    }
    const partnerDoc = await db
      .collection("deliveryPartners")
      .doc(uid)
      .get();
    if (!partnerDoc.exists) {
      throw new HttpsError(
        "permission-denied",
        "Delivery Partner profile not found."
      );
    }
    const partner = partnerDoc.data();
    if (
      partner?.uid !== uid ||
      partner?.isApproved !== true
    ) {
      throw new HttpsError(
        "permission-denied",
        "Delivery Partner is not approved."
      );
    }
    // Fetch only orders assigned to this rider.
    const snapshot = await db
      .collection("orders")
      .where("deliveryPartnerId", "==", uid)
      .limit(50)
      .get();
    const orders = snapshot.docs.map((doc) => {
      const order = doc.data();
      const items = Array.isArray(order.items)
        ? order.items
        : [];
      const itemCount = items.reduce(
        (sum: number, item: any) => {
          const quantity = Number(item?.quantity);
          return sum + (
            Number.isFinite(quantity) &&
            quantity > 0
              ? quantity
              : 0
          );
        },
        0
      );
      return {
        orderId: doc.id,
        restaurantId:
          typeof order.restaurantId === "string"
            ? order.restaurantId
            : "",
        restaurantName:
          typeof order.restaurantName === "string"
            ? order.restaurantName
            : "Restaurant",
        itemCount,
        orderStatus:
          typeof order.orderStatus === "string"
            ? order.orderStatus
            : "",
        deliveryStatus:
          typeof order.deliveryStatus === "string"
            ? order.deliveryStatus
            : "assigned",
      };
    });
    return {
      success: true,
      count: orders.length,
      orders,
    };
  }
);
/**
 * REVON Delivery Partner
 * Secure Food Pickup Confirmation
 */
export const confirmDeliveryPickup = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError(
        "unauthenticated",
        "Please sign in first."
      );
    }
    const orderId = request.data?.orderId;
    if (
      typeof orderId !== "string" ||
      orderId.trim().length === 0 ||
      orderId.includes("/")
    ) {
      throw new HttpsError(
        "invalid-argument",
        "Valid order ID is required."
      );
    }
    const partnerRef = db
      .collection("deliveryPartners")
      .doc(uid);
    const orderRef = db
      .collection("orders")
      .doc(orderId);
    const result = await db.runTransaction(
      async (transaction) => {
        // Read both documents before writing.
        const partnerDoc =
          await transaction.get(partnerRef);
        const orderDoc =
          await transaction.get(orderRef);
        if (!partnerDoc.exists) {
          throw new HttpsError(
            "permission-denied",
            "Delivery Partner profile not found."
          );
        }
        const partner = partnerDoc.data();
        if (
          partner?.uid !== uid ||
          partner?.isApproved !== true
        ) {
          throw new HttpsError(
            "permission-denied",
            "Delivery Partner is not approved."
          );
        }
        if (!orderDoc.exists) {
          throw new HttpsError(
            "not-found",
            "Order not found."
          );
        }
        const order = orderDoc.data();
        // Only the assigned rider can confirm pickup.
        if (order?.deliveryPartnerId !== uid) {
          throw new HttpsError(
            "permission-denied",
            "This delivery is not assigned to you."
          );
        }
        // Restaurant must have prepared the order.
        if (order?.orderStatus !== "ready_for_pickup") {
          throw new HttpsError(
            "failed-precondition",
            "Order is not ready for pickup."
          );
        }
        // Pickup can happen only once.
        if (order?.deliveryStatus !== "assigned") {
          throw new HttpsError(
            "failed-precondition",
            "Pickup is not allowed in the current delivery state."
          );
        }
        // Record the pickup atomically.
        transaction.update(orderRef, {
          deliveryStatus: "picked_up",
          orderStatus: "picked_up",
          deliveryPickedUpAt:
            admin.firestore.FieldValue.serverTimestamp(),
        });
        return {
          success: true,
          orderId,
          deliveryStatus: "picked_up",
          orderStatus: "picked_up",
        };
      }
    );
    return result;
  }
);
/**
 * REVON Delivery Partner
 * Secure Out for Delivery
 *
 * Customer OTP generation will be introduced together with
 * authenticated customer access and server-side verification.
 */
export const startDeliveryJourney = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
  },
  async (request) => {
    const uid = request.auth?.uid;

    if (!uid) {
      throw new HttpsError("unauthenticated", "Please sign in first.");
    }

    const orderId = request.data?.orderId;

    if (
      typeof orderId !== "string" ||
      orderId.trim().length === 0 ||
      orderId.includes("/")
    ) {
      throw new HttpsError("invalid-argument", "Valid order ID is required.");
    }

    const partnerRef = db.collection("deliveryPartners").doc(uid);
    const orderRef = db.collection("orders").doc(orderId);

    const result = await db.runTransaction(async (transaction) => {
      const partnerDoc = await transaction.get(partnerRef);
      const orderDoc = await transaction.get(orderRef);

      if (!partnerDoc.exists) {
        throw new HttpsError(
          "permission-denied",
          "Delivery Partner profile not found."
        );
      }

      const partner = partnerDoc.data();
      if (partner?.uid !== uid || partner?.isApproved !== true) {
        throw new HttpsError(
          "permission-denied",
          "Delivery Partner is not approved."
        );
      }

      if (!orderDoc.exists) {
        throw new HttpsError("not-found", "Order not found.");
      }

      const order = orderDoc.data();
      if (order?.deliveryPartnerId !== uid) {
        throw new HttpsError(
          "permission-denied",
          "This delivery is not assigned to you."
        );
      }

      if (
        order?.orderStatus !== "picked_up" ||
        order?.deliveryStatus !== "picked_up"
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Food pickup must be confirmed first."
        );
      }

      transaction.update(orderRef, {
        orderStatus: "out_for_delivery",
        deliveryStatus: "out_for_delivery",
        deliveryStartedAt: admin.firestore.FieldValue.serverTimestamp(),
      });

      return {
        success: true,
        orderId,
        orderStatus: "out_for_delivery",
        deliveryStatus: "out_for_delivery",
      };
    });

    return result;
  }
);

/**
 * REVON Delivery Partner
 * Secure Delivery Completion
 */
export const completeDeliveryOrder = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
    secrets: [otpSigningKey],
  },
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", "Please sign in first.");
    }

    const orderId = request.data?.orderId;
    const otp = request.data?.otp;
    if (
      typeof orderId !== "string" ||
      !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)
    ) {
      throw new HttpsError("invalid-argument", "Valid order ID is required.");
    }
    if (typeof otp !== "string" || !/^[0-9]{6}$/.test(otp)) {
      throw new HttpsError("invalid-argument", "Enter the six-digit delivery OTP.");
    }

    const key = otpSigningKey.value();
    if (!key || Buffer.byteLength(key, "utf8") < 32) {
      throw new HttpsError("internal", "OTP service is not configured.");
    }

    const partnerRef = db.collection("deliveryPartners").doc(uid);
    const orderRef = db.collection("orders").doc(orderId);
    const otpRef = db.collection("deliveryOtpSecrets").doc(orderId);
    const submittedHash = createHmac("sha256", key)
      .update(`${orderId}:${otp}`)
      .digest();
    const maxAttempts = 5;

    // Return failure results instead of throwing after a transaction write:
    // throwing would roll back the incorrect-attempt counter.
    const result = await db.runTransaction(async (transaction) => {
      // All reads precede any writes, as required by Firestore transactions.
      const partnerDoc = await transaction.get(partnerRef);
      const orderDoc = await transaction.get(orderRef);
      const otpDoc = await transaction.get(otpRef);

      if (
        !partnerDoc.exists ||
        partnerDoc.get("uid") !== uid ||
        partnerDoc.get("isApproved") !== true
      ) {
        throw new HttpsError(
          "permission-denied",
          "Delivery Partner is not approved."
        );
      }
      if (!orderDoc.exists) {
        throw new HttpsError("not-found", "Order not found.");
      }
      if (orderDoc.get("deliveryPartnerId") !== uid) {
        throw new HttpsError(
          "permission-denied",
          "This order is not assigned to you."
        );
      }
      if (
        orderDoc.get("orderStatus") !== "out_for_delivery" ||
        orderDoc.get("deliveryStatus") !== "out_for_delivery"
      ) {
        throw new HttpsError(
          "failed-precondition",
          "Order must be out for delivery before completion."
        );
      }

      if (!otpDoc.exists) {
        return {success: false, reason: "missing"};
      }
      const storedHash = otpDoc.get("otpHash");
      const expiresAtMs = otpDoc.get("expiresAtMs");
      const attempts = otpDoc.get("attempts");
      if (
        typeof storedHash !== "string" ||
        !/^[0-9a-f]{64}$/.test(storedHash) ||
        typeof expiresAtMs !== "number" ||
        !Number.isSafeInteger(attempts) ||
        attempts < 0
      ) {
        return {success: false, reason: "missing"};
      }
      if (Date.now() >= expiresAtMs) {
        return {success: false, reason: "expired"};
      }
      if (attempts >= maxAttempts) {
        return {success: false, reason: "locked"};
      }

      const expectedHash = Buffer.from(storedHash, "hex");
      if (!timingSafeEqual(submittedHash, expectedHash)) {
        const nextAttempts = attempts + 1;
        transaction.update(otpRef, {attempts: nextAttempts});
        return {
          success: false,
          reason: nextAttempts >= maxAttempts ? "locked" : "incorrect",
        };
      }

      transaction.update(orderRef, {
        orderStatus: "delivered",
        deliveryStatus: "delivered",
        deliveredAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      transaction.delete(otpRef);
      transaction.update(partnerRef, {
        isAvailable: partnerDoc.get("isOnline") === true &&
          !quotaExceeded(partnerDoc.data() || {}),
      });
      return {
        success: true,
        orderId,
        orderStatus: "delivered",
        deliveryStatus: "delivered",
      };
    });

    if (!result.success) {
      const reason = result.reason;
      if (reason === "incorrect") {
        throw new HttpsError("permission-denied", "Incorrect delivery OTP.");
      }
      if (reason === "locked") {
        throw new HttpsError(
          "resource-exhausted",
          "Too many incorrect attempts. Ask the customer to request a new OTP."
        );
      }
      if (reason === "expired") {
        throw new HttpsError(
          "failed-precondition",
          "Delivery OTP expired. Ask the customer to request a new OTP."
        );
      }
      throw new HttpsError(
        "failed-precondition",
        "Delivery OTP not available. Ask the customer to request an OTP."
      );
    }
    return result;
  }
);

/**
 * REVON Customer: issue a delivery OTP only to the authenticated
 * customer of an order that is out for delivery.
 *
 * The plaintext OTP is returned only once, in this callable response.
 * Firestore stores a keyed digest, never the OTP itself.
 * A new request after the cooldown replaces the previous OTP.
 */
export const requestDeliveryOtp = onCall(
  {
    region: "asia-south1",
    enforceAppCheck: false,
    maxInstances: 2,
    secrets: [otpSigningKey],
  },
  async (request) => {
    const customerId = request.auth?.uid;
    if (!customerId) {
      throw new HttpsError("unauthenticated", "Please sign in first.");
    }

    const orderId = request.data?.orderId;
    if (
      typeof orderId !== "string" ||
      !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)
    ) {
      throw new HttpsError("invalid-argument", "Valid order ID is required.");
    }

    const key = otpSigningKey.value();
    if (!key || Buffer.byteLength(key, "utf8") < 32) {
      throw new HttpsError("internal", "OTP service is not configured.");
    }

    const orderRef = db.collection("orders").doc(orderId);
    const otpRef = db.collection("deliveryOtpSecrets").doc(orderId);
    const otp = randomInt(0, 1000000).toString().padStart(6, "0");
    const digest = createHmac("sha256", key)
      .update(`${orderId}:${otp}`)
      .digest("hex");
    const now = Date.now();
    const cooldownMs = 60 * 1000;
    const validityMs = 30 * 60 * 1000;

    await db.runTransaction(async (transaction) => {
      const orderDoc = await transaction.get(orderRef);
      const otpDoc = await transaction.get(otpRef);

      if (!orderDoc.exists || orderDoc.get("customerId") !== customerId) {
        throw new HttpsError("permission-denied", "Order not found for this customer.");
      }
      if (
        orderDoc.get("orderStatus") !== "out_for_delivery" ||
        orderDoc.get("deliveryStatus") !== "out_for_delivery"
      ) {
        throw new HttpsError("failed-precondition", "Order is not out for delivery.");
      }

      const previousIssuedAt = otpDoc.get("issuedAtMs");
      if (
        typeof previousIssuedAt === "number" &&
        now - previousIssuedAt < cooldownMs
      ) {
        throw new HttpsError(
          "resource-exhausted",
          "Please wait one minute before requesting a new OTP."
        );
      }

      transaction.set(otpRef, {
        otpHash: digest,
        issuedAtMs: now,
        expiresAtMs: now + validityMs,
        attempts: 0,
        customerId,
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
      });
    });

    return {
      success: true,
      orderId,
      otp,
      expiresInSeconds: validityMs / 1000,
    };
  }
);

type RoadQuote = {roadDistanceMeters: number; deliveryFee: number};
async function calculateRoadQuote(originLat: number, originLng: number,
  destinationLat: number, destinationLng: number): Promise<RoadQuote> {
  const controller = new AbortController();
    const timeout = setTimeout(() => controller.abort(), 9000);
    let response: Response;
    try {
      response = await fetch("https://routes.googleapis.com/directions/v2:computeRoutes", {
        method: "POST",
        headers: {
          "Content-Type": "application/json",
          "X-Goog-Api-Key": routesApiKey.value(),
          "X-Goog-FieldMask": "routes.distanceMeters",
        },
        body: JSON.stringify({
          origin: {location: {latLng: {latitude: originLat, longitude: originLng}}},
          destination: {location: {latLng: {
            latitude: destinationLat, longitude: destinationLng,
          }}},
          travelMode: "DRIVE",
          routingPreference: "TRAFFIC_UNAWARE",
        }),
        signal: controller.signal,
      });
    } catch (error) {
      throw new HttpsError("unavailable", "Route lookup unavailable. Try again.");
    } finally {
      clearTimeout(timeout);
    }
    if (!response.ok) {
      console.error("Routes API failed", response.status);
      throw new HttpsError("unavailable", "Unable to calculate road distance.");
    }
    const routeResult = await response.json() as {
      routes?: Array<{distanceMeters?: number}>;
    };
    const meters = routeResult.routes?.[0]?.distanceMeters;
    if (typeof meters !== "number" || !Number.isFinite(meters) || meters < 0) {
      throw new HttpsError("failed-precondition", "No driving route to this location.");
    }
  if (meters > 5000) {
    throw new HttpsError("failed-precondition", "Delivery is unavailable beyond 5 km driving distance.");
  }
  return {
    roadDistanceMeters: meters,
    deliveryFee: 25 + Math.max(0, Math.ceil((meters - 2000) / 1000)) * 5,
  };
}

/** Step 48C: road-distance delivery quote. */
/** Customer cancellation is atomic with restaurant status transitions. */
export const cancelCustomerOrder = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    const customerId = request.auth?.uid;
    if (!customerId) {
      throw new HttpsError("unauthenticated", "Please sign in to cancel your order.");
    }
    const orderId = request.data?.orderId;
    if (typeof orderId !== "string" ||
        !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)) {
      throw new HttpsError("invalid-argument", "Invalid order ID.");
    }
    const orderRef = db.collection("orders").doc(orderId);
    return await db.runTransaction(async (transaction) => {
      const snapshot = await transaction.get(orderRef);
      if (!snapshot.exists || snapshot.get("customerId") !== customerId) {
        throw new HttpsError("not-found", "Order not found.");
      }
      const status = snapshot.get("orderStatus");
      if (status === "cancelled") {
        return {success: true, orderId, orderStatus: "cancelled"};
      }
      if (status !== "placed" && status !== "accepted") {
        throw new HttpsError(
          "failed-precondition",
          "Cancellation is not allowed once food preparation has started."
        );
      }
      transaction.update(orderRef, {
        orderStatus: "cancelled",
        cancelledBy: "customer",
        cancelledAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {success: true, orderId, orderStatus: "cancelled"};
    });
  }
);

export const getDeliveryQuote = onCall(
  {enforceAppCheck: false, maxInstances: 2, secrets: [routesApiKey]},
  async (request) => {
    if (!request.auth?.uid) {
      throw new HttpsError("unauthenticated", "Sign in to check delivery.");
    }
    const restaurantId = request.data?.restaurantId;
    const location = request.data?.deliveryLocation;
    if (typeof restaurantId !== "string" ||
        !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
        !location || typeof location !== "object" ||
        typeof location.latitude !== "number" ||
        typeof location.longitude !== "number" ||
        !Number.isFinite(location.latitude) ||
        !Number.isFinite(location.longitude) ||
        Math.abs(location.latitude) > 90 ||
        Math.abs(location.longitude) > 180) {
      throw new HttpsError("invalid-argument", "Invalid delivery coordinates.");
    }
    const restaurant = await db.collection("restaurants").doc(restaurantId).get();
    if (!restaurant.exists || restaurant.get("isApproved") !== true ||
        restaurant.get("isOpen") !== true) {
      throw new HttpsError("failed-precondition", "Restaurant is unavailable.");
    }
    const latitude = restaurant.get("latitude");
    const longitude = restaurant.get("longitude");
    if (typeof latitude !== "number" || typeof longitude !== "number" ||
        !Number.isFinite(latitude) || !Number.isFinite(longitude) ||
        Math.abs(latitude) > 90 || Math.abs(longitude) > 180) {
      throw new HttpsError("failed-precondition", "Restaurant pickup pin is missing.");
    }
    const quote = await calculateRoadQuote(latitude, longitude,
      location.latitude, location.longitude);
    return {restaurantId, ...quote, eligible: true, currency: "INR",
      maxDistanceMeters: 5000};
  }
);


/**
 * Step 51D: Reject a newly placed restaurant order.
 * Reasons are server-allowlisted; no arbitrary customer-visible text is accepted.
 */
export const rejectRestaurantOrder = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    const partnerUid = request.auth?.uid;
    if (!partnerUid) {
      throw new HttpsError("unauthenticated", "Please sign in as a restaurant partner.");
    }

    const restaurantId = request.data?.restaurantId;
    const orderId = request.data?.orderId;
    const reason = request.data?.reason;

    if (typeof restaurantId !== "string" ||
        !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
        typeof orderId !== "string" ||
        !/^[A-Za-z0-9_-]{1,250}$/.test(orderId)) {
      throw new HttpsError("invalid-argument", "Invalid restaurant or order ID.");
    }

    const allowedReasons = new Set([
      "Item unavailable",
      "Restaurant too busy",
      "Closing soon",
      "Other",
    ]);
    if (typeof reason !== "string" || !allowedReasons.has(reason)) {
      throw new HttpsError("invalid-argument", "Select a valid rejection reason.");
    }

    const restaurantRef = db.collection("restaurants").doc(restaurantId);
    const orderRef = db.collection("orders").doc(orderId);

    return await db.runTransaction(async (transaction) => {
      // Read before writing; acceptance/cancellation races are resolved atomically.
      const restaurantDoc = await transaction.get(restaurantRef);
      const orderDoc = await transaction.get(orderRef);

      if (!restaurantDoc.exists ||
          restaurantDoc.get("ownerUid") !== partnerUid ||
          restaurantDoc.get("isApproved") !== true) {
        throw new HttpsError(
          "permission-denied", "You are not authorized to manage this restaurant."
        );
      }
      if (!orderDoc.exists || orderDoc.get("restaurantId") !== restaurantId) {
        throw new HttpsError("not-found", "Order not found for this restaurant.");
      }
      if (orderDoc.get("orderStatus") !== "placed") {
        throw new HttpsError(
          "failed-precondition", "Only newly placed orders can be rejected."
        );
      }

      transaction.update(orderRef, {
        orderStatus: "rejected",
        rejectedBy: "restaurant",
        rejectionReason: reason,
        rejectedAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {success: true, orderId, orderStatus: "rejected", rejectionReason: reason};
    });
  }
);


/** Step 55E: Read-only, server-side Super Admin authorization check. */
export const verifySuperAdmin = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", "Please sign in first.");
    }

    // Admin SDK bypasses client Firestore rules; clients must never be allowed
    // to create or edit their own superAdmins authorization document.
    const adminDoc = await db.collection("superAdmins").doc(uid).get();
    const authorized = adminDoc.exists &&
      adminDoc.get("role") === "super_admin" &&
      adminDoc.get("isActive") === true;

    if (!authorized) {
      throw new HttpsError("permission-denied", "Super Admin access denied.");
    }

    return {success: true, authorized: true, role: "super_admin"};
  }
);

/** Step 57A: Authorize each admin action using trusted Firestore data. */
async function requireActiveSuperAdmin(uid: string | undefined): Promise<void> {
  if (!uid) {
    throw new HttpsError("unauthenticated", "Please sign in first.");
  }
  const snapshot = await db.collection("superAdmins").doc(uid).get();
  if (!snapshot.exists || snapshot.get("role") !== "super_admin" ||
      snapshot.get("isActive") !== true) {
    throw new HttpsError("permission-denied", "Super Admin access denied.");
  }
}

/** Step 57A: List restaurants for the verified Super Admin. */
export const adminListRestaurants = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const snapshot = await db.collection("restaurants")
      .orderBy(admin.firestore.FieldPath.documentId())
      .limit(100)
      .get();
    const restaurants = snapshot.docs.map((doc) => ({
      restaurantId: doc.id,
      name: typeof doc.get("name") === "string" ? doc.get("name") : "Restaurant",
      ownerUid: typeof doc.get("ownerUid") === "string" ? doc.get("ownerUid") : "",
      isApproved: doc.get("isApproved") === true,
      isOpen: doc.get("isOpen") === true,
    }));
    return {success: true, restaurants, count: restaurants.length};
  }
);

/** Step 57A: Approve or revoke a restaurant without bypassing ownership checks. */
export const adminSetRestaurantApproval = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const restaurantId = request.data?.restaurantId;
    const isApproved = request.data?.isApproved;
    if (typeof restaurantId !== "string" ||
        !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
        typeof isApproved !== "boolean") {
      throw new HttpsError("invalid-argument", "Invalid restaurant or approval value.");
    }
    const restaurantRef = db.collection("restaurants").doc(restaurantId);
    return await db.runTransaction(async (transaction) => {
      const restaurantDoc = await transaction.get(restaurantRef);
      if (!restaurantDoc.exists) {
        throw new HttpsError("not-found", "Restaurant not found.");
      }
      if (typeof restaurantDoc.get("ownerUid") !== "string" ||
          restaurantDoc.get("ownerUid").trim().length === 0) {
        throw new HttpsError("failed-precondition", "Restaurant owner is missing.");
      }
      // Do not strand orders in progress by revoking restaurant approval.
      if (!isApproved && restaurantDoc.get("isApproved") === true) {
        const activeOrders = await transaction.get(
          db.collection("orders")
            .where("restaurantId", "==", restaurantId)
            .limit(1000)
        );
        const terminal = new Set(["delivered", "cancelled", "rejected"]);
        if (activeOrders.docs.some((doc) => !terminal.has(doc.get("orderStatus")))) {
          throw new HttpsError("failed-precondition",
            "Complete or resolve active orders before revoking approval.");
        }
        if (activeOrders.size === 1000) {
          throw new HttpsError("failed-precondition",
            "Too many orders to verify safely. Contact support.");
        }
      }
      transaction.update(restaurantRef, {
        isApproved,
        ...(isApproved ? {} : {isOpen: false}),
        approvalUpdatedBy: request.auth!.uid,
        approvalUpdatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {success: true, restaurantId, isApproved};
    });
  }
);


/** Step 58A: List delivery partners; callable only by an active Super Admin. */
export const adminListDeliveryPartners = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const snapshot = await db.collection("deliveryPartners")
      .orderBy(admin.firestore.FieldPath.documentId())
      .limit(100)
      .get();
    const partners = snapshot.docs.map((doc) => ({
      partnerId: doc.id,
      name: typeof doc.get("name") === "string" ? doc.get("name") : "",
      email: typeof doc.get("email") === "string" ? doc.get("email") : "",
      phone: typeof doc.get("phone") === "string" ? doc.get("phone") : "",
      isApproved: doc.get("isApproved") === true,
      isOnline: doc.get("isOnline") === true,
      isAvailable: doc.get("isAvailable") === true,
      identityValid: doc.get("uid") === doc.id,
      riderReferenceId: doc.get("riderReferenceId") || "",
      kycStatus: doc.get("kycStatus") || (doc.get("isApproved") === true ? "approved" : "pending"),
      denialReason: doc.get("denialReason") || "",
      accountStatus: doc.get("accountStatus") || "active",
      suspendedUntil: doc.get("suspendedUntil")?.toDate?.()?.toISOString() || null,
    }));
    return {success: true, partners, count: partners.length, limit: 100};
  }
);

/** Step 58A: Change rider approval safely using server-side authorization. */
export const adminSetDeliveryPartnerApproval = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const partnerId = request.data?.partnerId;
    const isApproved = request.data?.isApproved;
    if (typeof partnerId !== "string" ||
        !/^[A-Za-z0-9_-]{1,128}$/.test(partnerId) ||
        typeof isApproved !== "boolean") {
      throw new HttpsError("invalid-argument", "Invalid delivery partner or approval value.");
    }
    const partnerRef = db.collection("deliveryPartners").doc(partnerId);
    return await db.runTransaction(async (transaction) => {
      const partnerDoc = await transaction.get(partnerRef);
      if (!partnerDoc.exists) {
        throw new HttpsError("not-found", "Delivery Partner profile not found.");
      }
      // Rider functions already require the profile uid to match the signed-in UID.
      if (partnerDoc.get("uid") !== partnerId) {
        throw new HttpsError("failed-precondition", "Delivery Partner identity mismatch.");
      }
      if (!isApproved && partnerDoc.get("isApproved") === true) {
        // Check assignments before disabling a rider. Refuse changes when
        // the query is too large to prove that no active delivery exists.
        const orders = await transaction.get(db.collection("orders")
          .where("deliveryPartnerId", "==", partnerId)
          .limit(1000));
        const activeStatuses = new Set(["assigned", "picked_up", "out_for_delivery"]);
        if (orders.docs.some((doc) => activeStatuses.has(doc.get("deliveryStatus")))) {
          throw new HttpsError("failed-precondition",
            "Complete the rider's active delivery before revoking approval.");
        }
        if (orders.size === 1000) {
          throw new HttpsError("failed-precondition",
            "Too many assigned orders to verify safely.");
        }
      }
      if (isApproved && partnerDoc.get("kycStatus") !== undefined) {
        throw new HttpsError("failed-precondition", "Use KYC review to approve registered riders.");
      }
      transaction.update(partnerRef, {
        isApproved,
        ...(isApproved ? {} : {isOnline: false, isAvailable: false, accountStatus: "suspended"}),
        approvalUpdatedBy: request.auth!.uid,
        approvalUpdatedAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      });
      return {success: true, partnerId, isApproved};
    });
  }
);

/** Step 59A: Read-only platform order monitoring for active Super Admins.
 * Returns the latest 100 orders; no order mutations are exposed.
 */
export const adminListOrders = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const snapshot = await db.collection("orders")
      .orderBy("createdAt", "desc")
      .limit(100)
      .get();
    const orders = snapshot.docs.map((doc) => {
      const data = doc.data();
      const stringField = (key: string): string =>
        typeof data[key] === "string" ? data[key] : "";
      const total = data.total;
      return {
        orderId: doc.id,
        restaurantId: stringField("restaurantId"),
        restaurantName: stringField("restaurantName"),
        customerId: stringField("customerId"),
        deliveryPartnerId: stringField("deliveryPartnerId"),
        orderStatus: stringField("orderStatus"),
        deliveryStatus: stringField("deliveryStatus"),
        paymentMethod: stringField("paymentMethod"),
        paymentStatus: stringField("paymentStatus"),
        currency: stringField("currency") || "INR",
        total: typeof total === "number" && Number.isFinite(total) ? total : 0,
        createdAt: data.createdAt?.toDate?.()?.toISOString() || null,
      };
    });
    return {success: true, orders, count: orders.length, limit: 100};
  }
);


/** Step 60A: Read-only customer profiles for verified Super Admins.
 * Customer profiles are stored in customers/{uid}. No customer mutations.
 */
export const adminListCustomers = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const snapshot = await db.collection("customers")
      .orderBy(admin.firestore.FieldPath.documentId())
      .limit(100)
      .get();
    const customers = snapshot.docs.map((doc) => {
      const data = doc.data();
      const textField = (key: string): string =>
        typeof data[key] === "string" ? data[key] : "";
      const created = data.createdAt;
      return {
        customerId: doc.id,
        name: textField("name") || textField("displayName"),
        email: textField("email"),
        phone: textField("phone") || textField("phoneNumber"),
        photoUrl: textField("photoUrl"),
        createdAt: created && typeof created.toDate === "function" ?
          created.toDate().toISOString() : null,
      };
    });
    return {success: true, customers, count: customers.length, limit: 100};
  }
);


/** Step 61B-1D: Register an approved restaurant owner's Android FCM token.
 * This callable does not send notifications or alter existing order workflows.
 * Firestore client rules should deny access to notificationTokens; the Admin
 * SDK used here performs all writes after checking authenticated ownership.
 */
export const registerRestaurantFcmToken = onCall(
  {enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    const uid = request.auth?.uid;
    if (!uid) {
      throw new HttpsError("unauthenticated", "Please sign in first.");
    }

    const restaurantId = request.data?.restaurantId;
    const token = request.data?.token;
    if (typeof restaurantId !== "string" ||
        !/^[A-Za-z0-9_-]{1,100}$/.test(restaurantId) ||
        typeof token !== "string" ||
        token.length < 20 || token.length > 4096 ||
        !/^[A-Za-z0-9_:\-]+$/.test(token)) {
      throw new HttpsError("invalid-argument", "Invalid restaurant or FCM token.");
    }

    const restaurantRef = db.collection("restaurants").doc(restaurantId);
    const tokenId = createHash("sha256").update(token, "utf8").digest("hex");
    const tokenRef = restaurantRef.collection("notificationTokens").doc(tokenId);

    // The authorization check and write share a transaction, so a concurrent
    // change to restaurant approval or ownership causes a transaction retry.
    await db.runTransaction(async (transaction) => {
      const restaurant = await transaction.get(restaurantRef);
      if (!restaurant.exists ||
          restaurant.get("ownerUid") !== uid ||
          restaurant.get("isApproved") !== true) {
        throw new HttpsError(
          "permission-denied", "You are not an approved owner of this restaurant."
        );
      }
      transaction.set(tokenRef, {
        token,
        ownerUid: uid,
        platform: "android",
        updatedAt: admin.firestore.FieldValue.serverTimestamp(),
      }, {merge: true});
    });

    // Never return or log the token itself.
    return {success: true, restaurantId, registered: true};
  }
);


/** REVON notifications: device registration for authenticated customers/riders. */
export const registerCustomerFcmToken = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    const token = request.data?.token;
    if (typeof token !== "string" || token.length < 20 || token.length > 4096 ||
        !/^[A-Za-z0-9_:\-]+$/.test(token)) {
      throw new HttpsError("invalid-argument", "Invalid token.");
    }
    const customer = await db.collection("customers").doc(uid).get();
    if (!customer.exists) throw new HttpsError("permission-denied", "Customer not found.");
    const id = createHash("sha256").update(token).digest("hex");
    await customer.ref.collection("notificationTokens").doc(id).set({
      token, ownerUid: uid, platform: "android",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    }, {merge: true});
    return {success: true, registered: true};
  }
);

export const registerDeliveryFcmToken = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    const token = request.data?.token;
    if (typeof token !== "string" || token.length < 20 || token.length > 4096 ||
        !/^[A-Za-z0-9_:\-]+$/.test(token)) {
      throw new HttpsError("invalid-argument", "Invalid token.");
    }
    const rider = await db.collection("deliveryPartners").doc(uid).get();
    if (!rider.exists || rider.get("uid") !== uid || rider.get("isApproved") !== true) {
      throw new HttpsError("permission-denied", "Approved rider required.");
    }
    const id = createHash("sha256").update(token).digest("hex");
    await rider.ref.collection("notificationTokens").doc(id).set({
      token, ownerUid: uid, platform: "android",
      updatedAt: admin.firestore.FieldValue.serverTimestamp(),
    }, {merge: true});
    return {success: true, registered: true};
  }
);

/** Firestore triggers are at-least-once. A deterministic event marker prevents
 * duplicate pushes on retried event deliveries. This is at-most-once sending:
 * a crash after claiming the event may leave a notification unsent; orders
 * remain visible in the apps independently of push delivery. */
async function sendRevonPush(
  eventId: string, collection: string, uid: string, title: string,
  body: string, screen: string, orderId: string
): Promise<void> {
  if (!uid || !/^[A-Za-z0-9_-]{1,128}$/.test(uid)) return;
  const marker = db.collection("notificationDispatches")
    .doc(createHash("sha256").update(eventId).digest("hex"));
  const claimed = await db.runTransaction(async (tx) => {
    const existing = await tx.get(marker);
    if (existing.exists) return false;
    tx.create(marker, {eventId, collection, uid, orderId,
      status: "claimed", createdAt: admin.firestore.FieldValue.serverTimestamp()});
    return true;
  });
  if (!claimed) return;
  try {
    const tokens = await db.collection(collection).doc(uid)
      .collection("notificationTokens").limit(100).get();
    const validDocs = tokens.docs.filter((d) =>
      typeof d.get("token") === "string" && d.get("token").length > 0);
    if (validDocs.length === 0) {
      await marker.update({status: "no_tokens"});
      return;
    }
    const result = await admin.messaging().sendEachForMulticast({
      tokens: validDocs.map((d) => d.get("token") as string),
      ...(screen === "rider_delivery" || screen === "rider_delivery_assigned" ? {} : {notification: {title, body}}),
      data: {screen, orderId, title, body},
      android: {priority: "high", notification: {channelId: "revon_orders"}},
    });
    const stale = result.responses.flatMap((response, i) => {
      const code = response.error?.code;
      return code === "messaging/registration-token-not-registered" ||
        code === "messaging/invalid-registration-token" ? [validDocs[i].ref] : [];
    });
    await Promise.all(stale.map((ref) => ref.delete()));
    await marker.update({status: "sent", successes: result.successCount,
      failures: result.failureCount, finishedAt: admin.firestore.FieldValue.serverTimestamp()});
    console.log("REVON_NOTIFY", screen, "successes", result.successCount,
      "failures", result.failureCount);
  } catch (error) {
    await marker.update({status: "failed", finishedAt: admin.firestore.FieldValue.serverTimestamp()});
    console.error("REVON_NOTIFY dispatch failed", eventId, error);
    throw error;
  }
}

/** Newly created orders notify the owning restaurant. */
export const notifyRestaurantNewOrder = onDocumentCreated(
  {document: "orders/{orderId}", region: "asia-south1", maxInstances: 2},
  async (event) => {
    const order = event.data?.data();
    if (!order || order.orderStatus !== "placed" ||
        typeof order.restaurantId !== "string") return;
    await sendRevonPush(`new:${event.params.orderId}`, "restaurants",
      order.restaurantId, "New order received", "Open REVON Restaurant Partner to review.",
      "restaurant_incoming", event.params.orderId);
  }
);

/** Notify customers of meaningful status transitions and riders of assignment. */
export const notifyOrderUpdates = onDocumentUpdated(
  {document: "orders/{orderId}", region: "asia-south1", maxInstances: 2},
  async (event) => {
    const before = event.data?.before.data();
    const after = event.data?.after.data();
    if (!before || !after) return;
    const id = event.params.orderId;
    const jobs: Promise<void>[] = [];
    const labels: Record<string, string> = {
      accepted: "Restaurant accepted your order",
      preparing: "Your food is being prepared",
      ready_for_pickup: "Your order is ready for pickup",
      picked_up: "Your order has been picked up",
      out_for_delivery: "Your order is out for delivery",
      delivered: "Your order has been delivered",
      rejected: "Restaurant could not accept your order",
      cancelled: "Your order was cancelled",
    };
    if (before.orderStatus !== after.orderStatus &&
        typeof after.customerId === "string" && labels[after.orderStatus]) {
      jobs.push(sendRevonPush(`status:${id}:${after.orderStatus}`, "customers",
        after.customerId, "REVON order update", labels[after.orderStatus],
        "customer_order", id));
    }
    if (before.deliveryPartnerId !== after.deliveryPartnerId &&
        typeof after.deliveryPartnerId === "string" && after.deliveryPartnerId) {
      jobs.push(sendRevonPush(`assigned:${id}:${after.deliveryPartnerId}`,
        "deliveryPartners", after.deliveryPartnerId, "New delivery assigned",
        "Open My Deliveries to view your assigned order.", "rider_delivery_assigned", id));
    }
    await Promise.all(jobs);
  }
);


// REVON rider KYC onboarding. All privileged transitions happen on the server.
const kycKinds = ["license_front", "license_back", "aadhaar_front", "aadhaar_back", "selfie"] as const;
const kycBucket = () => admin.storage().bucket();
const kycPath = (uid: string, revision: number, kind: string): string =>
  revision <= 1 ? `deliveryPartnerKyc/${uid}/${kind}.jpg` :
    `deliveryPartnerKyc/${uid}/revision_${revision}/${kind}.jpg`;
function verifiedGoogleEmail(request: {auth?: {token: {[key: string]: unknown}}}): string {
  const token = request.auth?.token;
  const email = token?.email;
  if (token?.email_verified !== true || token?.firebase == null ||
      typeof email !== "string" || email.trim().length < 5) {
    throw new HttpsError("permission-denied", "A verified Google email is required.");
  }
  return email.trim().toLowerCase();
}
const emailKey = (email: string): string => createHash("sha256").update(email).digest("hex");

export const registerDeliveryPartnerKyc = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    const email = verifiedGoogleEmail(request);
    const name = request.data?.name;
    const phone = request.data?.phone;
    if (typeof name !== "string" || name.trim().length < 2 || name.trim().length > 100 ||
        typeof phone !== "string" || !/^[6-9][0-9]{9}$/.test(phone)) {
      throw new HttpsError("invalid-argument", "Enter a valid name and 10-digit mobile number.");
    }
    const ref = db.collection("deliveryPartners").doc(uid);
    const denyRef = db.collection("deniedRiderEmails").doc(emailKey(email));
    return db.runTransaction(async (tx) => {
      const [existing, denied] = await Promise.all([tx.get(ref), tx.get(denyRef)]);
      if (denied.exists || existing.get("accountStatus") === "blocked" ||
          existing.get("kycStatus") === "denied") {
        throw new HttpsError("permission-denied", "This email is denied delivery partner registration.");
      }
      if (existing.exists) {
        return {success: true, status: existing.get("kycStatus") ||
          (existing.get("isApproved") === true ? "approved" : "pending"),
        riderReferenceId: existing.get("riderReferenceId") || ""};
      }
      const riderReferenceId = `RDP-${uid.slice(0, 12).toUpperCase()}`;
      tx.create(ref, {uid, riderReferenceId, name: name.trim(), email, phone,
        kycStatus: "uploading", kycRevision: 1, accountStatus: "active",
        isApproved: false, isOnline: false, isAvailable: false,
        createdAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp()});
      return {success: true, status: "uploading", riderReferenceId};
    });
  });

export const submitDeliveryPartnerKyc = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    const uid = request.auth?.uid;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    const email = verifiedGoogleEmail(request);
    const ref = db.collection("deliveryPartners").doc(uid);
    const rider = await ref.get();
    if (!rider.exists || rider.get("email") !== email ||
        rider.get("kycStatus") !== "uploading") {
      throw new HttpsError("failed-precondition", "Registration is not open for document submission.");
    }
    const paths: Record<string, string> = {};
    for (const kind of kycKinds) {
      const path = kycPath(uid, Number(rider.get("kycRevision") || 1), kind);
      const [metadata] = await kycBucket().file(path).getMetadata().catch(() => {
        throw new HttpsError("failed-precondition", `Missing ${kind} document.`);
      });
      if (metadata.contentType !== "image/jpeg" || Number(metadata.size) < 2000 ||
          Number(metadata.size) > 400000) {
        throw new HttpsError("failed-precondition", `Invalid ${kind} image.`);
      }
      paths[kind] = path;
    }
    await db.runTransaction(async (tx) => {
      const current = await tx.get(ref);
      if (!current.exists || current.get("kycStatus") !== "uploading") {
        throw new HttpsError("failed-precondition", "Registration state changed.");
      }
      tx.update(ref, {kycStatus: "pending", kycPaths: paths,
        kycSubmittedAt: admin.firestore.FieldValue.serverTimestamp(),
        updatedAt: admin.firestore.FieldValue.serverTimestamp()});
    });
    return {success: true, status: "pending"};
  });

export const adminGetRiderKycImage = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const uid = request.data?.partnerId;
    const kind = request.data?.kind;
    if (typeof uid !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(uid) ||
        !kycKinds.some((k) => k === kind)) {
      throw new HttpsError("invalid-argument", "Invalid rider or document type.");
    }
    const rider = await db.collection("deliveryPartners").doc(uid).get();
    const path = rider.get("kycPaths")?.[kind];
    const expected = kycPath(uid, Number(rider.get("kycRevision") || 1), kind);
    if (!rider.exists || path !== expected) {
      throw new HttpsError("not-found", "Document is not available.");
    }
    const [bytes] = await kycBucket().file(expected).download();
    if (bytes.length > 400000) throw new HttpsError("resource-exhausted", "Document too large.");
    return {success: true, mimeType: "image/jpeg", base64: bytes.toString("base64")};
  });

export const adminReviewDeliveryPartnerKyc = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const uid = request.data?.partnerId;
    const decision = request.data?.decision;
    const reason = request.data?.reason;
    if (typeof uid !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(uid) ||
        !["approved", "denied"].includes(decision) ||
        (decision === "denied" && (typeof reason !== "string" || reason.trim().length < 5 || reason.length > 500))) {
      throw new HttpsError("invalid-argument", "Invalid review decision or reason.");
    }
    const ref = db.collection("deliveryPartners").doc(uid);
    return db.runTransaction(async (tx) => {
      const rider = await tx.get(ref);
      if (!rider.exists || rider.get("uid") !== uid || rider.get("kycStatus") !== "pending") {
        throw new HttpsError("failed-precondition", "Only pending applications can be reviewed.");
      }
      const paths = rider.get("kycPaths") || {};
      if (kycKinds.some((k) => paths[k] !== kycPath(uid, Number(rider.get("kycRevision") || 1), k))) {
        throw new HttpsError("failed-precondition", "KYC document references incomplete.");
      }
      const email = rider.get("email");
      if (typeof email !== "string") throw new HttpsError("failed-precondition", "Email missing.");
      const denyRef = db.collection("deniedRiderEmails").doc(emailKey(email));
      if (decision === "denied") {
        tx.set(denyRef, {uid, deniedAt: admin.firestore.FieldValue.serverTimestamp(),
          reason: reason.trim(), reviewedBy: request.auth!.uid});
      }
      tx.update(ref, {kycStatus: decision, accountStatus: "active",
        isApproved: decision === "approved",
        isOnline: false, isAvailable: false,
        denialReason: decision === "denied" ? reason.trim() : "",
        kycReviewedAt: admin.firestore.FieldValue.serverTimestamp(),
        kycReviewedBy: request.auth!.uid,
        updatedAt: admin.firestore.FieldValue.serverTimestamp()});
      return {success: true, partnerId: uid, status: decision};
    });
  });


/**
 * Super Admin rider account control and KYC resubmission permission.
 * Denied riders can retry ONLY when explicitly allowed by Super Admin.
 * Previously approved documents are immutable even after suspension/revocation.
 */
export const adminManageRiderAccess = onCall(
  {enforceAppCheck: false, maxInstances: 2}, async (request) => {
    await requireActiveSuperAdmin(request.auth?.uid);
    const uid = request.data?.partnerId;
const action = request.data?.action;
const reason = request.data?.reason;
const durationHours: number = request.data?.durationHours;
    if (typeof uid !== "string" || !/^[A-Za-z0-9_-]{1,128}$/.test(uid) ||
        !["block", "suspend", "reinstate", "approve", "allow_resubmission"].includes(action) ||
        typeof reason !== "string" || reason.trim().length < 5 || reason.length > 500 ||
        (action === "suspend" && (!Number.isInteger(durationHours) || durationHours < 1 || durationHours > 720))) {
      throw new HttpsError("invalid-argument", "Invalid rider action, reason, or suspension duration (1–720 hours).");
    }
    const ref = db.collection("deliveryPartners").doc(uid);
    return db.runTransaction(async (tx) => {
      const rider = await tx.get(ref);
      if (!rider.exists || rider.get("uid") !== uid) {
        throw new HttpsError("not-found", "Rider not found.");
      }
      const kyc = rider.get("kycStatus");
      const email = rider.get("email");
      if (typeof email !== "string") throw new HttpsError("failed-precondition", "Rider email missing.");
      const denyRef = db.collection("deniedRiderEmails").doc(emailKey(email));
      const denied = await tx.get(denyRef);
      const revision = Number(rider.get("kycRevision") || 1);
      if (action === "allow_resubmission") {
        if (kyc !== "denied") {
          throw new HttpsError("failed-precondition", "Only denied KYC can be resubmitted.");
        }
        if (rider.get("accountStatus") === "blocked") {
          throw new HttpsError("failed-precondition", "Unblock rider before allowing resubmission.");
        }
        if (!Number.isSafeInteger(revision) || revision < 1 || revision >= 10) {
          throw new HttpsError("failed-precondition", "Manual support required for further attempts.");
        }
        tx.update(ref, {kycStatus: "uploading", kycRevision: revision + 1,
          kycPaths: admin.firestore.FieldValue.delete(), isApproved: false,
          isOnline: false, isAvailable: false, denialReason: "",
          updatedAt: admin.firestore.FieldValue.serverTimestamp()});
        if (denied.exists) tx.delete(denyRef);
      } else if (action === "approve" || action === "reinstate") {
        // Approval of denied KYC is an explicit Super Admin override.
        // The original submitted documents must still exist.
        if (!["approved", "denied"].includes(kyc) || !rider.get("kycPaths")) {
          throw new HttpsError("failed-precondition", "A complete reviewed KYC is required.");
        }
        tx.update(ref, {kycStatus: "approved", accountStatus: "active",
          suspendedUntil: admin.firestore.FieldValue.delete(),
          isApproved: true, isOnline: false, isAvailable: false, denialReason: "",
          updatedAt: admin.firestore.FieldValue.serverTimestamp()});
        if (denied.exists) tx.delete(denyRef);
      } else {
        const expiry = action === "suspend" ?
          admin.firestore.Timestamp.fromMillis(Date.now() + durationHours * 3600000) :
          admin.firestore.FieldValue.delete();
        tx.update(ref, {accountStatus: action === "block" ? "blocked" : "suspended",
          suspendedUntil: expiry, isApproved: false, isOnline: false, isAvailable: false,
          updatedAt: admin.firestore.FieldValue.serverTimestamp()});
      }
      const audit = db.collection("riderAdminAudit").doc();
      tx.create(audit, {partnerId: uid, action, reason: reason.trim(),
        previousKycStatus: kyc, previousAccountStatus: rider.get("accountStatus") || "active",
        ...(action === "suspend" ? {durationHours} : {}),
        performedBy: request.auth!.uid,
        createdAt: admin.firestore.FieldValue.serverTimestamp()});
      return {success: true, partnerId: uid, action};
    });
  });


/**
 * Automatic suspension expiry. Scheduled every 5 minutes, so reinstatement
 * may occur a few minutes after the exact expiry timestamp.
 * Requires Firebase Blaze plan / Cloud Scheduler.
 */
export const releaseExpiredRiderSuspensions = onSchedule(
  {schedule: "every 5 minutes", timeZone: "Asia/Kolkata", maxInstances: 1},
  async () => {
    const now = admin.firestore.Timestamp.now();
    const expired = await db.collection("deliveryPartners")
      .where("suspendedUntil", "<=", now)
      .limit(100)
      .get();
    for (const doc of expired.docs) {
      await db.runTransaction(async (tx) => {
        const fresh = await tx.get(doc.ref);
        if (!fresh.exists || fresh.get("accountStatus") !== "suspended") return;
        const until = fresh.get("suspendedUntil") as admin.firestore.Timestamp | undefined;
        if (!until || until.toMillis() > Date.now()) return;
        const approvedKyc = fresh.get("kycStatus") === "approved";
        tx.update(doc.ref, {
          accountStatus: "active", isApproved: approvedKyc,
          isOnline: false, isAvailable: false,
          suspendedUntil: admin.firestore.FieldValue.delete(),
          updatedAt: admin.firestore.FieldValue.serverTimestamp(),
        });
        tx.create(db.collection("riderAdminAudit").doc(), {
          partnerId: doc.id, action: "auto_reinstate",
          reason: "Timed suspension expired", performedBy: "system:scheduler",
          previousAccountStatus: "suspended", previousKycStatus: fresh.get("kycStatus") || "",
          createdAt: admin.firestore.FieldValue.serverTimestamp(),
        });
      });
    }
  });
