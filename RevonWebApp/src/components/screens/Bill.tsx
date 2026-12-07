import { Cash } from "./Glyphs";

// The customer app's checkout bill (CheckoutActivity): item total, the delivery fee by road distance
// (₹25 up to 2 km, then ₹5 a km: 4 km is ₹35), the ₹0 platform fee, cash on delivery.
const lines = [
  { name: "2 × Masala dosa", value: "₹180" },
  { name: "1 × Medu vada", value: "₹60" },
];
const bill = [
  { name: "Item total", value: "₹240" },
  { name: "Delivery fee · 4 km", value: "₹35" },
  { name: "Platform fee", value: "₹0" },
];

export default function Bill() {
  return (
    <div className="ui ui-panel rv-app rounded-xl border border-line bg-paper p-5 text-[13px] leading-[1.35] text-ink shadow-[0_12px_24px_-8px_rgb(0_0_0/0.18)]">
      <div className="flex items-baseline justify-between">
        <span className="text-[15px] font-semibold">Bill details</span>
        <span className="text-[12px] text-muted">Udupi Tiffin Room</span>
      </div>
      <div className="mt-3 flex flex-col gap-1.5 border-b [--tw-border-style:dashed] border-line pb-3">
        {lines.map((l) => (
          <div key={l.name} className="flex justify-between"><span>{l.name}</span><span>{l.value}</span></div>
        ))}
      </div>
      <div className="mt-3 flex flex-col gap-1.5 text-muted">
        {bill.map((l) => (
          <div key={l.name} className="flex justify-between"><span>{l.name}</span><span className="text-ink">{l.value}</span></div>
        ))}
      </div>
      <div className="mt-3 flex justify-between border-t border-line pt-3 text-[15px] font-semibold">
        <span>To pay</span><span>₹275</span>
      </div>
      <div className="mt-4 flex items-center gap-2 rounded-lg bg-surface px-3 py-2.5 text-[12px]">
        <Cash className="size-4" />
        <span>Cash on delivery</span>
      </div>
      <div className="mt-3 rounded-lg bg-brand py-2.5 text-center text-[13px] font-semibold text-brand-ink">Place order · ₹275</div>
    </div>
  );
}
