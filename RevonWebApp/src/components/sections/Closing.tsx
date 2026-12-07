import Arrow from "../Arrow";
import Logo from "../Logo";
import { closing, mainAction, store } from "@/content/site";

// footer.closing: the dealt close (close-type: the h2, a line, the big button across the .wrap) and
// the dealt footer (footer-dark on the inverse ground, where Revon's yellow is the action colour).
export default function Closing({ credits }: { credits: React.ReactNode }) {
  return (
    <footer className="footer closing footer--dark ground-inverse" id="contact" aria-labelledby="close-h">
      <div className="wrap">
        <div className="closing__cta close--type">
          <div className="section-head">
            <h2 id="close-h">{closing.h2}</h2>
            <p>{closing.line}</p>
          </div>
          <a className="btn btn--primary btn--xl btn--wide" href={store.customer}>{mainAction}<Arrow /></a>
        </div>
        <div className="closing__links">
          <div className="grid">
            <div className="span-4 stack-4">
              <Logo lazy />
              <p className="footer__lede">{closing.lede}</p>
            </div>
            {closing.columns.map((col) => (
              <div className="span-2 footer__col" key={col.h}>
                <h3>{col.h}</h3>
                <ul>
                  {col.links.map((l) => <li key={l.label}><a href={l.href}>{l.label}</a></li>)}
                </ul>
              </div>
            ))}
          </div>
          <div className="footer__legal">
            <span>© 2026 Revon. {closing.trademarks}</span>
            {credits}
          </div>
        </div>
      </div>
    </footer>
  );
}
