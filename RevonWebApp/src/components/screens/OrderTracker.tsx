// The kit's `checklist` fragment (assets/ui/checklist), rewritten to the customer app's order tracking:
// the seven order states (docs/claude.md). Its loop ticks the open steps in turn; the count keeps its
// words and only its first figure follows.
const steps = ["Placed", "Accepted", "Preparing", "Ready for pickup", "Picked up", "Out for delivery", "Delivered"];
const done = 3;

const Tick = () => (
  <span className="ui-check__box"><svg viewBox="0 0 16 16"><path d="m4.5 8.2 2.3 2.3 4.7-5" /></svg></span>
);

export default function OrderTracker() {
  return (
    <div className="ui ui-panel ui-checks rv-app" data-ui="checklist">
      <div className="ui-checks__head">
        <div className="ui-title">Udupi Tiffin Room · ₹275</div>
        <span className="ui-spacer"></span>
        <div className="ui-meta" data-checks-count>{done} of 7</div>
      </div>
      <div className="ui-checks__bar"><i data-checks-bar style={{ ["--k" as string]: done / 7 }}></i></div>
      <ul className="ui-checks__list">
        {steps.map((s, i) => (
          <li key={s} className={`ui-check${i < done ? " is-done" : ""}`}>
            <Tick />
            <span className="ui-check__label">{s}</span>
          </li>
        ))}
      </ul>
    </div>
  );
}
