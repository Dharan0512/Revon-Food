import { defineConfig, globalIgnores } from "eslint/config";
import nextVitals from "eslint-config-next/core-web-vitals";
import nextTs from "eslint-config-next/typescript";

const eslintConfig = defineConfig([
  ...nextVitals,
  ...nextTs,
  {
    rules: {
      // The design kit in public/assets is loaded as plain files, as the kit requires (SKILL.md, The run):
      // its stylesheets as <link> tags in their fixed order, backgrounds.js before the first paint, and
      // plain <img> in a static export with unoptimized images.
      "@next/next/no-css-tags": "off",
      "@next/next/no-sync-scripts": "off",
      "@next/next/no-img-element": "off",
      // A Pages Router rule: in the App Router the root layout's <head> is shared by every page.
      "@next/next/no-page-custom-font": "off",
    },
  },
  // Override default ignores of eslint-config-next.
  globalIgnores([
    // Default ignores of eslint-config-next:
    ".next/**",
    "out/**",
    "build/**",
    "next-env.d.ts",
    // The design kit's own files: copied as they are and never edited (SKILL.md, Never).
    "public/assets/**",
    // The design checks' working folders: their Chrome profile and screenshots.
    ".taste-skill/**",
    "shots/**",
  ]),
]);

export default eslintConfig;
