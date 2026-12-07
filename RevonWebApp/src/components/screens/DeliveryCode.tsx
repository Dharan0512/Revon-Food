import { Cash } from "./Glyphs";

// The customer app's order screen once the order is out for delivery: the 6-digit code the rider asks
// for (OrderDetailsActivity; the code is requested only then, docs/apps/customer.md).
export default function DeliveryCode() {
  return (
    <div className="ui ui-panel rv-app w-[340px] max-w-full rounded-xl border border-line bg-paper p-5 text-[13px] leading-[1.35] text-ink shadow-[0_12px_24px_-8px_rgb(0_0_0/0.18)]">
      <div className="flex items-center justify-between">
        <span className="font-semibold">Out for delivery</span>
        <span className="text-[12px] text-muted">Step 6 of 7</span>
      </div>
      <div className="mt-1 text-[12px] text-muted max-sm:hidden">Udupi Tiffin Room · 2 × Masala dosa, 1 × Medu vada</div>
      <div className="mt-4 text-[12px] text-muted">Delivery code</div>
      <div className="mt-1.5 flex gap-1.5">
        {"482916".split("").map((d, i) => (
          <span key={i} className="flex h-11 flex-1 items-center justify-center rounded-lg bg-brand font-mono text-[20px] font-medium text-brand-ink">{d}</span>
        ))}
      </div>
      <div className="mt-3 text-[12px] text-muted">Read this to your rider when the order arrives.</div>
      <div className="mt-4 flex items-center justify-between border-t border-line pt-3 text-[12px]">
        <span className="flex items-center gap-2"><Cash className="size-4 text-muted" />Pay in cash</span>
        <b className="text-[14px] font-semibold">₹275</b>
      </div>
    </div>
  );
}
