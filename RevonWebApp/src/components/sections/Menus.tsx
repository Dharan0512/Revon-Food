import MenuPane from "../screens/MenuPane";
import RestaurantList from "../screens/RestaurantList";
import { menus } from "@/content/site";

// app-frame (sections-library.md): one app window across the .wrap, the restaurants within 5 km beside
// the open menu. The list holds still; the menu is drawn, not a kit fragment, so it holds still too.
export default function Menus() {
  return (
    <section className="section" id="menus" aria-labelledby="menus-h">
      <div className="wrap">
        <div className="grid">
          <h2 className="span-5" id="menus-h">{menus.h2}</h2>
          <div className="span-6 start-7 stack-4">
            <p>{menus.text}</p>
            <a className="link" href={menus.link.href}>{menus.link.label}</a>
          </div>
        </div>
        <div
          className="ui app fill rv-app"
          role="img"
          aria-label="The Revon app: nine restaurants within 5 km, and Udupi Tiffin Room's menu with prices, offers and stock"
          data-ui-pause-host
        >
          <div className="app__pane app__pane--list"><RestaurantList /></div>
          <div className="app__pane app__pane--open"><MenuPane /></div>
        </div>
      </div>
    </section>
  );
}
