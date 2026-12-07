# Restaurant Partner app: `RevonRestaurantPartner/`

Package `com.revon.revonrestaurantpartner`. AGP 9.4.1 (built-in Kotlin), compileSdk 37, minSdk 24, targetSdk 37. The release build has R8 enabled.

Original screens use a hard-coded dark palette (`#101010` background, `#1D1D1D` cards, `#FDD103` yellow). The Menu & Inventory screens use the same colours through `colors.xml` (`menu_*`) and the theme `Theme.RevonRestaurantPartner.Menu`.

## Screens

| Activity | What |
|---|---|
| `MainActivity` | Google sign-in, then checks ownership: `restaurants where ownerUid == uid`, from the server. Exactly one approved restaurant → "Open Dashboard". Also registers the push token. |
| `RestaurantRegistrationActivity`, `RestaurantLocationPickerActivity` | Apply as a restaurant (`submitRestaurantRegistration`) and pick the location on a map (needs a Maps key). |
| `RestaurantDashboardActivity` | Open/close (`setRestaurantOpenStatus`), counts, buttons to the order board and to Menu & Inventory. |
| `IncomingOrdersActivity`, `AcceptedOrdersActivity`, `PreparingOrdersActivity`, `ReadyForPickupOrdersActivity` | The order board, all through `getRestaurantOrders` plus `acceptRestaurantOrder`, `rejectRestaurantOrder`, `startPreparingOrder`, `markOrderReadyForPickup`. |
| `MenuInventoryActivity` | Dish list with summary cards, search, filters, pages of 20, quick −/+ stock, bulk actions. |
| `DishEditorActivity` | Add or edit a dish: photo, prices, food type, stock, threshold, availability switch, serving times, variants, add-ons. |
| `InventoryHistoryActivity` | Stock history filtered by dish and date range. |

Every screen receives the restaurant through the `restaurantId` extra, checks its format, and leaves authorization to the server.

## Menu & Inventory code

- **`MenuApi.kt`:** the callables (see backend.md); `newRequestId()` makes retries safe; readable error messages. A function that isn't deployed returns `NOT_FOUND`, shown as "not available on the server yet".
- **`MenuModels.kt`:** `Dish`, `StockStatus`, `FoodType`, `StockFilter`, `MenuRules` (pure, unit-tested).
  - `MealWindow` keys and labels **must match the server's `MEAL_WINDOWS`**: `breakfast` (7–11 am), `lunch` (11 am–4 pm), `dinner` (6–11 pm), `midnight` (11 pm–7 am). The server rejects any other key.
- **`DishAdapter.kt`, `MenuUi.kt`, `ImageCompressor.kt`:** list rows, shared screen helpers, image compression to JPEG of at most 400 KB (uploaded as base64 through `uploadMenuItemImage`).
- **Rules in the editor:**
  - stock is set only when a dish is created; afterwards it changes only through recorded adjustments;
  - creating a dish uses one request ID, so a retry cannot create it twice;
  - unsaved changes trigger a "Discard changes?" prompt.

## Push notifications

- `RevonMessagingService` shows order notifications.
- `PartnerSession.kt` (added 2026-12-05): `MainActivity` saves `{uid, restaurantId}` when exactly one approved restaurant is verified, and clears it otherwise. A refreshed token (`onNewToken`) is registered for that restaurant, only while the same user is signed in.
- This fixed a bug where refreshed tokens were registered to a hard-coded `restaurant_001`. **Phones need the new build and must open the app once.**

## Known issues

- **No sign-out button.** Switching Google accounts on a phone leaves the old restaurant's token registered until Firebase drops it.
- **No order history** for past orders, and the app doesn't send a preparation time.
- **The dish list badge** stays "In Stock" when a dish is outside its serving times; only small orange text shows "Outside serving hours".
- **Maps key:** the Google Maps key for the location picker was rejected (SHA-1 or package restriction) when last checked on 2026-11-30.
- **Lint:** one older error in `activity_restaurant_location_picker.xml` (`android:tint` should be `app:tint`).

## Tests

- **Unit:** `MenuRulesTest.kt` (8 tests) and `PartnerSessionTest.kt` (4 tests).
- **On device (`MenuInventoryFlowTest.kt`, 14 tests, on emulators):**
  - covers list and summary, quick stock, stock dialog and history, disable/re-enable, bulk actions, delete, add with image, edit and unsaved changes, paging, stored image, dashboard and order screens, the Midnight option, push-token registration;
  - signs in to the Auth emulator with a fake Google credential;
  - helpers: `setOwner(uid, approved)`, `tokens()`.
- **Backend:** see backend.md (`npm test`, 25 tests).
