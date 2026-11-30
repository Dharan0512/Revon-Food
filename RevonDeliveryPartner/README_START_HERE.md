# REVON Delivery Partner — integrated Android source

This project is based on the **RevonDeliveryPartner** project embedded in your uploaded RevonCustomer(1).zip, not a newly named Firebase application. Your original MainActivity, RiderRegistrationActivity, KYC upload, google-services.json, Gradle and resources are preserved. Rider dashboard and delivery modules are replaced/added.

## Features
- Google login, KYC registration and Super Admin approval gating (existing tested code)
- Rider dashboard, online/offline with fresh GPS validation
- Android location foreground service with notification, ~15-second location heartbeats while online
- Secure FCM token registration and data-only assignment notifications
- Assigned deliveries, delivery history, pickup confirmation, unable-to-pickup, journey start, customer OTP completion
- Google Maps navigation from order details when an address is available

## REQUIRED BACKEND CHANGE
Your existing `getMyDeliveryOrders` callable intentionally returns only a limited summary, and Firestore rules prohibit rider reads of `/orders`. To show pickup/drop address and items securely, **append `BACKEND_ADDON_getRiderDeliveryDetails.ts` to `functions/src/index.ts` and deploy that function**. Do not deploy the backend reference file from this ZIP blindly. The Android app degrades to summary details until this function is deployed.

## Android steps
1. Backup your current project, then open this `RevonDeliveryPartner` folder in Android Studio.
2. Keep `app/google-services.json` matched to the same Firebase project and package. Sync Gradle.
3. Deploy the add-on Cloud Function separately if you want full order addresses/items.
4. Run on an Android phone with precise location and notification permission. Start online from the dashboard; Android displays a persistent location tracking notification.
5. Have the restaurant mark an order ready for pickup; the backend assigns the nearest eligible rider. Use My Deliveries, then Confirm Pickup -> Start Journey -> Complete with OTP obtained from the customer app.

## Important limitations before production
- This is a **source-code integration build, not a compiled/tested APK**. Android build and device integration testing are still required.
- Backend `getMyDeliveryOrders` returns up to 50 orders, unsorted. Delivery History is therefore only a recent subset, not complete historical accounting.
- The supplied backend does not expose rider earnings or payout calculation; **no fabricated earnings** are displayed.
- No persistent background-location permission is requested: tracking starts from the visible dashboard using an Android foreground service. If Android kills the process, Firebase may retain `isOnline=true` even though the dispatcher excludes GPS older than 30 seconds. Production needs a backend stale-rider offline/availability reconciliation task.
- `getMyDeliveryOrders` only returns assigned orders; there is no rider manual accept step in the current backend.
- FCM is best-effort. Riders should open My Deliveries when push delivery is missed.
- Google Maps uses textual address if available. Improve with verified restaurant pickup coordinates and customer delivery pin before launch.
- Firestore and Storage security rules provided by the user remain unchanged; order mutations use authorized Cloud Functions only.
- OTP must be requested by the authenticated customer app; rider cannot generate it.
- Background location behavior differs by device and Android version; verify with locked-screen tests and battery optimization settings.
