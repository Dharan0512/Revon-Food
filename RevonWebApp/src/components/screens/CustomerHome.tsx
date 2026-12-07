import Dish from "./Dish";
import { Bell, ChevronDown, Compass, Heart, Home, Receipt, Search, User } from "./Glyphs";

// The customer app's Home (RevonCustomer ui/HomeFragment): the delivery place, search, filters and the
// restaurants within 5 km, each with its first dish photo as the cover. Where the hero's frame is shorter
// than the phone (under 1280, 1024 and 640) the parts it would cut are left out, so nothing shows half.
const restaurantsNearby = [
  { name: "Deccan Biryani Kitchen", meta: "Biryani · 1.2 km", offer: "2 offers", photo: "biryani" as const },
  { name: "Punjab Rasoi", meta: "North Indian · 2.6 km", offer: "", photo: "paneer" as const },
];

export default function CustomerHome() {
  return (
    <div className="device__screen flex flex-col text-[13px] leading-[1.35]">
      <div className="flex items-center justify-between px-4 pt-3 text-[11px] font-medium">
        <span>9:41</span>
        <span className="flex items-center gap-1">
          <span className="h-2 w-3 rounded-[2px] bg-ink/80" />
          <span className="h-2 w-4 rounded-[2px] border border-ink/70" />
        </span>
      </div>

      <div className="flex items-center justify-between px-4 pt-3">
        <div>
          <div className="text-[11px] text-muted">Deliver to</div>
          <div className="flex items-center gap-1 text-[15px] font-semibold">Home <ChevronDown /></div>
        </div>
        <span className="flex size-9 items-center justify-center rounded-full bg-surface"><Bell /></span>
      </div>

      <div className="mx-4 mt-3 flex h-9 items-center gap-2 rounded-xl bg-surface px-3 text-[12px] text-muted">
        <Search className="size-3.5" /> Search dishes or restaurants
      </div>

      <div className="mt-3 flex gap-1.5 px-4 text-[11px] font-medium">
        <span className="rounded-full bg-brand px-2.5 py-1 text-brand-ink">Open now</span>
        <span className="rounded-full border border-line px-2.5 py-1">Pure veg</span>
        <span className="rounded-full border border-line px-2.5 py-1">Offers</span>
      </div>

      <div className="mt-4 flex items-baseline justify-between px-4">
        <span className="text-[14px] font-semibold">Restaurants within 5 km</span>
        <span className="text-[11px] text-muted">12</span>
      </div>

      <div className="mt-2 flex flex-col gap-3 px-4">
        {restaurantsNearby.map((r, i) => (
          <div key={r.name} className={i === 0 ? "max-sm:hidden" : "max-lg:hidden"}>
            <div className="relative overflow-hidden rounded-xl">
              <Dish k={r.photo} className="h-[112px] w-full" eager />
              {r.offer && (
                <span className="absolute left-2 top-2 rounded-full bg-brand px-2 py-0.5 text-[11px] font-semibold text-brand-ink">{r.offer}</span>
              )}
            </div>
            <div className="mt-1.5 text-[13px] font-semibold">{r.name}</div>
            <div className="text-[12px] text-muted">{r.meta}</div>
          </div>
        ))}
      </div>

      <div className="absolute inset-x-0 bottom-0 flex justify-between max-xl:hidden border-t border-line bg-paper px-3 pb-3 pt-2 text-[11px] text-muted">
        {[
          { label: "Home", Icon: Home, on: true },
          { label: "Explore", Icon: Compass },
          { label: "Orders", Icon: Receipt },
          { label: "Saved", Icon: Heart },
          { label: "Profile", Icon: User },
        ].map(({ label, Icon, on }) => (
          <span key={label} className={`flex flex-col items-center gap-0.5 ${on ? "font-semibold text-ink" : ""}`}>
            <span className={`flex h-6 w-10 items-center justify-center rounded-full ${on ? "bg-brand text-brand-ink" : ""}`}><Icon /></span>
            {label}
          </span>
        ))}
      </div>
    </div>
  );
}
