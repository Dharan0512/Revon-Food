import Dish from "./Dish";
import { Plus, Veg } from "./Glyphs";

// The customer app's restaurant screen (RestaurantMenuActivity): live stock on every dish, offers as a
// struck list price, "Only N left", sold out, and "Unavailable" outside a dish's serving times.
type Row = {
  name: string;
  price: string;
  list?: string;
  note?: string;
  state?: "low" | "out" | "off";
  photo: "dosa" | "vada" | "idli" | "meals" | "plainDosa" | "platter" | "sambarIdli";
  qty?: number;
};

const dishes: Row[] = [
  { name: "Masala dosa", price: "₹90", list: "₹110", note: "Only 3 left", state: "low", photo: "dosa", qty: 2 },
  { name: "Medu vada, 2 pieces", price: "₹60", photo: "vada", qty: 1 },
  { name: "Idli, 3 pieces", price: "₹55", note: "Only 6 left", state: "low", photo: "idli" },
  { name: "Mini meals", price: "₹150", note: "Sold out", state: "out", photo: "meals" },
  { name: "Ghee roast dosa", price: "₹120", photo: "plainDosa" },
  { name: "Tiffin platter", price: "₹160", note: "Unavailable", state: "off", photo: "platter" },
  { name: "Sambar idli", price: "₹65", photo: "sambarIdli" },
];

export default function MenuPane() {
  return (
    <div className="ui ui-panel flex h-full flex-col bg-paper text-[13px] leading-[1.35] text-ink">
      <div className="flex items-start justify-between gap-4 border-b border-line px-6 pb-4 pt-5">
        <div>
          <div className="text-[18px] font-semibold tracking-[-0.01em]">Udupi Tiffin Room</div>
          <div className="mt-0.5 text-[12px] text-muted">South Indian · 0.8 km · pure veg</div>
        </div>
        <span className="rounded-full bg-veg/10 px-2.5 py-1 text-[12px] font-medium text-veg">Open</span>
      </div>
      <div className="flex gap-5 border-b border-line px-6 text-[13px]">
        <span className="border-b-2 border-ink py-2.5 font-semibold">Tiffin</span>
        <span className="py-2.5 text-muted">Meals</span>
        <span className="py-2.5 text-muted">Sweets</span>
        <span className="py-2.5 text-muted">Drinks</span>
      </div>
      <div className="flex flex-col">
        {dishes.map((d) => (
          <div key={d.name} className={`flex items-center gap-4 border-b border-line px-6 py-3 ${d.state === "out" || d.state === "off" ? "text-muted" : ""}`}>
            <Dish k={d.photo} thumb className={`size-14 shrink-0 rounded-lg ${d.state === "out" ? "opacity-50 grayscale" : ""}`} />
            <div className="min-w-0 flex-1">
              <div className="flex items-center gap-1.5 font-medium"><Veg />{d.name}</div>
              <div className="mt-0.5 flex items-baseline gap-2 text-[12px]">
                <span className="font-medium text-ink">{d.price}</span>
                {d.list && <span className="text-muted line-through">{d.list}</span>}
                {d.note && (
                  <span className={d.state === "low" ? "font-medium text-nonveg" : "text-muted"}>{d.note}</span>
                )}
              </div>
            </div>
            {d.state === "out" || d.state === "off" ? (
              <span className="rounded-lg border border-line px-3 py-1.5 text-[12px]">{d.state === "out" ? "Sold out" : "Later"}</span>
            ) : d.qty ? (
              <span className="flex items-center gap-2.5 rounded-lg bg-brand px-2.5 py-1.5 text-[12px] font-semibold text-brand-ink">
                <span aria-hidden="true">−</span>{d.qty}<Plus className="size-3" />
              </span>
            ) : (
              <span className="flex items-center gap-1 rounded-lg bg-ink/8 px-3 py-1.5 text-[12px] font-semibold">Add <Plus className="size-3" /></span>
            )}
          </div>
        ))}
      </div>
    </div>
  );
}
