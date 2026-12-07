import type { NextConfig } from "next";

// A static export: `next build` writes the whole site to out/ as plain HTML, CSS and JS.
// Cache Components and Partial Prefetching are not supported with output: "export"
// (node_modules/next/dist/docs/app/guides/static-exports.md), so they stay off.
const nextConfig: NextConfig = {
  output: "export",
  images: { unoptimized: true },
  turbopack: {
    rules: {
      "*.css": {
        loaders: ["@tailwindcss/turbopack"],
        as: "*.css",
      },
    },
  },
};

export default nextConfig;
