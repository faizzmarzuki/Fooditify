# Foodify

Foodify has three native apps on each platform: customer, shop and rider. Android uses Kotlin and Jetpack Compose, iOS uses SwiftUI, and all of them share a local Python 3.9+ and SQLite service. Shop keys are issued on the web staff desk; customers and riders sign in by phone. This is a development build for testing with fictional data. No real money moves until you connect a payment provider.

The plan for separate customer, shop and rider apps is in [MILESTONE.md](MILESTONE.md), with artwork and an animated prototype in `design/`. [design/RESEARCH.md](design/RESEARCH.md) records what the customer screens are based on.

## Layout

| | Customer | Shop | Rider | Shared |
|---|---|---|---|---|
| Android | `android/customer` | `android/shop` | `android/rider` | `android/core` |
| iOS | `ios/Customer` | `ios/Shop` | `ios/Rider` | `ios/Core` |
| App ID | `my.foodify.app` | `my.foodify.shop` | `my.foodify.rider` | |

The shared folders hold models, networking, colors, type, motion, controls, the map and artwork. iOS also bundles the menu, photos and map style from `android/core`. Colors follow the system light or dark setting. Artwork comes from `design/illustrations/build.py`, and their movement from `motion.py` beside it. Edit those and rerun `build.py`, not the exported files. Both apps play the same motion files, from `android/core/src/main/assets/art/`.

## Customer navigation and preview

The three tabs are Explore, Orders and Profile. Explore has a Saved heart beside the address, and an Order again row once an order is completed. Profile also links to saved restaurants. View bag appears after adding food. The bag and menu use the Explore tab. People can order as a guest, or sign in by phone to keep their orders on a new phone. Without an SMS provider the sign-in code appears in the server's Terminal window. During an order, iPhones show a Live Activity (`ios/Live`) and Android an ongoing notification. Both stop updating soon after the app is closed, until there are push notifications. Before a first delivery, and after an address change, **Place order** opens a map to put a pin on the customer's door. It can also be set or moved from the bag and Profile. **Track order** opens a live screen that follows the status from the staff desk and rider. A live delivery fills the screen with Foodify's own map, under a sheet with the arrival time, the people on the order and its details.

**Foodify-tour.html** beside this folder shows six SwiftUI renders from before the redesign. The images use example data and the macOS SDK. The layout and native control styling will differ on phones.

The logos and app icons come from three mascots, one per app, and the word Foodify in [Caprasimo](https://fonts.google.com/specimen/Caprasimo) (SIL Open Font License, kept in `design/brand/OFL.txt`). To change them, edit the files in `design/brand/` and run `python3 design/brand/build.py`, which needs macOS, fontTools and Pillow. The apps hold drawn letters, not the font.

Navigation, tab bars, switches and dialogs are each platform's own, so iOS 26 and later show Liquid Glass there and Android uses Material 3 1.5.0. Everything else follows the tokens in [MILESTONE.md](MILESTONE.md#brand). Icons are SF Symbols on iOS and [Material Symbols](https://github.com/google/material-design-icons) (Apache 2.0) on Android.

## Try an order on this Mac

1. Double-click **Start Foodify.command** or run `python3 server/api.py` from this directory. Keep Terminal open. It prints a temporary admin key. Use Control-C to stop.
2. Run the customer app on an iOS simulator or Android emulator (see [Mobile builds](#mobile-builds)). **Foodify Preview.app** next to this folder is an older build without the redesign.
3. Tap the **FEAST5** promotion, open **Stack & Co.**, add two burgers (tap **+**, then **Add**, with no extras) and two fries. Open **Bag**. With delivery, RM 50.80 of food plus RM 3 delivery less RM 5 comes to RM 48.80. Pickup costs RM 45.80. Use a test name, 0123456789 and Unit 7, Test Street, KL. Choose **Place order**.
4. Visit [the staff desk](http://127.0.0.1:8787/) on this Mac. Paste the key from Terminal and select Stack & Co. Advance the order through Preparing, Ready, On the way and Completed. Pickup skips On the way. A buyer or restaurant can cancel while Received.
5. Keep **Orders** open. Updates arrive as soon as the status changes. Rate the completed order or reorder at current prices. To test seller access, issue a key for one shop and sign in with it in a second window. Reissuing revokes the old seller key.

## Shops

An admin picks a restaurant on the staff desk and selects **Issue new seller key**. The shop pastes it into Foodify Shop. New orders ring every three seconds until someone accepts them with a prep time or declines with a reason. The customer sees the expected time or the reason. Accepted orders move through Cooking and Ready, as tabs on a phone or three columns on a tablet. When a rider takes an order, Ready shows the code to give them. If no rider does, the shop can deliver it itself.

A new shop can ask to join from the app's first screen; the request appears on the staff desk. A new order fills the screen with a countdown. After 10 minutes without an answer it is cancelled, and refunded if it was paid.

The app must stay open: it can't ring when closed or when the phone is locked. It keeps the screen on, and rings even when the phone is on silent. `design/ring.py` makes the sound.

The shop app has three tabs: Orders, Menu and Shop. **Menu** adds a dish with a photo, removes one, changes its name, description or photo, changes its price (up to RM 1,000) or marks it sold out. Orders already placed keep their old price. `POST /menu` takes `price` in sen, `sold`, or both, and changes only what you send. It also takes `add` (`id`, `name`, `detail`, `price` and a base64 JPEG `photo` of up to 500 KB) or `remove` (a dish id). To edit a dish, send `item` with `name` and `detail`, and `photo` only for a new picture. **Vegetarian** on each dish is the shop's own word (`veg` in `POST /menu`).

**Sales** in the Shop tab shows today's and this week's completed orders and what customers paid, after discounts and including delivery fees. Weeks start on Monday, and an order counts on the Malaysian day it was placed. Below that it shows this week's food at menu prices, Foodify's commission and what the shop keeps. `GET /sales` returns `orders`, `total`, `food` and `commission` in sen for each day from Monday to today, only to that shop's own key.

**Past orders** in the Shop tab lists finished, declined and cancelled orders by day, with the dishes, amount, decline reason, rider and stars. It leaves out the customer's phone number and address. Orders older than 30 days say "Name removed" ([why](#order-history-and-contact-details)).

**Shop photo** in the Shop tab replaces the big picture on the home screen and the shop's page. It also shows on past orders and rider offers. The shop sees the new photo first and customers only get it after **Use this photo**. `POST /menu` takes a base64 JPEG `photo` without an `item`.

**Opening hours** in the Shop tab sets one opening and closing time for each day, in Malaysian time. A closing time earlier than the opening time runs past midnight, and the same time twice is 24 hours. Outside these hours the server refuses orders and customers see when the shop next opens. Pause works at any time. A shop without hours is open unless paused. `POST /menu` takes `hours`, seven entries from Monday, each `["10:00", "22:00"]` or null for a day off, or null to clear them all.

**Halal certificate** in the Shop tab takes the number and expiry date from a JAKIM or state certificate. It waits until an admin opens that shop on the staff desk, looks it up on the [official portal](https://www.halal.gov.my/) and approves it. The desk marks shops with one to check. Customers see **Halal certified**, the number and the date until it expires, at midnight Malaysian time. A renewal leaves the old one showing until the new one is approved. In `POST /menu`, shops send `halal` (`number` and `until`, or null to remove it) and admins answer with `check` and `ok`. The sample restaurants have no certificate.

**Sizes and extras** on each dish sets up to 6 sizes, of which customers must pick one, and up to 20 extras. Each adds to the dish's price. `POST /menu` takes them as `sizes` and `extras`, always together, each a list of `name` and `price`. The app shrinks photos to 800 pixels, which also drops their location. `GET /photo/<id>` is public, like the menu. The id is the dish's `photo`, or the dish id until its photo is first changed. Each new photo gets a new id, because apps keep photos for good. Removing a dish deletes its photo and takes it out of customers' bags. Past orders keep its name.

`POST /update` accepts two extra fields from a shop: `mins` (5 to 120) with `Preparing`, which adds a `due` time to the order, and `reason` with `Cancelled`.

## Riders

An admin selects **Riders** on the staff desk to make a rider key, or the rider signs up in Foodify Rider with a phone number. The rider then slides to go online and sees one waiting order at a time. After accepting, the app leads them to the shop, asks for the pickup code, then shows the customer's address, phone number and the cash to collect. A map shows the way the whole time, and turn-by-turn directions to the customer's pin open in the phone's own map app.

While online, the rider can use other apps or turn the screen off. Offers and location carry on, and a notification announces a new order, a packed order or a removed delivery. Android shows an ongoing notification for the whole shift and iOS shows its location indicator. This needs location permission: without it, offers stop when the rider leaves the app. If the phone closes the app completely, the shift resumes when the rider opens it again.

#### Pay by distance

Riders and walkers earn a fixed amount for the first stretch, then more for each further km. The rates are in `RATES` in `server/api.py`. They are Foodify's own proposal, not another company's rates.

| | First stretch | Each further km | Longest trip |
|---|---|---|---|
| Rider (motorcycle) | RM 5.00 up to 2 km | RM 0.80 | 12 km |
| Walker | RM 4.00 up to 0.5 km | RM 1.50 | 1.5 km |

Pay is rounded up to the next sen and fixed when the trip is accepted. Distance is a straight line from the shop plus 30% for roads, or the real road distance once there is a routing server (see [Map](#map)). The customer's position is the pin they put on their door. Weekly statements take off the cash already collected and show what is owed either way. An admin marks them paid; the app does not send money. Shop positions are the middle of each sample area.

#### Delivery fee

Customers pay the shop's own fee, or RM 3.00 if that is more, for the first 2 km. Each further km started adds RM 0.80. That is the rider's rate, so changing `RATES` changes both. `FEE` in `server/api.py` sets the RM 3.00. Customers see the exact fee on every restaurant once their door is set. Until then it says "from". Beyond 12 km only pickup is possible.

| Same distance for both | Up to 2 km | 6 km | 12 km |
|---|---|---|---|
| Rider earns | RM 5.00 | RM 8.20 | RM 13.00 |
| Customer pays, shop with a fee up to RM 3.00 | RM 3.00 | RM 6.20 | RM 11.00 |
| Customer pays, shop with a RM 4.50 fee | RM 4.50 | RM 7.70 | RM 12.50 |

At equal distances that leaves up to RM 2.00 of the rider's pay, which commission covers.

No shop delivers free, so the apps have no free delivery label or filter.

The fee uses the straight line plus 30%, because the phone can't know the road before the order. Pay uses the real road when there is a routing server, so a roundabout road can cost more than the fee brings in: one test trip was 6.2 km by the estimate and 8.0 km by road, RM 0.80 short. Compare the two on real trips before changing the 30%.

`GET /menu` sends each shop's position and `rate`, and the phone works out the fee, so a customer's home is not sent until they order. The service checks the total and refuses a wrong one. `delivery` in `server/api.py` and `Shop.to` in both apps must stay the same.

#### Commission

Foodify takes 15% of the food on every order, delivery and pickup (`COMMISSION` in `server/api.py`). It is worked out on the shop's menu prices, before any FEAST5 discount and without the delivery fee, and part of a sen goes to the shop. Each order keeps its own `food` and `commission` in sen from the moment it is placed, so a new percent never changes an old order. Orders placed before commission existed have none.

With a RM 3.00 fee, 15% covers the rest of a RM 5.00 trip from RM 13.33 of food. Smaller orders lose up to about RM 1. FEAST5 costs Foodify RM 5.00 each time, so it needs RM 50.00 of food: that leaves RM 0.50 after a RM 5.00 trip. A road much longer than the estimate can still use that up. These figures leave out tax, hosting, support and refunds.

Only the shop and an admin see commission, on the staff desk and in the shop app's **Sales**. It counts once the order is completed. Nothing bills it yet, and shops must agree to it before real orders.

#### Documents

Riders need a phone number and an approved MyKad, face photo, driving licence, road tax and insurance cover note. Walkers need the phone number, MyKad and face photo. Nobody can go online or accept an order without them, or after a dated one expires. An admin approves them from **Riders** on the staff desk. While a renewal is checked, the approved document before it still counts until it expires. This list is a starting point: check it against current Malaysian rules before launch.

#### Chat, calls, stars and reports

The customer, shop and rider of an order share one chat and can call each other. When the order ends the chat closes and phone numbers disappear for all of them. Each can then give the others stars. They can report each other at any time, and only an admin sees reports and old chats. A chat is deleted 30 days after its order was placed.

| Request | Who | What it does |
|---|---|---|
| `GET /chat/<order>` | Customer, shop, rider, admin | Its messages. Empty once the order ends, except for an admin |
| `POST /chat` | Customer, shop, rider | `id`, `message` (a new UUID) and `text` |
| `POST /rate` | Customer, shop, rider | `id`, `who` (`buyer`, `staff` or `rider`) and `stars`, once completed |
| `POST /report` | Customer, shop, rider | `id`, `who` and `text` |
| `GET /riders`, `GET /reports`, `GET /paper/<rider>/<doc>` | Admin | Riders with their documents, reports, one document's photo |
| `POST /papers` | Admin | `rider`, `doc` and `ok` |

The service accepts these requests with a rider key:

| Request | What it does |
|---|---|
| `GET /shift` | The rider's own name, status and last location |
| `POST /shift` | `online`, and `lat` and `lng` while online. Without `online` it only updates the location. Going offline erases it |
| `GET /offers` | Delivery orders being cooked or ready with no rider. No customer details |
| `POST /accept` | Take one order by `id`. One delivery at a time |
| `POST /papers` | `phone`, or `doc`, `photo` and, if it expires, `until` |
| `GET /trips` | Trips, cash collected and pay for each day of this week |
| `GET /orders` | This rider's current delivery and newest 20 past ones. Customer details disappear once completed |
| `POST /update` | `On the way`, with the shop's pickup `code`, then `Completed` |
| `POST /release` | Hand an order back before pickup. An admin can do this at any time |

Once a rider accepts, only that rider can mark the order picked up or delivered. The shop sees the pickup code. After five wrong codes a rider can no longer collect that order and must hand it back for someone else. An admin can give them a fresh start with **Remove rider**, which puts the order back on offer. The customer sees the rider's location only while the order is on the way. With no rider assigned, the shop can still deliver an order itself from the desk.

## Online payments

Customers pay on the provider's own page, so card numbers never reach Foodify. An order paid online reaches the shop only after the server has asked the provider and heard that the money arrived. If the shop doesn't answer in 10 minutes, the order is cancelled and refunded.

To try it without an account, start the server with `FOODIFY_PAY=test`. A stand-in page lets you pay or fail, and no money moves. **Never set this on a public server**, because anyone could then "pay" for free.

For real payments, open a merchant account with at least one provider and set these. Never put them in the repository:

| Variable | Value |
|---|---|
| `FOODIFY_URL` | The public `https://` address of this server. Needed with any provider |
| `FOODIFY_STRIPE` | `secretkey:whsec_…` |
| `FOODIFY_CURLEC` | `keyid:keysecret:webhooksecret` |
| `FOODIFY_HITPAY` | `apikey:webhooksalt`, with `:sandbox` at the end for testing |
| `FOODIFY_ADMIN` | 32 to 128 letters, digits, `-` or `_`. Without it, each start makes a new key |
| `FOODIFY_TWILIO` | `account:token:sender`, for texting sign-in codes. Without it, codes only appear in the server log |

Then register the webhooks with each provider:

| Provider | Address | Events |
|---|---|---|
| Stripe (Snapshot payload) | `/hook/stripe` | `checkout.session.completed`, `.async_payment_succeeded`, `.async_payment_failed`, `.expired` |
| Curlec | `/hook/curlec` | `payment_link.paid`, `.cancelled`, `.expired` |
| HitPay | `/hook/hitpay` | `payment_request.completed` |

**Before taking real money:** try each provider's own test account first, refunds included. So far the code has only been checked against their documentation. The server also needs an HTTPS proxy with request limits in front of it, against floods. Run only one copy of the server.

**Limits:** one internet address can ask for 20 sign-in codes, send 5 shop requests and place 30 orders an hour (`HOURLY` in `server/api.py`). One phone number gets 5 codes a day, and one customer can have 3 unfinished cash orders (`CASH`). The proxy must run on the same computer and add the caller's address at the end of `X-Forwarded-For`. Without that, everyone shares one limit. Behind a service such as Cloudflare, the proxy must first restore the real address. A guest can start over as a new customer, so only the hourly limit stops those. Someone with many addresses can still run up a bill, so also set a spending limit at the SMS provider.

## Order history and contact details

`GET /orders` sends every order still going and the newest 20 that ended. `GET /orders/40` sends the newest 40, and so on. The customer app, shop app and staff desk ask for 20 more each time someone taps **Show older orders**. Each answer includes the earlier ones again, so nothing is missed or shown twice. An admin gets that many from each shop.

The server clears old contact details when it starts and every hour after that. It covers orders that ended and were placed more than 30 days ago (`KEEP` in `server/api.py`). The phone number, address, map position, route, delivery note and chat are deleted for good, and the name becomes "Customer". Dishes, amounts, commission, rider pay, stars and reports stay, so an admin has 30 days to read the chat behind a report. Notes on a dish stay too, because ordering again uses them. Orders still going are never cleared.

30 days is our own choice. Malaysian law only says [no longer than is required](https://www.linklaters.com/insights/data-protected/data-protected---malaysia), so check it before launch.

## Live updates

Every `GET` reply carries an `ETag`. Send it back as `If-None-Match` and the service holds the request until the answer changes, or for 25 seconds. The customer apps do this while on screen, and the staff desk does it while signed in. Prices and sold-out dishes refresh with each reply, so they can be up to 25 seconds behind. The rider app waits on `offers`, or on `orders` during a trip. The shop app waits on `orders`.

## Map

All six apps draw the same map with [MapLibre](https://maplibre.org/) (BSD licence), OpenStreetMap streets and Foodify's own style. `design/map/build.py` writes the light and dark style; `design/map/preview.html` shows it in a browser. The shop, the customer, the rider and the route are drawn on the phone, so they still appear when streets can't load.

- **Streets** come from [OpenFreeMap](https://openfreemap.org/), which is free, allows commercial use and needs no key, but promises no uptime. Before launch, host our own copy of Malaysia (for example with [Protomaps](https://docs.protomaps.com/basemaps/downloads)) and change `TILES` and `FONTS` in `design/map/build.py`. Do not use OpenStreetMap's own tile servers: [their rules](https://operations.osmfoundation.org/policies/tiles/) exclude this.
- **Credits** to OpenFreeMap, OpenMapTiles and OpenStreetMap must stay visible on every map.
- **Privacy:** the tile host sees a phone's internet address and which area it looks at. It gets no names, orders or exact addresses.
- **Roads:** without a routing server the shop and customer are joined by a dotted curve. Set `FOODIFY_ROUTES` to an [OSRM](https://project-osrm.org/) server and the service adds the real road, distance and arrival time. Use our own server: it learns where customers live.
- **Addresses** are looked up by the phone's own service (Apple or Google) to give the pin a starting point. The customer moves the map until the pin is on their door, and deliveries need one: the service refuses an order without it. A wrong match can still be accepted by mistake, so riders also see the address and phone number.
- **Movement:** phones send a position every 5 seconds, and the pin glides between them. The arrival time counts cooking, distance and 2 minutes at the door, rounded up to 5 minutes. `SPEED` in `server/api.py` holds the assumed speeds.

## Mobile builds

- Open `android/` in Android Studio or run `cd android && ./gradlew assembleDebug` to build all three apps with JDK 17, Android SDK 37.0 and build tools 36.0.0. Install the debug APK on an Android emulator running API 26 or later. The emulator connects through 10.0.2.2 on port 8787. Only the debug manifest in `core` permits HTTP.
- Open `ios/Foodify.xcodeproj` in Xcode 26 or later with an iOS 17+ simulator. Choose Foodify, Foodify Shop or Foodify Rider and run it. New files join their app when added to its folder. The first build downloads MapLibre, about 570 MB with its symbols, through Swift Package Manager. The simulator uses the Mac loopback address on port 8787. Keep the Android folder alongside iOS. Both platforms bundle the same JSON and photos from `android/core/src/main/`.
- The local endpoints in `android/core/src/main/java/my/foodify/core/Api.kt` and `ios/Core/Core.swift` are for simulators. A physical phone can browse the sample data but needs a reachable HTTPS service and a changed base URL to order. Keep the demo server on loopback. Do not expose it to the internet.
- Run `python3 -m unittest discover -s server -v` from the repository root. Tests create temporary databases. The running service uses `server/foodify.sqlite` by default. Set FOODIFY_DB to a new path for a fresh seed. The admin key rotates on restart unless FOODIFY_ADMIN is set to a random 32–128 character URL-safe token.

## Design and boundaries

Search by dish, cuisine, restaurant or neighborhood. Filter by halal certified or vegetarian, or sort by time or rating. Hearts, profile, bag, order history and a guest identifier persist locally. Each order shows when it was placed, in the phone's time zone. Each bag belongs to one shop. FEAST5 is a reusable sample promotion for food totals of at least RM 50. With less food the bag says how much is missing, and the order goes through at full price. Each dish can carry a note of up to 140 letters, which the shop sees and the rider doesn't. In `POST /orders`, `qty` counts each line. A line is a dish id, or any key described in `picks` by `dish`, `size`, `extras` and `note`. The sample sizes, extras and vegetarian labels appear only on a fresh database. Money is calculated in sen. Offline browsing uses bundled images and the last successful menu. If an order response is lost, retry the pending order with the same ID. The service validates the bag and stores each order transactionally. Ratings are recorded per order. Displayed restaurant ratings, locations and estimates are sample values.

The local staff desk covers orders, payments and refunds, weekly statements, riders and their documents, problems, and shops with their menus and keys. Restaurants and their first dishes are seeded from the JSON catalog. The old Expo/Firebase implementation remains in `legacy/` for reference. No old accounts, credentials or orders have been migrated. See [photo credits](Photos.md).

## Before a public pilot

Use test details only. The server makes its database readable only by the account that runs it, but does not encrypt it, and it holds identity documents: keep it and its backups on an encrypted disk. Photos can be up to 2,000 pixels on each side. Contact details are stored on the phone and in the demo database, and Android keeps its sign-in key in the app's private preferences. Clearing app storage loses a guest's orders. Still needed: a hosted HTTPS service with request limits and backups, a merchant account, an SMS provider, push notifications, staff accounts in place of one admin key, audit logs, a check of how long details are kept, support and monitoring. Complete device, accessibility, security, load and release-signing checks before launch.
