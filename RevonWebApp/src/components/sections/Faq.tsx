import { closing, faq } from "@/content/site";

// faq on the dealt CSS ground bg-band: the h2 and a line on the left, every answer open on the right.
const mail = closing.columns.find((c) => c.h === "Help")!.links.find((l) => l.href.startsWith("mailto:"))!;

export default function Faq() {
  return (
    <section className="section bg-band" id="faq" aria-labelledby="faq-h">
      <div className="wrap">
        <div className="grid grid--top">
          <div className="span-5 stack-4">
            <h2 id="faq-h">{faq.h2}</h2>
            <p>{faq.line}</p>
            <a className="link" href={mail.href}>{mail.label}</a>
          </div>
          <div className="faq span-6 start-7">
            {faq.items.map((it) => (
              <div className="faq__item" key={it.q}>
                <h3>{it.q}</h3>
                <p>{it.a}</p>
              </div>
            ))}
          </div>
        </div>
      </div>
    </section>
  );
}
