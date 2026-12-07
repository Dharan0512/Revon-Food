import type { Metadata, Viewport } from "next";
import KitLoader from "@/components/KitLoader";
import { meta } from "@/content/site";
import "./globals.css";

// The page's head as the design kit's starter.html writes it (references/system.md, Head): the title and
// description, the share tags (share.jpg is the hero's tile from shoot.mjs), the kind metas the checks
// read, the fonts start.mjs printed, then the kit's stylesheets in their own order and Revon's tokens last.
// <link rel="canonical"> waits for the client's domain.
export const metadata: Metadata = {
  title: meta.title,
  description: meta.description,
  icons: { icon: { url: "/favicon.svg", type: "image/svg+xml" } },
  other: { "site-kind": "software", "page-type": "software" },
};

export const viewport: Viewport = {
  width: "device-width",
  initialScale: 1,
  viewportFit: "cover",
  themeColor: meta.themeColor,
};

const KIT_CSS = [
  "/assets/system.css",
  "/assets/ui/cards.css",
  "/assets/motion/motion.css",
  "/assets/backgrounds/backgrounds.css",
  "/assets/layout/layout.css",
  "/assets/icons/icon.css",
  "/assets/ui/base.css",
  "/assets/ui/window/fragment.css",
  "/assets/ui/checklist/fragment.css",
  "/assets/ui/notify/fragment.css",
  "/assets/diagrams/diagram.css",
  "/assets/revon.css",
];

// the hero's entrance waits for motion.js (references/motion.md); the 700 ms mark shows the words anyway
const ENTER = "document.documentElement.classList.add('m-enter');setTimeout(()=>document.documentElement.classList.add('m-enter-done'),700)";
// the moments' guard (assets/moments): their sections hold still until the module runs, or after 2.5 s
const MOMENTS = "document.documentElement.classList.add('mo-js');setTimeout(()=>document.documentElement.classList.add('mo-safe'),2500)";

export default function RootLayout({ children }: LayoutProps<"/">) {
  return (
    <html
      lang="en-IN"
      data-type="software"
      data-radius="round"
      data-ground="sand"
      data-buttons="tonal"
      data-motion=""
      suppressHydrationWarning
    >
      <head>
        <meta property="og:type" content="website" />
        <meta property="og:title" content={meta.title} />
        <meta property="og:description" content="Order from approved restaurants near you and pay the rider in cash. Delivery from ₹25." />
        <meta property="og:image" content="/share.jpg" />
        <meta name="twitter:card" content="summary_large_image" />
        <link rel="preconnect" href="https://fonts.googleapis.com" />
        <link rel="preconnect" href="https://fonts.gstatic.com" crossOrigin="" />
        <link
          rel="stylesheet"
          href="https://fonts.googleapis.com/css2?family=Instrument+Sans:wdth,wght@75..100,400..700&family=DM+Mono:wght@400;500&display=swap"
        />
        {KIT_CSS.map((href) => <link key={href} rel="stylesheet" href={href} />)}
        <script dangerouslySetInnerHTML={{ __html: ENTER }} />
        <script src="/assets/backgrounds/backgrounds.js" />
        <script dangerouslySetInnerHTML={{ __html: MOMENTS }} />
        <link rel="modulepreload" href="/assets/moments/moments.js" />
        <link rel="modulepreload" href="/assets/moments/lib.js" />
        <link rel="modulepreload" href="/assets/moments/iris-opens/moment.js" />
        <link rel="modulepreload" href="/assets/moments/word-highlight/moment.js" />
      </head>
      <body suppressHydrationWarning>
        {children}
        <KitLoader />
      </body>
    </html>
  );
}
