# Foodify

Native Android (Kotlin and Jetpack Compose) and iOS (SwiftUI) customers share a local Python 3.9+ and SQLite service. Staff manage restaurants through a responsive browser dashboard. This is a development build for testing with fictional data. No payment is taken and no delivery is dispatched.

The plan for separate customer, shop and rider apps is in [MILESTONE.md](MILESTONE.md), with artwork and an animated prototype in `design/`.

## Navigation and preview

The three tabs are Explore, Orders and Profile. Explore has a Saved shortcut next to Around you. Profile also links to saved restaurants. View bag appears after adding food. The bag and menu use the Explore tab. The progress bars on Orders reflect changes from the staff desk.

Open **Foodify-tour.html** beside this folder to step through six SwiftUI renders without running a service. The images use example data and the macOS SDK. The layout and native control styling will differ on phones.

Both clients use the curved Foodify wordmark in the header, promotion, profile and launcher icon. It was redrawn from the original Foodie PNGs in `legacy/assets/Foodie-assets/`, using brown #523700 and cream #FFEFC7. The original typeface file was unavailable. Both apps share the transparent wordmarks in `android/app/src/main/res/drawable-nodpi/`.

SwiftUI uses the system Liquid Glass effect on iOS 26 and macOS 26, with regular material on earlier releases. Android uses Material 3 1.5.0, expressive motion, a short navigation bar and an extended floating bag button.

## Try an order on this Mac

1. Double-click **Start Foodify.command** or run `python3 server/api.py` from this directory. Keep Terminal open. It prints a temporary admin key. Use Control-C to stop.
2. Open **Foodify Preview.app** next to this folder. If a previous preview is running, quit it first. The preview uses the iOS views compiled for Apple Silicon macOS. To rebuild locally, run `ios/preview.sh` and open the app in `build/`.
3. Tap **Use FEAST5**, open **Stack & Co.**, add one burger and one fries. Open **Bag**. With delivery, RM 25.40 of food plus RM 3 delivery less RM 5 comes to RM 23.40. Pickup costs RM 20.40. Use a test name, 0123456789 and Unit 7, Test Street, KL. Choose **Place order**.
4. Visit [the staff desk](http://127.0.0.1:8787/) on this Mac. Paste the key from Terminal and select Stack & Co. Advance the order through Preparing, Ready, On the way and Completed. Pickup skips On the way. A buyer or restaurant can cancel while Received.
5. Keep **Orders** open. Updates arrive about every eight seconds. Rate the completed order or reorder at current prices. To test seller access, issue a key for one shop and sign in with it in a second window. Reissuing revokes the old seller key.

## Mobile builds

- Open `android/` in Android Studio or run `cd android && ./gradlew :app:assembleDebug` with JDK 17, Android SDK 37.0 and build tools 36.0.0. Install the debug APK on an Android emulator running API 26 or later. The emulator connects through 10.0.2.2 on port 8787. Only the debug manifest permits HTTP.
- Open `ios/Foodify.xcodeproj` in Xcode 26 or later with an iOS 17+ simulator. Run Foodify. The simulator uses the Mac loopback address on port 8787. Keep the Android folder alongside iOS. Both targets bundle the same JSON and photos from `android/app/src/main/`.
- The local endpoints in both Store files are for simulators. A physical phone can browse the sample data but needs a reachable HTTPS service and a changed base URL to order. Keep the demo server on loopback. Do not expose it to the internet.
- Run `python3 -m unittest discover -s server -v` from the repository root. Tests create temporary databases. The running service uses `server/foodify.sqlite` by default. Set FOODIFY_DB to a new path for a fresh seed. The admin key rotates on restart unless FOODIFY_ADMIN is set to a random 32–128 character URL-safe token.

## Design and boundaries

Search by dish, cuisine, restaurant or neighborhood. Filter free delivery or sort by time. Hearts, profile, bag, order history and a guest identifier persist locally. Each bag belongs to one shop. FEAST5 is a reusable sample promotion for food totals of at least RM 25. Money is calculated in sen. Offline browsing uses bundled images and the last successful menu. If an order response is lost, retry the pending order with the same ID. The service validates the bag and stores each order transactionally. Ratings are recorded per order. Displayed restaurant ratings, locations and estimates are sample values.

The local staff desk supports price and stock changes, open or pause, issuing shop keys and managing orders. New restaurants and dishes are seeded from the JSON catalog. The old Expo/Firebase implementation remains in `legacy/` for reference. No old accounts, credentials or orders have been migrated. See [photo credits](Photos.md).

## Before a public pilot

Use test details only. Guest tokens and contact details are stored locally in preferences and the demo database. Clearing app storage loses access to that guest's orders. Plan account recovery, secure token storage, staff authentication, retention controls, audit logs and backup. Add a hosted authenticated HTTPS API, merchant onboarding and full menu editing, verified addresses and delivery zones, courier dispatch and GPS, push notifications, online payments and refunds, support, and operational monitoring. Complete device, accessibility, security, load and release-signing checks before launch.
