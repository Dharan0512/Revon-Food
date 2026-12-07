import { photos } from "@/content/site";

type Key = keyof typeof photos;

/** A dish photograph inside a drawn screen: the 500px stand-in, lazy unless eager, tagged for the photo checks. */
export default function Dish({ k, className = "", eager = false }: { k: Key; className?: string; eager?: boolean }) {
  const p = photos[k];
  return (
    <img
      src={p.src}
      alt=""
      width={500}
      height={375}
      loading={eager ? "eager" : "lazy"}
      decoding="async"
      data-source="stand-in"
      data-subject={p.alt}
      className={`block object-cover ${className}`}
    />
  );
}
