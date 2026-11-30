Revon Food App — MVP readiness checklist
Last audited: 2026-11-30

Legend: [x] Done  [~] Partial  [ ] Not started

──────────────────────────────────────────────────
OVERALL MVP READINESS: ~30%
──────────────────────────────────────────────────

1. Customer app (~45%)

MVP

[x] Sign-up/login — Google sign-in via Credential Manager + Firebase Auth
[~] Profile — name edit, email (read-only), phone number (format-validated, not OTP-verified). Missing: phone OTP verification, Apple sign-in
[~] Address management — GPS location, address search (Geocoder), saved places with nicknames, coordinate entry for testing. Missing: map-pin drag (requires working Maps API key), proper address book UI
[~] Restaurant discovery — nearby list within 5 km by straight-line distance, shows rating/cuisine/delivery time. Missing: text search, filters (cuisine, rating, veg/non-veg, delivery time), sorting
[~] Menu — items listed with name, description, price, veg/non-veg badge, availability. Missing: variants, add-ons, item notes, item photos
[~] Cart — add/remove items, quantity adjustment, persistent via CartStorage. Missing: coupon/promo codes, fee breakdown UI (delivery fee calculated but no tax/platform fee shown separately)
[~] Payments — Cash on Delivery only. Missing: UPI, cards, wallets, net banking (no payment gateway integrated)
[x] Order placement — via placeOrder Cloud Function with server-side validation
[~] Live order tracking — real-time status updates via Firestore snapshot listener, 7-step progress tracker. Missing: rider location on map, ETA display
[~] Push notifications — FCM token registration, notification display via RevonMessagingService. Missing: SMS notifications, per-stage notification content
[x] Order history — list with restaurant name, date, status, items, total; tap to view details
[x] Order cancellation — cancel before preparation starts, via cancelCustomerOrder Cloud Function
[x] Delivery OTP — customer generates 6-digit OTP, shares with rider for delivery confirmation
[ ] Reorder, invoice download
[ ] Ratings and reviews (restaurant, food, rider)
[ ] Help/support chat, order issues, refund requests
[ ] Call/chat with rider (masked numbers)

Phase 2

[ ] Scheduled orders, group orders, favorites
[ ] Loyalty/referral programs, subscription plan
[ ] Personalized recommendations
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

3. Restaurant app / dashboard (~35%)

MVP

[~] Onboarding — registration with name, owner name, phone, address, cuisine, GPS location picker. Missing: FSSAI/GST/licence upload, bank account, KYC
[ ] Menu management — NO menu CRUD exists in the app or backend. Menu items are read-only from Firestore. This is a critical blocker: restaurants cannot add/edit their own menu
[~] Restaurant open/close — toggle on dashboard (updates isOpen in Firestore directly). Missing: item-level stock on/off, working hours
[~] New-order alerts — FCM push notification on new orders. Missing: loud sound, repeat until accepted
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

5. Backend and core systems (~40%)

[x] Order state machine — placed → accepted → preparing → ready_for_pickup → picked_up → out_for_delivery → delivered + cancelled/rejected
[x] Dispatch engine — nearest rider assignment, rejection quota (3/day), miss quota (10/day), offer expiry, re-dispatch on reject/timeout, blocks offered riders from double-assignment
[~] Real-time location — GPS upload from rider (updateDeliveryGps). Missing: ETA calculation, location shared to customer
[~] Pricing engine — delivery fee = ₹25 base + ₹5/km after 2 km (via Google Routes API road distance), platform fee exists in code. Missing: surge pricing, configurable tax rates, discount engine
[ ] Payment gateway integration — COD only, no Razorpay/Stripe/Cashfree, no webhooks, no refunds, no split settlements
[~] Notifications — FCM for all three apps (customer, restaurant, rider). Missing: SMS, WhatsApp, email
[~] Maps and geocoding — Google Routes API for road distance, Geocoder for address lookup. Missing: geofencing
[ ] Search and ranking, caching (Redis), media storage/CDN
[~] Fraud prevention — dispatch quota prevents reject/miss abuse. Missing: fake order detection, COD abuse, coupon abuse, GPS spoofing detection
[ ] Rate limiting, queueing for peak hours

6. Legal, compliance and business (India context) — 0%

[ ] Company registration, GST, FSSAI requirement for restaurants
[ ] Terms of service, privacy policy, refund and cancellation policies, rider agreement
[ ] Data protection compliance (DPDP Act), consent handling
[ ] Payment compliance (PCI-DSS via gateway, RBI guidelines)
[ ] Gig-worker/rider insurance and labour regulations
[ ] Invoice and tax (TCS/GST) handling

7. Quality, security and operations (~15%)

[~] Security — HTTPS via Firebase, Firebase Auth token-based auth, Firestore security rules (assumed). Missing: OWASP audit, encrypted sensitive data at rest, rate limiting
[ ] Testing — no unit, integration, or load tests
[ ] Monitoring and alerting (Sentry, Grafana, logs), crash reporting
[ ] CI/CD, staging environment, database backups, disaster recovery
[ ] Analytics (Mixpanel, Firebase, etc.)
[ ] Customer support operations and escalation process
[ ] App store and Play Store compliance (location permission justification, privacy labels)
[ ] Pilot launch in one area before scaling

──────────────────────────────────────────────────
TOP 5 BLOCKERS before any real-world testing
──────────────────────────────────────────────────

1. Menu management — restaurants have no way to create/edit menu items. Without this, the entire ordering flow is dead.
2. Payment gateway — COD-only is risky for MVP. At minimum, UPI (India's dominant method) is expected.
3. Maps API key — currently rejected by Google for the restaurant app (SHA-1 / package restriction mismatch). Customer app has no Maps key at all.
4. Legal basics — terms of service, privacy policy, and refund policy are non-negotiable for Play Store listing.
5. No test suite — zero automated tests across all four apps and the backend.