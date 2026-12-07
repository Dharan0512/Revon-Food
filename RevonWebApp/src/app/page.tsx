import Closing from "@/components/sections/Closing";
import Faq from "@/components/sections/Faq";
import Fees from "@/components/sections/Fees";
import Hero from "@/components/sections/Hero";
import Menus from "@/components/sections/Menus";
import Nav from "@/components/sections/Nav";
import Ordering from "@/components/sections/Ordering";
import Restaurants from "@/components/sections/Restaurants";
import Riders from "@/components/sections/Riders";
import Statement from "@/components/sections/Statement";

/* type: software (site-kind software): Revon, a food delivery app for Android
   deal: hero split, nav nav-centre, close close-type, footer footer-dark, rhythm surface-pairs,
         buttons tonal, mark replaced by Revon's launcher icon, type instrument (Instrument Sans + DM Mono),
         colours the client's own through start.mjs brand (white, ink #171717, yellow #FFD52A), radius round,
         lit ground sand, effect gradient-mesh in the hero frame (Revon's yellow), card grounds
         painterly-landscape, CSS grounds bg-dusk (#ordering) and bg-band (#faq)
   moments: iris-opens (#restaurants, from the base ground), word-highlight (the statement)
   The page is a stack of screens (layout-v4.md): the hero alone on the first, every other section one
   screen, #ordering two (.g2). */
export default function Home() {
  return (
    <>
      <Nav />
      <main id="top">
        <Hero />
        <Menus />
        <Ordering />
        <Restaurants />
        <Riders />
        <Statement />
        <Fees />
        <Faq />
      </main>
      <Closing credits={<a className="credits" href="/credits.html">Photographs via Wikimedia Commons</a>} />
    </>
  );
}
