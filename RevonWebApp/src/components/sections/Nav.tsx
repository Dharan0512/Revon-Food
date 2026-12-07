import Logo from "../Logo";
import { mainAction, nav, store } from "@/content/site";

// nav-centre (sections-library.md): the words on the page axis, the logo and the one button on the
// .wrap lines. "Ordering" opens the small menu (plain columns, no card); system.js adds the phone sheet,
// Esc and aria-expanded.
const menu = [
  {
    label: "Order",
    links: [
      { name: "Live menus", line: "Stock in every kitchen", href: "#menus" },
      { name: "Order steps", line: "Seven steps to your door", href: "#ordering" },
      { name: "Delivery fees", line: "₹25 for the first 2 km", href: "#fees" },
    ],
  },
  {
    label: "Partners",
    links: [
      { name: "Restaurant app", line: "An order board for kitchens", href: "#restaurants" },
      { name: "Rider app", line: "Orders from kitchens nearby", href: "#riders" },
    ],
  },
  {
    label: "Help",
    links: [{ name: "Questions", line: "Phones, payment, cancelling", href: "#faq" }],
  },
];

const Chev = () => (
  <svg className="chev" viewBox="0 0 12 12" aria-hidden="true">
    <path d="M3 4.5l3 3 3-3" fill="none" stroke="currentColor" strokeWidth="1.5" strokeLinecap="round" strokeLinejoin="round" />
  </svg>
);

export default function Nav() {
  return (
    <header className="nav nav--centre">
      <div className="wrap nav__bar">
        <a className="skip-link" href="#top">Skip to content</a>
        <Logo />
        <nav className="nav__links" aria-label="Main">
          {nav.map((item) =>
            item.label === "Ordering" ? (
              <div className="nav__item" key={item.href}>
                <a className="nav__link" href={item.href}>{item.label} <Chev /></a>
                <div className="nav__menu">
                  <div className="wrap grid">
                    {menu.map((col) => (
                      <div className="menu-col span-3" key={col.label}>
                        <p className="t-label">{col.label}</p>
                        {col.links.map((l) => (
                          <a href={l.href} key={l.href}>{l.name}<span>{l.line}</span></a>
                        ))}
                      </div>
                    ))}
                  </div>
                </div>
              </div>
            ) : (
              <div className="nav__item" key={item.href}>
                <a className="nav__link" href={item.href}>{item.label}</a>
              </div>
            ),
          )}
        </nav>
        <div className="nav__actions">
          <a className="btn btn--primary" href={store.customer}>{mainAction}</a>
        </div>
        <button className="nav__toggle" type="button" aria-expanded="false" aria-label="Menu">
          <svg width="18" height="18" viewBox="0 0 18 18" aria-hidden="true"><path d="M2 5h14M2 13h14" stroke="currentColor" strokeWidth="1.6" strokeLinecap="round" /></svg>
        </button>
      </div>
    </header>
  );
}
