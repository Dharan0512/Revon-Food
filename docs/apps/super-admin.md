# Super Admin app: `RevonSuperAdmin/`

Package `com.revon.revonsuperadmin`. AGP 9.4.1, compileSdk 37, minSdk 24, targetSdk 37.

**The whole app is one file:** `MainActivity.kt`, about 3,200 lines, with every screen built in code. **Not changed or tested in Claude sessions so far.** Everything below comes from reading the code.

## How it works

- **Sign-in:** Google sign-in, then `verifySuperAdmin`. Only users with an active `superAdmins/{uid}` document get in, and every `admin*` function checks the same thing on the server.
- **Local test mode:** `BuildConfig.LOCAL_TEST` (debug builds only) starts a separate FirebaseApp named `REVON_LOCAL` for project `demo-revon`, with the Auth and Functions emulators at `127.0.0.1`. This is the app's own built-in local mode; the other apps' tests use a different approach (see claude.md).

## Screens (functions in `MainActivity.kt`)

| Area | Functions | Server calls |
|---|---|---|
| Login and dashboard | `showLoginLayout`, `showDashboard` | `verifySuperAdmin` |
| Restaurants | `showRestaurants`, `showRestaurantCategoryList`, `openRestaurantLocation` | `adminListRestaurants`, `adminSetRestaurantApproval` (revoking approval is refused while the restaurant has active orders, and closes the restaurant) |
| Riders | `showRiderCategories`, `showDeliveryPartners`, `showRiderKycReview` | `adminGetDeliveryPartnerCounts`, `adminGetDeliveryPartnerMonths`, `adminListDeliveryPartners`, `adminGetRiderKycImage` (base64 image), `adminReviewDeliveryPartnerKyc`, `adminSetDeliveryPartnerApproval`, `adminManageRiderAccess` (suspend with a duration, unsuspend, deny) |
| Orders | `showOrders`, `showOrderList` | `adminOrderDashboard`, `adminOrderMonths`, `adminOrderPage` |
| Customers | `showCustomers` | `adminListCustomers` |

## Gaps (see checklist.md)

- No menu or stock view for admins, no hiding of reviews (reviews don't exist yet), no commission, coupon or zone settings, and no refunds or payouts.
- One role only: super admin.
- No live order count or revenue (GMV) on the dashboard.
- No automated tests.
