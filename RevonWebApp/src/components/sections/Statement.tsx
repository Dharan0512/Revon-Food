import { statement } from "@/content/site";

// The statement on the inverse ground, the page's second dealt moment, word-highlight
// (assets/moments/_demo/in-page.html): one sentence and one strong word, in Revon's yellow.
export default function Statement() {
  return (
    <section className="section statement ground-inverse" id="how" data-moment="word-highlight" aria-label={statement.label}>
      <div className="wrap">
        <p className="t-label">{statement.label}</p>
        <p className="mo-wh__text">
          {statement.before} <strong>{statement.strong}</strong> {statement.after}
        </p>
      </div>
    </section>
  );
}
