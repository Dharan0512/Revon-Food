/** Revon's mark (the Android launcher icon, public/logo.svg) and its name, as the nav and footer show it.
 *  The footer's copy is below the fold: lazy. */
export default function Logo({ lazy = false }: { lazy?: boolean }) {
  return (
    <a className="nav__logo" href="#top">
      <img src="/logo.svg" alt="" width={24} height={24} loading={lazy ? "lazy" : undefined} />
      Revon
    </a>
  );
}
