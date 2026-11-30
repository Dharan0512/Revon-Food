#!/usr/bin/env node
/**
 * Adds stock reservation to placeOrder and exports the add-on from index.ts.
 *   node apply-place-order-patch.mjs functions/src/index.ts          (preview)
 *   node apply-place-order-patch.mjs functions/src/index.ts --write  (keeps index.ts.bak)
 * Every anchor must match exactly once inside placeOrder, otherwise nothing is written.
 */
import {copyFileSync, readFileSync, writeFileSync} from "node:fs";
import {pathToFileURL} from "node:url";

const IMPORT = "import {reserveOrderStock} from \"./menuInventory\";\n";
const EXPORT = "\nexport * from \"./menuInventoryFunctions\";\n";

export function patch(source) {
  if (source.includes("reserveOrderStock")) throw new Error("Already patched.");
  const start = source.indexOf("export const placeOrder");
  if (start < 0) throw new Error("placeOrder was not found.");
  const nextExport = source.indexOf("\nexport ", start + 1);
  const end = nextExport < 0 ? source.length : nextExport;
  let body = source.slice(start, end);
  const once = (anchor, replacement) => {
    const parts = body.split(anchor);
    if (parts.length !== 2) {
      throw new Error(`Expected exactly one "${anchor.trim()}" in placeOrder, ` +
        `found ${parts.length - 1}. Apply the patch by hand (see DEPLOY.md).`);
    }
    body = parts.join(replacement);
  };
  // Names the patch relies on must exist in this version of placeOrder.
  for (const name of ["restaurantRef", "orderId", "requestedItems", "menuSnapshots"]) {
    if (!new RegExp(`\\b${name}\\b`).test(body)) {
      throw new Error(`placeOrder no longer uses "${name}". Apply the patch by hand.`);
    }
  }
  once("      transaction.create(orderRef, {\n",
    "      const stock = reserveOrderStock(\n" +
    "        transaction, restaurantRef, orderId, requestedItems, menuSnapshots);\n" +
    "      transaction.create(orderRef, {\n        ...stock,\n");
  const imports = [...source.slice(0, start).matchAll(/^import .*\n/gm)];
  const at = imports.length ? imports.at(-1).index + imports.at(-1)[0].length : 0;
  return source.slice(0, at) + IMPORT + source.slice(at, start) + body +
    source.slice(end).replace(/\n*$/, "\n") + EXPORT;
}

if (import.meta.url === pathToFileURL(process.argv[1] ?? "").href) {
  const [file, flag] = process.argv.slice(2);
  if (!file) {
    console.error("Usage: apply-place-order-patch.mjs <index.ts> [--write]");
    process.exit(1);
  }
  try {
    const result = patch(readFileSync(file, "utf8"));
    if (flag === "--write") {
      copyFileSync(file, `${file}.bak`);
      writeFileSync(file, result);
      console.log(`Patched ${file}. The original is ${file}.bak`);
    } else {
      console.log("The patch applies cleanly. Run again with --write to change the file.");
    }
  } catch (error) {
    console.error(error.message);
    process.exit(1);
  }
}
