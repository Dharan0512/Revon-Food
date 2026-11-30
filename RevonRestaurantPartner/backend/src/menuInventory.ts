/**
 * REVON Menu & Inventory add-on (restaurant partner).
 *
 * Add to the live functions project as functions/src/menuInventory.ts and export it
 * from index.ts. See DEPLOY.md. Nothing here runs at import time, because index.ts
 * calls admin.initializeApp() only after its imports have been evaluated.
 *
 * Contract kept with the existing customer app and placeOrder:
 *   price        amount charged (the discounted price when there is one)
 *   isAvailable  server-derived "can be ordered now" flag
 *   isVeg        derived from foodType
 */
import {randomUUID} from "node:crypto";
import {onCall, HttpsError, CallableRequest} from "firebase-functions/v2/https";
import {onDocumentUpdated} from "firebase-functions/v2/firestore";
import {onSchedule} from "firebase-functions/v2/scheduler";
import * as admin from "firebase-admin";
import {FieldValue, Timestamp} from "firebase-admin/firestore";

const REGION = "asia-south1";
const callOptions = {region: REGION, enforceAppCheck: false, maxInstances: 2};
const ID = /^[A-Za-z0-9_-]{1,100}$/;
const REQUEST_ID = /^[A-Za-z0-9_-]{8,60}$/;
const MAX_DISHES = 500;
const MAX_BULK = 50;
const MAX_QUANTITY = 100_000;
const MAX_IMAGE_BYTES = 400_000; // Same limit as the KYC images.
const HISTORY_PAGE = 30;

/**
 * Serving hours in minutes after midnight, Asia/Kolkata. End is exclusive. A window that
 * starts later than it ends runs past midnight.
 */
export const MEAL_WINDOWS: Record<string, [number, number]> = {
  breakfast: [7 * 60, 11 * 60],
  lunch: [11 * 60, 16 * 60],
  dinner: [18 * 60, 23 * 60],
  midnight: [23 * 60, 7 * 60],
};

type Data = FirebaseFirestore.DocumentData;
type Tx = FirebaseFirestore.Transaction;
type Ref = FirebaseFirestore.DocumentReference;
type Snap = FirebaseFirestore.DocumentSnapshot;
type StockLine = {itemId: string; quantity: number};
type Option = {name: string; price: number};
type AdjustMode = "set" | "increase" | "decrease" | "mark_out";

const db = () => admin.firestore();
const now = () => FieldValue.serverTimestamp();
const invalid = (message: string) => new HttpsError("invalid-argument", message);

// ---------------------------------------------------------------- stock state

function minutesInIndia(at: Date): number {
  const ist = new Date(at.getTime() + 330 * 60_000);
  return ist.getUTCHours() * 60 + ist.getUTCMinutes();
}

function windowsOf(dish: Data): string[] {
  return Array.isArray(dish.mealWindows) ?
    dish.mealWindows.filter((w: unknown) => typeof w === "string" && w in MEAL_WINDOWS) : [];
}

export function inSchedule(dish: Data, at: Date): boolean {
  const windows = windowsOf(dish);
  if (windows.length === 0) return true;
  const minute = minutesInIndia(at);
  return windows.some((w) => {
    const [start, end] = MEAL_WINDOWS[w];
    return start < end ? minute >= start && minute < end : minute >= start || minute < end;
  });
}

/** Dishes created before this module have no stock fields; they stay untracked. */
function isTracked(dish: Data): boolean {
  return dish.trackStock === true && Number.isInteger(dish.availableQuantity);
}

function quantityOf(dish: Data): number {
  return isTracked(dish) ? Math.max(0, dish.availableQuantity) : 0;
}

function soldOf(dish: Data): number {
  return Number.isInteger(dish.soldQuantity) ? Math.max(0, dish.soldQuantity) : 0;
}

/** Before this module, isAvailable was the only (manual) switch. */
function isManuallyEnabled(dish: Data): boolean {
  return typeof dish.manuallyEnabled === "boolean" ?
    dish.manuallyEnabled : dish.isAvailable === true;
}

export function isOrderable(dish: Data, at: Date = new Date()): boolean {
  return isManuallyEnabled(dish) && (!isTracked(dish) || quantityOf(dish) > 0) &&
    inSchedule(dish, at);
}

export function stockStatus(dish: Data): string {
  if (!isManuallyEnabled(dish)) return "unavailable";
  if (!isTracked(dish)) return "in_stock";
  const quantity = quantityOf(dish);
  if (quantity === 0) return "out_of_stock";
  const threshold = Number.isInteger(dish.lowStockThreshold) ? dish.lowStockThreshold : 0;
  return quantity <= threshold ? "low_stock" : "in_stock";
}

/**
 * Fields to write for a change to a dish. Always re-derives isAvailable, and pins
 * manuallyEnabled so that a derived isAvailable=false is never read as a manual switch.
 */
function withDerived(current: Data, changes: Data): Data {
  const manuallyEnabled = typeof changes.manuallyEnabled === "boolean" ?
    changes.manuallyEnabled : isManuallyEnabled(current);
  const next = {...current, ...changes, manuallyEnabled};
  return {...changes, manuallyEnabled, isAvailable: isOrderable(next)};
}

// ------------------------------------------------------------- authorization

function requireUid(request: CallableRequest): string {
  const uid = request.auth?.uid;
  if (!uid) throw new HttpsError("unauthenticated", "Please sign in as a restaurant partner.");
  return uid;
}

function restaurantRefOf(request: CallableRequest): Ref {
  const id = request.data?.restaurantId;
  if (typeof id !== "string" || !ID.test(id)) throw invalid("Invalid restaurant ID.");
  return db().collection("restaurants").doc(id);
}

function assertOwner(restaurant: Snap, uid: string): void {
  if (!restaurant.exists || restaurant.get("ownerUid") !== uid ||
      restaurant.get("isApproved") !== true) {
    throw new HttpsError("permission-denied",
      "You are not authorized to manage this restaurant.");
  }
}

function actorName(request: CallableRequest): string {
  const name = request.auth?.token?.name;
  const email = request.auth?.token?.email;
  return typeof name === "string" && name.trim() ? name.trim().slice(0, 100) :
    typeof email === "string" ? email.slice(0, 100) : "Restaurant partner";
}

function requestIdOf(request: CallableRequest): string {
  const id = request.data?.requestId;
  if (typeof id !== "string" || !REQUEST_ID.test(id)) throw invalid("Invalid request ID.");
  return id;
}

function itemIdsOf(request: CallableRequest): string[] {
  const ids = request.data?.itemIds;
  if (!Array.isArray(ids) || ids.length < 1 || ids.length > MAX_BULK ||
      ids.some((id) => typeof id !== "string" || !ID.test(id)) ||
      new Set(ids).size !== ids.length) {
    throw invalid(`Select between 1 and ${MAX_BULK} dishes.`);
  }
  return ids as string[];
}

const menuRef = (restaurant: Ref, id: string) => restaurant.collection("menuItems").doc(id);
const archiveRef = (restaurant: Ref, id: string) =>
  restaurant.collection("archivedMenuItems").doc(id);
const adjustmentRef = (restaurant: Ref, id: string) =>
  restaurant.collection("stockAdjustments").doc(id);

function assertDishes(snaps: Snap[]): void {
  if (snaps.some((s) => !s.exists)) {
    throw new HttpsError("not-found", "A dish no longer exists. Refresh the menu.");
  }
}

// ----------------------------------------------------------------- validation

function text(value: unknown, label: string, min: number, max: number): string {
  const result = value === undefined || value === null ? "" : value;
  if (typeof result !== "string") throw invalid(`${label} is invalid.`);
  const trimmed = result.trim();
  if (trimmed.length < min || trimmed.length > max) {
    throw invalid(min > 0 ? `${label} must be ${min}–${max} characters.` :
      `${label} must be at most ${max} characters.`);
  }
  return trimmed;
}

function money(value: unknown, label: string, allowZero = false): number {
  if (typeof value !== "number" || !Number.isFinite(value) || value < 0 ||
      (!allowZero && value === 0) || value > 100_000) {
    throw invalid(`${label} must be ${allowZero ? "0" : "more than 0"} to 100000.`);
  }
  // placeOrder rejects prices with more than two decimals.
  const paise = Math.round(value * 100);
  if (Math.abs(value * 100 - paise) > 0.000001) {
    throw invalid(`${label} can have at most two decimals.`);
  }
  return paise / 100;
}

function whole(value: unknown, label: string, max: number): number {
  if (typeof value !== "number" || !Number.isInteger(value) || value < 0 || value > max) {
    throw invalid(`${label} must be a whole number from 0 to ${max}.`);
  }
  return value;
}

function optional<T>(value: unknown, parse: (v: unknown) => T): T | null {
  return value === undefined || value === null ? null : parse(value);
}

function options(value: unknown, label: string, max: number, freeAllowed: boolean): Option[] {
  if (value === undefined || value === null) return [];
  if (!Array.isArray(value) || value.length > max) {
    throw invalid(`Add at most ${max} ${label.toLowerCase()}s.`);
  }
  const seen = new Set<string>();
  return value.map((entry) => {
    if (!entry || typeof entry !== "object") throw invalid(`${label} is invalid.`);
    const name = text(entry.name, `${label} name`, 1, 40);
    if (seen.has(name.toLowerCase())) throw invalid(`${label} "${name}" is repeated.`);
    seen.add(name.toLowerCase());
    return {name, price: money(entry.price, `${label} price`, freeAllowed)};
  });
}

function parseDish(input: unknown): Data {
  if (!input || typeof input !== "object" || Array.isArray(input)) {
    throw invalid("Invalid dish details.");
  }
  const d = input as Data;
  const foodType = d.foodType;
  if (foodType !== "veg" && foodType !== "nonveg" && foodType !== "egg") {
    throw invalid("Choose Veg, Non-Veg or Egg.");
  }
  if (typeof d.manuallyEnabled !== "boolean") throw invalid("Choose an availability status.");
  const listPrice = money(d.listPrice, "Price");
  const discountedPrice = optional(d.discountedPrice, (v) => money(v, "Discounted price"));
  if (discountedPrice !== null && discountedPrice >= listPrice) {
    throw invalid("Discounted price must be lower than the price.");
  }
  const windows = d.mealWindows ?? [];
  if (!Array.isArray(windows) || new Set(windows).size !== windows.length ||
      windows.some((w) => typeof w !== "string" || !Object.keys(MEAL_WINDOWS).includes(w))) {
    throw invalid("Invalid availability schedule.");
  }
  return {
    name: text(d.name, "Dish name", 2, 100),
    description: text(d.description, "Description", 0, 500),
    category: text(d.category, "Category", 2, 50),
    sku: text(d.sku, "Item code", 0, 40),
    foodType,
    isVeg: foodType === "veg",
    listPrice,
    discountedPrice,
    price: discountedPrice ?? listPrice,
    prepMinutes: optional(d.prepMinutes, (v) => whole(v, "Preparation time", 600)),
    lowStockThreshold: whole(d.lowStockThreshold ?? 0, "Low-stock threshold", MAX_QUANTITY),
    displayOrder: whole(d.displayOrder ?? 0, "Display order", 10_000),
    manuallyEnabled: d.manuallyEnabled,
    variants: options(d.variants, "Variant", 10, false),
    addOns: options(d.addOns, "Add-on", 20, true),
    mealWindows: windows,
  };
}

// --------------------------------------------------------------------- audit

function writeAdjustment(tx: Tx, ref: Ref, entry: {
  itemId: string; itemName: string; previous: number; next: number; reason: string;
  source: "partner" | "order" | "order_restore"; updatedBy: string; updatedByName: string;
  orderId?: string;
}): void {
  tx.create(ref, {
    itemId: entry.itemId,
    itemName: entry.itemName,
    previousQuantity: entry.previous,
    newQuantity: entry.next,
    difference: entry.next - entry.previous,
    reason: entry.reason,
    source: entry.source,
    updatedBy: entry.updatedBy,
    updatedByName: entry.updatedByName,
    ...(entry.orderId ? {orderId: entry.orderId} : {}),
    createdAt: now(),
  });
}

// ----------------------------------------------------------------- read menu

function millis(value: unknown): number | null {
  return value instanceof Timestamp ? value.toMillis() : null;
}

function dishForPartner(doc: Snap, at: Date): Data {
  const d = doc.data() || {};
  const price = typeof d.price === "number" ? d.price : 0;
  return {
    itemId: doc.id,
    name: typeof d.name === "string" ? d.name : "",
    description: typeof d.description === "string" ? d.description : "",
    category: typeof d.category === "string" ? d.category : "",
    sku: typeof d.sku === "string" ? d.sku : "",
    foodType: typeof d.foodType === "string" ? d.foodType : d.isVeg === true ? "veg" : "nonveg",
    price,
    listPrice: typeof d.listPrice === "number" ? d.listPrice : price,
    discountedPrice: typeof d.discountedPrice === "number" ? d.discountedPrice : null,
    imageUrl: typeof d.imageUrl === "string" ? d.imageUrl : "",
    imagePath: typeof d.imagePath === "string" ? d.imagePath : "",
    prepMinutes: Number.isInteger(d.prepMinutes) ? d.prepMinutes : null,
    trackStock: isTracked(d),
    availableQuantity: isTracked(d) ? quantityOf(d) : null,
    soldQuantity: soldOf(d),
    lowStockThreshold: Number.isInteger(d.lowStockThreshold) ? d.lowStockThreshold : 0,
    displayOrder: Number.isInteger(d.displayOrder) ? d.displayOrder : 0,
    manuallyEnabled: isManuallyEnabled(d),
    variants: Array.isArray(d.variants) ? d.variants : [],
    addOns: Array.isArray(d.addOns) ? d.addOns : [],
    mealWindows: windowsOf(d),
    status: stockStatus(d),
    inSchedule: inSchedule(d, at),
    orderable: isOrderable(d, at),
    updatedAtMs: millis(d.updatedAt),
  };
}

export const getRestaurantMenu = onCall(callOptions, async (request) => {
  const uid = requireUid(request);
  const restaurantRef = restaurantRefOf(request);
  assertOwner(await restaurantRef.get(), uid);
  const snapshot = await restaurantRef.collection("menuItems").limit(MAX_DISHES).get();
  const at = new Date();
  const dishes = snapshot.docs.map((doc) => dishForPartner(doc, at)).sort((a, b) =>
    a.displayOrder - b.displayOrder || a.name.localeCompare(b.name));
  const count = (status: string) => dishes.filter((d) => d.status === status).length;
  return {
    success: true,
    restaurantId: restaurantRef.id,
    dishes,
    categories: [...new Set(dishes.map((d) => d.category as string).filter(Boolean))]
      .sort((a, b) => a.localeCompare(b)),
    summary: {
      total: dishes.length,
      available: dishes.filter((d) => d.orderable).length,
      outOfStock: count("out_of_stock"),
      unavailable: count("unavailable"),
      lowStock: count("low_stock"),
    },
  };
});

// ------------------------------------------------------------- save / archive

function imagePattern(restaurantId: string): RegExp {
  return new RegExp(`^menuImages/${restaurantId}/[0-9a-f-]{36}\\.jpg$`);
}

function downloadUrl(bucket: string, path: string, token: string): string {
  return `https://firebasestorage.googleapis.com/v0/b/${bucket}/o/` +
    `${encodeURIComponent(path)}?alt=media&token=${token}`;
}

async function resolveImage(restaurantId: string, value: unknown): Promise<Data> {
  const path = text(value, "Image", 0, 300);
  if (!path) return {imagePath: "", imageUrl: ""};
  if (!imagePattern(restaurantId).test(path)) throw invalid("Invalid dish image.");
  const bucket = admin.storage().bucket();
  const [metadata] = await bucket.file(path).getMetadata().catch(() => {
    throw new HttpsError("failed-precondition", "Upload the dish image again.");
  });
  const token = metadata.metadata?.firebaseStorageDownloadTokens;
  if (typeof token !== "string" || !token) {
    throw new HttpsError("failed-precondition", "Upload the dish image again.");
  }
  return {imagePath: path, imageUrl: downloadUrl(bucket.name, path, token.split(",")[0])};
}

export const uploadMenuItemImage = onCall(
  {...callOptions, memory: "512MiB"}, async (request) => {
    const uid = requireUid(request);
    const restaurantRef = restaurantRefOf(request);
    assertOwner(await restaurantRef.get(), uid);
    const base64 = request.data?.base64;
    if (typeof base64 !== "string" || base64.length > Math.ceil(MAX_IMAGE_BYTES / 3) * 4 ||
        !/^[A-Za-z0-9+/]+={0,2}$/.test(base64)) {
      throw invalid("Choose an image smaller than 400 KB.");
    }
    const bytes = Buffer.from(base64, "base64");
    if (bytes.length < 500 || bytes.length > MAX_IMAGE_BYTES ||
        bytes[0] !== 0xff || bytes[1] !== 0xd8 || bytes[2] !== 0xff) {
      throw invalid("The image must be a JPEG smaller than 400 KB.");
    }
    const path = `menuImages/${restaurantRef.id}/${randomUUID()}.jpg`;
    const token = randomUUID();
    const bucket = admin.storage().bucket();
    await bucket.file(path).save(bytes, {
      resumable: false,
      metadata: {
        contentType: "image/jpeg",
        cacheControl: "public, max-age=31536000, immutable",
        metadata: {firebaseStorageDownloadTokens: token},
      },
    });
    return {success: true, imagePath: path, imageUrl: downloadUrl(bucket.name, path, token)};
  });

export const saveMenuItem = onCall(callOptions, async (request) => {
  const uid = requireUid(request);
  const restaurantRef = restaurantRefOf(request);
  const requestId = requestIdOf(request);
  const itemIdInput = request.data?.itemId;
  const creating = itemIdInput === undefined || itemIdInput === null;
  if (!creating && (typeof itemIdInput !== "string" || !ID.test(itemIdInput))) {
    throw invalid("Invalid dish ID.");
  }
  const itemId = creating ? `dish_${requestId}` : itemIdInput as string;
  const dish = parseDish(request.data?.dish);
  const initialQuantity = creating ? optional(request.data?.dish?.availableQuantity,
    (v) => whole(v, "Available quantity", MAX_QUANTITY)) : null;

  // Authorize before touching Storage; checked again inside the transaction.
  assertOwner(await restaurantRef.get(), uid);
  const image = await resolveImage(restaurantRef.id, request.data?.dish?.imagePath);
  if (creating) {
    const total = (await restaurantRef.collection("menuItems").count().get()).data().count;
    if (total >= MAX_DISHES) {
      throw new HttpsError("resource-exhausted", `A menu can have at most ${MAX_DISHES} dishes.`);
    }
  }

  const ref = menuRef(restaurantRef, itemId);
  const result = await db().runTransaction(async (tx) => {
    const [restaurant, existing, archived] = await Promise.all([
      tx.get(restaurantRef), tx.get(ref), tx.get(archiveRef(restaurantRef, itemId))]);
    assertOwner(restaurant, uid);
    const scheduleFlag = dish.mealWindows.length > 0 &&
      restaurant.get("hasScheduledMenu") !== true;

    if (creating) {
      // A retried create must not add the dish (or its opening stock) twice.
      if (existing.exists || archived.exists) return {alreadySaved: true, oldImage: ""};
      const tracked = initialQuantity !== null;
      tx.create(ref, withDerived({}, {
        ...dish, ...image,
        trackStock: tracked,
        availableQuantity: tracked ? initialQuantity : null,
        soldQuantity: 0,
        createdAt: now(), updatedAt: now(), updatedBy: uid,
      }));
      if (tracked) {
        writeAdjustment(tx, adjustmentRef(restaurantRef, `${requestId}_${itemId}`), {
          itemId, itemName: dish.name, previous: 0, next: initialQuantity,
          reason: "Opening stock", source: "partner",
          updatedBy: uid, updatedByName: actorName(request),
        });
      }
    } else {
      if (!existing.exists) {
        throw new HttpsError("not-found", "This dish no longer exists. Refresh the menu.");
      }
      // Stock is never edited here: it only moves through adjustMenuStock and orders.
      tx.update(ref, withDerived(existing.data() || {}, {
        ...dish, ...image, updatedAt: now(), updatedBy: uid,
      }));
    }
    if (scheduleFlag) tx.update(restaurantRef, {hasScheduledMenu: true});
    const oldImage = existing.get("imagePath");
    return {alreadySaved: false, oldImage: typeof oldImage === "string" ? oldImage : ""};
  });

  if (result.oldImage && result.oldImage !== image.imagePath &&
      imagePattern(restaurantRef.id).test(result.oldImage)) {
    await admin.storage().bucket().file(result.oldImage).delete({ignoreNotFound: true})
      .catch((error) => console.warn("Old dish image was not deleted", error));
  }
  return {success: true, itemId, alreadySaved: result.alreadySaved};
});

/**
 * Soft delete. The document moves out of menuItems because the customer app lists
 * every document in that collection. Orders keep their own name and price snapshots.
 */
export const archiveMenuItem = onCall(callOptions, async (request) => {
  const uid = requireUid(request);
  const restaurantRef = restaurantRefOf(request);
  const itemId = request.data?.itemId;
  if (typeof itemId !== "string" || !ID.test(itemId)) throw invalid("Invalid dish ID.");
  const ref = menuRef(restaurantRef, itemId);
  const archive = archiveRef(restaurantRef, itemId);
  return await db().runTransaction(async (tx) => {
    const [restaurant, dish, archived] = await Promise.all([
      tx.get(restaurantRef), tx.get(ref), tx.get(archive)]);
    assertOwner(restaurant, uid);
    if (!dish.exists) {
      if (archived.exists) return {success: true, itemId, alreadyArchived: true};
      throw new HttpsError("not-found", "This dish no longer exists.");
    }
    tx.set(archive, {...dish.data(), manuallyEnabled: isManuallyEnabled(dish.data() || {}),
      isAvailable: false, archivedAt: now(), archivedBy: uid});
    tx.delete(ref);
    return {success: true, itemId, alreadyArchived: false};
  });
});

// ------------------------------------------------------------- partner stock

export const adjustMenuStock = onCall(callOptions, async (request) => {
  const uid = requireUid(request);
  const restaurantRef = restaurantRefOf(request);
  const requestId = requestIdOf(request);
  const mode = request.data?.mode as AdjustMode;
  if (!["set", "increase", "decrease", "mark_out"].includes(mode)) {
    throw invalid("Invalid stock action.");
  }
  const reason = text(request.data?.reason, "Reason", 3, 120);
  const items = request.data?.items;
  if (!Array.isArray(items) || items.length < 1 || items.length > MAX_BULK) {
    throw invalid(`Select between 1 and ${MAX_BULK} dishes.`);
  }
  const seen = new Set<string>();
  const lines: StockLine[] = items.map((item) => {
    if (!item || typeof item !== "object" || typeof item.itemId !== "string" ||
        !ID.test(item.itemId) || seen.has(item.itemId)) {
      throw invalid("Invalid dish selection.");
    }
    seen.add(item.itemId);
    const quantity = mode === "mark_out" ? 0 : whole(item.quantity, "Quantity", MAX_QUANTITY);
    if ((mode === "increase" || mode === "decrease") && quantity === 0) {
      throw invalid("Quantity must be at least 1.");
    }
    return {itemId: item.itemId, quantity};
  });

  return await db().runTransaction(async (tx) => {
    assertOwner(await tx.get(restaurantRef), uid);
    const refs = lines.map((l) => menuRef(restaurantRef, l.itemId));
    const markers = lines.map((l) => adjustmentRef(restaurantRef, `${requestId}_${l.itemId}`));
    const snaps = await tx.getAll(...refs, ...markers);
    const dishes = snaps.slice(0, lines.length);
    // A retried request was already applied in full: the transaction is all or nothing.
    if (snaps.slice(lines.length).some((s) => s.exists)) {
      return {success: true, alreadyApplied: true, updated: 0};
    }
    assertDishes(dishes);
    const changes = lines.map((line, i) => {
      const dish = dishes[i].data() || {};
      const name = typeof dish.name === "string" ? dish.name : "Dish";
      const tracked = isTracked(dish);
      const previous = quantityOf(dish);
      if (!tracked && (mode === "increase" || mode === "decrease")) {
        throw new HttpsError("failed-precondition", `Set a starting quantity for ${name} first.`);
      }
      const next = mode === "increase" ? previous + line.quantity :
        mode === "decrease" ? previous - line.quantity : line.quantity;
      if (next < 0) {
        throw new HttpsError("failed-precondition",
          `${name} has only ${previous} left. Stock cannot go below zero.`);
      }
      if (next > MAX_QUANTITY) throw invalid(`${name} cannot exceed ${MAX_QUANTITY}.`);
      return {dish, name, previous, next};
    });
    changes.forEach((change, i) => {
      tx.update(refs[i], withDerived(change.dish, {
        trackStock: true,
        availableQuantity: change.next,
        // A fresh count starts a new "sold" tally, so total = sold + remaining stays true.
        ...(mode === "set" ? {soldQuantity: 0} : {}),
        updatedAt: now(), updatedBy: uid,
      }));
      writeAdjustment(tx, markers[i], {
        itemId: lines[i].itemId, itemName: change.name, previous: change.previous,
        next: change.next, reason, source: "partner",
        updatedBy: uid, updatedByName: actorName(request),
      });
    });
    return {success: true, alreadyApplied: false, updated: lines.length};
  });
});

async function updateDishes(request: CallableRequest, changes: Data): Promise<Data> {
  const uid = requireUid(request);
  const restaurantRef = restaurantRefOf(request);
  const ids = itemIdsOf(request);
  return await db().runTransaction(async (tx) => {
    assertOwner(await tx.get(restaurantRef), uid);
    const dishes = await tx.getAll(...ids.map((id) => menuRef(restaurantRef, id)));
    assertDishes(dishes);
    for (const dish of dishes) {
      tx.update(dish.ref, withDerived(dish.data() || {},
        {...changes, updatedAt: now(), updatedBy: uid}));
    }
    return {success: true, updated: dishes.length};
  });
}

export const setMenuItemsAvailability = onCall(callOptions, async (request) => {
  const enabled = request.data?.manuallyEnabled;
  if (typeof enabled !== "boolean") throw invalid("Choose available or unavailable.");
  return await updateDishes(request, {manuallyEnabled: enabled});
});

export const setMenuItemsCategory = onCall(callOptions, async (request) =>
  await updateDishes(request, {category: text(request.data?.category, "Category", 2, 50)}));

// ------------------------------------------------------------------- history

export const getStockHistory = onCall(callOptions, async (request) => {
  const uid = requireUid(request);
  const restaurantRef = restaurantRefOf(request);
  assertOwner(await restaurantRef.get(), uid);
  const {itemId, fromMs, toMs, cursor} = request.data;
  const history = restaurantRef.collection("stockAdjustments");
  let query: FirebaseFirestore.Query = history;
  if (itemId !== undefined && itemId !== null) {
    if (typeof itemId !== "string" || !ID.test(itemId)) throw invalid("Invalid dish ID.");
    query = query.where("itemId", "==", itemId);
  }
  const time = (value: unknown) => {
    if (typeof value !== "number" || !Number.isFinite(value) || value < 0 ||
        value > 8_000_000_000_000) throw invalid("Invalid date.");
    return Timestamp.fromMillis(Math.trunc(value));
  };
  const from = optional(fromMs, time);
  const to = optional(toMs, time);
  if (from) query = query.where("createdAt", ">=", from);
  if (to) query = query.where("createdAt", "<", to);
  query = query.orderBy("createdAt", "desc");
  if (cursor !== undefined && cursor !== null) {
    if (typeof cursor !== "string" || !/^[A-Za-z0-9_-]{1,500}$/.test(cursor)) {
      throw invalid("Invalid page.");
    }
    const last = await history.doc(cursor).get();
    if (!last.exists) throw invalid("Invalid page.");
    query = query.startAfter(last);
  }
  const page = await query.limit(HISTORY_PAGE + 1).get();
  const docs = page.docs.slice(0, HISTORY_PAGE);
  return {
    success: true,
    entries: docs.map((doc) => {
      const e = doc.data();
      return {
        id: doc.id, itemId: e.itemId, itemName: e.itemName,
        previousQuantity: e.previousQuantity, newQuantity: e.newQuantity,
        difference: e.difference, reason: e.reason, source: e.source,
        updatedByName: e.updatedByName, orderId: e.orderId || null,
        createdAtMs: millis(e.createdAt),
      };
    }),
    nextCursor: page.size > HISTORY_PAGE ? docs[docs.length - 1].id : null,
  };
});

// ------------------------------------------------------------ order lifecycle

/**
 * Called by placeOrder inside its transaction, after all of its reads. Throws when a
 * dish cannot be ordered, otherwise writes the deduction and returns fields for the
 * new order. Sharing placeOrder's transaction is what prevents overselling: two
 * orders for the last portion conflict and Firestore re-runs the loser, which then
 * sees zero stock. A repeated submission returns from placeOrder before reaching this.
 */
export function reserveOrderStock(
  tx: Tx, restaurantRef: Ref, orderId: string, lines: StockLine[], menus: Snap[],
): {stockState: string; stockDeductions: StockLine[]} {
  const at = new Date();
  const deductions: StockLine[] = [];
  lines.forEach((line, i) => {
    const dish = menus[i].data();
    const name = dish && typeof dish.name === "string" ? dish.name : "An item";
    if (!dish || !isOrderable(dish, at)) {
      throw new HttpsError("failed-precondition", `${name} is currently unavailable.`);
    }
    if (!isTracked(dish)) return;
    const previous = quantityOf(dish);
    const next = previous - line.quantity;
    if (next < 0) {
      throw new HttpsError("failed-precondition",
        `Only ${previous} of ${name} left. Please update your cart.`);
    }
    tx.update(menus[i].ref, withDerived(dish, {
      availableQuantity: next, soldQuantity: soldOf(dish) + line.quantity, updatedAt: now(),
    }));
    writeAdjustment(tx, adjustmentRef(restaurantRef, `${orderId}_${line.itemId}_order`), {
      itemId: line.itemId, itemName: name, previous, next, reason: "Customer order",
      source: "order", updatedBy: "system", updatedByName: "Customer order", orderId,
    });
    deductions.push({itemId: line.itemId, quantity: line.quantity});
  });
  return {stockState: deductions.length > 0 ? "deducted" : "untracked",
    stockDeductions: deductions};
}

/** Exactly-once restore: the order's stockState flips in the same transaction. */
export async function restoreOrderStock(orderId: string): Promise<boolean> {
  const orderRef = db().collection("orders").doc(orderId);
  return await db().runTransaction(async (tx) => {
    const order = await tx.get(orderRef);
    const status = order.get("orderStatus");
    // Both states are only reachable before food preparation starts.
    if (!order.exists || order.get("stockState") !== "deducted" ||
        (status !== "cancelled" && status !== "rejected")) return false;
    const restaurantRef = db().collection("restaurants").doc(order.get("restaurantId"));
    const lines = (order.get("stockDeductions") || []) as StockLine[];
    const active = lines.length ?
      await tx.getAll(...lines.map((l) => menuRef(restaurantRef, l.itemId))) : [];
    const archived = lines.length ?
      await tx.getAll(...lines.map((l) => archiveRef(restaurantRef, l.itemId))) : [];
    lines.forEach((line, i) => {
      const live = active[i].exists;
      const snap = live ? active[i] : archived[i];
      const dish = snap.data();
      if (!dish || !isTracked(dish)) return;
      const previous = quantityOf(dish);
      const next = previous + line.quantity;
      const changes: Data = {availableQuantity: next,
        soldQuantity: Math.max(0, soldOf(dish) - line.quantity), updatedAt: now()};
      tx.update(snap.ref, live ? withDerived(dish, changes) : changes);
      writeAdjustment(tx, adjustmentRef(restaurantRef, `${orderId}_${line.itemId}_restore`), {
        itemId: line.itemId, itemName: typeof dish.name === "string" ? dish.name : "Dish",
        previous, next,
        reason: status === "rejected" ? "Order rejected" : "Order cancelled",
        source: "order_restore", updatedBy: "system", updatedByName: "System", orderId,
      });
    });
    tx.update(orderRef, {stockState: "restored", stockRestoredAt: now()});
    return true;
  });
}

export const restoreStockOnOrderEnd = onDocumentUpdated(
  {document: "orders/{orderId}", region: REGION, maxInstances: 2, retry: true},
  async (event) => {
    const status = event.data?.after.get("orderStatus");
    if (event.data?.after.get("stockState") === "deducted" &&
        (status === "cancelled" || status === "rejected")) {
      await restoreOrderStock(event.params.orderId);
    }
  });

// ---------------------------------------------------------------- scheduling

/** Keeps isAvailable correct as serving hours start and end. */
export async function refreshScheduledDishes(at: Date = new Date()): Promise<number> {
  const restaurants = await db().collection("restaurants")
    .where("hasScheduledMenu", "==", true).get();
  let changed = 0;
  for (const restaurant of restaurants.docs) {
    const dishes = await restaurant.ref.collection("menuItems").get();
    for (const doc of dishes.docs) {
      if (windowsOf(doc.data()).length === 0 ||
          doc.get("isAvailable") === isOrderable(doc.data(), at)) continue;
      changed += await db().runTransaction(async (tx) => {
        const fresh = await tx.get(doc.ref);
        const dish = fresh.data();
        if (!dish || dish.isAvailable === isOrderable(dish, at)) return 0;
        tx.update(doc.ref, {manuallyEnabled: isManuallyEnabled(dish),
          isAvailable: isOrderable(dish, at)});
        return 1;
      });
    }
  }
  return changed;
}

export const refreshMenuAvailability = onSchedule(
  {schedule: "every 5 minutes", timeZone: "Asia/Kolkata", region: REGION, maxInstances: 1},
  async () => {
    await refreshScheduledDishes();
  });
