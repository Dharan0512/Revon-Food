# Delivery Partner (rider) app: `RevonDeliveryPartner/`

Package `com.revon.revondeliverypartner`. AGP 9.4.1, compileSdk 37, minSdk 24, targetSdk 37. About 1,100 lines of Kotlin.

**Not changed or tested in Claude sessions so far.** Everything below comes from reading the code; verify before relying on it.

## Screens

| File | What |
|---|---|
| `MainActivity` | Google sign-in, then routes by `deliveryPartners/{uid}`: register, waiting for approval, or dashboard. |
| `RiderRegistrationActivity` | Name, phone, vehicle, emergency contact; 5 KYC photos (licence front/back, Aadhaar front/back, selfie). |
| `RiderDashboardActivity` | Online/offline (`setDeliveryPartnerOnlineStatus`), live listener on `deliveryPartners/{uid}`, summary from `getMyDeliveryOrders`, starts the location service. |
| `RiderOrdersActivity` | Active and delivered lists, from `getMyDeliveryOrders`. |
| `RiderOrderDetailActivity` | `getRiderDeliveryDetails`; pickup → start journey → complete with the customer's OTP (`completeDeliveryOrder`); opens Google Maps directions. |
| `RiderLocationService` | Foreground service: high-accuracy location about every 15 seconds, sent with `updateDeliveryGps`. |
| `RevonRiderMessagingService` | FCM; registers with `registerDeliveryFcmToken`. |
| `RiderApi.kt` | Small helper: `RiderApi.call(name, data)` for `asia-south1` callables, plus map and row parsing. |

**KYC photos:**
- compressed to JPEG of 2–400 KB in the app, then uploaded straight to Storage;
- path: `deliveryPartnerKyc/{uid}/{kind}.jpg`, or `deliveryPartnerKyc/{uid}/revision_{n}/{kind}.jpg` after the admin asks for new documents;
- the live Storage rules allow these uploads only while `kycStatus == "uploading"`;
- `submitDeliveryPartnerKyc` checks every file's type and size.

## How delivery works (server side)

- When an order becomes `ready_for_pickup`, the dispatcher offers it to the nearest available rider whose GPS is less than 30 seconds old. The offer expires; rejections and misses are counted (3 and 10 per day). Riders over the limit go offline.
- **There is no manual accept step in the app:** orders are assigned automatically.
- **The rider cannot create the delivery OTP.** The customer requests it.

## Notes from the original README (`README_START_HERE.md`)

- `getMyDeliveryOrders` returns at most 50 orders, in no particular order, so history is incomplete.
- Earnings and payouts are not shown, because the backend has no data for them.
- Tracking starts from the dashboard. If Android kills the app, the rider may stay `isOnline` while the dispatcher ignores their stale GPS.
- `BACKEND_ADDON_getRiderDeliveryDetails.ts` is that function's source; it is already deployed.

## Gaps (see checklist.md)

Bank details, cash-on-delivery settlement, photo proof of delivery, a "reached restaurant" step, earnings, call or chat with customer and restaurant, and automated tests.
