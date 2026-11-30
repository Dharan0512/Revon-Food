import {test, beforeEach, mock} from "node:test";
import assert from "node:assert/strict";
import {createRequire} from "node:module";

const PROJECT = "demo-revon";
for (const key of ["FIRESTORE_EMULATOR_HOST", "FIREBASE_STORAGE_EMULATOR_HOST"]) {
  if (!process.env[key]) throw new Error(`${key} is not set: run through "npm test".`);
}
process.env.GCLOUD_PROJECT = PROJECT;
process.env.FIREBASE_CONFIG = JSON.stringify({projectId: PROJECT, storageBucket: `${PROJECT}.appspot.com`});

const require = createRequire(import.meta.url);
const fn = require("../.harness/lib/index.js");          // patched reference backend
const menu = require("../.harness/lib/menuInventory.js");
const admin = require("firebase-admin");
const db = admin.firestore();

const OWNER = {uid: "owner1", token: {name: "Owner One"}};
const OTHER = {uid: "owner2", token: {name: "Owner Two"}};
const R = "rest1";
let counter = 0;
const rid = () => `req_${Date.now()}_${counter++}`;
const call = (f, data, auth = OWNER) => f.run({data, auth, rawRequest: {}, acceptsStreaming: false});
const item = (id) => db.doc(`restaurants/${R}/menuItems/${id}`);
const audit = async () => (await db.collection(`restaurants/${R}/stockAdjustments`).get()).docs.map((d) => d.data());
const fails = (promise, code) => assert.rejects(promise, (e) => {
  assert.equal(e.code, code, e.message); return true;
});

const base = (over = {}) => ({
  name: "Chicken Biryani", description: "Spiced", category: "Biryani", foodType: "nonveg",
  listPrice: 250, discountedPrice: null, sku: "CB1", prepMinutes: 20, availableQuantity: 20,
  lowStockThreshold: 5, displayOrder: 1, manuallyEnabled: true,
  variants: [{name: "Half", price: 150}], addOns: [{name: "Extra chicken", price: 60}],
  mealWindows: [], imagePath: "", ...over,
});
const add = async (over) => (await call(fn.saveMenuItem,
  {restaurantId: R, requestId: rid(), dish: base(over)})).itemId;
const adjust = (mode, itemId, quantity, extra = {}) => call(fn.adjustMenuStock, {
  restaurantId: R, requestId: rid(), mode, reason: "Test reason", items: [{itemId, quantity}], ...extra});
const order = (customer, items, submissionId = rid()) => call(fn.placeOrder, {
  restaurantId: R, deliveryAddress: "12 Long Enough Street, Chennai 600001", submissionId, items,
  deliveryLocation: {latitude: 13.0, longitude: 80.2, nickname: "Home", area: "Area name"},
}, {uid: customer, token: {}});
const stock = async (id) => (await item(id).get()).get("availableQuantity");
const status = async (id) => (await call(fn.getRestaurantMenu, {restaurantId: R}))
  .dishes.find((d) => d.itemId === id).status;
const fireOrderUpdate = async (orderId) => {
  const snap = await db.doc(`orders/${orderId}`).get();
  await fn.restoreStockOnOrderEnd.run({params: {orderId}, data: {before: snap, after: snap}});
};

beforeEach(async () => {
  await fetch(`http://${process.env.FIRESTORE_EMULATOR_HOST}/emulator/v1/projects/${PROJECT}/databases/(default)/documents`, {method: "DELETE"});
  const common = {isApproved: true, isOpen: true, latitude: 13.0, longitude: 80.2};
  await db.doc(`restaurants/${R}`).set({...common, name: "R1", ownerUid: OWNER.uid});
  await db.doc("restaurants/rest2").set({...common, name: "R2", ownerUid: OTHER.uid});
});

test("1 add a dish; a retried create does not duplicate it or its opening stock", async () => {
  const req = {restaurantId: R, requestId: rid(), dish: base()};
  const a = await call(fn.saveMenuItem, req);
  const b = await call(fn.saveMenuItem, req);
  assert.equal(a.itemId, b.itemId);
  assert.equal(b.alreadySaved, true);
  const m = await call(fn.getRestaurantMenu, {restaurantId: R});
  assert.deepEqual(m.summary, {total: 1, available: 1, outOfStock: 0, unavailable: 0, lowStock: 0});
  assert.deepEqual(m.categories, ["Biryani"]);
  assert.equal((await audit()).length, 1);
});

test("2 + 15 edit updates the five fields the customer app reads and never touches stock", async () => {
  const id = await add();
  await adjust("decrease", id, 3);
  await call(fn.saveMenuItem, {restaurantId: R, requestId: rid(), itemId: id,
    dish: base({name: "Veg Biryani", description: "New", foodType: "veg", discountedPrice: 199.5, availableQuantity: 999})});
  const d = (await item(id).get()).data();
  assert.deepEqual([d.name, d.description, d.price, d.isAvailable, d.isVeg],
    ["Veg Biryani", "New", 199.5, true, true]);
  assert.equal(d.listPrice, 250);
  assert.equal(d.availableQuantity, 17);
  const o = await order("cust", [{itemId: id, quantity: 2}]);
  assert.equal(o.total, 199.5 * 2 + 25, "the customer is charged the discounted price");
});

test("validation is enforced on the server", async () => {
  for (const bad of [{name: ""}, {listPrice: 0}, {listPrice: -1}, {listPrice: 10.999}, {category: ""},
    {discountedPrice: 250}, {foodType: "fish"}, {availableQuantity: -1}, {availableQuantity: 1.5},
    {lowStockThreshold: -2}, {mealWindows: ["toString"]}, {variants: [{name: "A", price: 1}, {name: "a", price: 2}]},
    {imagePath: "menuImages/rest2/00000000-0000-0000-0000-000000000000.jpg"}, {manuallyEnabled: "yes"}]) {
    await fails(add(bad), "invalid-argument");
  }
  assert.equal((await db.collection(`restaurants/${R}/menuItems`).get()).size, 0);
});

test("3 image upload validates bytes, is stored, and an owner's image can be attached", async () => {
  const jpeg = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff, 0xe0]), Buffer.alloc(2000, 7)]);
  const up = await call(fn.uploadMenuItemImage, {restaurantId: R, base64: jpeg.toString("base64")});
  assert.match(up.imagePath, /^menuImages\/rest1\//);
  const id = await add({imagePath: up.imagePath});
  assert.equal((await item(id).get()).get("imageUrl"), up.imageUrl);
  // Replacing removes the old file.
  const up2 = await call(fn.uploadMenuItemImage, {restaurantId: R, base64: jpeg.toString("base64")});
  await call(fn.saveMenuItem, {restaurantId: R, requestId: rid(), itemId: id, dish: base({imagePath: up2.imagePath})});
  assert.equal((await admin.storage().bucket().file(up.imagePath).exists())[0], false);
  await fails(call(fn.uploadMenuItemImage, {restaurantId: R, base64: Buffer.alloc(2000, 1).toString("base64")}), "invalid-argument");
  await fails(call(fn.uploadMenuItemImage, {restaurantId: R,
    base64: Buffer.concat([jpeg, Buffer.alloc(400_000)]).toString("base64")}), "invalid-argument");
  await fails(call(fn.uploadMenuItemImage, {restaurantId: R, base64: jpeg.toString("base64")}, OTHER), "permission-denied");
});

test("4 increase, decrease and set stock with a full audit record", async () => {
  const id = await add();
  await adjust("increase", id, 10);
  await adjust("decrease", id, 4);
  await adjust("set", id, 12);
  assert.equal(await stock(id), 12);
  const rows = (await audit()).filter((r) => r.reason === "Test reason");
  assert.deepEqual(rows.map((r) => [r.previousQuantity, r.newQuantity, r.difference]).sort(),
    [[20, 30, 10], [26, 12, -14], [30, 26, -4]].sort());
  assert.ok(rows.every((r) => r.updatedBy === OWNER.uid && r.updatedByName === "Owner One" && r.createdAt));
  await fails(call(fn.adjustMenuStock, {restaurantId: R, requestId: rid(), mode: "set", reason: "", items: [{itemId: id, quantity: 1}]}), "invalid-argument");
});

test("a retried stock adjustment is applied once, also when concurrent", async () => {
  const id = await add();
  const req = {restaurantId: R, requestId: rid(), mode: "increase", reason: "Refill", items: [{itemId: id, quantity: 5}]};
  await Promise.allSettled([1, 2, 3, 4].map(() => call(fn.adjustMenuStock, req)));
  await call(fn.adjustMenuStock, req);
  assert.equal(await stock(id), 25);
});

test("5 + 6 low stock and out of stock are derived", async () => {
  const id = await add();
  assert.equal(await status(id), "in_stock");
  await adjust("set", id, 5);
  assert.equal(await status(id), "low_stock");
  await adjust("mark_out", id);
  assert.equal(await status(id), "out_of_stock");
  assert.equal((await item(id).get()).get("isAvailable"), false);
  await fails(order("cust", [{itemId: id, quantity: 1}]), "failed-precondition");
  await adjust("set", id, 8);
  assert.equal((await item(id).get()).get("isAvailable"), true);
});

test("7 + 8 a manually disabled dish stays disabled when replenished, until re-enabled", async () => {
  const id = await add();
  const set = (v) => call(fn.setMenuItemsAvailability, {restaurantId: R, itemIds: [id], manuallyEnabled: v});
  await set(false);
  await adjust("mark_out", id);
  await adjust("increase", id, 50);
  assert.equal(await status(id), "unavailable");
  assert.equal((await item(id).get()).get("isAvailable"), false);
  await fails(order("cust", [{itemId: id, quantity: 1}]), "failed-precondition");
  await set(true);
  assert.equal(await status(id), "in_stock");
  assert.equal((await item(id).get()).get("isAvailable"), true);
});

test("enabling an out-of-stock dish does not make it orderable", async () => {
  const id = await add({availableQuantity: 0});
  await call(fn.setMenuItemsAvailability, {restaurantId: R, itemIds: [id], manuallyEnabled: true});
  assert.equal((await item(id).get()).get("isAvailable"), false);
  await adjust("set", id, 3);
  assert.equal((await item(id).get()).get("isAvailable"), true);
});

test("9 + 11 an order deducts once; retries and later status changes do not deduct again", async () => {
  const id = await add();
  const submission = rid();
  const first = await order("cust", [{itemId: id, quantity: 5}], submission);
  const again = await order("cust", [{itemId: id, quantity: 5}], submission);
  assert.equal(again.orderId, first.orderId);
  assert.equal(again.alreadyCreated, true);
  assert.equal(await stock(id), 15);
  for (const step of [fn.acceptRestaurantOrder, fn.startPreparingOrder, fn.markOrderReadyForPickup]) {
    await call(step, {restaurantId: R, orderId: first.orderId});
    await fireOrderUpdate(first.orderId);
  }
  assert.equal(await stock(id), 15);
  const d = (await item(id).get()).data();
  assert.equal(d.soldQuantity, 5);
  const o = (await db.doc(`orders/${first.orderId}`).get()).data();
  assert.equal(o.stockState, "deducted");
  assert.equal(o.orderStatus, "ready_for_pickup");
});

test("10 + 11 cancel and reject restore exactly once, even with repeated concurrent events", async () => {
  const id = await add();
  const a = await order("cust", [{itemId: id, quantity: 4}]);
  const b = await order("cust2", [{itemId: id, quantity: 6}]);
  assert.equal(await stock(id), 10);
  await call(fn.acceptRestaurantOrder, {restaurantId: R, orderId: a.orderId});
  await call(fn.cancelCustomerOrder, {orderId: a.orderId}, {uid: "cust", token: {}});
  await Promise.all([1, 2, 3].map(() => fireOrderUpdate(a.orderId)));
  await fireOrderUpdate(a.orderId);
  assert.equal(await stock(id), 14);
  await call(fn.rejectRestaurantOrder, {restaurantId: R, orderId: b.orderId, reason: "Restaurant too busy"});
  await fireOrderUpdate(b.orderId);
  await fireOrderUpdate(b.orderId);
  assert.equal(await stock(id), 20);
  assert.equal((await item(id).get()).get("soldQuantity"), 0);
});

test("10 no restore for an order already being prepared", async () => {
  const id = await add();
  const a = await order("cust", [{itemId: id, quantity: 4}]);
  await call(fn.acceptRestaurantOrder, {restaurantId: R, orderId: a.orderId});
  await call(fn.startPreparingOrder, {restaurantId: R, orderId: a.orderId});
  await fails(call(fn.cancelCustomerOrder, {orderId: a.orderId}, {uid: "cust", token: {}}), "failed-precondition");
  await fireOrderUpdate(a.orderId);
  assert.equal(await stock(id), 16);
});

test("restoring stock does not re-enable a disabled dish, and works for an archived one", async () => {
  const id = await add({availableQuantity: 4});
  const a = await order("cust", [{itemId: id, quantity: 4}]);
  await call(fn.setMenuItemsAvailability, {restaurantId: R, itemIds: [id], manuallyEnabled: false});
  await call(fn.cancelCustomerOrder, {orderId: a.orderId}, {uid: "cust", token: {}});
  await fireOrderUpdate(a.orderId);
  assert.equal(await stock(id), 4);
  assert.equal((await item(id).get()).get("isAvailable"), false);
  const id2 = await add({availableQuantity: 4});
  const b = await order("cust", [{itemId: id2, quantity: 1}]);
  await call(fn.archiveMenuItem, {restaurantId: R, itemId: id2});
  await call(fn.cancelCustomerOrder, {orderId: b.orderId}, {uid: "cust", token: {}});
  await fireOrderUpdate(b.orderId);
  assert.equal((await db.doc(`restaurants/${R}/archivedMenuItems/${id2}`).get()).get("availableQuantity"), 4);
});

test("12 stock never goes negative, and a failed bulk change applies nothing", async () => {
  const id = await add({availableQuantity: 2});
  const id2 = await add({availableQuantity: 9});
  await fails(adjust("decrease", id, 3), "failed-precondition");
  await fails(order("cust", [{itemId: id, quantity: 3}]), "failed-precondition");
  await fails(adjust("decrease", id, 0, {items: [{itemId: id2, quantity: 5}, {itemId: id, quantity: 5}]}), "failed-precondition");
  await fails(order("cust", [{itemId: id2, quantity: 2}, {itemId: id, quantity: 3}]), "failed-precondition");
  assert.deepEqual([await stock(id), await stock(id2)], [2, 9]);
});

test("13 twenty concurrent orders for five portions: exactly five succeed", {timeout: 120_000}, async () => {
  const id = await add({availableQuantity: 5});
  // A client retries a contention error with the same submission ID, as the app allows.
  const attempt = async (i) => {
    const submission = `sub_concurrent_${i}`;
    for (let n = 0; n < 8; n++) {
      try { await order(`cust${i}`, [{itemId: id, quantity: 1}], submission); return "ok"; } catch (e) {
        if (e.code === "failed-precondition") return "sold out";
      }
    }
    return "contention";
  };
  const results = await Promise.all(Array.from({length: 20}, (_, i) => attempt(i)));
  assert.equal(results.filter((r) => r === "ok").length, 5, results.join());
  assert.equal(results.filter((r) => r === "sold out").length, 15, results.join());
  assert.equal(await stock(id), 0);
  assert.equal((await db.collection("orders").get()).size, 5);
  assert.equal((await item(id).get()).get("isAvailable"), false);
});

test("14 another partner, a signed-out caller and an unapproved owner are refused everywhere", async () => {
  const id = await add();
  const requests = [
    [fn.getRestaurantMenu, {}], [fn.getStockHistory, {}],
    [fn.saveMenuItem, {requestId: rid(), dish: base()}],
    [fn.saveMenuItem, {requestId: rid(), itemId: id, dish: base({listPrice: 1})}],
    [fn.archiveMenuItem, {itemId: id}],
    [fn.adjustMenuStock, {requestId: rid(), mode: "set", reason: "Hack", items: [{itemId: id, quantity: 1}]}],
    [fn.setMenuItemsAvailability, {itemIds: [id], manuallyEnabled: false}],
    [fn.setMenuItemsCategory, {itemIds: [id], category: "Hacked"}],
    [fn.uploadMenuItemImage, {base64: Buffer.alloc(900, 1).toString("base64")}],
  ];
  const before = (await item(id).get()).data();
  for (const [f, data] of requests) {
    await fails(call(f, {restaurantId: R, ...data}, OTHER), "permission-denied");
    await fails(call(f, {restaurantId: R, ...data}, null), "unauthenticated");
  }
  // Owning another restaurant gives no reach into this one's dishes.
  await fails(call(fn.archiveMenuItem, {restaurantId: "rest2", itemId: id}, OTHER), "not-found");
  await db.doc(`restaurants/${R}`).update({isApproved: false});
  await fails(call(fn.getRestaurantMenu, {restaurantId: R}), "permission-denied");
  assert.deepEqual((await item(id).get()).data(), before);
});

test("legacy dishes keep working untouched and upgrade safely", async () => {
  await item("old1").set({name: "Dosa", description: "", price: 80, isAvailable: true, isVeg: true});
  await item("old2").set({name: "Vada", description: "", price: 30, isAvailable: false, isVeg: true});
  assert.equal(await status("old1"), "in_stock");
  assert.equal(await status("old2"), "unavailable");
  const o = await order("cust", [{itemId: "old1", quantity: 3}]);
  assert.equal((await db.doc(`orders/${o.orderId}`).get()).get("stockState"), "untracked");
  await fails(adjust("increase", "old1", 1), "failed-precondition");
  await adjust("set", "old1", 10);
  assert.equal(await stock("old1"), 10);
  await adjust("set", "old2", 10);
  assert.equal(await status("old2"), "unavailable", "stocking a switched-off dish leaves it off");
});

test("orders placed before the add-on are never restored", async () => {
  const id = await add();
  await db.doc("orders/legacy").set({restaurantId: R, customerId: "c", orderStatus: "cancelled", items: [{itemId: id, quantity: 9}]});
  await fireOrderUpdate("legacy");
  assert.equal(await menu.restoreOrderStock("legacy"), false);
  assert.equal(await stock(id), 20);
});

test("archive removes the dish from the customer menu and is repeatable", async () => {
  const id = await add();
  await call(fn.archiveMenuItem, {restaurantId: R, itemId: id});
  assert.equal((await call(fn.archiveMenuItem, {restaurantId: R, itemId: id})).alreadyArchived, true);
  assert.equal((await item(id).get()).exists, false);
  await fails(order("cust", [{itemId: id, quantity: 1}]), "failed-precondition");
});

test("bulk availability, category and quantity", async () => {
  const ids = [await add(), await add(), await add()];
  await call(fn.setMenuItemsAvailability, {restaurantId: R, itemIds: ids, manuallyEnabled: false});
  await call(fn.setMenuItemsCategory, {restaurantId: R, itemIds: ids, category: "Specials"});
  await adjust("set", "", 0, {items: ids.map((itemId, i) => ({itemId, quantity: i}))});
  const m = await call(fn.getRestaurantMenu, {restaurantId: R});
  assert.equal(m.summary.unavailable, 3);
  assert.deepEqual(m.categories, ["Specials"]);
  assert.deepEqual(m.dishes.map((d) => d.availableQuantity).sort(), [0, 1, 2]);
  await fails(call(fn.setMenuItemsAvailability, {restaurantId: R, itemIds: [ids[0], "missing"], manuallyEnabled: true}), "not-found");
  assert.equal(await status(ids[0]), "unavailable", "nothing changed when one dish was missing");
});

test("scheduled availability follows India time", async () => {
  const id = await add({mealWindows: ["lunch"]});
  const noonIst = new Date("2026-11-30T06:30:00Z");
  const nightIst = new Date("2026-11-30T18:30:00Z");
  await menu.refreshScheduledDishes(nightIst);
  assert.equal((await item(id).get()).get("isAvailable"), false);
  await menu.refreshScheduledDishes(noonIst);
  assert.equal((await item(id).get()).get("isAvailable"), true);
  await call(fn.setMenuItemsAvailability, {restaurantId: R, itemIds: [id], manuallyEnabled: false});
  await menu.refreshScheduledDishes(noonIst);
  assert.equal((await item(id).get()).get("isAvailable"), false);
});

/** A moment on a fixed day, given as India time. */
const ist = (time) => new Date(`2026-12-02T${time}:00+05:30`);

test("the midnight window runs from 11 pm to 7 am and the others are unchanged", () => {
  const open = (windows, time) => menu.inSchedule({mealWindows: windows}, ist(time));
  for (const [time, expected] of [["22:59", false], ["23:00", true], ["23:59", true], ["00:00", true],
    ["00:30", true], ["06:59", true], ["07:00", false], ["12:00", false]]) {
    assert.equal(open(["midnight"], time), expected, `midnight at ${time}`);
  }
  for (const [name, on, off] of [["breakfast", ["07:00", "10:59"], ["06:59", "11:00", "00:30"]],
    ["lunch", ["11:00", "15:59"], ["10:59", "16:00", "00:30"]],
    ["dinner", ["18:00", "22:59"], ["17:59", "23:00", "00:30"]]]) {
    for (const t of on) assert.equal(open([name], t), true, `${name} at ${t}`);
    for (const t of off) assert.equal(open([name], t), false, `${name} at ${t}`);
  }
  // Neighbouring windows join without a gap.
  for (const t of ["22:59", "23:00"]) assert.equal(open(["dinner", "midnight"], t), true, t);
  for (const t of ["06:59", "07:00"]) assert.equal(open(["midnight", "breakfast"], t), true, t);
  const all = ["breakfast", "lunch", "dinner", "midnight"];
  assert.equal(open(all, "17:00"), false, "4 to 6 pm is not covered by any window");
  assert.equal(open([], "17:00"), true);
});

test("midnight can be saved, unknown windows cannot, and the menu follows the clock", async () => {
  const id = await add({mealWindows: ["midnight"]});
  assert.deepEqual((await item(id).get()).get("mealWindows"), ["midnight"]);
  assert.equal((await db.doc(`restaurants/${R}`).get()).get("hasScheduledMenu"), true);
  await fails(add({mealWindows: ["late"]}), "invalid-argument");
  await fails(add({mealWindows: ["midnight", "midnight"]}), "invalid-argument");
  for (const [time, expected] of [["22:59", false], ["23:00", true], ["03:00", true], ["07:00", false]]) {
    await menu.refreshScheduledDishes(ist(time));
    assert.equal((await item(id).get()).get("isAvailable"), expected, time);
  }
});

test("an order at 1 am takes a midnight dish and refuses a breakfast dish", async (t) => {
  const night = await add({mealWindows: ["midnight"], availableQuantity: 5});
  const morning = await add({mealWindows: ["breakfast"], availableQuantity: 5});
  await menu.refreshScheduledDishes(ist("01:00"));
  mock.timers.enable({apis: ["Date"], now: ist("01:00").getTime()});
  t.after(() => mock.timers.reset());
  await order("cust", [{itemId: night, quantity: 2}]);
  await fails(order("cust", [{itemId: morning, quantity: 1}]), "failed-precondition");
  // The clock decides even if the menu flag is a few minutes late.
  mock.timers.setTime(ist("07:00").getTime());
  await fails(order("cust2", [{itemId: night, quantity: 1}]), "failed-precondition");
  assert.deepEqual([await stock(night), await stock(morning)], [3, 5]);
});

test("history filters by dish and date, and pages without gaps or repeats", async () => {
  const id = await add();
  const other = await add();
  for (let i = 0; i < 35; i++) await adjust("increase", id, 1);
  const p1 = await call(fn.getStockHistory, {restaurantId: R, itemId: id});
  const p2 = await call(fn.getStockHistory, {restaurantId: R, itemId: id, cursor: p1.nextCursor});
  const ids = [...p1.entries, ...p2.entries].map((e) => e.id);
  assert.equal(ids.length, 36);
  assert.equal(new Set(ids).size, 36);
  assert.equal(p2.nextCursor, null);
  assert.ok(p1.entries.every((e) => e.itemId !== other));
  const future = await call(fn.getStockHistory, {restaurantId: R, fromMs: Date.now() + 60_000});
  assert.equal(future.entries.length, 0);
});
