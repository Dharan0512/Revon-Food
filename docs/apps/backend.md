# Backend: Cloud Functions for `revon-eeb87`

## Where the source is (important)

| What | Where | Notes |
|---|---|---|
| **Live source** | `~/revon-live-deploy/functions` | **On this PC only.** Matches what is deployed. Deploy from here. |
| Firebase CLI that can deploy | `~/revon-live-deploy/cli` (firebase-tools 15) | Run `./cli/node_modules/.bin/firebase`. |
| Backups before each deploy | `~/revon-live-backup-2026-11-30`, `~/revon-live-backup-2026-12-01` | Function list and settings, source zips, Firestore and Storage rules, indexes. |
| Menu & Inventory add-on (in the repo) | `RevonRestaurantPartner/backend/` | Source, tests, emulator harness, `DEPLOY.md`. |
| Old reference copy | `RevonDeliveryPartner/BACKEND_REFERENCE_index.ts` | Out of date. Never deploy it. |

**The live source is in no git repository.** Before changing the backend:
1. Make sure `~/revon-live-deploy/functions` still matches what is deployed: compare it with a fresh download.
2. Copy changed add-on files from `RevonRestaurantPartner/backend/src/` into it.
3. Build there with `npx tsc`.

`~/revon-live-deploy/functions/src` holds `index.ts` (49 original functions, with the `placeOrder` patch), `menuInventory.ts` and `menuInventoryFunctions.ts` (the add-on). That is 59 functions in total.

## Deploying

1. Make a fresh backup (function list, source, rules). See the backup script pattern below.
2. Dry run: `firebase deploy --project revon-eeb87 --non-interactive --dry-run --only functions:a,functions:b`.
3. Deploy **only the functions named**. Never deploy everything. **Never use `--force`** unless the user approves (it is needed only when adding a function that retries).
4. Afterwards, compare with the backup:
   - still 59 functions, and only the named ones changed;
   - `placeOrder` settings and its secret `REVON_ROUTES_API_KEY` unchanged;
   - rules unchanged;
   - signed-out calls are refused;
   - no errors in `firebase functions:log`.

Rules for specific functions:
- **`placeOrder` takes real orders.** Its patch adds `reserveOrderStock(...)` inside its transaction. Deploying `placeOrder` from a copy without that patch would stop stock deduction.
- **These 8 functions use the dish serving times and must be deployed together:** `getRestaurantMenu, saveMenuItem, adjustMenuStock, setMenuItemsAvailability, setMenuItemsCategory, refreshMenuAvailability, restoreStockOnOrderEnd, placeOrder`.
- A firebase-tools 13 deploy fails on Node 24; use the CLI in `~/revon-live-deploy/cli`.

**Reading live data or source without changing anything:** a small Node script can load the CLI's own login from `RevonRestaurantPartner/backend/node_modules/firebase-tools/lib`: call `auth.setActiveAccount(options, auth.getGlobalDefaultAccount())`, then `requireAuth`, then use the `apiv2.Client`. Use it only for read-only API calls, and never print the token.

## Deploy history

| Date | What |
|---|---|
| 2026-11-30 | 10 menu and stock functions added, `placeOrder` patched, 1 Firestore index added (`stockAdjustments`: `itemId` + `createdAt` desc) |
| 2026-12-01 | Midnight serving time: the 8 functions above |

## Menu & Inventory module (`RevonRestaurantPartner/backend/src/menuInventory.ts`)

**Callables:** `getRestaurantMenu`, `saveMenuItem`, `uploadMenuItemImage`, `archiveMenuItem`, `adjustMenuStock`, `setMenuItemsAvailability`, `setMenuItemsCategory`, `getStockHistory`.

**Background functions:**
- `restoreStockOnOrderEnd`: a Firestore trigger that retries on failure. It puts stock back once when an order is cancelled or rejected (the order's `stockState` goes from `deducted` to `restored`).
- `refreshMenuAvailability`: runs every 5 minutes and updates `isAvailable` for restaurants with `hasScheduledMenu`.

**Rules the code follows:**
- **Ownership:** every function checks `ownerUid` and `isApproved`, inside the transaction for writes.
- **Prices:** `price` is what the customer pays (`discountedPrice ?? listPrice`).
- **Availability:** `isAvailable` is derived. `manuallyEnabled` is the partner's switch.
- **Stock:** `trackStock: false` means sold without a limit (older dishes start like this). `soldQuantity` resets to 0 whenever the partner sets an exact quantity.
- **Serving times (`MEAL_WINDOWS`, India time):**
  - breakfast 7–11, lunch 11–16, dinner 18–23, midnight 23–7;
  - a window whose start is later than its end runs past midnight;
  - nothing covers 16–18.
  - The app labels in `MenuModels.kt` must match these keys.
- **Delete** moves the dish to `archivedMenuItems`, because the customer app lists every document in `menuItems`.
- **Images:** JPEG of at most 400 KB, stored at `menuImages/{restaurantId}/{uuid}.jpg` and served through a download-token URL.
- **Emulator compatibility:** import `FieldValue` and `Timestamp` from `firebase-admin/firestore`. `admin.firestore.FieldValue` is undefined in the functions emulator.

## Other live functions (by app)

- **Customer:** `placeOrder`, `getDeliveryQuote` (Google Routes road distance; fee = ₹25 + ₹5 per km after 2 km; at most 5 km), `cancelCustomerOrder`, `requestDeliveryOtp`, `registerCustomerFcmToken`.
- **Restaurant:** `submitRestaurantRegistration`, `setRestaurantOpenStatus`, `getRestaurantOrders`, `acceptRestaurantOrder`, `rejectRestaurantOrder`, `startPreparingOrder`, `markOrderReadyForPickup`, `registerRestaurantFcmToken`.
- **Rider:**
  - KYC and status: `registerDeliveryPartnerKyc`, `submitDeliveryPartnerKyc`, `setDeliveryPartnerOnlineStatus`, `updateDeliveryGps`, `registerDeliveryFcmToken`;
  - deliveries: `getMyDeliveryOrders`, `getRiderDeliveryDetails`, `getAvailableDeliveryOrders`, `acceptDeliveryOrder`, `rejectDeliveryOffer`, `unableToPickupDelivery`, `confirmDeliveryPickup`, `startDeliveryJourney`, `completeDeliveryOrder`;
  - automatic dispatch: `runDeliveryDispatch` (scheduled), `dispatchOfferDeadline` (task queue), `queueReadyDelivery` and `releaseLosingOffers` (triggers), `releaseExpiredRiderSuspensions` (scheduled).
- **Admin:** `verifySuperAdmin` and `admin*` functions (restaurants, riders, KYC images, orders, customers).
- **Notifications:** `notifyRestaurantNewOrder`, `notifyOrderUpdates`. Tokens are stored at `{collection}/{uid}/notificationTokens/{sha256(token)}`, and stale ones are deleted after a failed send.

## Tests and emulators (`RevonRestaurantPartner/backend`)

- `npm test`: Firestore and Storage emulators plus 25 tests that run the real order functions with the patch applied.
- **The harness** (`scripts/make-harness.mjs`) builds `.harness/` from an `index.ts`:
  - default: the old reference copy;
  - `REVON_INDEX_TS=<path>`: any other copy. To test against live, use the **unpatched** live `index.ts`, `src/index.ts` from `~/revon-live-backup-2026-11-30/source-setRestaurantOpenStatus.zip`. The patch script refuses a file that is already patched.
- `scripts/apply-place-order-patch.mjs <index.ts> [--write]` applies the `placeOrder` patch and keeps a `.bak`.
- **To run all emulators** (Auth, Functions, Firestore, Storage) for on-device tests:
  1. build the harness;
  2. replace `admin.firestore.FieldValue` / `Timestamp` with `require("firebase-admin/firestore")` in `.harness/lib/index.js`;
  3. run `node_modules/.bin/firebase emulators:start --config firebase.emulator.json --project demo-revon`.
- **Versions are pinned** to firebase-functions `^6.1.0` and firebase-tools 13.35. The emulator in that CLI cannot run functions v7, and newer CLIs need Java 21. The live backend uses functions 7 and admin 13.
- `firebase.emulator.json` and `emulator-only.*.rules` are for local tests only. **Never deploy them.**
- The functions emulator needs `.harness/.secret.local` with values for `REVON_OTP_SIGNING_KEY` (at least 32 characters) and `REVON_ROUTES_API_KEY`. `npm run harness` writes short placeholders; replace the OTP key when testing OTP.
