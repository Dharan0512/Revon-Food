// The delivery fee of the bill beside it, worked out: 4 km by road is ₹25 for the first 2 km and ₹5 for
// each km after (delivery-fee rule, docs/apps/customer.md).
const lines = [
  { name: "First 2 km", value: "₹25" },
  { name: "2 km × ₹5", value: "₹10" },
];

export default function FeeBreakdown() {
  return (
    <div className="ui ui-panel rv-app w-[240px] rounded-xl border border-line bg-paper p-4 text-[12px] leading-[1.35] text-ink shadow-[0_12px_24px_-8px_rgb(0_0_0/0.18)]">
      <div className="text-[13px] font-semibold">Delivery fee · 4 km</div>
      <div className="mt-2 flex flex-col gap-1">
        {lines.map((l) => (
          <div key={l.name} className="flex justify-between"><span>{l.name}</span><span>{l.value}</span></div>
        ))}
      </div>
      <div className="mt-2 flex justify-between border-t border-line pt-2 text-[13px] font-semibold"><span>Fee</span><span>₹35</span></div>
    </div>
  );
}
