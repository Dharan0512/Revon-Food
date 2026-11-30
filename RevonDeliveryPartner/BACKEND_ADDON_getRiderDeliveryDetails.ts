
/** Rider-only delivery details; never grant riders direct Firestore orders read. */
export const getRiderDeliveryDetails = onCall(
  {region: "asia-south1", enforceAppCheck: false, maxInstances: 2},
  async (request) => {
    const uid = request.auth?.uid;
    const orderId = request.data?.orderId;
    if (!uid) throw new HttpsError("unauthenticated", "Sign in first.");
    if (typeof orderId !== "string" || !/^[A-Za-z0-9_-]{1,250}$/.test(orderId))
      throw new HttpsError("invalid-argument", "Invalid order ID.");
    const rider = await db.collection("deliveryPartners").doc(uid).get();
    if (!rider.exists || rider.get("uid") !== uid || rider.get("isApproved") !== true ||
        rider.get("kycStatus") !== "approved" ||
        ["blocked", "suspended"].includes(rider.get("accountStatus")))
      throw new HttpsError("permission-denied", "Approved rider required.");
    const order = await db.collection("orders").doc(orderId).get();
    if (!order.exists || order.get("deliveryPartnerId") !== uid)
      throw new HttpsError("permission-denied", "Delivery not assigned to you.");
    const restaurantId = order.get("restaurantId");
    const restaurant = typeof restaurantId === "string" ?
      await db.collection("restaurants").doc(restaurantId).get() : null;
    return {
      success: true, orderId,
      restaurantName: order.get("restaurantName") || "",
      pickupAddress: restaurant?.get("address") || "",
      deliveryAddress: order.get("deliveryAddress") || "",
      deliveryLocation: order.get("deliveryLocation") || null,
      items: order.get("items") || [],
      paymentMethod: order.get("paymentMethod") || "",
      paymentStatus: order.get("paymentStatus") || "",
      total: order.get("total") || 0,
      orderStatus: order.get("orderStatus") || "",
      deliveryStatus: order.get("deliveryStatus") || "",
    };
  }
);
