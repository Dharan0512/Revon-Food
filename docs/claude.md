# Revon Food App: context for Claude sessions

Read this first, then the file for the app you are working on:

| App | Folder | Context file |
|---|---|---|
| Customer | `RevonCustomer/` | [apps/customer.md](apps/customer.md) |
| Restaurant Partner | `RevonRestaurantPartner/` | [apps/restaurant-partner.md](apps/restaurant-partner.md) |
| Delivery Partner (rider) | `RevonDeliveryPartner/` | [apps/delivery-partner.md](apps/delivery-partner.md) |
| Super Admin | `RevonSuperAdmin/` | [apps/super-admin.md](apps/super-admin.md) |
| Backend (Cloud Functions) | not in this repo, see below | [apps/backend.md](apps/backend.md) |

What is built and what is missing: [checklist.md](checklist.md).
Last updated: 2026-12-05.

## The system in one paragraph

A food-delivery platform for India. Four native Android apps (Kotlin, Activities + XML views, Material 3) share one Firebase project, `revon-eeb87`: Google sign-in through Firebase Auth, Firestore, Cloud Functions v2 (TypeScript, Node 24, region `asia-south1`), Cloud Messaging and Storage. Clients read some Firestore documents directly. **Every write that matters goes through a callable function** that checks who is calling. Payment is cash on delivery only.

## Repository

- Each app is its own Gradle project. There is no shared module, so code is copied between apps when needed.
- `./run.sh customer|restaurant|delivery|admin` builds, installs and opens one app on the running emulator or phone. VS Code tasks in `.vscode/tasks.json` do the same.
- `google-services.json` and `local.properties` are git-ignored. Each developer supplies their own.
- Git: the fork is `Dharan0512/Revon-Food` (`origin`) and upstream is `naga2510/Revon-Food` (`upstream`). Changes reach upstream through pull requests from the fork's `main`, and the owner squash-merges them.
- `RevonDeliveryPartner/BACKEND_REFERENCE_index.ts` is an **old** copy of the backend. Never deploy it. See [apps/backend.md](apps/backend.md).

## Shared rules

**Data model**
- `restaurants/{id}`: `ownerUid, isApproved, isOpen, name, cuisine, address, latitude, longitude`.
- `restaurants/{id}/menuItems/{itemId}`: dishes.
- `restaurants/{id}/stockAdjustments`, `archivedMenuItems`, `notificationTokens`: written by the server only.
- `orders/{id}`: the ID is `customerId_submissionId`, which makes retries safe.
- `customers/{uid}`, `deliveryPartners/{uid}`, `superAdmins/{uid}`, `deliveryOtpSecrets/{orderId}`.

**Order states:** `placed → accepted → preparing → ready_for_pickup → picked_up → out_for_delivery → delivered`, plus `cancelled` (customer, while placed or accepted) and `rejected` (restaurant, while placed).

**Security rules (live)**
- Customers read approved restaurants, their menus and their own orders and profile.
- Clients cannot write restaurants, menu items or orders.
- Everything not listed is denied.

**Dish availability**
- `isAvailable` is **set by the server**: switched on, AND in stock (if stock is tracked), AND inside its serving times.
- The customer app trusts only this flag. Never set it from a client.

## Working agreements with this user

- **Plan before changing code.** The user usually works in plan mode: inspect, write the plan, wait for approval.
- **Ask before anything live.** That means deploying functions, especially `placeOrder`, which takes real orders. A plan the user approved that names the deploy counts as asking. Never place live orders or edit live data from code.
- **Do not commit or push unless asked.** The user commits through VS Code's commit box, so give a plain commit message there, never shell commands mixed with the message text.
- **Answers:** short and plain. Say what was tested and what was not.
- **The emulator AVD is the user's own** and often has a live session open. Before installing or uninstalling over an open screen, check for unsaved work (for example, press Back and see whether a "Discard changes?" prompt appears).

## This machine (Linux)

- **Memory:** 15 GB RAM, often only about 2 GB free. Run one Gradle build at a time and `./gradlew --stop` afterwards. Don't start a second Android emulator.
- **Android emulator:** AVD `Revon_Pixel7` (API 35), usually `emulator-5554`. The machine sometimes reboots between sessions, so check `adb devices` first.
- **Java:** JDK 17. That is why the Firebase emulators use firebase-tools 13 (see backend.md).
- **Scratch files:** use the session scratchpad, not the repo.

## Testing approach (all apps)

- **On-device tests run against local Firebase emulators.** Each test deletes the default FirebaseApp and starts one for project `demo-revon`, so live data cannot be reached. The device reaches the host at `10.0.2.2`. A debug-only `networkSecurityConfig` allows plain HTTP to that address.
- **Install and run with `adb install -r` and `adb shell am instrument …`.** `connectedAndroidTest` uninstalls the app afterwards, which would remove the user's sign-in.
- **Device settings:** before running, set the three animation scales to 0 and run `svc power stayon true`. Afterwards, restore them (1.0, 1.0, delete `animator_duration_scale`; `stay_on_while_plugged_in 1`) and uninstall the `.test` package.
- **Wiping test data:** tests clear Firestore with the emulator's DELETE endpoint and seed it through `documents:commit` REST calls.
