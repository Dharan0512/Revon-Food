// The customer app's cancel prompt (cancelCustomerOrder: only while placed or accepted). The kitchen's
// stock is put back when the order is cancelled (docs/checklist.md).
const items = [
  { name: "2 × Masala dosa", value: "₹180" },
  { name: "1 × Medu vada", value: "₹60" },
];

export default function CancelOrder() {
  return (
    <div className="ui ui-panel rv-app w-[340px] max-w-full rounded-xl border border-line bg-paper p-5 text-[13px] leading-[1.35] text-ink shadow-[0_12px_24px_-8px_rgb(0_0_0/0.18)]">
      <div className="flex items-center justify-between text-[12px]">
        <span className="rounded-full bg-surface px-2.5 py-1 font-medium">Accepted</span>
        <span className="text-muted">8:12 pm</span>
      </div>
      <div className="mt-3 flex flex-col gap-1 border-b border-line pb-3">
        {items.map((it) => (
          <div key={it.name} className="flex justify-between"><span>{it.name}</span><span>{it.value}</span></div>
        ))}
      </div>
      <div className="mt-3 text-[15px] font-semibold">Cancel this order?</div>
      <div className="mt-1 text-[12px] text-muted">Udupi Tiffin Room has not started cooking. The dosas and the vada go back into stock.</div>
      <div className="mt-4 flex gap-2">
        <span className="flex-1 rounded-lg border border-line py-2 text-center text-[13px] font-medium">Keep order</span>
        <span className="flex-1 rounded-lg bg-ink py-2 text-center text-[13px] font-semibold text-paper">Cancel order</span>
      </div>
    </div>
  );
}
