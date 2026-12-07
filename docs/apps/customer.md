# Customer app: `RevonCustomer/`

Package `com.revon.revoncustomer`. AGP 8.9.1, Kotlin 2.0.21, compileSdk 36, minSdk 24, targetSdk 35. Light theme only, launcher name "Revon".

Redesigned on 2026-11-30 (white, yellow `#FFD52A`, ink `#171717`, Plus Jakarta Sans). Business logic and server requests were kept identical.

## Structure

| Path | What |
|---|---|
| `MainActivity` | Google sign-in (Credential Manager). Creates `customers/{uid}`, then opens the phone screen or Home. |
| `MobileNumberActivity` | Phone number, format-checked with libphonenumber (no OTP). `editing` extra = return instead of opening Home. |
| `HomeActivity` | Shell: bottom navigation (rail at 600dp+) holding `ui/HomeFragment`, `ExploreFragment`, `OrdersFragment`, `FavouritesFragment`, `ProfileFragment`. |
| `RestaurantMenuActivity` | Live menu. Extras: `restaurantId`, `restaurantName`, optional `dishId` (opens the dish sheet). |
| `CartActivity`, `CheckoutActivity`, `OrderDetailsActivity` | Cart, checkout, tracking. |
| `ProfileActivity` | Account details (name, mobile, email). |
| `NotificationsActivity` | Latest update of each order. |
| `RevonMessagingService` | FCM. |
| `data/Models.kt` | `Restaurant`, `Dish`, `Order`, `OrderStatus` parsed from Firestore maps (pure, unit-tested). |
| `data/Catalog.kt` | Home sections, search, filters, `CartRules`, `Money`, `AddressText` (pure, unit-tested). |
| `data/CatalogViewModel.kt` | Nearby restaurants listener, menu loading, the user's orders listener. |
| `data/Cart.kt` | The one cart (LiveData) over `CartStorage`. |
| `data/LocalStores.kt` | Favourites, recent searches, last address per saved place: on the device, per signed-in user. |
| `ui/UiKit.kt` | Design-system helpers: `StepperView`, `StateView`, `SkeletonView`, `OverlayScrollView`, `RevonSheet`, `FoodMarkView`, `photo()`, `snack()`, `friendly()`. |
| `ui/LocationController.kt` | Delivery place: GPS, address search, OpenStreetMap pin (Leaflet in a WebView), coordinates, saved places, as bottom sheets. |
| `res/values/` | Colours, `dimens.xml`, type scale `Text.Revon.*`, button and field styles; `drawable/ic_*` icons and `art_*` illustrations. |

## Rules that must stay true

- **Delivery place:** confirmed on every fresh start of `HomeActivity` (not on rotation). Prefs file `revon_delivery_location` (`latitude`, `longitude`, `area`, `nickname`, `saved_places`); checkout reads it.
- **Which restaurants show:** only approved ones within **5 km** in a straight line. A restaurant snapshot from the local cache is never shown as live; after 9 seconds the app shows an offline message.
- **Menus:** loaded for the nearest 15 restaurants with `get(Source.SERVER)`, a 5-second timeout and 3 retries using a different `limit` each time. The SDK merges identical queries, so a retry of a stalled request would otherwise stall too.
- **Ordering:** a dish can be ordered only when `isAvailable` is true. The restaurant screen, the cart and checkout each re-check live server data.
- **Quantities:** at most `min(50, stock)` of one dish and 30 different dishes, the server's limits. Adding from another restaurant asks before replacing the cart.
- **Cart format:** `CartStorage` keys (`revon_cart`: `restaurant_id`, `cart_items`, optional `restaurant_name`) must stay compatible.
- **`placeOrder` request:**
  - fields `restaurantId`, `deliveryAddress`, `deliveryLocation{latitude, longitude, nickname, area}`, `submissionId`, `items[{itemId, quantity}]`;
  - `submissionId` survives rotation, so a retry is safe;
  - delivery instructions are appended to `deliveryAddress` as `\nInstructions: …` (at most 500 characters in total; a 6-digit PIN is required).
- **Cancel** while `placed` or `accepted`. The delivery OTP is requested only when the order is out for delivery and has a rider.

## Data shown only when it exists (no invented data)

| Feature | Behaviour |
|---|---|
| Offers | Dishes whose `price` is below `listPrice` |
| Bestsellers | `soldQuantity` |
| Rating, "Top rated", delivery time | Only appear if a restaurant has `rating` / `deliveryTimeMinutes` (none do yet) |
| Restaurant cover | Its `imageUrl`, otherwise its first dish photo, otherwise an illustration |
| Not built (no data or API) | Coupons, taxes, reviews, ETA, rider map, online payment, ordering variants or add-ons (shown as information only) |

## Known limits and gotchas

- The theme must **not** set `fontFamily`; it overrides the weight of every text appearance. Set text style through `Widget.Revon.TextView` / text appearances.
- **Empty-state overlays must use `OverlayScrollView`.** A plain NestedScrollView laid over a list swallows every touch.
- **minSdk 24:** no `paddingHorizontal`, `paddingVertical` or `marginVertical` attributes (API 26). Use Start/End or Top/Bottom.
- **Not on the server:** favourites are device-only, and notifications are built from the user's own orders.
- **Serving times:** a dish outside its serving times shows only "Unavailable", with no reason. Improving this was planned but dropped for now.

## Tests

- **Unit (`app/src/test/.../data/CatalogTest.kt`, 14 tests):**
  - command: `./gradlew testDebugUnitTest`;
  - covers parsing, Home sections, search, filters, cart rules, money, statuses, address rules.
- **On device (`app/src/androidTest/.../CustomerFlowTest.kt`, 16 tests):**
  - **Needs** the four emulators running with the **live Firestore rules** (copy `~/revon-live-backup-2026-12-01/cloud.firestore.rules`) and the harness built from the live `index.ts`; see backend.md.
  - **Covers** location, Home, search and filters, live stock, the second-restaurant prompt, order → track → cancel with stock restored, a refused order, every tracking status and OTP, reorder, favourites, profile, offline, rotation, photos and long text.
  - **Passed** at 360dp with 1.3× text, at 411dp and at 720dp (`adb shell wm density 480`, `420`, `240`; font scale with `settings put system font_scale`).
  - The tests save and restore the device's real prefs files `revon_delivery_location` and `revon_cart`.
