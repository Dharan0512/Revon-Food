import Arrow from "../Arrow";
import CustomerHome from "../screens/CustomerHome";
import { hero, mainAction, store } from "@/content/site";

// hero-split (assets/layout/hero-split.html): the words on span-5, the customer app on span-6 start-7.
// The page's one effect, gradient-mesh, is the frame's ground in Revon's yellow; the phone rises from
// its foot and one order card lies on its lower left (hidden under 1280, revon.css).
const meshPalette = JSON.stringify({ bg: "#ffd52a", surface: "#ffe88a", ink: "#3a2f0b", accent: "#ffb800" });
const meshParams = JSON.stringify({ speed: 0.06, lines: 0, calm: 0.5, calmX: 0.2, calmY: 0.85 });

export default function Hero() {
  return (
    <section className="hero hero--split" data-enter aria-labelledby="hero-h">
      <div className="wrap">
        <div className="hero-text grid hero__grid">
          <div className="hero__text span-5">
            <h1 id="hero-h">{hero.h1}</h1>
            <p className="hero__lead">{hero.lead}</p>
            <div className="btn-row">
              <a className="btn btn--primary" href={store.customer}>{mainAction}<Arrow /></a>
              <a className="link" href={hero.secondary.href}>{hero.secondary.label}</a>
            </div>
          </div>
          <div
            className="hero__media span-6 start-7"
            data-fx="gradient-mesh"
            data-fx-seed="41"
            data-fx-palette={meshPalette}
            data-fx-params={meshParams}
          >
            <div className="stage stage--fade-b">
              <div className="at-rise rv-hero-phone">
                <div className="device rv-app" role="img" aria-label="The Revon app's home screen: restaurants within 5 km, open now">
                  <CustomerHome />
                </div>
              </div>
            </div>
            <div className="ly-float">
              <div className="ly-float__row"><span className="ly-live">{hero.float.state}</span><span>{hero.float.amount}</span></div>
              <div className="ly-float__title">{hero.float.title}</div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
