import PartnerIncoming from "../screens/PartnerIncoming";
import { restaurants } from "@/content/site";

// split-text-left on the surface ground, the section's dealt moment iris-opens (from the base ground
// of the section before it). The frame holds the restaurant partner app on its own dark palette,
// rising from the frame's foot.
export default function Restaurants() {
  return (
    <section
      className="section ground-surface"
      id="restaurants"
      aria-labelledby="restaurants-h"
      data-moment="iris-opens"
      data-moment-opts='{"from":"base"}'
    >
      <div className="wrap">
        <div className="grid grid--top fill">
          <div className="span-5 stack-5">
            <h2 id="restaurants-h">{restaurants.h2}</h2>
            <p className="t-lead">{restaurants.text}</p>
            <ul className="checks">
              {restaurants.facts.map((f) => <li key={f}>{f}</li>)}
            </ul>
            <a className="link" href={restaurants.link.href}>{restaurants.link.label}</a>
          </div>
          <div className="frame frame--fill span-6 start-7">
            <div className="stage stage--fade-b">
              <div className="at-rise rv-partner-phone">
                <div className="device rv-partner" role="img" aria-label="The Revon restaurant app: two new orders in Incoming, each with Accept and Reject">
                  <PartnerIncoming />
                </div>
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
