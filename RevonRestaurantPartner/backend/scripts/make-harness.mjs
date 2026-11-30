/**
 * Test only: builds .harness/ from the repo's reference backend with the placeOrder
 * patch applied, so tests run the real order functions. The Google Routes call is
 * replaced because it needs the network and a paid API key.
 */
import {copyFileSync, mkdirSync, readFileSync, rmSync, writeFileSync} from "node:fs";
import {patch} from "./apply-place-order-patch.mjs";

const root = new URL("../", import.meta.url);
// REVON_INDEX_TS tests a different index.ts, for example the live one before a deploy.
const reference = process.env.REVON_INDEX_TS ??
  new URL("../../RevonDeliveryPartner/BACKEND_REFERENCE_index.ts", root);
const out = new URL(".harness/src/", root);
rmSync(new URL(".harness/", root), {recursive: true, force: true});
mkdirSync(out, {recursive: true});
let source = patch(readFileSync(reference, "utf8"));
const signature = source.indexOf("async function calculateRoadQuote(");
const end = source.indexOf("\nexport const ", signature);
if (signature < 0 || end < 0) throw new Error("calculateRoadQuote was not found.");
source = source.slice(0, signature) +
  "async function calculateRoadQuote(_a: number, _b: number, _c: number, _d: number):\n" +
  "Promise<{roadDistanceMeters: number; deliveryFee: number}> {\n" +
  "  return {roadDistanceMeters: 1200, deliveryFee: 25};\n}\n" + source.slice(end);
writeFileSync(new URL("index.ts", out), source);
for (const file of ["menuInventory.ts", "menuInventoryFunctions.ts"]) {
  copyFileSync(new URL(`src/${file}`, root), new URL(file, out));
}
