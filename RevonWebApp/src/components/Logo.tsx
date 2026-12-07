/** Revon's mark (the Android launcher icon, public/logo.svg) and its name, as the nav and footer show it. */
export default function Logo() {
  return (
    <a className="nav__logo" href="#top">
      <img src="/logo.svg" alt="" width={24} height={24} />
      Revon
    </a>
  );
}
