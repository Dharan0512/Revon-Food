// Small line glyphs for the drawn app screens (16px grid, Lucide-like strokes), and India's food-type
// marks as the Revon apps draw them: a green square with a dot for veg, a red one with a triangle for
// non-veg.

type P = { className?: string };
const base = "inline-block shrink-0 fill-none stroke-current [stroke-linecap:round] [stroke-linejoin:round]";

export const Search = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><circle cx="7" cy="7" r="4.5" /><path d="m10.5 10.5 3 3" /></svg>
);
export const ChevronDown = ({ className = "size-3.5" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.8} className={`${base} ${className}`} aria-hidden="true"><path d="m4 6 4 4 4-4" /></svg>
);
export const Bell = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><path d="M4 11V7a4 4 0 0 1 8 0v4l1 1.5H3z" /><path d="M6.5 14a1.5 1.5 0 0 0 3 0" /></svg>
);
export const Home = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><path d="M2.5 7.5 8 3l5.5 4.5V13a.5.5 0 0 1-.5.5h-3v-4H6v4H3a.5.5 0 0 1-.5-.5z" /></svg>
);
export const Compass = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><circle cx="8" cy="8" r="5.5" /><path d="m10.2 5.8-1.3 3.1-3.1 1.3 1.3-3.1z" /></svg>
);
export const Receipt = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><path d="M4 2.5h8v11l-2-1-2 1-2-1-2 1z" /><path d="M6 6h4M6 8.5h4" /></svg>
);
export const Heart = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><path d="M8 13.5S2.5 10.3 2.5 6.3A2.8 2.8 0 0 1 8 5a2.8 2.8 0 0 1 5.5 1.3C13.5 10.3 8 13.5 8 13.5z" /></svg>
);
export const User = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><circle cx="8" cy="5.5" r="2.5" /><path d="M3.5 13.5c.6-2.3 2.4-3.5 4.5-3.5s3.9 1.2 4.5 3.5" /></svg>
);
export const Plus = ({ className = "size-3.5" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.8} className={`${base} ${className}`} aria-hidden="true"><path d="M8 3.5v9M3.5 8h9" /></svg>
);
export const Clock = ({ className = "size-3.5" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><circle cx="8" cy="8" r="5.5" /><path d="M8 5v3l2 1.5" /></svg>
);
export const Pin = ({ className = "size-3.5" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><path d="M8 14s4.5-4 4.5-7.5a4.5 4.5 0 0 0-9 0C3.5 10 8 14 8 14z" /><circle cx="8" cy="6.5" r="1.5" /></svg>
);
export const Cash = ({ className = "size-4" }: P) => (
  <svg viewBox="0 0 16 16" strokeWidth={1.5} className={`${base} ${className}`} aria-hidden="true"><rect x="1.5" y="4" width="13" height="8" rx="1.5" /><circle cx="8" cy="8" r="1.8" /></svg>
);

/** India's veg mark: a green square with a green dot. */
export const Veg = () => (
  <span className="inline-grid size-3 shrink-0 place-items-center rounded-[2px] border-[1.5px] border-veg" aria-hidden="true">
    <span className="size-1.5 rounded-full bg-veg" />
  </span>
);
/** India's non-veg mark: a red square with a red triangle. */
export const NonVeg = () => (
  <span className="inline-grid size-3 shrink-0 place-items-center rounded-[2px] border-[1.5px] border-nonveg" aria-hidden="true">
    <span className="size-0 border-x-[3.5px] border-b-[6px] border-x-transparent border-b-nonveg" />
  </span>
);
