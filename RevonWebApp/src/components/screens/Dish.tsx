import { photos } from "@/content/site";

type Key = keyof typeof photos;

/** A dish photograph inside a drawn screen, tagged for the photo checks: the 500px stand-in, or as a thumb its
 *  120px square crop (a menu row shows it at 56px). Lazy unless eager. */
export default function Dish({ k, className = "", eager = false, thumb = false }: { k: Key; className?: string; eager?: boolean; thumb?: boolean }) {
  const p = photos[k];
  return (
    <img
      src={thumb ? p.src.replace("-500.jpg", "-120.jpg") : p.src}
      alt=""
      width={thumb ? 120 : 500}
      height={thumb ? 120 : 375}
      loading={eager ? "eager" : "lazy"}
      decoding="async"
      data-source="stand-in"
      data-subject={p.alt}
      className={`block object-cover ${className}`}
    />
  );
}
