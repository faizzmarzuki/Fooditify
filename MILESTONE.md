# Milestone: Foodify as three native apps

Goal: a customer orders, a shop cooks and a rider delivers, each in their own native app on iOS and Android, with the polish people expect from Uber Eats, GrabFood and DoorDash.

See it moving: open `design/index.html` through any local web server, for example `python3 -m http.server --directory design`. One order runs through all three apps. It shows the first idea from before the redesign; the apps themselves are now the reference. Artwork is in `design/illustrations/`.

## Where the project is today (25 December 2026)

| Area | Exists | Missing |
|---|---|---|
| Customer app | SwiftUI and Compose apps: home, shop page, dish sheet, bag, checkout, live map, chat and rating | Online payment, accounts, push |
| Shop app | SwiftUI and Compose apps: sign in with a shop key, ringing new orders, kitchen board, handover, open and pause, sales, past orders, opening hours, shop photo, adding, editing and removing dishes with photos, prices, sizes and extras, sold out | Ringing with the phone locked |
| Rider app | SwiftUI and Compose apps: sign in with a rider key, one map for going online, offers and trips, documents, trips and pay, chat, calls, stars and reports | Sign-up, dispatch to the nearest rider, paying riders, problems |
| Server | One Python file on SQLite, loopback only, with customer, shop, rider and admin roles | Accounts, hosting |
| Design | One set of colours, type, shapes, motion and controls in both cores, used on every screen | Brand font |
| Map | Foodify's own style on OpenStreetMap, the same in all six apps | Our own tile and routing servers |

Keep: the price checks, safe order retry and guest ordering in `server/api.py` and both `Store` files. They work and are tested.

## Brand

**Colour: one accent on plain neutrals.** GrabFood is green, foodpanda pink and ShopeeFood orange-red, so mango is the open lane in Malaysia. It marks one thing per screen: the main button, or the rider on the map. Everything else is ink on white, so the food brings the colour.

| Token | Light | Dark | Use |
|---|---|---|---|
| mango | `#FFB81C` | `#FFB81C` | The main button, the rider, the pickup code. Text on it is always `#1A1917` (10.1:1), never white (1.7:1) |
| ink | `#1A1917` | `#F5F4F2` | Text, icons, the route, what is selected (17.6:1, dark 16.9:1) |
| muted | `#6B6862` | `#A8A49C` | Secondary text (5.6:1, dark 7.5:1) |
| surface | `#FFFFFF` | `#141312` | Screens and sheets |
| fill | `#F5F4F2` | `#211F1D` | Fields, chips, second buttons |
| line | `#E6E4E0` | `#35322E` | Dividers and card edges |
| danger | `#C8321A` | `#FF7A5C` | Errors, cancel, remove (5.3:1, dark 7.2:1) |
| good | `#1B7F47` | `#5CC98A` | Success, open, vegetarian (5.0:1, dark 9.0:1) |

**Shape:** corners are 16 for cards, photos and buttons, 12 for fields and things inside a card, 24 for sheets. Spacing goes in steps of 4. Shadows are only for things that float: the sheet, pins and buttons over a map or photo.

App icons: Foodify is mango, Foodify Shop is brown (`#523700`), Foodify Rider is red (`#D7371B`). The wordmark is brown, or cream (`#FFEFC7`) in dark mode. Never show state by colour alone.

**Type:** the system font on both platforms, in seven sizes.

| Name | Android | iOS | Use |
|---|---|---|---|
| display | 34 bold | Large Title | The one number that matters: arrival time, earnings, takings |
| title (iOS `heading`) | 24 bold | Title 2 | Page and sheet titles |
| head | 18 semibold | Title 3 | Sections, dishes on kitchen tickets |
| strong | 16 semibold | Headline | Names, buttons |
| body | 16 | Body | Everything else |
| label | 14 medium | Subheadline | Status, chips |
| small | 13 | Footnote | Details |

A brand font can replace it later in one file per platform. All sizes follow the phone's text-size setting.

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
| icon-customer, icon-shop, icon-rider | Masters for the app icons |

## The work

### 1. Foundation

- [x] Commit the native rewrite.
- [ ] Decide the public name (see Decisions).
- [x] Launch all three Android apps on an emulator (Android 15). A full customer order was followed there from bag to delivery.
- [x] Launch all three iOS apps on a simulator (iOS 27.3). A delivery was followed there from offer to delivered.
- [x] Split each project into three apps and one shared core: `ios/{Customer,Shop,Rider,Core}` and `android/{customer,shop,rider,core}`. Core holds models, networking, colours, type, motion, the map and shared controls.
- [x] Keep the ID `my.foodify.app`. Add `my.foodify.shop` and `my.foodify.rider`.
- [x] Server: add a rider role, assignment, a pickup code and rider location. Once a rider is assigned, only they can mark the order picked up or delivered.
- [x] Server: replace the 8-second polling with live updates.
- [x] Add the design tokens and illustrations to both cores, light and dark.
- [ ] Choose a brand font, if the system font turns out not to be enough.
- [x] Limit wrong pickup-code attempts to five per rider on each order.

**Done when** all six apps launch showing the shared design, and server tests prove a rider cannot read or change another rider's order.

### 2. Customer app

Layout follows what GrabFood, foodpanda, Uber Eats and DoorDash users already know. Evidence for each choice is in [design/RESEARCH.md](design/RESEARCH.md).

- [x] A pin on the customer's door, set on the map before a delivery and movable from the bag and Profile.
- [ ] Welcome, location permission, sign in, address suggestions while typing.
- [x] Home: address bar, search, category photos, offers, shop rows. No skeleton: the saved menu shows at once.
- [x] Home and shop page rebuilt from research: order again, slim promotion, fee on every card, + on the photo.
- [x] Shop page: photo grows into a collapsing header, pinned title bar, closed state.
- [ ] Shop page: sticky menu sections and search in menu, once menus have sections and more than two dishes.
- [x] Dish sheet: sizes, extras, a note, quantity and a running price. Lines can be changed in the bag.
- [x] Bag and checkout: edit, delivery or pickup, arrival time, promo, fees and total in plain sight.
- [x] Delivery fee by distance, at least RM 3.00, exact on every card once the door is set, and "Too far to deliver" beyond 12 km.
- [ ] Checkout: payment method.
- [x] Halal and vegetarian filters. Shops send a halal certificate, an admin checks it, and it shows until it expires. Shops mark vegetarian dishes themselves.
- [x] Live tracking: full-screen map with the rider, the route and what is left of it, arrival time, call, chat, cancel while allowed.
- [ ] Live tracking: a notice when the rider arrives.
- [x] Delivered: rate shop and rider, reorder, report a problem.
- [x] Orders: date and time on every order, older ones 20 at a time.
- [ ] Delivered: receipt.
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
- [x] See the rider coming on the ticket's map.
- [ ] Rider arrival notice.
- [x] Menu editing: add and remove dishes with a photo, price, sold out.
- [x] Sizes and extras for each dish, and on kitchen tickets with the customer's note.
- [x] Menu editing: changing the name, description or photo of a dish already on the menu.
- [x] Sales: orders and takings for today and each day this week.
- [x] Commission: 15% of the food recorded on every order. Sales shows what the shop keeps this week.
- [ ] Bill shops for commission, once they agree to it and riders' cash is settled.
- [x] Past orders: finished, declined and cancelled, by day, 20 at a time.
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
- [x] The same map inside all six apps, with the shop, the customer, the rider and the route. No key or billing.
- [x] Real roads, distances and arrival times when `FOODIFY_ROUTES` points at a routing server.
- [ ] Run our own routing server.
- [x] Trip: directions in the phone's map app, pickup code, call the customer, cash to collect, hand back, delivered. The trip stays on the phone through a lost signal or restart.
- [ ] Trip: proof of delivery.
- [x] Trips, pay and cash collected by day and week.
- [ ] Pay for each trip in a list, weekly statements, SOCSO deductions and paying riders out.
- [ ] Problems: shop closed, customer unreachable, breakdown, emergency contact.
- [x] Large controls at the bottom that work one-handed.
- [ ] Check contrast in sunlight, and the slide control on a real iPhone.
- [ ] Dispatch: offer to the nearest online rider, then the next after a timeout. Tell the shop if nobody accepts.

**Done when** a real rider completes a trip on a real phone, including a lost signal midway, and nobody else can see their location after delivery.

### 5. Make it real

- [ ] Hosted HTTPS service, managed database, backups, staging copy. Move live updates off one thread per waiting app.
- [ ] Phone sign-in for all three roles. Tokens in Keychain and Keystore, not preferences.
- [ ] Payments and refunds through a provider. Cash stays available.
- [ ] Push notifications on both platforms.
- [ ] Our own map tiles (a copy of Malaysia) and routing server, and address search.
- [ ] Admin: approve shops and riders, handle refunds and disputes.
- [x] Clear customers' contact details and chats 30 days after an order.
- [ ] Privacy policy, deletion on request, a legal check of the 30 days, security review.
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

Motion explains what changed: where a thing came from, where it went, or that a tap worked. It never delays a tap, never loops and never decorates. The sources are in [design/RESEARCH.md](design/RESEARCH.md#motion).

| Name | For | SwiftUI | Compose |
|---|---|---|---|
| move | Things that change place or size | `.smooth(duration: 0.35)` | `spring(0.9f, 700f)` |
| quick | Small controls under a finger | `.snappy(duration: 0.25)` | `spring(0.9f, 1400f)` |
| fade | Colour and opacity | `.linear(duration: 0.2)` | `spring(1f, 1600f)` |
| through | New content in the same place | Old fades out in 90 ms, then new fades in over 210 ms | The same |
| drill | Into a page and back | The system's push | Slides in from the right over the page before it |

| App | Where | What moves |
|---|---|---|
| Customer | Shop card to shop page | The photo grows into the page, and shrinks back |
| Customer | Shop page | The photo gives way to a title bar as you scroll |
| Customer | Lists and filters | Rows that stay slide to their new place, others fade |
| Customer | Quantity and totals | − 1 + opens from the +, and numbers roll |
| Customer | View bag | Rises from the bottom edge with the first dish |
| All | Live map | The route draws once (0.7 s). The rider glides for the 5 seconds between positions, and the travelled part fades. The camera eases (0.9 s) to keep the next leg in view, and stops following once someone moves the map |
| Customer | Door pin | The pin lifts off its spot while the map moves (`quick`) and drops when it rests. The map eases to the address it found (0.9 s). |
| All | Sheet over the map | Follows the finger and lands where the throw was going |
| Shop | Kitchen board | A ticket fades into its new column, the rest close the gap |
| Shop | Prep time | The ring fills with the real time left |
| Rider | Slide to accept, deliver or go online | Follows the finger, returns if let go early |
| Rider | Offer, collect, deliver | The map stays. Only the sheet's content changes |
| Customer, rider | Delivered | One green tick draws itself, with a haptic |

Rules for every screen:

- Reduced motion on: replace movement with a short fade. The rider steps from place to place.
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
