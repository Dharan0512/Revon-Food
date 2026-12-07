// Every word, link and fact on the page lives here, so copy changes never touch the layout.
// Facts come from docs/apps/*.md and docs/checklist.md; nothing here is invented except the
// restaurant names, dishes and prices inside the drawn app screens.

const play = (pkg: string) => `https://play.google.com/store/apps/details?id=${pkg}`;

/** Play Store listings, built from each app's package id. They resolve once the apps are published. */
export const store = {
  customer: play("com.revon.revoncustomer"),
  restaurant: play("com.revon.revonrestaurantpartner"),
  rider: play("com.revon.revondeliverypartner"),
} as const;

/** Stand-in until the client gives a real address (listed in the build report). */
export const contactMail = "mailto:hello@revon.example";

export const mainAction = "Get the Android app";

export const meta = {
  title: "Revon: food delivery from restaurants within 5 km",
  description:
    "Order from approved restaurants near you on Android, see what each kitchen has in stock, and pay the rider in cash. Delivery from ₹25.",
  themeColor: "#ffffff",
} as const;

export const nav = [
  { label: "Menus", href: "#menus" },
  { label: "Ordering", href: "#ordering" },
  { label: "Restaurants", href: "#restaurants" },
  { label: "Riders", href: "#riders" },
  { label: "Fees", href: "#fees" },
] as const;

/** Stand-in photographs from Wikimedia Commons (photos.mjs). Every one is listed in the report. */
const img = (id: string) => ({
  src: `/assets/img/photo-${id}-500.jpg`,
  id,
});
export const photos = {
  biryani: { ...img("f40990265"), alt: "Hyderabadi chicken biryani in a copper pot" },
  paneer: { ...img("f159735707"), alt: "Paneer butter masala with butter naan on a banana leaf" },
  leafThali: { ...img("f27710383"), alt: "A South Indian meal served on a banana leaf" },
  dosa: { ...img("f85958191"), alt: "Masala dosa with chutney and sambar on a steel plate" },
  vada: { ...img("f102321726"), alt: "Two medu vadas with sambar and chutney" },
  idli: { ...img("f161529283"), alt: "Idli with sambar and coconut chutney" },
  meals: { ...img("f142828724"), alt: "A vegetarian thali on a steel plate" },
  plainDosa: { ...img("f77499463"), alt: "A plain dosa on a plate with three chutneys" },
  platter: { ...img("f81578767"), alt: "A South Indian tiffin plate with idli, vada, poori and dosa" },
  sambarIdli: { ...img("f40874002"), alt: "Idli soaked in sambar with coconut chutney" },
} as const;

export const hero = {
  h1: "Food delivery from restaurants within 5 km",
  lead: "Revon lists the restaurants near you and shows what each kitchen has in stock right now. Delivery starts at ₹25, and you pay the rider in cash.",
  secondary: { label: "See delivery fees", href: "#fees" },
  float: { state: "Out for delivery", amount: "₹275 in cash", title: "Share code 482 916 with your rider" },
} as const;

export const menus = {
  h2: "Live menus from every kitchen within 5 km",
  text: "Pick a restaurant and its menu opens beside the list. Each dish shows its price, any offer and how many are left today.",
  link: { label: "See the order steps", href: "#ordering" },
} as const;

export const ordering = {
  h2: "Ordering on Revon, step by step.",
  h2Muted: "Each step reaches your phone.",
  cards: [
    {
      title: "Tracks your order in 7 steps",
      body: "Placed, accepted, preparing, ready, picked up, out for delivery, delivered. The list moves as the kitchen and rider do.",
    },
    {
      title: "Sends a note at every step",
      body: "A notification arrives each time your order changes, and the latest one waits in the app.",
    },
    {
      title: "Hands over with a 6-digit code",
      body: "When the rider reaches you, read out the code from the app. The order is marked delivered only then.",
    },
    {
      title: "Lets you cancel an order before cooking",
      body: "While an order is placed or accepted, you can cancel it and the dishes go back into the kitchen’s stock.",
    },
  ],
} as const;

export const restaurants = {
  h2: "An order board for restaurants",
  text: "New orders land in Incoming. The kitchen accepts or rejects each one, then moves it to Preparing and Ready for pickup. Revon hides a dish once its stock reaches zero.",
  facts: [
    "Serving times for breakfast, lunch, dinner and midnight",
    "A stock history of who changed a count, and why",
    "One switch to open or close the restaurant",
  ],
  link: { label: "Get the restaurant app", href: store.restaurant },
} as const;

export const riders = {
  h2: "Riders get orders from kitchens nearby",
  text: "When food is ready for pickup, Revon offers it to the nearest online rider whose location is under 30 seconds old. The way there opens in Google Maps.",
  link: { label: "Get the rider app", href: store.rider },
} as const;

export const statement = {
  label: "How Revon works",
  before:
    "One order, three apps. You choose the dish, the kitchen cooks what it has in stock, the nearest rider brings it, and you pay",
  strong: "in cash",
  after: "at your door.",
} as const;

export const fees = {
  h2: "Delivery fees and payment",
  text: "The delivery fee follows the road distance from the kitchen to your door. You see it in the bill before you place the order.",
  rows: [
    { name: "Delivery, first 2 km", value: "₹25" },
    { name: "Each km after 2 km", value: "₹5" },
    { name: "Platform fee", value: "₹0" },
    { name: "Payment", value: "Cash on delivery" },
  ],
} as const;

export const faq = {
  h2: "Questions about Revon",
  line: "Phones, payment, distance, cancelling and the delivery code, answered.",
  items: [
    {
      q: "Which phones does Revon run on?",
      a: "Android phones on Android 7.0 or newer. There is no iPhone app yet.",
    },
    {
      q: "How do I pay for an order?",
      a: "In cash, to the rider, when your order arrives. Revon does not take UPI or cards yet.",
    },
    {
      q: "Is delivery limited to 5 km?",
      a: "Yes. Revon shows approved restaurants within 5 km of your delivery place, measured in a straight line.",
    },
    {
      q: "Can I cancel an order?",
      a: "Yes, while it is placed or accepted. Once the kitchen starts preparing it, the order goes ahead.",
    },
    {
      q: "Why does the rider ask for a delivery code?",
      a: "The 6-digit code shows the food reached you. It appears in the app once your order is out for delivery.",
    },
    {
      q: "How do restaurants and riders join Revon?",
      a: "Restaurants apply in the restaurant app. Riders register in the rider app with a licence, Aadhaar and a selfie. Revon reviews each one first.",
    },
  ],
} as const;

export const closing = {
  h2: "Get the Android app",
  line: "Order from kitchens within 5 km and pay in cash at your door.",
  lede: "Revon is a food delivery app for Android, with its own apps for restaurants and riders.",
  columns: [
    {
      h: "Order",
      links: [
        { label: "Menus", href: "#menus" },
        { label: "Ordering", href: "#ordering" },
        { label: "Fees", href: "#fees" },
      ],
    },
    {
      h: "Partners",
      links: [
        { label: "Restaurants", href: "#restaurants" },
        { label: "Riders", href: "#riders" },
      ],
    },
    {
      h: "Apps",
      links: [
        { label: "Revon", href: store.customer },
        { label: "Revon Restaurant", href: store.restaurant },
        { label: "Revon Rider", href: store.rider },
      ],
    },
    {
      h: "Help",
      links: [
        { label: "Questions", href: "#faq" },
        { label: "Email us", href: contactMail },
      ],
    },
  ],
  trademarks: "Product names and logos are trademarks of their owners.",
} as const;
