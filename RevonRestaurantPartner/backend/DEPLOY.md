# Deploying Menu & Inventory

The app screens need these functions on `revon-eeb87`. Until they are deployed, the
screens show "The menu service is not available on the server yet." Nothing here deploys
by itself, and `firebase.emulator.json` / `emulator-only.*` are for local tests only:
**never deploy them.**

`RevonDeliveryPartner/BACKEND_REFERENCE_index.ts` is older than the live backend (it lacks
`setRestaurantOpenStatus`, `submitRestaurantRegistration` and
`adminGetDeliveryPartnerCounts`). Use the live `functions/src/index.ts`, not that file.

## Steps

1. **Copy** `src/menuInventory.ts` and `src/menuInventoryFunctions.ts` into the live
   `functions/src/`. They need `firebase-functions` 6 or later and `firebase-admin` 12 or
   later.
2. **Patch `placeOrder`.** Preview, then write (keeps `index.ts.bak`):

       node scripts/apply-place-order-patch.mjs /path/to/functions/src/index.ts
       node scripts/apply-place-order-patch.mjs /path/to/functions/src/index.ts --write

   It refuses to change a `placeOrder` it does not recognise. By hand, the change is:

   ```ts
   import {reserveOrderStock} from "./menuInventory";          // with the imports

   // inside placeOrder's transaction, after all reads, just before creating the order
   const stock = reserveOrderStock(
     transaction, restaurantRef, orderId, requestedItems, menuSnapshots);
   transaction.create(orderRef, {
     ...stock,
     // ...existing fields, unchanged

   export * from "./menuInventoryFunctions";                   // end of index.ts
   ```
3. **Build**: `npm run build` in `functions/`.
4. **Index**: add `firestore.indexes.snippet.json` to the live `firestore.indexes.json` and
   run `firebase deploy --only firestore:indexes`. Without it, history filtered by dish fails.
5. **Rules**: merge `firestore.rules.snippet` into the live rules by hand and check that
   customers can still read `menuItems` and that nobody can write it.
6. **Deploy all of these together**, so dishes never gain stock that `placeOrder` ignores:

       firebase deploy --only functions:getRestaurantMenu,functions:saveMenuItem,functions:uploadMenuItemImage,functions:archiveMenuItem,functions:adjustMenuStock,functions:setMenuItemsAvailability,functions:setMenuItemsCategory,functions:getStockHistory,functions:restoreStockOnOrderEnd,functions:refreshMenuAvailability,functions:placeOrder

   `restoreStockOnOrderEnd` asks to confirm its retry policy; that is expected, it is safe
   to run repeatedly.
7. **Storage**: dish images are written by the function to `menuImages/` and read through a
   download token, so Storage rules do not change. The functions' service account needs
   write access to the default bucket (the KYC functions already read from it).

No data migration is needed. Existing dishes keep selling without a stock limit until a
partner sets a quantity.

## Rolling back

Restore `index.ts.bak` and deploy `placeOrder`. Dishes keep the last `isAvailable` value and
orders stop changing stock. The extra fields are ignored by the existing apps.

## Serving hours

Breakfast 7–11, lunch 11–16, dinner 18–23, midnight 23–7 (India time). Nothing covers 16–18. Change `MEAL_WINDOWS` in
`src/menuInventory.ts` and the labels in `MenuModels.kt` and `activity_dish_editor.xml`.

## Tests

    npm install && npm test          # Firestore + Storage emulators, project demo-revon
    npm run emulators                # then, with an Android emulator running and awake:
    ../gradlew -p .. connectedDebugAndroidTest   # note: uninstalls the app afterwards
