# What food apps do, and what Foodify took from it

Researched 24 December 2026, with the map and motion added on 25 December. The apps' screens follow this page. A change that nothing here supports needs a new source first.

## Sources

| Source | What it is |
|---|---|
| [foodpanda](https://apps.apple.com/my/app/id758103884), [Grab](https://apps.apple.com/my/app/id647268330) | Their own App Store screenshots, Malaysian store, December 2026 versions. Grab's pictures show an older iPhone, so its screens may be newer now |
| [Uber Eats](https://apps.apple.com/us/app/id1058959277), [DoorDash](https://apps.apple.com/us/app/id719972451) | Their own App Store screenshots, US store, December 2026 versions |
| [Baymard benchmark, August 2026](https://baymard.com/research-articles/food-delivery-and-takeout-ux-benchmark-2026) | Eight food sites and apps scored on 390+ points |
| [Baymard survey, 2026](https://baymard.com/research-articles/food-delivery-and-takeout-quantitative-ux-insights-2026) | How people order, and what stops them |
| [Baymard user tests, 2022](https://baymard.com/research-articles/food-delivery-takeout-launch) | 90+ sessions, including DoorDash and Uber Eats |
| [Grab on diets](https://www.grab.com/sg/inside-grab/stories/simplifying-food-discovery-for-every-diet/) | Why GrabFood added halal and vegetarian preferences |

Not covered: ShopeeFood (no screenshots found), and no Malaysian users were interviewed.

## What changed

| Evidence | Foodify before | Foodify now |
|---|---|---|
| foodpanda and Grab show past orders on the home screen. Testers looked for them there, and the 2026 benchmark found no route to them | Only in the Orders tab | **Order again** row on home. One tap refills the bag |
| Uber Eats, foodpanda: address, categories, filters, then food. Promotions are small | A large promotion came first | Categories and filters first, then a slim promotion |
| 54% would likely stop at an unexpected fee, 37% at a delivery fee | Fee in small text under the area | Fee beside the time on every card, and included in the bag bar |
| [Grab in Malaysia](https://www.grab.com/my/food/) works out its delivery fee from the distance. The survey above: an unexpected fee stops people | One fee per shop at any distance | The shop's fee up to 2 km, at least RM 3.00, then RM 0.80 for each further km. Exact on every card once the door is set, "from" before. The bag shows the distance beside the fee |
| [iMoney](https://www.imoney.my/articles/food-delivery-fees-breakdown-malaysia) puts Malaysian delivery fees at RM 2.50 to RM 7 and commission at about 15 to 30% | Two shops delivered free and nothing paid for the rider | A RM 3.00 minimum fee and 15% commission, both near the low end |
| Uber Eats, DoorDash: white pages, photo cards without boxes, a round + on the photo | Cream boxes, with buttons in a row below | Flat cards and rows, with + on the photo that opens into − 1 + |
| 55% ordered within 15 minutes of deciding. Timing was shown without enough detail | Order button at the end of a long page, no time | Delivery or pickup first, then the arrival time. **Place order** and the total always in sight |
| 6 in 10 Southeast Asians in Grab's survey have a dietary need. [Malaysian law](https://www.kpdn.gov.my/images/2023/aktaPeraturan/perintah-perihal-dagangan-takrif-halal-2011.pdf) lets food be called halal only with a JAKIM or state certificate | No dietary filters | Halal certified and Vegetarian filters. Halal shows only after an admin checks the certificate, with its number and expiry date |
| Half of people chose add-ons and a third customised. Choices should show their price, say if they are required, avoid subpages, and be editable in the bag | No choices | One sheet with sizes, extras and a note. The total is on the button, and each bag line has **Change** |
| Order histories were too sparse to recognise an order | Android listed text only | Shop photo on each order, as on iOS |

Every app studied has its own colour and uses it sparingly on white. The 25 December redesign follows that further: mango now marks one thing per screen, and brown stays only in the wordmark.

## Map

Researched 25 December 2026.

| Source | What Foodify took from it |
|---|---|
| Dribbble, [mobile map UI](https://dribbble.com/search/mobile-ui-map) and [food delivery tracking](https://dribbble.com/search/food-delivery-tracking-map) | Shared by most of the designs there: a pale, quiet map with few labels, one strong route line, round pins with a symbol, a sheet over the map, the arrival time as the largest text, and the courier with round call and chat buttons |
| [HyperTrack on tracking screens](https://medium.com/hypertrack/hypertracks-tracking-experience-556278645dda), [MapAtlas](https://mapatlas.eu/blog/live-driver-tracking-map-tutorial), [VP0](https://vp0.com/blogs/live-tracking-map-marker-animation-react-native) | Glide between positions instead of jumping, keep the rider and the destination in view, and stop following when someone moves the map |
| [OpenStreetMap tile rules](https://operations.osmfoundation.org/policies/tiles/), [OpenFreeMap terms](https://openfreemap.org/tos/), [Protomaps](https://docs.protomaps.com/) | Where the streets come from now, and how to host them ourselves |

[Mobbin's map screens](https://mobbin.com/search/apps/ios?content_type=screens&sort=popularity&filter=screenPatterns.Map) need a sign-in, so they were not studied.

## Motion

| Source | What Foodify took from it |
|---|---|
| [Apple, Motion](https://developer.apple.com/design/human-interface-guidelines/motion) | Brief and purposeful, optional, and never the only way to say something |
| [Material 3 motion](https://m3.material.io/styles/motion/overview/specs) | The Android springs, from its standard scheme, which settles without bouncing |
| [Uber Base, timing](https://base.uber.com/6d2425e9f/v/0/p/77fcaf-timing) and [transitions](https://base.uber.com/6d2425e9f/v/0/p/312fab-transitions) | Each kind of change has its own transition: old content leaves before new arrives, detail pages slide in from the right, and a photo that stays on screen moves instead of being replaced |

Removed because no source supports them: bouncing buttons, shaking errors, confetti, drifting illustrations, turning wheels, steam and the radar pulse.

## Supported, but not built

- **Review counts.** Uber Eats, foodpanda and DoorDash show how many ratings a score has. Foodify's sample scores have no count.
