// The kit's `window` fragment (assets/ui/window), rewritten to the customer app's list of restaurants
// within 5 km. The root's open word is one no row uses, so the list holds still (app-frame recipe).
const rows = [
  { who: "Udupi Tiffin Room", sub: "South Indian · 3 offers", st: "Open", km: "0.8 km", tone: 1, picked: true },
  { who: "Deccan Biryani Kitchen", sub: "Biryani · 2 offers", st: "Open", km: "1.2 km", tone: 3 },
  { who: "Punjab Rasoi", sub: "North Indian, tandoor", st: "Open", km: "2.6 km", tone: 4 },
  { who: "Chettinad Mess", sub: "Chettinad · non-veg", st: "Open", km: "3.1 km", tone: 2 },
  { who: "Malabar Kitchen", sub: "Kerala, seafood", st: "Closed", km: "3.4 km", tone: 5 },
  { who: "Tandoor Street", sub: "Kebabs and rolls", st: "Open", km: "3.9 km", tone: 3 },
  { who: "Andhra Meals", sub: "Andhra thali · 1 offer", st: "Open", km: "4.2 km", tone: 1 },
  { who: "Pav Bhaji Corner", sub: "Street food", st: "Closed", km: "4.4 km", tone: 4 },
  { who: "Kolkata Rolls", sub: "Rolls and chowmein", st: "Open", km: "4.8 km", tone: 2 },
];

const initials = (s: string) => s.split(" ").slice(0, 2).map((w) => w[0]).join("");

export default function RestaurantList() {
  return (
    <div className="ui ui-panel ui-win" data-ui="window" data-open="Queued" data-work="Taking" data-done="Taken">
      <div className="ui-win__bar">
        <span className="ui-dots" aria-hidden="true"><i></i><i></i><i></i></span>
        <span className="ui-win__crumb">
          <svg className="ui-brand" aria-hidden="true" viewBox="20 18 72 72"><rect x="20" y="18" width="72" height="72" rx="16" fill="#171717" /><path fill="#FFD52A" fillRule="evenodd" d="M40,34 H57 C66,34 71,39 71,46.5 C71,52 68,56 63,57.8 L72,74 H61.5 L53.6,59 H49.5 V74 H40 Z M49.5,42 V51.5 H56 C59.5,51.5 61.5,49.8 61.5,46.8 C61.5,43.7 59.5,42 56,42 Z" /></svg>
          Revon <i>/</i> <b>Nearby</b>
        </span>
        <span className="ui-spacer"></span>
        <span className="ui-win__search" aria-hidden="true">
          <svg className="ui-icon" viewBox="0 0 16 16"><circle cx="7" cy="7" r="4.5" /><path d="m10.5 10.5 3 3" /></svg>
          <span className="ui-win__ph">Search</span>
        </span>
      </div>
      <div className="ui-win__body">
        <nav className="ui-win__side" aria-hidden="true">
          <span className="ui-win__nav is-on"><svg className="ui-icon" viewBox="0 0 16 16"><path d="M8 14s4.5-4 4.5-7.5a4.5 4.5 0 0 0-9 0C3.5 10 8 14 8 14z" /><circle cx="8" cy="6.5" r="1.5" /></svg>Nearby<em>12</em></span>
          <span className="ui-win__nav"><svg className="ui-icon" viewBox="0 0 16 16"><rect x="3" y="3" width="10" height="10" rx="1.5" /><circle cx="8" cy="8" r="2" /></svg>Veg<em>5</em></span>
          <span className="ui-win__nav"><svg className="ui-icon" viewBox="0 0 16 16"><path d="M2.5 8.5V3.5a1 1 0 0 1 1-1h5l5 5-6 6z" /><circle cx="5.5" cy="5.5" r="1" /></svg>Offers<em>3</em></span>
          <span className="ui-win__nav"><svg className="ui-icon" viewBox="0 0 16 16"><path d="M8 13.5S2.5 10.3 2.5 6.3A2.8 2.8 0 0 1 8 5a2.8 2.8 0 0 1 5.5 1.3C13.5 10.3 8 13.5 8 13.5z" /></svg>Saved<em>2</em></span>
          <span className="ui-win__label">Cuisines</span>
          <span className="ui-win__nav"><span className="ui-win__hash">#</span>South Indian</span>
          <span className="ui-win__nav"><span className="ui-win__hash">#</span>Biryani</span>
        </nav>
        <div className="ui-win__main">
          <div className="ui-win__cols" aria-hidden="true"><span>Restaurant</span><span>Cuisine</span><span>Status</span><span>Distance</span></div>
          <ul className="ui-win__rows">
            {rows.map((r) => (
              <li key={r.who} className={`ui-win__row${r.picked ? " is-picked" : ""}`} data-row>
                <span className="ui-avatar" data-tone={r.tone}>{initials(r.who)}</span>
                <span className="ui-win__who">{r.who}</span>
                <span className="ui-win__sub">{r.sub}</span>
                <span className={`ui-win__st${r.st === "Open" ? " is-done" : ""}`} data-st>{r.st}</span>
                <span className="ui-win__age">{r.km}</span>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </div>
  );
}
