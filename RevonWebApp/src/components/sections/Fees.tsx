import Bill from "../screens/Bill";
import FeeBreakdown from "../screens/FeeBreakdown";
import { fees } from "@/content/site";

// The fees as ruled rows beside the checkout bill for a 4 km order, its delivery fee worked out on a
// small card over the bill's lower-right edge (split-text-left's one result piece; hidden where the kit
// hides it: 1024-1279 and on a phone).
export default function Fees() {
  return (
    <section className="section" id="fees" aria-labelledby="fees-h">
      <div className="wrap">
        <div className="grid grid--top">
          <div className="span-5 stack-5">
            <h2 id="fees-h">{fees.h2}</h2>
            <p className="t-lead">{fees.text}</p>
            <ul className="rows">
              {fees.rows.map((r) => (
                <li key={r.name}><span className="rows__name">{r.name}</span><span className="rows__value">{r.value}</span></li>
              ))}
            </ul>
          </div>
          <div className="frame frame--split frame--square span-6 start-7">
            <div className="stage stage--fade-b">
              <div className="at-rise fit to-edge rv-bill" role="img" aria-label="A Revon bill: item total ₹240, delivery fee for 4 km ₹35, platform fee ₹0, to pay ₹275 in cash">
                <Bill />
              </div>
              <div className="at-over rv-fee" role="img" aria-label="The delivery fee for 4 km: ₹25 for the first 2 km and 2 km at ₹5, ₹35 in all">
                <FeeBreakdown />
              </div>
            </div>
          </div>
        </div>
      </div>
    </section>
  );
}
