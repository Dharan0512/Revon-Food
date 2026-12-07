import { riders } from "@/content/site";

// The rider dispatch as one pulsing diagram (assets/diagrams, layout "free"), on the surface ground
// that pairs with the restaurants section. The nearest online rider takes the order and the way opens
// in Google Maps; a rider whose location is two minutes old is passed over. The pulse is the section's
// one loop (data-ui-loop); the soft light under the lines is the kit's "glow" ground.
const spec = {
  layout: "free",
  ground: "glow dots",
  alt: "An order ready for pickup goes to the nearest online rider, 0.6 km away, whose location is 8 seconds old. A rider whose location is 2 minutes old is passed over. The way opens in Google Maps.",
  nodes: [
    { id: "order", label: "Order 4F7K", icon: "ui:package", meta: "Ready", at: [0.13, 0.5], atCompact: [0.5, 0.1] },
    { id: "revon", label: "Revon", icon: "ui:map-pin", at: [0.38, 0.5], atCompact: [0.5, 0.36] },
    { id: "near", label: "Rider, 0.6 km", icon: "ui:bike", meta: "8 s ago", done: true, at: [0.64, 0.28], atCompact: [0.27, 0.62] },
    { id: "old", label: "Rider, 1.2 km", icon: "ui:bike", meta: "2 min ago", at: [0.64, 0.72], atCompact: [0.73, 0.62] },
    { id: "maps", label: "Google Maps", icon: "google-maps", at: [0.88, 0.28], atCompact: [0.27, 0.88] },
  ],
  edges: [
    { from: "order", to: "revon" },
    { from: "revon", to: "near", curve: "elbow" },
    { from: "revon", to: "old", curve: "elbow", idle: true },
    { from: "near", to: "maps" },
  ],
};

export default function Riders() {
  return (
    <section className="section ground-surface" id="riders" aria-labelledby="riders-h">
      <div className="wrap">
        <div className="section-head section-head--row">
          <div>
            <h2 id="riders-h">{riders.h2}</h2>
            <p>{riders.text}</p>
          </div>
          <a className="link" href={riders.link.href}>{riders.link.label}</a>
        </div>
        <div className="frame fill rv-dispatch" data-ui-loop>
          <div className="dg" data-diagram="">
            <script type="application/json" dangerouslySetInnerHTML={{ __html: JSON.stringify(spec) }} />
          </div>
        </div>
      </div>
    </section>
  );
}
