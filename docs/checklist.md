Revon Food App — MVP readiness checklist
Last audited: 2026-12-01 (sections 1, 3, 5 and 7 and the blockers; sections 2, 4 and 6 as of 2026-11-30)

Legend: [x] Done  [~] Partial  [ ] Not started

──────────────────────────────────────────────────
OVERALL MVP READINESS: ~34% (average of the seven section estimates)
──────────────────────────────────────────────────

1. Customer app (~55%)

MVP

[x] Sign-up/login — Google sign-in via Credential Manager + Firebase Auth
[~] Profile — name edit, email (read-only), phone number (format-validated, not OTP-verified). Missing: phone OTP verification, Apple sign-in
[~] Address management — GPS location, address search (Geocoder), map pin (OpenStreetMap, no Maps key needed), saved places with nicknames, coordinate entry for testing, last full address remembered per place. Missing: structured address book (house, street, landmark fields)
[x] Restaurant discovery — nearby list within 5 km by straight-line distance; search of dishes, restaurants and cuisines with suggestions and recent searches; filters (open, pure veg, offers, cuisine, price, rating, delivery time) and sorting. Rating and time options appear only when restaurants have that data
[~] Menu — dish photos, price and offers, veg/non-veg/egg mark, live stock ("Only N left", sold out), category tabs, menu search, dish details. Variants and add-ons are shown but cannot be ordered. Missing: ordering variants and add-ons, item notes, reason shown when a dish is outside its serving hours
[~] Cart — quantities limited to stock, live price and availability checks, remove with undo, offer savings, prompt before another restaurant replaces the cart, bill with delivery fee at checkout. Missing: coupon/promo codes. No tax is charged; platform fee is ₹0
[~] Payments — Cash on Delivery only. Missing: UPI, cards, wallets, net banking (no payment gateway integrated)
[x] Order placement — via placeOrder Cloud Function with server-side validation; stock is reserved in the same transaction. Not yet confirmed with a live order since stock was added
[~] Live order tracking — real-time status updates via Firestore snapshot listener, 7-step timeline, rejected and cancelled states with reason. Missing: rider location on map, ETA display
[~] Push notifications — FCM token registration, a message for each order status, in-app list of order updates. Missing: SMS notifications
[x] Order history — active and past orders with restaurant, date, status, items and total; tap to view details
[x] Order cancellation — cancel before preparation starts, via cancelCustomerOrder Cloud Function
[x] Delivery OTP — customer generates 6-digit OTP, shares with rider for delivery confirmation
[~] Reorder, invoice download — reorder puts the dishes still available into the cart. Missing: invoice download
[ ] Ratings and reviews (restaurant, food, rider)
[ ] Help/support chat, order issues, refund requests
[ ] Call/chat with rider (masked numbers)

Phase 2

[~] Scheduled orders, group orders, favorites — favourite restaurants and dishes, saved on the device. Missing: synced favourites, scheduled orders, group orders
[ ] Loyalty/referral programs, subscription plan
[~] Personalized recommendations — "Order again" and "Recommended for you" from past orders and favourites, worked out on the device
[ ] Multi-language support

2. Rider / delivery partner app (~40%)

MVP

[~] Onboarding — registration (name, phone, vehicle type, emergency contact), 5 KYC document uploads (licence front/back, aadhaar front/back, selfie) with image compression, admin review flow. Missing: bank details collection, vehicle papers
[~] Online/offline toggle — working (updates Firestore isAvailable). Missing: shift/slot management
[~] Order assignment — backend dispatch engine assigns nearest available rider, offer with expiry, reject quota. Missing: earnings preview on incoming request, pickup/drop distance in offer UI
[x] Navigation — opens Google Maps directions intent to pickup/delivery location
[~] Order status updates — picked up (confirmDeliveryPickup), start journey (startDeliveryJourney), complete delivery (completeDeliveryOrder). Missing: "reached restaurant" status
[~] Proof of delivery — OTP verification (6-digit code from customer). Missing: photo proof
[ ] Cash-on-delivery collection and settlement tracking
[~] Earnings — basic summary on dashboard. Missing: detailed earnings breakdown, incentives, payout history
[ ] Customer/restaurant call (masked), support chat
[x] Background GPS tracking — foreground service (RiderLocationService) with 15s interval, accuracy filtering, uploads via updateDeliveryGps Cloud Function

Phase 2

[ ] Training/safety content, insurance, SOS button
[ ] Heat maps of high-demand zones
[ ] Ratings and performance stats

3. Restaurant app / dashboard (~45%)

MVP

[~] Onboarding — registration with name, owner name, phone, address, cuisine, GPS location picker. Missing: FSSAI/GST/licence upload, bank account, KYC
[x] Menu management — add, edit and delete (archive) dishes; category, photo, price and offer price, veg/non-veg/egg, variants, add-ons, item code, preparation time; search, filters and bulk changes. Live on revon-eeb87. Not yet confirmed live: photo upload
[x] Stock and inventory — quantity per dish, low-stock and out-of-stock status, quick adjustments with a reason, stock history (who, when, why), deducted on order and restored on cancel or reject
[~] Availability — restaurant open/close via setRestaurantOpenStatus; dish on/off switch; dish serving times: Breakfast 7–11 am, Lunch 11 am–4 pm, Dinner 6–11 pm, Midnight 11 pm–7 am. Missing: restaurant working hours, custom times (nothing covers 4–6 pm), clear badge when a dish is outside its hours
[~] New-order alerts — FCM push notification on new orders. Bug: a refreshed token is registered to the hard-coded restaurant_001 (RevonMessagingService.kt). Missing: loud sound, repeat until accepted
[~] Accept/reject orders — IncomingOrdersActivity with accept + reject (with reason selection). Missing: set preparation time
[x] "Food ready" button — PreparingOrdersActivity marks order ready_for_pickup
[x] Live order board — four screens: Incoming, Accepted, Preparing, Ready for Pickup
[ ] Order history (past completed/cancelled orders list)
[ ] Payouts, commission statements, tax reports
[ ] Ratings/reviews view and reply
[ ] Support/dispute raising

Phase 2

[ ] POS integration, printer support (KOT)
[ ] Promotions/offers creation, analytics (top items, peak hours)
[ ] Multi-outlet management

4. Admin panel / Super Admin app (~30%)

[~] Dashboard — sections for Restaurants, Delivery Partners, Orders, Customers. Missing: live order count, GMV, active riders count, failure tracking
[x] Restaurant management — list all restaurants (paginated, with search), approve/revoke approval, view details (name, owner, cuisine, location, dates)
[x] Rider management — list by status (pending/approved/denied/suspended), KYC document review with image viewer, approve/deny KYC, approve/deny partner, suspend/unsuspend with duration
[~] Order management — list by status and month, view order details. Missing: manual assignment, order override
[x] Customer management — list all customers with name, email, phone, status
[ ] Commission, delivery fee, surge and tax configuration
[ ] Zone/service-area and delivery-radius management
[ ] Coupons, banners, campaigns, push notification tools
[ ] Refunds, disputes, complaints/ticketing
[ ] Payout and settlement management
[ ] Reports, finance reconciliation, audit logs
[ ] Role-based access for staff (single super_admin role only)

5. Backend and core systems (~45%)

[x] Order state machine — placed → accepted → preparing → ready_for_pickup → picked_up → out_for_delivery → delivered + cancelled/rejected
[x] Dispatch engine — nearest rider assignment, rejection quota (3/day), miss quota (10/day), offer expiry, re-dispatch on reject/timeout, blocks offered riders from double-assignment
[x] Menu and inventory service — 10 functions with ownership checks; stock changes are transactional, audited and safe to retry; scheduled availability refreshed every 5 minutes. Deployed 2026-11-30, Midnight hours added 2026-12-01
[~] Real-time location — GPS upload from rider (updateDeliveryGps). Missing: ETA calculation, location shared to customer
[~] Pricing engine — delivery fee = ₹25 base + ₹5/km after 2 km (via Google Routes API road distance), per-dish offer prices, platform fee exists in code (₹0). Missing: surge pricing, configurable tax rates, coupons
[ ] Payment gateway integration — COD only, no Razorpay/Stripe/Cashfree, no webhooks, no refunds, no split settlements
[~] Notifications — FCM for all three apps (customer, restaurant, rider). Missing: SMS, WhatsApp, email
[~] Maps and geocoding — Google Routes API for road distance, Geocoder for address lookup. Missing: geofencing
[~] Search and ranking, caching (Redis), media storage/CDN — on-device search over nearby menus; dish photos in Firebase Storage. Missing: server search, Redis, CDN
[~] Fraud prevention — dispatch quota prevents reject/miss abuse. Missing: fake order detection, COD abuse, coupon abuse, GPS spoofing detection
[ ] Rate limiting, queueing for peak hours

6. Legal, compliance and business (India context) — 0%

[ ] Company registration, GST, FSSAI requirement for restaurants
[ ] Terms of service, privacy policy, refund and cancellation policies, rider agreement
[ ] Data protection compliance (DPDP Act), consent handling
[ ] Payment compliance (PCI-DSS via gateway, RBI guidelines)
[ ] Gig-worker/rider insurance and labour regulations
[ ] Invoice and tax (TCS/GST) handling

7. Quality, security and operations (~20%)

[~] Security — HTTPS via Firebase, Firebase Auth token-based auth. Firestore and Storage rules reviewed 2026-11-30: clients cannot write restaurants, menu items or orders. App Check is off. Missing: OWASP audit, encrypted sensitive data at rest, rate limiting
[~] Testing — 25 backend tests for menu and stock; 16 customer and 12 restaurant on-device flow tests on local Firebase emulators; unit tests for both apps. Missing: rider and admin app tests, tests for the rest of the backend, load tests, physical phones
[ ] Monitoring and alerting (Sentry, Grafana, logs), crash reporting
[~] Version control — all four apps are on GitHub. The full live backend source is not: it is only in ~/revon-live-deploy/functions on one PC. Deploying placeOrder from an older copy would stop stock deduction
[ ] CI/CD, staging environment, database backups, disaster recovery
[ ] Analytics (Mixpanel, Firebase, etc.)
[ ] Customer support operations and escalation process
[ ] App store and Play Store compliance (location permission justification, privacy labels)
[ ] Pilot launch in one area before scaling

──────────────────────────────────────────────────
TOP 5 BLOCKERS before any real-world testing
──────────────────────────────────────────────────

1. Live end-to-end check — place, cancel and reject a real order and confirm stock goes down and comes back; upload a dish photo. Tested only on emulators so far.
2. Payment gateway — COD-only is risky for MVP. At minimum, UPI (India's dominant method) is expected.
3. Restaurant order alerts — a refreshed push token is registered to the hard-coded restaurant_001, so other restaurants can miss new orders.
4. Maps API key — rejected by Google for the restaurant app when last checked on 2026-11-30 (SHA-1 / package restriction mismatch). The customer app uses OpenStreetMap and needs no key.
5. Legal basics — terms of service, privacy policy, and refund policy are non-negotiable for Play Store listing.

──────────────────────────────────────────────────
RESOLVED SINCE 2026-11-30
──────────────────────────────────────────────────

[x] Menu management — restaurants can create and edit their menu, with stock and serving times (was blocker 1)
[~] Test suite — automated tests now cover the customer app, the restaurant menu module and the menu backend (was blocker 5)
[x] Customer app redesign — new design system and every screen rebuilt
