"""Foodify development service. Bind to loopback only."""
import base64
import hashlib
import html
import ipaddress
import itertools
import json
import math
import os
import re
import secrets
import sqlite3
import threading
import time
import urllib.parse
import urllib.request
from contextlib import closing
from datetime import date, datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

import payments

ROOT = Path(__file__).resolve().parent
MENU = ROOT.parent / 'android/core/src/main/assets/menu.json'
DB = os.getenv('FOODIFY_DB', str(ROOT / 'foodify.sqlite'))
ADMIN = os.getenv('FOODIFY_ADMIN') or secrets.token_urlsafe(32)
SHOPS = {s['id']: s for s in json.loads(MENU.read_text())}
# An OSRM server, for example http://127.0.0.1:5000. It learns where customers live, so run our own and never a public one.
ROUTES = os.getenv('FOODIFY_ROUTES', '')
HOLD = 25
TRIES = 5
changed = threading.Condition()
changes = 0
# Pay in sen: a base that covers the first metres, then so much for each further km. Nobody is offered more than `far` km.
RATES = dict(rider=dict(base=500, free=2, km=80, far=12), walker=dict(base=400, free=.5, km=150, far=1.5))
# Least a customer pays for delivery, in sen, and the percent of the food Foodify takes from the shop on every order.
FEE, COMMISSION = 300, 15
# km/h from door to door, with lights and parking.
# shortcut: one guess for the whole city, use real trip times once there are some
SPEED = dict(rider=22, walker=4.5)
# What each must have approved before going online, and whether it runs out.
PAPERS = dict(rider=dict(ic=False, selfie=False, licence=True, roadtax=True, insurance=True),
              walker=dict(ic=False, selfie=False))
STEPS = ['Received', 'Preparing', 'Ready', 'On the way', 'Completed']
OVER = "json_extract(data,'$.status') IN ('Completed','Cancelled')"
RIDER = "json_extract(data,'$.rider')"
# Minutes to pay before an unpaid order closes, and for a shop to answer before a new one does.
PAYING, ANSWER = 15, 10
# Seconds each nearer rider has an offer before the next one sees it, and until the shop hears that nobody has taken it.
TURN, LONELY = 30, 300
# When each rider's app last asked for offers. One that stopped asking, with its rider still online, holds nothing back.
asked = {}
# Requests an hour from one internet address. Phones on mobile data share addresses, so this is more than one person needs.
# shortcut: kept in memory, so a restart or a second server starts from zero, share it once there are two
HOURLY = {'/code': 20, '/apply': 5, '/orders': 30}
# Cash orders one customer can have going at once. A shop cooks these before anyone has paid.
CASH = 3
hour, counted = 0, {}
counting = threading.Lock()
# Twilio, as account:token:sender. Without it codes are printed here, which only suits development.
SMS = os.getenv('FOODIFY_TWILIO', '')
HELP = ROOT / 'help.json'
# Where a payment page ends. It shows the app again, or asks for a tap when the phone won't do it alone.
BACK = ('<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width"><title>Foodify</title>'
        '<style>body{font:18px/1.5 system-ui;color:#1a1917;text-align:center;margin:20vh 24px}a{display:block;max-width:360px;margin:24px auto;'
        'padding:16px;border-radius:16px;background:#ffb81c;color:inherit;font-weight:600;text-decoration:none}</style>'
        '<h1>All done here</h1><p>Your order shows whether it was paid.<a href="foodify://paid">Back to Foodify</a>'
        '<script>location.href="foodify://paid"</script>').encode()
WEEKS = 8
# Past orders sent until an app asks for more, and the days a customer's details stay after they order.
PAGE, KEEP = 20, 30


def digest(key):
    return hashlib.sha256(key.encode()).hexdigest()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def connect():
    db = sqlite3.connect(DB)
    db.execute('PRAGMA secure_delete=ON')  # Otherwise old details stay readable in the file.
    return db


def initialize():
    with closing(connect()) as db, db:
        db.executescript("""
        CREATE TABLE IF NOT EXISTS orders
        (id TEXT PRIMARY KEY, owner TEXT, shop TEXT, data TEXT, request TEXT);
        CREATE INDEX IF NOT EXISTS buyer ON orders(owner);
        CREATE INDEX IF NOT EXISTS seller ON orders(shop);
        CREATE TABLE IF NOT EXISTS shops
        (id TEXT PRIMARY KEY, data TEXT, seller TEXT);
        CREATE TABLE IF NOT EXISTS riders
        (id TEXT PRIMARY KEY, data TEXT, key TEXT UNIQUE);
        CREATE TABLE IF NOT EXISTS photos
        (id TEXT PRIMARY KEY, data BLOB);
        CREATE TABLE IF NOT EXISTS papers
        (rider TEXT, doc TEXT, data BLOB, PRIMARY KEY(rider, doc));
        CREATE TABLE IF NOT EXISTS chat
        (id TEXT PRIMARY KEY, oid TEXT, data TEXT);
        CREATE INDEX IF NOT EXISTS talk ON chat(oid);
        CREATE TABLE IF NOT EXISTS reports
        (id INTEGER PRIMARY KEY, data TEXT);
        CREATE TABLE IF NOT EXISTS users
        (id TEXT PRIMARY KEY, phone TEXT UNIQUE);
        CREATE TABLE IF NOT EXISTS people
        (key TEXT PRIMARY KEY, id TEXT);
        CREATE TABLE IF NOT EXISTS codes
        (phone TEXT PRIMARY KEY, code TEXT, at INT, tries INT, day TEXT, sent INT);
        CREATE TABLE IF NOT EXISTS payments
        (id TEXT PRIMARY KEY, oid TEXT, method TEXT, gateway TEXT, ref TEXT, url TEXT, sen INT, state TEXT, at INT,
         due INT DEFAULT 0, refunded INT DEFAULT 0, byhand INT DEFAULT 0);
        CREATE INDEX IF NOT EXISTS paid ON payments(oid);
        CREATE TABLE IF NOT EXISTS sending
        (payment TEXT PRIMARY KEY, part INT);
        CREATE TABLE IF NOT EXISTS proofs
        (oid TEXT PRIMARY KEY, data BLOB);
        CREATE TABLE IF NOT EXISTS settled
        (who TEXT, week TEXT, at INT, PRIMARY KEY(who, week));
        CREATE TABLE IF NOT EXISTS applies
        (key TEXT PRIMARY KEY, data TEXT);
        """)
        # Orders still going, a rider's trips and a shop's orders by day, so none of them reads every order there ever was.
        db.execute(f'CREATE INDEX IF NOT EXISTS live ON orders(shop) WHERE NOT {OVER}')
        db.execute(f'CREATE INDEX IF NOT EXISTS carrier ON orders({RIDER})')
        db.execute("CREATE INDEX IF NOT EXISTS sold ON orders(shop,json_extract(data,'$.created'))")
        for sid, shop in SHOPS.items():
            db.execute('INSERT OR IGNORE INTO shops VALUES(?,?,?)',
                       (sid, json.dumps(shop), None))


def priced(sen):
    require(type(sen) is int and 0 < sen <= 100000, 'Invalid price')
    return sen


def words(shop, dish, did):
    """A dish's name and description, tidied. No two dishes on a menu share a name."""
    require(isinstance(dish['name'], str) and isinstance(dish['detail'], str), 'Invalid dish')
    name, detail = ' '.join(dish['name'].split()), ' '.join(dish['detail'].split())
    require(1 <= len(name) <= 60, 'Enter a name of up to 60 letters')
    require(len(detail) <= 200, 'Keep the description under 200 letters')
    require(all(i['name'].lower() != name.lower() for i in shop['items'] if i['id'] != did), f'{name} is already on your menu')
    return dict(name=name, detail=detail)


def section(name):
    """The part of the menu a dish is in. Empty is none."""
    require(isinstance(name, str) and len(' '.join(name.split())) <= 30, 'Keep the section under 30 letters')
    return ' '.join(name.split())


def spot(place):
    require(isinstance(place, list) and len(place) == 2 and all(type(n) in (int, float) for n in place)
            and abs(place[0]) <= 90 and abs(place[1]) <= 180, 'Invalid location')
    return place


def distance(a, b):
    """Road km between two places."""
    # shortcut: straight line plus 30% for roads, use a routing service before paying real riders
    (y1, x1), (y2, x2) = ([math.radians(n) for n in p] for p in (a, b))
    h = math.sin((y2 - y1) / 2) ** 2 + math.cos(y1) * math.cos(y2) * math.sin((x2 - x1) / 2) ** 2
    return round(6371 * 2 * math.asin(math.sqrt(h)) * 1.3, 1)


def path_to(a, b):
    """The way from a to b: road km, the line to draw as [lat, lng] points, and whether it follows roads."""
    if ROUTES:
        try:
            with urllib.request.urlopen(f'{ROUTES}/route/v1/driving/{a[1]},{a[0]};{b[1]},{b[0]}?overview=full&geometries=geojson', timeout=3) as reply:
                best = json.load(reply)['routes'][0]
            return dict(km=round(best['distance'] / 1000, 1), road=True,
                        path=[[round(y, 5), round(x, 5)] for x, y in best['geometry']['coordinates']])
        except (OSError, ValueError, LookupError):
            pass  # An order never fails because of the map.
    # A gentle arc, which nobody mistakes for the way to drive.
    y, x = (a[0] + b[0]) / 2 + abs(b[1] - a[1]) * .25, (a[1] + b[1]) / 2 - (b[0] - a[0]) * .25 * (1 if b[1] >= a[1] else -1)
    return dict(km=distance(a, b), road=False, path=[
        [round((1 - t) ** 2 * a[k] + 2 * t * (1 - t) * (y, x)[k] + t * t * b[k], 5) for k in (0, 1)] for t in (n / 24 for n in range(25))])


def along(path, at):
    """How far along the path someone is: a point number plus part of the way to the next. None when they are off it."""
    wide = math.cos(math.radians(at[0]))
    flat = [((x - at[1]) * wide * 111.3, (y - at[0]) * 111.3) for y, x in path]
    best = (.1, None)
    for n, ((x, y), (u, v)) in enumerate(zip(flat, flat[1:])):
        dx, dy = u - x, v - y
        part = min(1, max(0, -(x * dx + y * dy) / ((dx * dx + dy * dy) or 1)))
        best = min(best, (math.hypot(x + part * dx, y + part * dy), round(n + part, 3)), key=lambda b: b[0])
    return best[1]


def pay(kind, km):
    rate = RATES[kind]
    return rate['base'] + math.ceil(round(rate['km'] * max(0, km - rate['free']), 6))


def delivery(shop, km):
    """What the customer pays: the shop's own fee or ours, whichever is more, for the first km, then the rider's rate for each further km started.
    The customer apps work out the same amount from GET /menu, so change them together."""
    rate = RATES['rider']
    return max(FEE, shop['fee']) + rate['km'] * math.ceil(max(0, km - rate['free']))


def missing(me):
    """Documents that still stop someone from working."""
    papers = me.get('papers', {})
    return [d for d in PAPERS[me.get('kind', 'rider')] if good_until(papers.get(d, {})) < today().isoformat()]


def good_until(paper):
    """Last day a document counts. While a new one is checked, or if it is refused, the approved one before it still does."""
    return paper.get('until', '9999-12-31') if paper.get('state') == 'ok' else paper.get('was', '')


def person(me):
    return dict(me, kind=me.get('kind', 'rider'), missing=missing(me))


def picture(data):
    photo = base64.b64decode(data, validate=True)
    require(photo.startswith(b'\xff\xd8\xff') and len(photo) <= 500000 and 0 < longest(photo) <= 2000, 'Choose another photo')
    return photo


def longest(jpeg):
    """The longer side of a JPEG in pixels, or 0. A tiny file can claim a size that crashes the phone that opens it."""
    at = 2
    while at + 9 <= len(jpeg) and jpeg[at] == 0xff:
        kind = jpeg[at + 1]
        if 0xc0 <= kind <= 0xcf and kind not in (0xc4, 0xc8, 0xcc):
            tall, wide = (int.from_bytes(jpeg[n:n + 2], 'big') for n in (at + 5, at + 7))
            return max(tall, wide) if tall and wide else 0
        at += 1 if kind == 0xff else 2 + int.from_bytes(jpeg[at + 2:at + 4], 'big')
    return 0


def add(db, shop, dish):
    """Put a new dish on the menu. The app picks the id, so a retry after a lost reply adds it once."""
    did = dish['id']
    require(re.fullmatch('[a-fA-F0-9-]{36}', did), 'Invalid dish')
    if any(i['id'] == did for i in shop['items']):
        return
    text = words(shop, dish, did)
    require(len(shop['items']) < 100, 'A menu can have up to 100 dishes')
    photo = picture(dish['photo'])
    require(not db.execute('SELECT 1 FROM photos WHERE id=?', (did,)).fetchone(), 'Invalid dish')
    shop['items'].append(dict(text, id=did, price=priced(dish['price']), section=section(dish.get('section', ''))))
    db.execute('INSERT INTO photos VALUES(?,?)', (did, photo))


def now():
    """The time in Malaysia, where shops open and certificates run out."""
    return datetime.now(timezone(timedelta(hours=8)))


def today():
    return now().date()


def week(hours):
    """Monday to Sunday. Each day is null when closed, or when it opens and closes. The same time twice is all day."""
    require(isinstance(hours, list) and len(hours) == 7 and all(d is None or (
        isinstance(d, list) and len(d) == 2 and all(
            isinstance(t, str) and re.fullmatch(r'([01][0-9]|2[0-3]):[0-5][0-9]', t) for t in d)) for d in hours),
        'Check your opening hours')
    require(any(hours), 'Open on at least one day, or pause your shop')
    return hours


def shut(shop):
    """When a shop next opens, or nothing if its hours say it is open."""
    if not shop.get('hours'):
        return ''
    clock = now().replace(tzinfo=None)
    for n in range(-1, 8):  # Yesterday can run past midnight.
        day = clock.date() + timedelta(days=n)
        slot = shop['hours'][day.weekday()]
        if not slot:
            continue
        start, end = (datetime.fromisoformat(f'{day}T{t}') for t in slot)
        if end <= start:
            end += timedelta(days=1)
        if start <= clock < end:
            return ''
        if start > clock:
            return f"Opens {['', 'tomorrow '][n] if n < 2 else f'{start:%A} '}at {start.hour % 12 or 12}:{start:%M %p}"


def certificate(claim):
    require(isinstance(claim, dict) and isinstance(claim['number'], str) and isinstance(claim['until'], str), 'Invalid certificate')
    number = ' '.join(claim['number'].split())
    require(re.fullmatch(r'[\w ./()-]{3,60}', number), 'Check the certificate number')
    require(re.fullmatch(r'\d{4}-\d\d-\d\d', claim['until']), 'Check the expiry date')
    left = date.fromisoformat(claim['until']) - today()
    require(left.days >= 0, 'This certificate has expired')
    require(left.days <= 3 * 366, 'Check the expiry date')
    return dict(number=number, until=claim['until'])


def repaint(db, thing, data):
    """Give a dish or a shop a new photo. Apps keep a photo for good, so a new one gets a new id."""
    photo = picture(data)
    db.execute('DELETE FROM photos WHERE id=?', (thing.get('photo', thing['id']),))
    thing['photo'] = secrets.token_hex(16)
    db.execute('INSERT INTO photos VALUES(?,?)', (thing['photo'], photo))


def front(db, sid):
    """The shop's photo for riders, whose app has no live menu."""
    shop = json.loads(db.execute('SELECT data FROM shops WHERE id=?', (sid,)).fetchone()[0])
    return shop.get('photo', sid)


def shown(shop, staff=False):
    """A shop as customers or its staff see it. Customers only see a halal certificate that is checked and still valid."""
    home, rate = SHOPS[shop['id']], RATES['rider']
    seen = dict(shop, fee=delivery(shop, 0), lat=home['lat'], lng=home['lng'], rate={k: rate[k] for k in ('free', 'km', 'far')})
    if shut(shop):
        seen['shut'] = shut(shop)
    if staff:
        return dict(seen, commission=COMMISSION)
    seen.pop('claim', None)
    if seen.get('halal') and seen['halal']['until'] < today().isoformat():
        del seen['halal']
    return seen


def choices(options, most):
    """Sizes or extras as the shop wrote them. Each price is added to the dish's own."""
    require(isinstance(options, list) and len(options) <= most, f'Use up to {most} choices')
    clean = []
    for o in options:
        require(isinstance(o, dict) and isinstance(o['name'], str), 'Invalid choice')
        name = ' '.join(o['name'].split())
        require(1 <= len(name) <= 40, 'Name each choice, in up to 40 letters')
        require(type(o['price']) is int and 0 <= o['price'] <= 100000, 'Invalid price')
        require(all(c['name'].lower() != name.lower() for c in clean), f'{name} is there twice')
        clean.append(dict(name=name, price=o['price']))
    return clean


def line(item, pick, n):
    """One line of an order: what to cook, and the price of one."""
    size, extras, note = pick.get('size', ''), pick.get('extras', []), pick.get('note', '')
    sizes = {o['name']: o['price'] for o in item.get('sizes', [])}
    offered = {o['name']: o['price'] for o in item.get('extras', [])}
    require(isinstance(size, str) and isinstance(extras, list) and all(isinstance(x, str) for x in extras)
            and len(set(extras)) == len(extras), 'Check your choices')
    require((size in sizes if sizes else size == '') and all(x in offered for x in extras),
            'Menu changed. Refresh your bag.')
    require(isinstance(note, str) and len(note) <= 140, 'Keep dish notes under 140 letters')
    chosen = ([size] if size else []) + [x for x in offered if x in extras]
    price = item['price'] + sizes.get(size, 0) + sum(offered[x] for x in extras)
    return dict(qty=n, name=item['name'], chosen=chosen, note=' '.join(note.split())), price


def checkout(body, shop, way):
    qty = body['qty']
    require(isinstance(qty, dict) and qty and all(
        type(n) is int and 1 <= n <= 20 for n in qty.values()), 'Check quantities')
    # A key is a dish, or a customised line whose choices are in picks.
    picks = body.get('picks', {})
    require(isinstance(picks, dict) and all(isinstance(p, dict) for p in picks.values())
            and picks.keys() <= qty.keys() and len(qty) <= 50, 'Check your choices')
    items = {i['id']: i for i in shop['items'] if not i.get('sold')}
    wanted = [(picks.get(k, {'dish': k}), n) for k, n in qty.items()]
    require(not shut(shop), f"{shop['name']} is closed. {shut(shop)}.")
    require(not shop.get('closed') and all(p['dish'] in items for p, _ in wanted), 'Menu changed. Refresh your bag.')
    order = list(items)
    wanted.sort(key=lambda w: order.index(w[0]['dish']))
    lines, prices = zip(*(line(items[p['dish']], p, n) for p, n in wanted))
    subtotal = sum(l['qty'] * p for l, p in zip(lines, prices))
    require(type(body['pickup']) is bool, 'Choose delivery or pickup')
    place, fee = {}, 0
    if not body['pickup']:
        home = SHOPS[shop['id']]
        place['from'] = [home['lat'], home['lng']]
        # The pin sets the distance, the fee, the rider's pay and where they go.
        require(way, 'Set your door on the map')
        require(way['km'] <= RATES['rider']['far'], f"{shop['name']} is too far from this address")
        place.update(way, to=body['to'])
        # Not the road's length, which the phone can't know when it shows the fee.
        fee = delivery(shop, distance(place['from'], body['to']))
    # Below this, the fee and commission don't cover the discount and the rider. The customer apps use the same amount.
    require(body['promo'] == '' or (body['promo'] == 'FEAST5' and subtotal >= 5000),
            'FEAST5 needs RM 50 of food')
    discount = 500 if body['promo'] else 0
    total = subtotal + fee - discount
    require(total == body['total'], 'Price changed. Refresh and review your bag.')
    fields = {}
    for k in ['name', 'phone', 'address', 'note']:
        require(isinstance(body[k], str) and len(body[k]) <= 240, 'Check contact details and notes')
        fields[k] = body[k].strip()
    require(fields['name'] and re.fullmatch(r'\+?[0-9]{8,15}', fields['phone']),
            'Enter a name and phone number with 8–15 digits')
    if body['pickup']:
        fields['address'] = shop['area']
    require(len(fields['address']) >= 5, 'Enter your full delivery address')
    method = body.get('method', 'cash')
    require(method == 'cash' or method in payments.offered(), 'Choose another way to pay')
    leave = body.get('leave', False)
    require(type(leave) is bool and not (leave and (method == 'cash' or body['pickup'])), 'Only a delivery paid online can be left at the door')
    return dict(fields, **place, id=body['id'], shop=shop['id'], qty=qty, pickup=body['pickup'],
                promo=body['promo'], total=total, rating=0, method=method, cash=total if method == 'cash' else 0, leave=leave,
                **(dict(status='Received', until=int(time.time()) + ANSWER * 60) if method == 'cash'
                   # The shop only sees it once it is paid.
                   else dict(status='Unpaid', until=int(time.time()) + PAYING * 60, hidden=True)),
                # Fixed now, so new rates never change an old order. Commission is on the menu's prices, since the discount is ours.
                food=subtotal, fee=fee, discount=discount, commission=subtotal * COMMISSION // 100,
                picks=picks, lines=list(lines),
                summary=', '.join(f"{l['qty']} × {l['name']}" + (f" ({', '.join(l['chosen'])})" if l['chosen'] else '')
                                  for l in lines),
                created=datetime.now(timezone.utc).isoformat(timespec='seconds'))


def tally(db, whose, who, *sums):
    """Completed orders for each day of this week, from Monday to today, with these amounts added up. An order counts on the Malaysian day it was placed."""
    monday = now().replace(hour=0, minute=0, second=0, microsecond=0) - timedelta(days=now().weekday())
    days = [dict.fromkeys(('orders', *sums), 0) for _ in range(now().weekday() + 1)]
    for row in db.execute(f"SELECT data FROM orders WHERE {whose}=? AND json_extract(data,'$.status')='Completed'"
                          " AND json_extract(data,'$.created')>=?",
                          (who, monday.astimezone(timezone.utc).isoformat(timespec='seconds'))):
        order = json.loads(row[0])
        day = days[min((datetime.fromisoformat(order['created']) - monday).days, len(days) - 1)]
        day['orders'] += 1
        for k in sums:
            day[k] += order.get(k, order['total'] if k == 'cash' else 0)
    return days


def weeks(db, kind, who):
    """The last weeks, newest first, and what Foodify owes a shop or rider for each. Below zero they owe Foodify."""
    # shortcut: leaves out what the payment provider charges us, and SOCSO, add both before paying anyone out
    monday = today() - timedelta(days=today().weekday())
    sums = [dict(week=str(monday - timedelta(days=7 * n)), orders=0, food=0, commission=0, fee=0, pay=0, cash=0, due=0) for n in range(WEEKS)]
    oldest = datetime.fromisoformat(sums[-1]['week'] + 'T00:00+08:00')
    for row in db.execute(f"SELECT data FROM orders WHERE {'shop' if kind == 'shop' else RIDER}=? AND json_extract(data,'$.status')='Completed'"
                          " AND json_extract(data,'$.created')>=?", (who, oldest.astimezone(timezone.utc).isoformat(timespec='seconds'))):
        order = json.loads(row[0])
        day = datetime.fromisoformat(order['created']).astimezone(now().tzinfo).date()
        week = sums[max(0, (monday - day + timedelta(days=6)).days // 7)]
        cash, own = order.get('cash', order['total']), not order.get('rider')
        week['orders'] += 1
        if kind == 'shop':
            # A shop that brings the food itself earns the delivery fee and holds the cash.
            fee = order.get('fee', 0) if own else 0
            cash = cash if own else 0
            # The oldest orders only know their total.
            food = order.get('food', order['total'])
            earned = food - order.get('commission', 0) + fee
            for k, v in dict(food=food, commission=order.get('commission', 0), fee=fee).items():
                week[k] += v
        else:
            earned = order.get('pay', 0)
            week['pay'] += earned
        week['cash'] += cash
        week['due'] += earned - cash
    done = {r[0] for r in db.execute('SELECT week FROM settled WHERE who=?', (who,))}
    return [dict(w, settled=w['week'] in done) for w in sums]


def view(db, order, role):
    """The parts of an order this role may see."""
    seen = dict(order)
    for k in ('tries', 'hidden', 'open'):
        seen.pop(k, None)
    # Everyone sees only the stars they gave.
    seen['rated'] = seen.pop('stars', {}).get(role, {})
    live = order['status'] not in ('Completed', 'Cancelled')
    if role != 'rider':
        seen.pop('pay', None)
    if role != 'staff':
        seen.pop('commission', None)
    if live:
        seen['messages'] = db.execute('SELECT COUNT(*) FROM chat WHERE oid=?', (order['id'],)).fetchone()[0]
        seen['shopPhone'] = json.loads(db.execute('SELECT data FROM shops WHERE id=?', (order['shop'],)).fetchone()[0]).get('phone', '')
    if order['status'] not in ('Unpaid', 'Received'):
        seen.pop('until', None)
    if role != 'rider':  # Also for one now paid in cash, whose page was paid after all.
        due, done = db.execute('SELECT TOTAL(due),TOTAL(refunded) FROM payments WHERE oid=?', (order['id'],)).fetchone()
        if due or done:
            seen['refund'] = dict(sen=int(due + done), done=not due)
    if role == 'staff' and order.get('open') and not order.get('rider') and order['status'] in ('Preparing', 'Ready'):
        seen['norider'] = time.time() - order['open'] > LONELY
    if role != 'staff':
        # The shop shows the code; the rider types it in to prove they are at the counter.
        seen.pop('code', None)
    if role == 'rider':
        seen['photo'] = front(db, order['shop'])
        # Notes are for the kitchen.
        seen.pop('lines', None)
        seen.pop('picks', None)
    if role == 'rider' and not live:
        for k in ('name', 'phone', 'address', 'note', 'to', 'path'):
            seen.pop(k, None)
    if role == 'staff' and not live:
        for k in ('phone', 'address', 'to', 'path'):
            seen.pop(k, None)
    if role != 'rider' and order.get('rider'):
        rider = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (order['rider'],)).fetchone()[0])
        seen.update(riderName=rider['name'], riderKind=rider.get('kind', 'rider'))
        if live:
            seen['riderPhone'] = rider.get('phone', '')
        # The shop also follows the rider coming to collect.
        if (order['status'] == 'On the way' or role == 'staff' and live) and 'lat' in rider:
            seen.update(lat=rider['lat'], lng=rider['lng'])
            # Close enough to come to the door, or to have the food ready at the counter.
            goal = order.get('to') if order['status'] == 'On the way' else order.get('from')
            if goal and distance([rider['lat'], rider['lng']], goal) <= .3:
                seen['near'] = True
            if order['status'] == 'On the way' and order.get('road'):
                seen['step'] = along(order['path'], [rider['lat'], rider['lng']])
    if role == 'buyer' and 'km' in order and order['status'] in STEPS[1:4]:
        # To the next five minutes, so it stays steady. More would sound surer than it is.
        going = order['status'] == 'On the way'
        km = distance([seen['lat'], seen['lng']], order['to']) if going and 'lat' in seen else order['km']
        start = time.time() if going else max(time.time(), order.get('due') or 0)
        seen['arrive'] = math.ceil((start + km / SPEED[seen.get('riderKind', 'rider')] * 3600 + 120) / 300) * 300
    return seen


def recent(db, whose, who, n):
    """Every order still going and the newest n that have ended, newest first."""
    if whose == 'shop':
        whose = "json_extract(data,'$.hidden') IS NULL AND shop"
    # shortcut: asking for more sends the earlier ones again, send only the next ones once people look back at hundreds
    return [json.loads(r[0]) for r in db.execute(
        f'SELECT data FROM orders WHERE rowid IN (SELECT rowid FROM orders WHERE {whose}=:who AND NOT {OVER} UNION ALL SELECT * FROM'
        f' (SELECT rowid FROM orders WHERE {whose}=:who AND {OVER} ORDER BY rowid DESC LIMIT :n)) ORDER BY rowid DESC', dict(who=who, n=n))]


def forget():
    """Clears who ordered and where they live from orders that ended, KEEP days after they were placed, with their chat."""
    old = (datetime.now(timezone.utc) - timedelta(days=KEEP)).isoformat(timespec='seconds')
    with closing(connect()) as db, db:
        db.execute('DELETE FROM codes WHERE day<?', (str(today()),))
        gone = [r[0] for r in db.execute(
            f"SELECT id FROM orders WHERE {OVER} AND json_extract(data,'$.created')<?"
            " AND json_extract(data,'$.phone') IS NOT NULL", (old,))]
        wipe(db, gone)


def wipe(db, gone):
    for oid in gone:
        order = json.loads(db.execute('SELECT data FROM orders WHERE id=?', (oid,)).fetchone()[0])
        for k in ('phone', 'address', 'to', 'path', 'proof'):
            order.pop(k, None)
        # The apps expect a name and a note. A note on a dish can say who someone is too, or what makes them ill.
        for part in (order, *order.get('lines', []), *order.get('picks', {}).values()):
            if 'note' in part:
                part['note'] = ''
        order['name'] = 'Customer'
        db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), oid))
        db.execute('DELETE FROM chat WHERE oid=?', (oid,))
        db.execute('DELETE FROM proofs WHERE oid=?', (oid,))


def erase(db, key, owner, rider):
    """Someone leaves Foodify. What they ordered, earned and were paid stays, without who they are."""
    db.execute('DELETE FROM applies WHERE key=?', (digest(key),))
    # A report stays, so we can see how often something goes wrong, but not the words of someone who left.
    unsay = "UPDATE reports SET data=json_set(data,'$.text','') WHERE json_extract(data,'$.by')=? AND "
    if rider:
        require(not active(db, rider), 'Finish your delivery first')
        me = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (rider,)).fetchone()[0])
        db.execute('DELETE FROM papers WHERE rider=?', (rider,))
        db.execute('DELETE FROM codes WHERE phone=?', (me.get('login'),))
        db.execute(unsay + "json_extract(data,'$.rider')=?", ('rider', rider))
        db.execute(f"DELETE FROM chat WHERE json_extract(data,'$.who')='rider' AND oid IN (SELECT id FROM orders WHERE {RIDER}=?)", (rider,))
        db.execute('UPDATE riders SET key=?,data=? WHERE id=?', (secrets.token_hex(32), json.dumps(
            dict(id=rider, name='Former rider', kind=me.get('kind', 'rider'), online=False)), rider))
        return {}
    require(not recent(db, 'owner', owner, 0), 'Finish or cancel your current order first')
    require(not db.execute('SELECT 1 FROM payments JOIN orders ON orders.id=oid WHERE owner=? AND due>0', (owner,)).fetchone(),
            'Your refund is still on its way. Try again once it arrives.')
    wipe(db, [r[0] for r in db.execute('SELECT id FROM orders WHERE owner=?', (owner,))])
    db.execute(unsay + "json_extract(data,'$.order') IN (SELECT id FROM orders WHERE owner=?)", ('buyer', owner))
    db.execute('DELETE FROM codes WHERE phone=(SELECT phone FROM users WHERE id=?)', (owner,))
    db.execute("UPDATE orders SET owner='' WHERE owner=?", (owner,))
    db.execute('DELETE FROM people WHERE id=? OR key=?', (owner, digest(key)))
    db.execute('DELETE FROM users WHERE id=?', (owner,))
    return {}


def mobile(phone):
    """A Malaysian mobile number the way it is stored: +60123456789."""
    digits = re.sub(r'[^0-9]', '', phone) if isinstance(phone, str) else ''
    digits = digits if digits.startswith('60') else '6' + digits
    require(re.fullmatch('601[0-9]{8,9}', digits), 'Enter a Malaysian mobile number')
    return '+' + digits


def text(phone, words):
    if not SMS:
        return print(f'No SMS service is set up. To {phone}: {words}', flush=True)
    account, token, sender = SMS.split(':')
    request = urllib.request.Request(f'https://api.twilio.com/2010-04-01/Accounts/{account}/Messages.json',
                                     urllib.parse.urlencode(dict(To=phone, From=sender, Body=words)).encode(),
                                     {'Authorization': 'Basic ' + base64.b64encode(f'{account}:{token}'.encode()).decode()})
    try:
        urllib.request.urlopen(request, timeout=8).close()
    except OSError:
        raise ValueError('We couldn’t send the code. Try again in a minute.') from None


def code(db, phone):
    """Text someone a new code: at most one a minute and five a day."""
    row = db.execute('SELECT at,day,sent FROM codes WHERE phone=?', (phone,)).fetchone() or (0, '', 0)
    sent = row[2] if row[1] == str(today()) else 0
    require(time.time() - row[0] >= 60, 'Wait a minute before asking for another code')
    require(sent < 5, 'That is enough codes for today. Try again tomorrow.')
    fresh = f'{secrets.randbelow(1000000):06}'
    db.execute('INSERT OR REPLACE INTO codes VALUES(?,?,?,0,?,?)', (phone, digest(phone + fresh), int(time.time()), str(today()), sent + 1))
    db.commit()  # Counted even when the text fails, and sent without the lock.
    text(phone, f'{fresh} is your Foodify code. Never share it, even with us.')
    return dict(wait=60)


def login(db, key, body):
    """Sign in with the code that was texted. Orders made before signing in come along."""
    phone = mobile(body['phone'])
    row = db.execute('SELECT code,at,tries FROM codes WHERE phone=?', (phone,)).fetchone()
    require(row and row[0] and time.time() - row[1] < 600, 'Ask for a new code')
    require(row[2] < TRIES, 'Too many wrong codes. Ask for a new one.')
    if not secrets.compare_digest(row[0], digest(phone + str(body['code']))):
        db.execute('UPDATE codes SET tries=tries+1 WHERE phone=?', (phone,))
        db.commit()  # The error below would undo the count.
        raise ValueError('That code isn’t right')
    if body.get('role') == 'rider':
        mine = db.execute('SELECT id,data FROM riders WHERE key=?', (digest(key),)).fetchone()
        known = db.execute("SELECT id,data FROM riders WHERE json_extract(data,'$.login')=?", (phone,)).fetchone()
        require(not (mine and known) or mine[0] == known[0], 'Another rider already uses this number')
        if not mine and not known:
            if 'name' not in body:
                return dict(new=True)  # The code stays good while they tell us who they are.
            require(isinstance(body['name'], str) and 1 <= len(body['name'].strip()) <= 60, 'Enter your name')
            require(body['kind'] in RATES, 'Choose rider or walker')
            mine = (secrets.token_hex(8), json.dumps(dict(name=body['name'].strip(), online=False, kind=body['kind'])))
            db.execute('INSERT INTO riders VALUES(?,?,?)', (*mine, digest(key)))
        rid, data = known or mine
        me = dict(json.loads(data), id=rid, login=phone)
        me.setdefault('phone', phone)
        # A new phone signs the old one out.
        db.execute('UPDATE riders SET data=?,key=? WHERE id=?', (json.dumps(me), digest(key), rid))
        result = person(me)
    else:
        user = db.execute('SELECT id FROM users WHERE phone=?', (phone,)).fetchone()
        uid = user[0] if user else secrets.token_hex(16)
        db.execute('INSERT OR IGNORE INTO users VALUES(?,?)', (uid, phone))
        db.execute('INSERT OR REPLACE INTO people VALUES(?,?)', (digest(key), uid))
        db.execute('UPDATE orders SET owner=? WHERE owner=?', (uid, digest(key)))
        result = dict(phone=phone)
    db.execute("UPDATE codes SET code='' WHERE phone=?", (phone,))
    return result


def trusted(db, owner):
    """Refuse one more cash order from someone who already has several going."""
    going = sum(o['status'] != 'Unpaid' and o.get('method', 'cash') == 'cash' for o in recent(db, 'owner', owner, 0))
    require(going < CASH, f'You have {going} cash orders that aren’t finished. Finish one first' + (', or pay online.' if payments.offered() else '.'))


def cancel(db, order, reason=''):
    order['status'] = 'Cancelled'
    if reason:
        order['reason'] = reason
    # Everything that was paid and not yet given back.
    db.execute("UPDATE payments SET due=sen-refunded WHERE oid=? AND state='paid'", (order['id'],))
    db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), order['id']))


def start(db, owner, body):
    """Open the provider's page for an unpaid order. The same page again when they come back to it."""
    oid, method = body['id'], body['method']
    def order():
        row = db.execute('SELECT data FROM orders WHERE id=? AND owner=?', (oid, owner)).fetchone()
        require(row, 'Access denied')
        return json.loads(row[0])
    wanted = order()
    require(wanted['status'] == 'Unpaid', 'This order is no longer waiting to be paid')
    if method == 'cash':
        db.execute('BEGIN IMMEDIATE')
        wanted = order()
        require(wanted['status'] == 'Unpaid', 'This order is no longer waiting to be paid')
        trusted(db, owner)
        release(wanted, 'cash')
        db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(wanted), oid))
        return view(db, wanted, 'buyer')
    gateway = payments.offered().get(method)
    require(gateway, 'Choose another way to pay')
    old = db.execute("SELECT url FROM payments WHERE oid=? AND method=? AND state='open' AND at>?", (oid, method, time.time() - 600)).fetchone()
    if old:
        return dict(url=old[0])
    pid = secrets.token_hex(12)
    try:
        ref, url = gateway.open(pid, wanted['total'], f'{payments.URL}/done')
    except Exception as e:
        print('Payment not started:', gateway.name, e, flush=True)
        raise ValueError('We couldn’t open the payment page. Try again or choose another way to pay.') from None
    db.execute('INSERT INTO payments(id,oid,method,gateway,ref,url,sen,state,at) VALUES(?,?,?,?,?,?,?,?,?)',
               (pid, oid, method, gateway.name, ref, url, wanted['total'], 'open', int(time.time())))
    return dict(url=url)


def release(order, method):
    """A paid order, or one that will be paid in cash, goes to the shop."""
    order.pop('hidden', None)
    order.update(status='Received', method=method, until=int(time.time()) + ANSWER * 60, cash=order['total'] if method == 'cash' else 0)
    if method == 'cash':
        order['leave'] = False
    else:
        order['paid'] = True


def learn(gateway, ref):
    """Ask the provider how a payment stands and act on it once. Money we can't use goes back."""
    state, sen = payments.named(gateway).state(ref)
    with closing(connect()) as db, db:
        db.execute('BEGIN IMMEDIATE')
        row = db.execute('SELECT id,oid,method,state FROM payments WHERE gateway=? AND ref=?', (gateway, ref)).fetchone()
        if not row or row[3] == 'paid' or state == row[3]:
            return
        db.execute('UPDATE payments SET state=? WHERE id=?', (state, row[0]))
        if state == 'paid':
            order = json.loads(db.execute('SELECT data FROM orders WHERE id=?', (row[1],)).fetchone()[0])
            # Too late, paid twice or not all of it.
            wrong = order['status'] != 'Unpaid' or sen < order['total']
            db.execute('UPDATE payments SET sen=?,due=? WHERE id=?', (sen, sen if wrong else 0, row[0]))
            if not wrong:
                release(order, row[2])
                db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), row[1]))
    touch()


def chase(old=False):
    """Ask about payments still open, since a webhook can get lost, and close pages nobody should pay any more.
    Old ones are asked about rarely, for two days."""
    line = time.time() - 1800
    with closing(connect()) as db, db:
        db.execute("UPDATE payments SET state='failed' WHERE state='open' AND at<?", (time.time() - 2 * 86400,))
        rows = db.execute("SELECT gateway,ref,json_extract(data,'$.status')='Unpaid' FROM payments JOIN orders ON orders.id=oid"
                          f" WHERE state='open' AND at{'<' if old else '>='}?", (line,)).fetchall()
    down = set()
    for *row, wanted in rows:
        if row[0] in down:
            continue
        try:
            if not wanted and payments.named(row[0]).state(row[1])[0] == 'open':
                payments.named(row[0]).close(row[1])
            learn(*row)
        except Exception as e:  # An answer nobody expected must not stop the others.
            print('Payment not checked, trying again:', row[0], e, flush=True)
            if isinstance(e, OSError) and not hasattr(e, 'code'):
                down.add(row[0])  # Waiting for every other one too would hold up expire().


def repay():
    """Give back what is owed, through the provider that took it."""
    with closing(connect()) as db, db:
        # The amount is kept until there is an answer. If more is owed by then, that is a refund of its own.
        db.execute('INSERT OR IGNORE INTO sending SELECT id,due FROM payments WHERE due>0 AND byhand=0')
        rows = db.execute('SELECT id,gateway,ref,part,refunded FROM sending JOIN payments ON id=payment').fetchall()
    for pid, gateway, ref, part, refunded in rows:
        try:
            # The same key and amount until it works, so trying again never pays twice.
            done = payments.named(gateway).refund(ref, part, f'{pid}-{refunded}-{part}', refunded)
        except Exception as e:
            print('Refund not sent, trying again:', gateway, e, flush=True)
            continue
        with closing(connect()) as db, db:
            db.execute('UPDATE payments SET due=due-?,refunded=refunded+? WHERE id=?' if done
                       else 'UPDATE payments SET byhand=1 WHERE id=?', (part, part, pid) if done else (pid,))
            db.execute('DELETE FROM sending WHERE payment=?', (pid,))
        touch()


def expire():
    """Close orders that nobody paid for or answered."""
    with closing(connect()) as db, db:
        db.execute('BEGIN IMMEDIATE')
        late = [json.loads(r[0]) for r in db.execute(
            f"SELECT data FROM orders WHERE NOT {OVER} AND json_extract(data,'$.status') IN ('Unpaid','Received')"
            " AND json_extract(data,'$.until')<?", (time.time(),))]
        for order in late:
            cancel(db, order, 'It wasn’t paid in time' if order['status'] == 'Unpaid' else 'The shop didn’t answer in time')
    if late:
        touch()


def active(db, rider):
    return bool(recent(db, RIDER, rider, 0))


def ride(db, route, rider, body):
    """Routes for a signed-in rider."""
    me = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (rider,)).fetchone()[0])
    if route == 'GET /shift':
        return person(me)
    if route == 'POST /papers':
        if 'phone' in body:
            require(isinstance(body['phone'], str) and re.fullmatch(r'\+?[0-9]{8,15}', body['phone']), 'Enter a phone number with 8–15 digits')
            me['phone'] = body['phone']
        else:
            doc, needed = body['doc'], PAPERS[me.get('kind', 'rider')]
            require(doc in needed, 'Unknown document')
            paper = dict(state='waiting', sent=secrets.token_hex(8), was=good_until(me.get('papers', {}).get(doc, {})))
            if needed[doc]:
                require(isinstance(body['until'], str) and re.fullmatch(r'\d{4}-\d\d-\d\d', body['until'])
                        and date.fromisoformat(body['until']) >= today(), 'This document has expired')
                paper['until'] = body['until']
            db.execute('INSERT OR REPLACE INTO papers VALUES(?,?,?)', (rider, doc, picture(body['photo'])))
            me.setdefault('papers', {})[doc] = paper
        db.execute('UPDATE riders SET data=? WHERE id=?', (json.dumps(me), rider))
        return person(me)
    if route == 'GET /orders':
        return [view(db, o, 'rider') for o in recent(db, RIDER, rider, PAGE)]
    if page := re.fullmatch(r'GET /orders/(\d{1,4})', route):
        return [view(db, o, 'rider') for o in recent(db, RIDER, rider, int(page[1]))]
    if route == 'GET /weeks':
        return weeks(db, 'rider', rider)
    if route == 'GET /trips':
        # The total is cash the rider collected. Pay is what they earned.
        return [dict(orders=d['orders'], total=d['cash'], pay=d['pay']) for d in tally(db, RIDER, rider, 'cash', 'pay')]
    if route == 'POST /shift':
        # Without online this is only a new position. One that arrives late cannot put the rider back online.
        online = body['online'] if 'online' in body else me['online']
        require(type(online) is bool, 'Choose online or offline')
        require(online or 'online' not in body or not active(db, rider), 'Finish your delivery before going offline')
        if online and body.get('online'):
            require(me.get('phone'), 'Add your phone number first')
            require(not missing(me), 'Your documents must be approved first')
        me.update(online=online)
        me.pop('lat', None)
        me.pop('lng', None)
        if online and 'lat' in body:
            place = spot([body['lat'], body['lng']])
            me.update(lat=place[0], lng=place[1])
        db.execute('UPDATE riders SET data=? WHERE id=?', (json.dumps(me), rider))
        return person(me)
    if route == 'GET /offers':
        # No customer details until the rider accepts.
        if not me['online']:
            return []
        asked[rider] = time.time()
        busy = {r[0] for r in db.execute(f'SELECT {RIDER} FROM orders WHERE NOT {OVER}')}
        crew = [r for r in (json.loads(r[0]) for r in db.execute("SELECT data FROM riders WHERE json_extract(data,'$.online')"))
                if r['id'] not in busy and not missing(r) and time.time() - asked.get(r['id'], 0) < 60]
        return [dict({k: o[k] for k in ('id', 'shop', 'status', 'summary', 'created')}, photo=front(db, o['shop']), **{'from': o.get('from')},
                     km=o.get('km'), pay=pay(me.get('kind', 'rider'), o.get('km', 0)), cash=o.get('cash', o['total']),
                     # About a kilometre around the door. The exact place comes with the delivery.
                     area=[round(n, 2) for n in o['to']] if o.get('to') else None, away=gap(o, me))
                for o in (json.loads(r[0]) for r in db.execute(f'SELECT data FROM orders INDEXED BY live WHERE NOT {OVER} ORDER BY rowid'))
                if waiting(o, me) and turn(o, me, crew)]
    require(route == 'POST /accept', 'Access denied')
    row = db.execute('SELECT data FROM orders WHERE id=?', (body['id'],)).fetchone()
    require(row, 'This delivery is no longer available')
    order = json.loads(row[0])
    if order.get('rider') != rider:
        require(me['online'], 'Go online first')
        require(not missing(me), 'One of your documents has expired. Send a new one.')
        require(waiting(order, me), 'This delivery is no longer available')
        require(not active(db, rider), 'Finish your current delivery first')
        # Fixed now, so a later change of rates never alters a trip already accepted.
        order.update(rider=rider, pay=pay(me.get('kind', 'rider'), order.get('km', 0)), code=f'{secrets.randbelow(10000):04}')
        db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), order['id']))
    return view(db, order, 'rider')


def gap(order, me):
    """Km from a rider to the shop, when we know both."""
    return distance([me['lat'], me['lng']], order['from']) if 'lat' in me and order.get('from') else None


def turn(order, me, crew):
    """Whether this offer has reached this rider. The nearest see it first, and then one more every TURN seconds."""
    far = lambda r: 9999 if gap(order, r) is None else gap(order, r)
    return time.time() - order.get('open', 0) >= TURN * sum(far(r) < far(me) for r in crew if waiting(order, r))


def waiting(order, me):
    # An order without a map position could be any distance, so walkers never get it.
    near = order.get('km', 0 if me.get('kind', 'rider') == 'rider' else 99) <= RATES[me.get('kind', 'rider')]['far']
    return (near and not order['pickup'] and not order.get('rider') and order['status'] in ('Preparing', 'Ready')
            and order.get('tries', {}).get(me['id'], 0) < TRIES)


def together(db, route, part, order, body):
    """Chat, stars and reports between the customer, shop and rider of one order."""
    oid, live = order['id'], order['status'] not in ('Completed', 'Cancelled')
    if route.startswith('GET /chat/'):
        # It closes for everyone when the order ends. An admin can still read it to settle a report.
        return [json.loads(r[0]) for r in db.execute('SELECT data FROM chat WHERE oid=? ORDER BY rowid', (oid,))] \
            if live or part == 'admin' else []
    require(part != 'admin', 'Access denied')
    if route == 'POST /chat':
        require(order['status'] != 'Unpaid', 'Pay for your order first')
        require(live, 'This order has ended, so its chat is closed')
        text = body['text'].strip() if isinstance(body['text'], str) else ''
        require(1 <= len(text) <= 500, 'Write a message of up to 500 letters')
        require(re.fullmatch('[a-fA-F0-9-]{36}', body['message']), 'Invalid message')
        require(db.execute('SELECT COUNT(*) FROM chat WHERE oid=?', (oid,)).fetchone()[0] < 300, 'This chat is full. Call instead.')
        # The app picks the id, so a retry after a lost reply sends it once.
        db.execute('INSERT OR IGNORE INTO chat VALUES(?,?,?)', (body['message'], oid, json.dumps(
            dict(id=body['message'], who=part, text=text, at=int(time.time())))))
        return {}
    who = body['who']
    require(who in ('buyer', 'staff', 'rider') and who != part and (who != 'rider' or order.get('rider')), 'Choose who this is about')
    if route == 'POST /rate':
        require(order['status'] == 'Completed' and type(body['stars']) is int and 1 <= body['stars'] <= 5, 'Rating unavailable')
        order.setdefault('stars', {}).setdefault(part, {})[who] = body['stars']
        if (part, who) == ('buyer', 'staff'):
            order['rating'] = body['stars']
        db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), oid))
        return view(db, order, part)
    text = body['text'].strip() if isinstance(body['text'], str) else ''
    require(1 <= len(text) <= 500, 'Say what happened, in up to 500 letters')
    require(db.execute("SELECT COUNT(*) FROM reports WHERE json_extract(data,'$.order')=? AND json_extract(data,'$.by')=?",
                       (oid, part)).fetchone()[0] < 5, 'We already have your reports about this order')
    file(db, order, part, who, text)
    return {}


def file(db, order, by, about, text, **more):
    db.execute('INSERT INTO reports(data) VALUES(?)', (json.dumps(dict(
        order=order['id'], by=by, about=about, rider=order.get('rider', ''), shop=order['shop'], text=text, at=int(time.time()), **more)),))


def problem(db, order, body):
    """Something stops a rider. Before pickup the order goes to someone else, after it an admin has to help."""
    about = dict(closed='staff', unreachable='buyer', breakdown='rider', accident='rider')
    kind = body['kind']
    require(kind in about, 'Choose what happened')
    words = body.get('text', '').strip() if isinstance(body.get('text', ''), str) else ''
    require(len(words) <= 500, 'Keep it under 500 letters')
    file(db, order, 'rider', about[kind], words, kind=kind)
    if order['status'] != 'On the way':
        order.setdefault('tries', {})[order['rider']] = TRIES  # Or the same rider, who is still nearest, sees it first again.
        hand_back(order)
    else:
        order['problem'] = kind
    db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), order['id']))
    return view(db, order, 'rider')


def hand_back(order):
    for k in ('rider', 'code', 'pay', 'problem'):
        order.pop(k, None)
    order['open'] = int(time.time())


def handle(db, route, key, body):
    if route == 'GET /menu':
        seen = digest(key)
        return [shown(json.loads(data), seen in (seller, digest(ADMIN)))
                for data, seller in db.execute('SELECT data,seller FROM shops ORDER BY rowid')]
    if route == 'GET /help':
        return json.loads(HELP.read_text())
    if route == 'GET /methods':
        return [dict(id=m, name=payments.NAMES[m], detail=g.methods[m]) for m, g in payments.offered().items()] + [
            dict(id='cash', name='Cash', detail='Pay when you get your food')]
    require(re.fullmatch('[a-zA-Z0-9_-]{32,128}', key), 'Access denied')
    owner = digest(key)
    admin = secrets.compare_digest(key, ADMIN)
    way = None
    # Looked up before the database is locked.
    if route == 'POST /orders' and body.get('to') and not body['pickup']:
        home = SHOPS[body['shop']]
        way = path_to([home['lat'], home['lng']], spot(body['to']))
    # Locked before looking up who this is, which signing in changes. These two ask a provider first.
    if route.startswith('POST ') and route not in ('POST /pay', 'POST /paid'):
        db.execute('BEGIN IMMEDIATE')
    account = db.execute('SELECT people.id,phone FROM people JOIN users ON users.id=people.id WHERE key=?', (owner,)).fetchone()
    buyer = account[0] if account else owner
    if route == 'POST /pay':
        return start(db, buyer, body)
    if route == 'POST /paid':
        require(db.execute('SELECT 1 FROM orders WHERE id=? AND owner=?', (body['id'], buyer)).fetchone(), 'Access denied')
        for row in db.execute("SELECT gateway,ref FROM payments WHERE oid=? AND state='open'", (body['id'],)).fetchall():
            try:
                learn(*row)
            except Exception as e:  # The next check finds out.
                print('Payment not checked, trying again:', row[0], e, flush=True)
        return view(db, json.loads(db.execute('SELECT data FROM orders WHERE id=?', (body['id'],)).fetchone()[0]), 'buyer')
    seller = db.execute('SELECT id FROM shops WHERE seller=?', (owner,)).fetchone()
    staff = admin or seller
    found = db.execute('SELECT id FROM riders WHERE key=?', (owner,)).fetchone()
    rider = found[0] if found else ''
    role = 'staff' if staff else 'rider' if rider else 'buyer'
    if route == 'POST /code':
        return code(db, mobile(body['phone']))
    if route == 'POST /login':
        require(not staff, 'Access denied')
        return login(db, key, body)
    if route == 'POST /logout':
        db.execute('DELETE FROM people WHERE key=?', (owner,))
        if rider:
            me = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (rider,)).fetchone()[0])
            if 'login' in me:  # Without a number there is no way back in.
                me['online'] = me['online'] and active(db, rider)
                db.execute('UPDATE riders SET data=?,key=? WHERE id=?', (json.dumps(me), secrets.token_hex(32), rider))
        return {}
    if route == 'GET /me':
        return dict(phone=account[1] if account else '')
    if route == 'POST /erase':
        require(not staff, 'Access denied')
        return erase(db, key, buyer, rider)
    if route == 'POST /apply':
        shop = {k: ' '.join(body[k].split()) for k in ('shop', 'name', 'area')}
        require(all(1 <= len(v) <= 80 for v in shop.values()), 'Fill in every field, in up to 80 letters')
        db.execute('INSERT OR REPLACE INTO applies VALUES(?,?)', (owner, json.dumps(dict(shop, phone=mobile(body['phone']), at=int(time.time())))))
        return {}
    if route.startswith('GET /chat/') or route in ('POST /chat', 'POST /rate', 'POST /report', 'POST /problem') or route.startswith('GET /proof/'):
        oid = route.split('/', 2)[2] if route.startswith('GET ') else body['id']
        row = db.execute('SELECT owner,shop,data FROM orders WHERE id=?', (oid,)).fetchone()
        require(row, 'Access denied')
        order = json.loads(row[2])
        part = 'admin' if admin else 'staff' if seller == (row[1],) else 'rider' if rider and order.get('rider') == rider \
            else 'buyer' if row[0] == buyer else ''
        require(part, 'Access denied')
        if route.startswith('GET /proof/'):
            photo = db.execute('SELECT data FROM proofs WHERE oid=?', (oid,)).fetchone()
            require(photo and part != 'staff', 'No photo')
            return dict(photo=base64.b64encode(photo[0]).decode())
        if route == 'POST /problem':
            require(part == 'rider' and order['status'] not in ('Completed', 'Cancelled'), 'Access denied')
            return problem(db, order, body)
        return together(db, route, part, order, body)
    if rider and route != 'POST /update' and route != 'POST /release':
        return ride(db, route, rider, body)
    if route == 'GET /staff':
        require(staff, 'Invalid staff key')
        return dict(admin=admin, shop='' if admin else seller[0])
    if route == 'GET /sales':
        require(seller, 'Access denied')
        return tally(db, 'shop', seller[0], 'total', 'food', 'commission')
    if route == 'GET /weeks':
        require(seller, 'Access denied')
        return weeks(db, 'shop', seller[0])
    if route in ('GET /payments', 'POST /refund', 'POST /repaid', 'GET /settle', 'POST /settle', 'GET /applies'):
        require(admin, 'Access denied')
        return money(db, route, body)
    if route in ('GET /riders', 'GET /reports') or route.startswith('GET /paper/') or route == 'POST /papers':
        require(admin, 'Access denied')
        if route == 'GET /riders':
            return [person(json.loads(r[0])) for r in db.execute('SELECT data FROM riders ORDER BY rowid')]
        if route == 'GET /reports':
            return [json.loads(r[0]) for r in db.execute('SELECT data FROM reports ORDER BY id DESC')]
        if route == 'POST /papers':
            me = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (body['rider'],)).fetchone()[0])
            paper = me.get('papers', {}).get(body['doc'])
            require(paper and paper['state'] == 'waiting', 'Nothing to check. Refresh.')
            # The answer must be about the photo and date the admin saw, not ones sent since.
            require(body['sent'] == paper.get('sent'), 'They sent a new photo or date. Go back and check it again.')
            require(type(body['ok']) is bool, 'Choose approve or refuse')
            paper['state'] = 'ok' if body['ok'] else 'refused'
            db.execute('UPDATE riders SET data=? WHERE id=?', (json.dumps(me), me['id']))
            return person(me)
        row = db.execute('SELECT data FROM papers WHERE rider=? AND doc=?', tuple(route[11:].split('/', 1))).fetchone()
        require(row, 'No document')
        return dict(photo=base64.b64encode(row[0]).decode())
    if page := re.fullmatch(r'GET /orders(?:/(\d{1,4}))?', route):
        # An admin gets as many from each shop.
        return [view(db, o, role) for who in (SHOPS if admin else seller or (buyer,))
                for o in recent(db, 'shop' if staff else 'owner', who, int(page[1] or PAGE))]
    if route == 'POST /rider':
        # A known id gets a new key, which revokes the old one.
        require(admin, 'Access denied')
        token = secrets.token_urlsafe(32)
        if 'rider' in body:
            done = db.execute('UPDATE riders SET key=? WHERE id=?', (digest(token), body['rider']))
            require(done.rowcount, 'Unknown rider')
            return dict(rider=body['rider'], token=token)
        require(isinstance(body['name'], str) and 1 <= len(body['name'].strip()) <= 60, 'Enter the rider name')
        rid = secrets.token_hex(8)
        kind = body.get('kind', 'rider')
        require(kind in RATES, 'Choose rider or walker')
        me = dict(id=rid, name=body['name'].strip(), online=False, kind=kind)
        db.execute('INSERT INTO riders VALUES(?,?,?)', (rid, json.dumps(me), digest(token)))
        return dict(rider=rid, token=token)
    if route == 'POST /assign':
        require(admin and body['shop'] in SHOPS, 'Access denied')
        token = secrets.token_urlsafe(32)
        db.execute('UPDATE shops SET seller=? WHERE id=?', (digest(token), body['shop']))
        return dict(token=token)
    if route in ('POST /menu', 'POST /orders'):
        sid = body['shop']
        require(sid in SHOPS, 'Unknown restaurant')
        shop = json.loads(db.execute('SELECT data FROM shops WHERE id=?', (sid,)).fetchone()[0])
        if route == 'POST /menu':
            require(admin or seller == (sid,), 'Access denied')
            if 'add' in body:
                add(db, shop, body['add'])
            elif 'remove' in body:
                for i in shop['items']:  # Only this shop's own photos.
                    if i['id'] == body['remove']:
                        db.execute('DELETE FROM photos WHERE id=?', (i.get('photo', i['id']),))
                shop['items'] = [i for i in shop['items'] if i['id'] != body['remove']]
            elif 'item' in body:
                item = next((i for i in shop['items'] if i['id'] == body['item']), None)
                require(item, 'This dish is no longer on your menu')
                # Each is optional, so marking a dish sold out cannot undo a price changed elsewhere.
                require(body.keys() & {'price', 'sold', 'sizes', 'veg', 'name', 'section'}, 'Nothing to change')
                if 'name' in body:
                    item.update(words(shop, body, item['id']))
                    if 'photo' in body:
                        repaint(db, item, body['photo'])
                if 'sizes' in body:
                    sizes, extras = choices(body['sizes'], 6), choices(body['extras'], 20)
                    require(len(sizes) != 1, 'Add a second size, or remove the only one')
                    item.update(sizes=sizes, extras=extras)
                if 'price' in body:
                    item['price'] = priced(body['price'])
                if 'sold' in body:
                    require(type(body['sold']) is bool, 'Choose available or sold out')
                    item['sold'] = body['sold']
                if 'section' in body:
                    item['section'] = section(body['section'])
                if 'veg' in body:
                    require(type(body['veg']) is bool, 'Choose vegetarian or not')
                    item['veg'] = body['veg']
            elif 'photo' in body:
                repaint(db, shop, body['photo'])
            elif 'halal' in body:
                # A new certificate waits for an admin. The old one keeps showing until then.
                if body['halal'] is None:
                    shop.pop('halal', None)
                    shop.pop('claim', None)
                else:
                    shop['claim'] = certificate(body['halal'])
            elif 'check' in body:
                require(admin, 'Access denied')
                claim = shop.get('claim') or {}
                # The admin must be answering about the certificate the shop has sent now.
                require(claim and all(claim[k] == body['check'][k] for k in ('number', 'until')),
                        'The certificate changed. Refresh and check it again.')
                require(type(body['ok']) is bool, 'Choose valid or not')
                if body['ok']:
                    shop['halal'] = certificate(claim)
                    del shop['claim']
                else:
                    claim['refused'] = True
            elif 'phone' in body:
                require(isinstance(body['phone'], str) and re.fullmatch(r'\+?[0-9]{8,15}', body['phone']), 'Enter a phone number with 8–15 digits')
                shop['phone'] = body['phone']
            elif 'hours' in body:
                shop['hours'] = body['hours'] and week(body['hours'])
            else:
                shop['closed'] = bool(body['closed'])
            db.execute('UPDATE shops SET data=? WHERE id=?', (json.dumps(shop), sid))
            return shown(shop, True)
        oid = body['id']
        require(not staff and re.fullmatch('[a-fA-F0-9-]{36}', oid), 'Invalid buyer or ID')
        req = digest(json.dumps(body, sort_keys=True))
        old = db.execute('SELECT owner,data,request FROM orders WHERE id=?', (oid,)).fetchone()
        if old:
            require(old[0] == buyer and old[2] == req, 'Order changed. Check order history.')
            return view(db, json.loads(old[1]), role)
        order = checkout(body, shop, way)
        if order['method'] == 'cash':
            trusted(db, buyer)
        db.execute('INSERT INTO orders VALUES(?,?,?,?,?)', (oid, buyer, sid, json.dumps(order), req))
        return view(db, order, role)
    require(route in ('POST /update', 'POST /release'), 'Unknown route')
    row = db.execute('SELECT owner,shop,data FROM orders WHERE id=?', (body['id'],)).fetchone()
    require(row, 'Access denied')
    order = json.loads(row[2])
    carrier = order.get('rider', '')
    mine = bool(rider) and carrier == rider
    require(row[0] == buyer or admin or seller == (row[1],) or mine, 'Access denied')
    stage = order['status']
    if route == 'POST /release':
        # Riders can hand a trip back before pickup. After that only an admin can.
        require(carrier and stage != 'Completed' and (admin or mine and stage != 'On the way'), 'Access denied')
        hand_back(order)
        if admin:
            order.get('tries', {}).pop(carrier, None)
    elif 'rating' in body:
        require(buyer == row[0] and stage == 'Completed' and type(body['rating']) is int
                and 1 <= body['rating'] <= 5, 'Rating unavailable')
        order['rating'] = body['rating']
    elif body['status'] == 'Cancelled' and (stage == 'Received' or stage == 'Unpaid' and row[0] == buyer
                                            or admin and stage not in ('Completed', 'Cancelled')):
        reason = body.get('reason', '') if staff else ''
        require(isinstance(reason, str) and (not staff or 'reason' not in body or 1 <= len(reason.strip()) <= 120), 'Choose a reason')
        cancel(db, order, reason.strip())
    else:
        steps = [s for s in STEPS if not order['pickup'] or s != 'On the way']
        require((staff or mine) and stage in steps[:-1] and body['status'] == steps[steps.index(stage)+1],
                'Status changed. Refresh orders.')
        if carrier:
            carrying = body['status'] in ('On the way', 'Completed')
            require(mine == carrying, 'Only the assigned rider can do this' if carrying else 'Only the shop can do this')
            if body['status'] == 'On the way':
                # Counted per rider and kept after a release, so accepting again gives no new tries.
                tries = order.setdefault('tries', {})
                require(tries.get(rider, 0) < TRIES, 'Too many wrong codes. Hand this order back.')
                if body.get('code') != order['code']:
                    tries[rider] = tries.get(rider, 0) + 1
                    db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), body['id']))
                    db.commit()  # The error below would undo the count.
                    raise ValueError('Check the pickup code')
        if body['status'] == 'Preparing' and 'mins' in body:
            require(type(body['mins']) is int and 5 <= body['mins'] <= 120, 'Choose 5 to 120 minutes')
            order.update(mins=body['mins'], due=int(time.time()) + body['mins'] * 60)
        if body['status'] == 'Preparing' and not order['pickup']:
            order['open'] = int(time.time())
        if body['status'] == 'Completed':
            order.pop('problem', None)
            require(not order.get('leave') or not mine or 'photo' in body, 'Take a photo of the food at the door')
            if 'photo' in body and mine:
                db.execute('INSERT OR REPLACE INTO proofs VALUES(?,?)', (order['id'], picture(body['photo'])))
                order['proof'] = True
        order['status'] = body['status']
    db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), body["id"]))
    return view(db, order, role)


def money(db, route, body):
    """An admin's view of what was paid online and what is owed."""
    if route == 'GET /applies':
        return [json.loads(r[0]) for r in db.execute('SELECT data FROM applies ORDER BY rowid DESC')]
    if route == 'GET /payments':
        names = ('id', 'order', 'method', 'gateway', 'ref', 'sen', 'state', 'at', 'due', 'refunded', 'byhand')
        return [dict(zip(names, r)) for r in db.execute(
            'SELECT id,oid,method,gateway,ref,sen,state,at,due,refunded,byhand FROM payments ORDER BY byhand>0 AND due>0 DESC,rowid DESC LIMIT 200')]
    if route in ('POST /refund', 'POST /repaid'):
        row = db.execute("SELECT sen-due-refunded,byhand FROM payments WHERE id=? AND state='paid'", (body['payment'],)).fetchone()
        require(row, 'Unknown payment')
        if route == 'POST /repaid':
            # Anything else that is owed is sent by itself, perhaps right now.
            require(row[1], 'Nothing has to be sent back by hand on this payment')
            db.execute('UPDATE payments SET refunded=refunded+due,due=0,byhand=0 WHERE id=?', (body['payment'],))
        else:
            require(type(body['sen']) is int and 0 < body['sen'] <= row[0], 'You can refund up to RM %.2f' % (row[0] / 100))
            db.execute('UPDATE payments SET due=due+? WHERE id=?', (body['sen'], body['payment']))
        return {}
    sides = [(s, 'shop', shop['name']) for s, shop in SHOPS.items()] + [
        (r['id'], 'rider', r['name']) for r in (json.loads(r[0]) for r in db.execute('SELECT data FROM riders ORDER BY rowid'))]
    if route == 'POST /settle':  # The database is locked, so only look at who is paid.
        sides = [s for s in sides if s[0] == body['who']]
    # This week isn't over yet.
    owed = [dict(w, who=who, kind=kind, name=name) for who, kind, name in sides for w in weeks(db, kind, who)[1:] if w['orders']]
    if route == 'POST /settle':
        require(any(w['who'] == body['who'] and w['week'] == body['week'] for w in owed), 'Nothing to settle')
        # It counts for the week it was placed in, and nobody would be paid for it any more. A shop waits for its own orders,
        # a rider for all of them, since any rider can still take one.
        start = datetime.fromisoformat(body['week'] + 'T00:00+08:00').astimezone(timezone.utc)
        require(not db.execute(f"SELECT 1 FROM orders WHERE NOT {OVER} AND json_extract(data,'$.created')>=? AND json_extract(data,'$.created')<?"
                               " AND (?='rider' OR json_extract(data,'$.shop')=?)",
                               [(start + timedelta(days=n)).isoformat(timespec='seconds') for n in (0, 7)] + [sides[0][1], body['who']]).fetchone(),
                'An order from that week is still going. Finish or cancel it first.')
        db.execute('INSERT OR IGNORE INTO settled VALUES(?,?,?)', (body['who'], body['week'], int(time.time())))
        return {}
    return owed


def touch():
    """Wake the apps that wait for a change."""
    global changes
    with changed:
        changes += 1
        changed.notify_all()


def answer(route, key, body, seen):
    """Run a request. A GET whose answer the caller has already seen waits for a different one."""
    # shortcut: each waiting app holds a thread and rechecks on every change, use an async server when hosted
    end = time.monotonic() + HOLD
    while True:
        start = changes
        with closing(connect()) as db, db:
            data = json.dumps(handle(db, route, key, body)).encode()
        if route.startswith('POST '):
            touch()
            return data, ''
        tag = '"' + hashlib.sha256(data).hexdigest() + '"'
        left = end - time.monotonic()
        if tag != seen or left <= 0:
            return data, tag
        with changed:
            # Some answers change with time alone, such as an offer reaching the next rider.
            changed.wait_for(lambda: changes != start, min(left, 5))


def limit(path, caller):
    """Count a request that costs us money or someone's time, and refuse it over the HOURLY limit."""
    global hour
    try:
        ip = ipaddress.ip_address(caller)
        ip = getattr(ip, 'ipv4_mapped', None) or ip
        # One home or phone gets a whole /64 of IPv6 addresses.
        caller = str(ip) if ip.version == 4 else str(ipaddress.ip_network((ip, 64), strict=False))
    except ValueError:
        pass
    with counting:
        if hour != time.time() // 3600:
            hour = time.time() // 3600
            counted.clear()
        counted[path, caller] = counted.get((path, caller), 0) + 1
        require(counted[path, caller] <= HOURLY[path], 'Too many requests from your connection. Try again in an hour.')


class Handler(BaseHTTPRequestHandler):
    timeout = 30  # Seconds a phone may go silent while sending or receiving.

    def do_GET(self):
        try:
            if self.path == '/' and self.command == 'GET':
                return self.reply(200, (ROOT / 'desk.html').read_bytes(), 'text/html')
            if self.path.startswith('/photo/') and self.command == 'GET':
                with closing(connect()) as db:
                    row = db.execute('SELECT data FROM photos WHERE id=?', (self.path[7:],)).fetchone()
                # A photo never changes under its id, so apps can keep it.
                return self.reply(200, row[0], 'image/jpeg', cache='public, max-age=31536000, immutable') if row \
                    else self.reply(404, b'{"error":"No photo"}')
            if self.path == '/privacy' and self.command == 'GET':
                return self.reply(200, policy(), 'text/html')
            if self.path.split('?')[0] == '/done' and self.command == 'GET':
                return self.reply(200, BACK, 'text/html')
            size = int(self.headers.get('Content-Length', 0))
            require(0 <= size <= (700000 if self.path in ('/menu', '/papers', '/update') else 200000 if self.path.startswith('/hook/') else 16384), 'Invalid request size')
            raw = self.rfile.read(size)
            if self.path.startswith('/hook/') and self.command == 'POST':
                name = self.path[6:]
                # Only which payment to look at. The provider is then asked how it stands.
                if ref := payments.named(name).heard(self.headers, raw):
                    learn(name, ref)
                return self.reply(200, b'OK', 'text/plain')
            if page := re.fullmatch('/pay/([0-9a-f]{24})(?:/(paid|failed))?', self.path):
                test = payments.named('test')
                if self.command == 'GET':
                    return self.reply(200, test.page(page[1]), 'text/html')
                if page[2] and page[1] in test.known:
                    test.known[page[1]][0] = page[2]
                    learn('test', page[1])
                return self.go('/done')
            body = json.loads(raw) if size else {}
            require(isinstance(body, dict), 'Expected object')
            key = self.headers.get('Authorization', '').removeprefix('Bearer ')
            if self.command == 'POST' and self.path in HOURLY:
                # Only a proxy on this computer can reach us, and it adds the caller last. Anything before that is the caller's own claim.
                through = ','.join(self.headers.get_all('X-Forwarded-For', [])).split(',')[-1].strip()
                limit(self.path, through or self.client_address[0])
            data, tag = answer(self.command + ' ' + self.path, key, body, self.headers.get('If-None-Match'))
            self.reply(200, data, tag=tag)
        except ConnectionError:
            pass  # The app closed while it was waiting.
        except OSError as e:
            print('A provider did not answer:', e, flush=True)
            self.reply(502, b'{"error":"Try again"}')  # So a webhook is sent again.
        except (KeyError, TypeError, AttributeError, OverflowError, StopIteration, RecursionError, sqlite3.InterfaceError, sqlite3.ProgrammingError):
            self.reply(400, b'{"error":"Invalid request"}')
        except ValueError as e:
            self.reply(400, json.dumps(dict(error=str(e))).encode())

    do_POST = do_GET

    def go(self, place):
        self.send_response(303)
        self.send_header('Location', place)
        self.send_header('Content-Length', '0')
        self.end_headers()

    def reply(self, code, data, mime='application/json', tag='', cache='no-store'):
        self.send_response(code)
        self.send_header('Content-Type', mime if mime == 'image/jpeg' else mime + '; charset=utf-8')
        self.send_header('X-Content-Type-Options', 'nosniff')
        self.send_header('Cache-Control', cache)
        if tag:
            self.send_header('ETag', tag)
        self.send_header('X-Frame-Options', 'DENY')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)


def policy():
    """The privacy policy as a page, which both app stores ask for."""
    parts = ''.join(f"<h2>{html.escape(p['title'])}</h2><p>{html.escape(p['text'])}" for p in json.loads(HELP.read_text())['privacy'])
    return ('<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width"><title>Foodify privacy policy</title>'
            f'<style>body{{font:17px/1.6 system-ui;max-width:680px;margin:40px auto;padding:0 20px}}</style><h1>Privacy policy</h1>{parts}').encode()


def tidy():
    """Every 10 seconds, and some of it less often."""
    for n in itertools.count():
        # Payments before expire(), so what was paid while the server was down isn't closed as unpaid.
        for every, job in ((3, chase), (360, lambda: chase(True)), (1, expire), (6, repay), (360, forget)):
            if n % every == 0:
                try:
                    job()
                except Exception as e:  # Without this thread nobody gets a refund.
                    print('Upkeep failed, trying again:', e, flush=True)
        time.sleep(10)


if __name__ == '__main__':
    os.umask(0o077)  # The database holds identity documents and addresses, so only this user may read it.
    initialize()
    os.chmod(DB, 0o600)
    threading.Thread(target=tidy, daemon=True).start()
    server = ThreadingHTTPServer(('127.0.0.1', 8787), Handler)
    print('Staff desk http://127.0.0.1:8787/   Admin key:', 'the one in FOODIFY_ADMIN' if os.getenv('FOODIFY_ADMIN') else ADMIN, flush=True)
    server.serve_forever()
