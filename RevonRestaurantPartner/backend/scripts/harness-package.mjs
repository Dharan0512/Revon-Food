/** Test only: makes .harness a loadable functions folder for the emulator. */
import {existsSync, symlinkSync, writeFileSync} from "node:fs";
const dir = new URL("../.harness/", import.meta.url);
writeFileSync(new URL("package.json", dir), JSON.stringify({
  name: "harness", main: "lib/index.js", engines: {node: "20"},
  dependencies: {"firebase-admin": "13.10.0", "firebase-functions": "^6.1.0"},
}, null, 2));
writeFileSync(new URL(".secret.local", dir), "REVON_OTP_SIGNING_KEY=x\nREVON_ROUTES_API_KEY=x\n");
const modules = new URL("node_modules", dir);
if (!existsSync(modules)) symlinkSync("../node_modules", modules);
