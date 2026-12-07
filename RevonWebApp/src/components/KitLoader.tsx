"use client";

import { useEffect } from "react";

// The design kit's scripts (public/assets) change the page's DOM: they add pause buttons, split the
// statement into words, draw the diagram and start the fragments. React must hydrate the server HTML
// first, or it would find a different DOM and render the page again, dropping those changes. So the
// kit is started here, once, after hydration. Each script also checks document.readyState, so a late
// start is fine.
const KIT = [
  "/assets/system.js",
  "/assets/motion/motion.js",
  "/assets/layout/layout.js",
  "/assets/diagrams/mount.js",
];

export default function KitLoader() {
  useEffect(() => {
    const html = document.documentElement;
    if (html.dataset.kit) return; // React's dev StrictMode runs effects twice
    html.dataset.kit = "on";
    for (const src of KIT) {
      const s = document.createElement("script");
      s.type = "module";
      s.src = src;
      document.body.appendChild(s);
    }
  }, []);
  return null;
}
