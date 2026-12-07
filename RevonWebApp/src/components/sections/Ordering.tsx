import CancelOrder from "../screens/CancelOrder";
import DeliveryCode from "../screens/DeliveryCode";
import OrderNotes from "../screens/OrderNotes";
import OrderTracker from "../screens/OrderTracker";
import { ordering } from "@/content/site";

// features-2x2 over two screens (.g2) on the dealt CSS ground bg-dusk. Each panel is the card ground
// painterly-landscape, held still, a seed each, lit by the page's sand ground (system.js). The order
// tracker is the group's one loop; the other three hold and play under the pointer.
const params = JSON.stringify({ drift: 0, blur: 1, brush: 0.35, slope: 0, hillY: 0.3, horizon: 0.62, calmY: 0.95 });
// every piece 40px down (24px on a phone; the notes 16px, so two stay whole above the phone panel's fade)
const at = (w: number, sm = 24) => ({ "--fit-max": `${w}px`, "--ax": `max(24px, 50% - ${w / 2}px)`, "--ay": "40px", "--ay-sm": `${sm}px` });

function Card({ i, children, style, loop }: { i: number; children: React.ReactNode; style: object; loop?: boolean }) {
  const c = ordering.cards[i];
  return (
    <article className="card card--row card--open span-6">
      <h3>{c.title}</h3>
      <p>{c.body}</p>
      <div className="panel" data-fx="painterly-landscape" data-fx-seed={String(21 + i * 7)} data-fx-params={params}>
        <div className="stage stage--fade-b">
          <div className="at-rise fit" style={style as React.CSSProperties} {...(loop ? { "data-ui-loop": "" } : {})}>
            {children}
          </div>
        </div>
      </div>
    </article>
  );
}

export default function Ordering() {
  return (
    <section className="section g2 bg-dusk" id="ordering" aria-labelledby="ordering-h">
      <div className="wrap">
        <div className="group">
          <div className="section-head">
            <h2 id="ordering-h">{ordering.h2} <span className="muted">{ordering.h2Muted}</span></h2>
          </div>
          <div className="grid">
            <Card i={0} style={at(340)} loop><OrderTracker /></Card>
            <Card i={1} style={at(380, 16)}><OrderNotes /></Card>
          </div>
        </div>
        <div className="grid">
          <Card i={2} style={at(340)}><DeliveryCode /></Card>
          <Card i={3} style={at(340)}><CancelOrder /></Card>
        </div>
      </div>
    </section>
  );
}
