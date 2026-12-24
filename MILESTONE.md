# Milestone: Foodify as three native apps

Goal: a customer orders, a shop cooks and a rider delivers, each in their own native app on iOS and Android, with the polish people expect from Uber Eats, GrabFood and DoorDash.

See it moving: open `design/index.html` through any local web server, for example `python3 -m http.server --directory design`. One order runs through all three apps. Artwork is in `design/illustrations/`.

## Where the project is today (24 December 2026)

| Area | Exists | Missing |
|---|---|---|
| Customer app | SwiftUI and Compose apps: animated home, shop page and live tracking, plus bag, checkout and rating | Map inside the Android app, online payment, accounts, push, the remaining motion rows |
| Shop app | SwiftUI and Compose apps: sign in with a shop key, ringing new orders, kitchen board, handover, open and pause, sales, past orders, opening hours, shop photo, adding, editing and removing dishes with photos, prices, sizes and extras, sold out | Ringing with the phone locked |
| Rider app | SwiftUI and Compose apps: sign in with a rider key, go online, offers, trip, delivered, documents, trips and pay, chat, calls, stars and reports | Sign-up, dispatch to the nearest rider, paying riders, problems |
| Server | One Python file on SQLite, loopback only, with customer, shop, rider and admin roles | Accounts, hosting |
| Motion | Shared springs in both cores, used on the customer home, shop and tracking screens, the rider screens and the kitchen board | Everything in the motion table below |

Keep: the price checks, safe order retry and guest ordering in `server/api.py` and both `Store` files. They work and are tested.

## Brand

**Colour: Mango.** GrabFood is green, foodpanda pink and ShopeeFood orange-red, so yellow is the open lane in Malaysia. It also suits the existing brown wordmark.

| Token | Light | Dark | Use |
|---|---|---|---|
| mango | `#FFB81C` | `#FFB81C` | Main buttons, active tab, brand fields. Text on it is always ink, never white (white is only 1.7:1) |
| ink | `#2E1F00` | `#FFF3D6` | Text (16:1 on white) |
| muted | `#6E5C40` | `#C9B793` | Secondary text (6.4:1 on white) |
| surface | `#FFFFFF` | `#1D1505` | Screens. White lets food photos lead; cream is no longer the page background |
| cream | `#FFF6E0` | `#2C210C` | Quiet panels |
| cocoa | `#523700` | `#FFEFC7` | Wordmark |
| sambal | `#D7371B` | `#FF7A5C` | Promotions, errors, cancel |
| pandan | `#1B7F47` | `#5CC98A` | Success, free delivery, open |

App icons: Foodify is mango, Foodify Shop is cocoa, Foodify Rider is sambal. Never show state by colour alone.

**Type:** Plus Jakarta Sans (open licence), ExtraBold for headings. Support the system text-size setting on both platforms.

**Illustrations:** one cast of people, the smiling bag and the red scooter. Change `design/illustrations/build.py` and rerun it to add a scene in the same style.

| File | Where it goes |
|---|---|
| delivery-hero | Welcome screen, store listing, posters, social |
| shop-kitchen | Customer: food is being cooked. Shop: onboarding |
| doorstep-handover | Customer: rider has arrived |
| order-delivered | Customer: delivered and rate |
| track-order | Onboarding, location permission |
| empty-bag | Empty bag and no search results |
| no-connection | Offline |
| rider-waiting | Rider: offline and onboarding |
| shop-open | Shop: open with no orders yet |
| saved-empty | Customer: no saved places |
| orders-empty | Customer: no orders yet |
| order-cancelled | Customer: cancelled or declined |
| something-wrong | All apps: unexpected error |
| shop-closed | Shop: paused. Customer: shop is closed |
| rider-pickup | Shop and Rider: order handover |
| menu-empty | Shop: no menu items yet |
| sales-empty | Shop: no sales yet today |
| rider-documents | Rider: document upload |
| rider-review | Rider: application under review |
| rider-earnings | Rider: trip complete, earnings |
| customer-unreachable | Rider: customer does not answer |
| rider-breakdown | Rider: breakdown or trip problem |
| ride-scooter, ride-wheel, ride-street | Moving parts of the riding scene in live tracking |
| icon-customer, icon-shop, icon-rider | Masters for the app icons |

## The work

### 1. Foundation

- [x] Commit the native rewrite.
- [ ] Decide the public name (see Decisions).
- [x] Launch all three Android apps on an emulator (Android 15). A full customer order was followed there from bag to delivery.
- [ ] Install an iOS simulator and launch all three iOS apps. Xcode is installed and they build, but none has been launched yet.
- [x] Split each project into three apps and one shared core: `ios/{Customer,Shop,Rider,Core}` and `android/{customer,shop,rider,core}`. Core holds models, networking, colours, type, springs and shared controls.
- [x] Keep the ID `my.foodify.app`. Add `my.foodify.shop` and `my.foodify.rider`.
- [x] Server: add a rider role, assignment, a pickup code and rider location. Once a rider is assigned, only they can mark the order picked up or delivered.
- [x] Server: replace the 8-second polling with live updates.
- [x] Add the design tokens and illustrations to both cores, light and dark.
- [ ] Bundle Plus Jakarta Sans in both cores. The apps use the system font until then.
- [x] Limit wrong pickup-code attempts to five per rider on each order.

**Done when** all six apps launch showing the shared design, and server tests prove a rider cannot read or change another rider's order.

### 2. Customer app

Layout follows what GrabFood, foodpanda, Uber Eats and DoorDash users already know. Evidence for each choice is in [design/RESEARCH.md](design/RESEARCH.md).

- [ ] Welcome, location permission, sign in, address search with a map pin.
- [x] Home: address bar, search, category photos, offers, shop rows. No skeleton: the saved menu shows at once.
- [x] Home and shop page rebuilt from research: order again, slim promotion, fee on every card, + on the photo.
- [x] Shop page: photo grows into a collapsing header, pinned title bar, closed state.
- [ ] Shop page: sticky menu sections and search in menu, once menus have sections and more than two dishes.
- [x] Dish sheet: sizes, extras, a note, quantity and a running price. Lines can be changed in the bag.
- [x] Bag and checkout: edit, delivery or pickup, arrival time, promo, fees and total in plain sight.
- [ ] Checkout: payment method.
- [x] Halal and vegetarian filters. Shops send a halal certificate, an admin checks it, and it shows until it expires. Shops mark vegetarian dishes themselves.
- [x] Live tracking: a scene for each status, cancel while allowed, rider on Apple's map on iOS.
- [ ] Live tracking: map inside the Android app (needs a Google Maps key), arrival notice, call or message rider, travelled route.
- [ ] Delivered: rate shop and rider, reorder, receipt, get help.
- [ ] iOS Live Activity and Android ongoing notification for the current order.
- [ ] Empty, offline, error and sold-out states.

**Done when** a first-time user can order without help on both platforms, and every screen matches its motion row.

### 3. Shop app

- [x] Sign in with a shop key, open and pause.
- [x] Opening hours for each day, including past midnight. Customers see when a closed shop opens.
- [x] Shop photo: replace the big picture, with a preview before customers see it.
- [x] Incoming order that rings until answered while the app is open, with accept, choose prep time, or decline with a reason the customer sees.
- [ ] Ring with the phone locked or the app closed. Needs push notifications and hosting. Until then the app must stay open on the counter.
- [ ] Countdown on a new order, once there is a rule for what happens when a shop doesn't answer. The ticket shows how long it has waited.
- [x] Order board: new, cooking, ready. Tabs on phones, three columns on tablets.
- [x] Pickup code handover, customer pickup, and deliver it yourself when no rider takes it.
- [ ] Rider arrival notice. Needs the shop's map position.
- [x] Menu editing: add and remove dishes with a photo, price, sold out.
- [x] Sizes and extras for each dish, and on kitchen tickets with the customer's note.
- [x] Menu editing: changing the name, description or photo of a dish already on the menu.
- [x] Sales: orders and takings for today and each day this week.
- [x] Past orders: finished, declined and cancelled, by day.
- [ ] Retire `server/desk.html` for shops. Keep it for admin until an admin tool exists.

**Done when** a shop can run a full service without the web desk, and an order still rings with the phone locked.

### 4. Rider app

- [x] Document upload, admin approval and expiry, for riders and walkers.
- [ ] Sign up without an admin-issued key.
- [x] Go online and offline, with location shared only while online.
- [x] Keep offers and location working behind other apps and with the screen off, with alerts for new orders, packed orders and removed deliveries. Tested on the Android emulator.
- [ ] Check the same on a real iPhone, and on Android phones that close background apps to save battery.
- [x] Offer card: shop, area, dishes, whether it is packed, slide to accept or pass.
- [x] Offer card: pay and distance, with separate rates for riders and walkers.
- [ ] Offer card: drop-off area and countdown. Pay for the ride to the shop.
- [x] Chat and calls between customer, shop and rider that close when the order ends, then stars and reports.
- [x] Map inside the iOS apps with the shop, the customer and the rider.
- [ ] The same map inside the Android apps. It needs a map service: Google Maps with a key and billing, or another provider.
- [ ] Routed distances instead of straight lines, and a pin the customer can move.
- [x] Trip: directions in the phone's map app, pickup code, call the customer, cash to collect, hand back, delivered. The trip stays on the phone through a lost signal or restart.
- [ ] Trip: map inside the app that turns with the rider, proof of delivery.
- [x] Trips, pay and cash collected by day and week.
- [ ] Pay for each trip in a list, weekly statements, SOCSO deductions and paying riders out.
- [ ] Problems: shop closed, customer unreachable, breakdown, emergency contact.
- [x] Large controls at the bottom that work one-handed.
- [ ] Check contrast in sunlight, and the slide control on a real iPhone. In tests on a Mac, 2 of about 60 simulated drags sprang back without sending.
- [ ] Dispatch: offer to the nearest online rider, then the next after a timeout. Tell the shop if nobody accepts.

**Done when** a real rider completes a trip on a real phone, including a lost signal midway, and nobody else can see their location after delivery.

### 5. Make it real

- [ ] Hosted HTTPS service, managed database, backups, staging copy. Move live updates off one thread per waiting app.
- [ ] Phone sign-in for all three roles. Tokens in Keychain and Keystore, not preferences.
- [ ] Payments and refunds through a provider. Cash stays available.
- [ ] Push notifications on both platforms.
- [ ] Maps, address search and routing provider.
- [ ] Admin: approve shops and riders, handle refunds and disputes.
- [ ] Privacy policy, data deletion, retention limits, security review.
- [ ] Crash reporting and alerts.

**Done when** a paid order placed on mobile data is delivered, refunded in a test, and restored from backup.

### 6. Pilot and launch

- [ ] Small pilot in one neighbourhood with a few shops and riders before any wide marketing.
- [ ] Check with screen readers, largest text, reduced motion and older phones.
- [ ] Store listings for all apps: icons, screenshots, short video, English and Bahasa Malaysia.
- [ ] Launch kit from the illustration set: posters, shop window sticker, rider bag, social posts.
- [ ] Review pilot numbers, fix the top problems, then launch.

**Done when** pilot orders arrive on time, problems have an owner, and both stores approve the apps.

## Motion

Motion shows cause and effect. It never delays a tap.

| Spring | Feel | SwiftUI | Compose |
|---|---|---|---|
| snap | Buttons, toggles | `.spring(response: 0.3, dampingFraction: 0.8)` | `spring(0.8f, 440f)` |
| settle | Screens, sheets | `.spring(response: 0.45, dampingFraction: 0.85)` | `spring(0.85f, 195f)` |
| pop | Rewards, badges | `.spring(response: 0.5, dampingFraction: 0.6)` | `spring(0.6f, 158f)` |

| App | Screen | What moves |
|---|---|---|
| Customer | Welcome | Wheels turn, road passes, rider bobs. Pauses off screen |
| Customer | Home | Rows settle in order, cards press under the finger |
| Customer | Shop | The tapped photo grows into the header. Header collapses with scroll |
| Customer | Dish sheet | Sheet follows the finger and springs to rest. Price counts as options change |
| Customer | Add to bag | Dish arcs into the bag bar, which bounces. Light haptic |
| Customer | Bag | Rows close the gap when removed. Total rolls |
| Customer | Placing order | Button shrinks to progress, then a tick. Only after the server confirms |
| Customer | Cooking | Steam rises, progress fills to the shop's real status |
| Customer | Live map | Rider glides between GPS points, turns with the road, slows at corners. Travelled route clears |
| Customer | Delivered | Bag drops and squashes, confetti once, stars pop in turn. Success haptic |
| Shop | Open, waiting | Shop sign sways slowly |
| Shop | New order | Ticket drops in, countdown ring empties, sound and haptic repeat until answered |
| Shop | Cooking | Ticket moves to its column, timer ring fills, wok steams |
| Shop | Ready | Pickup code flips in. Ticket slides off when collected |
| Shop | Menu edit | Row dims when sold out, saved tick appears after confirmation |
| Rider | Go online | Slider follows the finger, springs back if released early |
| Rider | Waiting | Radar pulse around the rider |
| Rider | Offer | Card rises, countdown bar drains, slide to accept |
| Rider | Trip | Map follows and turns with the rider. Next step slides in |
| Rider | Delivered | Cash collected counts up once. What the rider earned sits below it |
| All | Loading, error, empty | Skeletons after 300 ms. Errors shake once. Illustrations drift gently |

Rules for every screen:

- Reduced motion on: replace movement with a short fade. Nothing loops.
- Never animate a success the server has not confirmed.
- A new tap interrupts a running animation.
- Hold the phone's full refresh rate on a mid-range Android phone. Remove the effect if it drops frames. Still to measure on a real phone: the emulator is too slow to judge.
- Use built-in tools first: `matchedGeometryEffect`, `TimelineView` and `sensoryFeedback` on iOS; `SharedTransitionLayout`, `AnimatedContent` and `animateItem` on Android.
- Follow familiar delivery-app patterns. Do not copy another company's artwork, icons or wording.

## Decisions for you

1. **Name.** Other delivery apps are already called Foodify, including one in Zambia, one in Romania, and a "Foodify Driver" on Google Play. Check trademarks and store availability before spending on marketing. The artwork does not depend on the name.
2. **Riders.** Your own riders, or each shop's riders? The plan assumes your own.
3. **Payment provider.** Needs a Malaysian business account. FPX and e-wallets matter as much as cards here.
4. **Pilot area.** One neighbourhood where shops and riders are close together.

## Not in this milestone

Subscriptions, group orders, groceries, adverts, loyalty points, several shops in one bag. Add them after the pilot shows demand.
