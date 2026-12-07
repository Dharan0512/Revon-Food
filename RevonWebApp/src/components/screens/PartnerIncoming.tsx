// The restaurant partner app's order board (IncomingOrdersActivity), in its own dark palette
// (#101010, cards #1D1D1D, yellow #FDD103): the four boards with their counts, then a new order
// with Accept and Reject.
const boards = [
  { label: "Incoming", n: 2, on: true },
  { label: "Accepted", n: 1 },
  { label: "Preparing", n: 3 },
  { label: "Ready", n: 1 },
];

const orders = [
  { id: "Order 4F7K", time: "8:12 pm", items: ["2 × Masala dosa", "1 × Medu vada"], total: "₹240" },
  { id: "Order 4F7M", time: "8:14 pm", items: ["1 × Mini meals", "1 × Sambar idli"], total: "₹215" },
];

export default function PartnerIncoming() {
  return (
    <div className="device__screen flex flex-col bg-partner text-[13px] leading-[1.35] text-white">
      <div className="flex items-center justify-between px-4 pt-3 text-[11px] font-medium text-white/80">
        <span>8:12</span>
        <span className="h-2 w-4 rounded-[2px] border border-white/60" />
      </div>
      <div className="flex items-center justify-between px-4 pt-3">
        <div>
          <div className="text-[11px] text-white/60">Udupi Tiffin Room</div>
          <div className="text-[16px] font-semibold">Orders</div>
        </div>
        <span className="flex items-center gap-1.5 rounded-full bg-partner-card px-2.5 py-1 text-[11px] font-medium">
          <span className="size-1.5 rounded-full bg-partner-yellow" />Open
        </span>
      </div>
      <div className="mt-3 flex gap-1.5 px-4">
        {boards.map((b) => (
          <span key={b.label} className={`flex-1 rounded-lg px-1 py-1.5 text-center ${b.on ? "bg-partner-yellow text-partner" : "border border-white/10 text-white/80"}`}>
            <span className="block text-[15px] font-semibold">{b.n}</span>
            <span className="block text-[11px]">{b.label}</span>
          </span>
        ))}
      </div>
      <div className="mt-3 flex flex-col gap-2.5 px-4">
        {orders.map((o) => (
          <div key={o.id} className="rounded-xl bg-partner-card p-3">
            <div className="flex items-center justify-between">
              <span className="font-semibold">{o.id}</span>
              <span className="text-[11px] text-white/60">{o.time}</span>
            </div>
            <div className="mt-2 flex flex-col gap-0.5 text-[12px] text-white/85">
              {o.items.map((i) => <span key={i}>{i}</span>)}
            </div>
            <div className="mt-2 flex items-center justify-between border-t border-white/10 pt-2 text-[12px]">
              <span className="text-white/60">Cash on delivery</span>
              <span className="font-semibold">{o.total}</span>
            </div>
            <div className="mt-2.5 flex gap-2">
              <span className="flex-1 rounded-lg border border-white/20 py-1.5 text-center text-[12px] font-medium">Reject</span>
              <span className="flex-1 rounded-lg bg-partner-yellow py-1.5 text-center text-[12px] font-semibold text-partner">Accept</span>
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}
