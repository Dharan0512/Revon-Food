// The kit's `notify` fragment (assets/ui/notify), rewritten to the customer app's order notifications
// (RevonMessagingService: one for each status). Four notes; a shorter panel shows the newest ones whole (revon.css).
const notes = [
  { title: "Out for delivery", time: "now", body: "Share code 482 916 with your rider" },
  { title: "Picked up", time: "6m", body: "Your rider is on the way" },
  { title: "Being prepared", time: "18m", body: "Udupi Tiffin Room started cooking" },
  { title: "Order accepted", time: "19m", body: "Udupi Tiffin Room took your order" },
];

export default function OrderNotes() {
  return (
    <div className="ui ui-notify rv-app" data-ui="notify">
      <ul className="ui-notify__list" data-notify-list>
        {notes.map((n) => (
          <li key={n.title} className="ui-note">
            <span className="ui-agent ui-note__av" aria-hidden="true"></span>
            <span className="ui-note__text">
              <span className="ui-note__title">{n.title}<time>{n.time}</time></span>
              <span className="ui-note__body">{n.body}</span>
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}
