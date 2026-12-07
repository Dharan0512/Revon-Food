import type { Metadata } from "next";
import Link from "next/link";
import credits from "../../../public/assets/img/credits.json";
import { photos } from "@/content/site";

// The photograph credits the footer's one line links to (photos.mjs credits): every stand-in photograph
// the page shows, its author, licence and source page. Exported as out/credits.html.
export const metadata: Metadata = {
  title: "Revon: photograph credits",
  description: "The photographers, licences and source pages of the photographs on the Revon website.",
};

const used = new Set<string>(Object.values(photos).map((p) => p.id));

export default function Credits() {
  const list = credits.photos.filter((p) => used.has(p.id));
  return (
    <main className="wrap" id="top">
      <section className="section credits-list" id="credits" aria-labelledby="credits-h">
        <p><Link className="link" href="/">Revon</Link></p>
        <h1 id="credits-h">Photograph credits</h1>
        <ul className="rows">
          {list.map((p) => (
            <li key={p.id}>
              <span className="rows__name">
                <a href={p.page}>{p.alt}</a>, by {p.by}
              </span>
              <span className="rows__value">
                <a href={p.licenceUrl}>{p.licence}</a>, {p.source}
              </span>
            </li>
          ))}
        </ul>
      </section>
    </main>
  );
}
