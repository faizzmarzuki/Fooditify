"""Foodify development service. Bind to loopback only."""
import base64
import hashlib
import json
import math
import os
import re
import secrets
import sqlite3
import threading
import time
import urllib.request
from contextlib import closing
from datetime import date, datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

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
# Past orders sent until an app asks for more, and the days a customer's details stay after they order.
PAGE, KEEP = 20, 30


def digest(key):
    return hashlib.sha256(key.encode()).hexdigest()


def require(condition, message):
    if not condition:
        raise ValueError(message)


def initialize():
    with closing(sqlite3.connect(DB)) as db, db:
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
        """)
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
    return [d for d, dated in PAPERS[me.get('kind', 'rider')].items()
            if papers.get(d, {}).get('state') != 'ok' or dated and papers[d]['until'] < today().isoformat()]


def person(me):
    return dict(me, kind=me.get('kind', 'rider'), missing=missing(me))


def picture(data):
    # shortcut: trusts invited shops on the photo's pixel size, check it before shops can sign themselves up
    photo = base64.b64decode(data, validate=True)
    require(photo.startswith(b'\xff\xd8\xff') and len(photo) <= 500000, 'Choose another photo')
    return photo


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
    shop['items'].append(dict(text, id=did, price=priced(dish['price'])))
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
    total = subtotal + fee - (500 if body['promo'] else 0)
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
    return dict(fields, **place, id=body['id'], shop=shop['id'], qty=qty, pickup=body['pickup'],
                promo=body['promo'], total=total, status='Received', rating=0,
                # Fixed now, so a new percent never changes an old order. On the menu's prices, since the discount is ours.
                food=subtotal, commission=subtotal * COMMISSION // 100,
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
            day[k] += order.get(k, 0)
    return days


def view(db, order, role):
    """The parts of an order this role may see."""
    seen = dict(order)
    seen.pop('tries', None)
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
    if role != 'staff':
        # The shop shows the code; the rider types it in to prove they are at the counter.
        seen.pop('code', None)
    if role == 'rider':
        seen['photo'] = front(db, order['shop'])
        # Notes are for the kitchen.
        seen.pop('lines', None)
        seen.pop('picks', None)
    if role == 'rider' and order['status'] == 'Completed':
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
    # shortcut: asking for more sends the earlier ones again, send only the next ones once people look back at hundreds
    return [json.loads(r[0]) for r in db.execute(
        f'SELECT data FROM orders WHERE {whose}=:who AND (NOT {OVER} OR rowid IN (SELECT rowid FROM orders'
        f' WHERE {whose}=:who AND {OVER} ORDER BY rowid DESC LIMIT :n)) ORDER BY rowid DESC', dict(who=who, n=n))]


def forget():
    """Clears who ordered and where they live from orders that ended, KEEP days after they were placed, with their chat."""
    old = (datetime.now(timezone.utc) - timedelta(days=KEEP)).isoformat(timespec='seconds')
    with closing(sqlite3.connect(DB)) as db, db:
        db.execute('PRAGMA secure_delete=ON')  # Otherwise the text stays readable in the file.
        gone = [r[0] for r in db.execute(
            f"SELECT id FROM orders WHERE {OVER} AND json_extract(data,'$.created')<?"
            " AND json_extract(data,'$.phone') IS NOT NULL", (old,))]
        for oid in gone:
            # The apps expect a name and a note.
            db.execute("UPDATE orders SET data=json_remove(json_set(data,'$.name','Customer','$.note',''),"
                       "'$.phone','$.address','$.to','$.path') WHERE id=?", (oid,))
            db.execute('DELETE FROM chat WHERE oid=?', (oid,))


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
            paper = dict(state='waiting')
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
    if route == 'GET /trips':
        # The total is cash the rider collected. Pay is what they earned.
        return tally(db, RIDER, rider, 'total', 'pay')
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
        return [dict({k: o[k] for k in ('id', 'shop', 'status', 'summary', 'created')}, photo=front(db, o['shop']), **{'from': o.get('from')},
                     km=o.get('km'), pay=pay(me.get('kind', 'rider'), o.get('km', 0)))
                for o in (json.loads(r[0]) for r in db.execute('SELECT data FROM orders ORDER BY rowid'))
                if waiting(o, me)] if me['online'] else []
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
    db.execute('INSERT INTO reports(data) VALUES(?)', (json.dumps(dict(
        order=oid, by=part, about=who, rider=order.get('rider', ''), shop=order['shop'], text=text, at=int(time.time()))),))
    return {}


def handle(db, route, key, body):
    if route == 'GET /menu':
        seen = digest(key)
        return [shown(json.loads(data), seen in (seller, digest(ADMIN)))
                for data, seller in db.execute('SELECT data,seller FROM shops ORDER BY rowid')]
    require(re.fullmatch('[a-zA-Z0-9_-]{32,128}', key), 'Access denied')
    owner = digest(key)
    admin = secrets.compare_digest(key, ADMIN)
    way = None
    # Looked up before the database is locked.
    if route == 'POST /orders' and body.get('to') and not body['pickup']:
        home = SHOPS[body['shop']]
        way = path_to([home['lat'], home['lng']], spot(body['to']))
    if route.startswith('POST '):
        db.execute('BEGIN IMMEDIATE')
    seller = db.execute('SELECT id FROM shops WHERE seller=?', (owner,)).fetchone()
    staff = admin or seller
    found = db.execute('SELECT id FROM riders WHERE key=?', (owner,)).fetchone()
    rider = found[0] if found else ''
    role = 'staff' if staff else 'rider' if rider else 'buyer'
    if route.startswith('GET /chat/') or route in ('POST /chat', 'POST /rate', 'POST /report'):
        oid = route[10:] if route.startswith('GET ') else body['id']
        row = db.execute('SELECT owner,shop,data FROM orders WHERE id=?', (oid,)).fetchone()
        require(row, 'Access denied')
        order = json.loads(row[2])
        part = 'admin' if admin else 'staff' if seller == (row[1],) else 'rider' if rider and order.get('rider') == rider \
            else 'buyer' if row[0] == owner else ''
        require(part, 'Access denied')
        return together(db, route, part, order, body)
    if rider and route != 'POST /update' and route != 'POST /release':
        return ride(db, route, rider, body)
    if route == 'GET /staff':
        require(staff, 'Invalid staff key')
        return dict(admin=admin, shop='' if admin else seller[0])
    if route == 'GET /sales':
        require(seller, 'Access denied')
        return tally(db, 'shop', seller[0], 'total', 'food', 'commission')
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
            require(type(body['ok']) is bool, 'Choose approve or refuse')
            paper['state'] = 'ok' if body['ok'] else 'refused'
            db.execute('UPDATE riders SET data=? WHERE id=?', (json.dumps(me), me['id']))
            return person(me)
        row = db.execute('SELECT data FROM papers WHERE rider=? AND doc=?', tuple(route[11:].split('/', 1))).fetchone()
        require(row, 'No document')
        return dict(photo=base64.b64encode(row[0]).decode())
    if page := re.fullmatch(r'GET /orders(?:/(\d{1,4}))?', route):
        # An admin gets as many from each shop.
        return [view(db, o, role) for who in (SHOPS if admin else seller or (owner,))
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
                require(body.keys() & {'price', 'sold', 'sizes', 'veg', 'name'}, 'Nothing to change')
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
            require(old[0] == owner and old[2] == req, 'Order changed. Check order history.')
            return view(db, json.loads(old[1]), role)
        order = checkout(body, shop, way)
        db.execute('INSERT INTO orders VALUES(?,?,?,?,?)', (oid, owner, sid, json.dumps(order), req))
        return view(db, order, role)
    require(route in ('POST /update', 'POST /release'), 'Unknown route')
    row = db.execute('SELECT owner,shop,data FROM orders WHERE id=?', (body['id'],)).fetchone()
    require(row, 'Access denied')
    order = json.loads(row[2])
    carrier = order.get('rider', '')
    mine = bool(rider) and carrier == rider
    require(row[0] == owner or admin or seller == (row[1],) or mine, 'Access denied')
    stage = order['status']
    if route == 'POST /release':
        # Riders can hand a trip back before pickup. After that only an admin can.
        require(carrier and stage != 'Completed' and (admin or mine and stage != 'On the way'), 'Access denied')
        for k in ('rider', 'code', 'pay'):
            order.pop(k, None)
        if admin:
            order.get('tries', {}).pop(carrier, None)
    elif 'rating' in body:
        require(owner == row[0] and stage == 'Completed' and type(body['rating']) is int
                and 1 <= body['rating'] <= 5, 'Rating unavailable')
        order['rating'] = body['rating']
    elif body['status'] == 'Cancelled' and stage == 'Received':
        order['status'] = 'Cancelled'
        if staff and 'reason' in body:
            require(isinstance(body['reason'], str) and 1 <= len(body['reason'].strip()) <= 120, 'Choose a reason')
            order['reason'] = body['reason'].strip()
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
        order['status'] = body['status']
    db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), body["id"]))
    return view(db, order, role)


def answer(route, key, body, seen):
    """Run a request. A GET whose answer the caller has already seen waits for a different one."""
    # shortcut: each waiting app holds a thread and rechecks on every change, use an async server when hosted
    global changes
    end = time.monotonic() + HOLD
    while True:
        start = changes
        with closing(sqlite3.connect(DB)) as db, db:
            data = json.dumps(handle(db, route, key, body)).encode()
        if route.startswith('POST '):
            with changed:
                changes += 1
                changed.notify_all()
            return data, ''
        tag = '"' + hashlib.sha256(data).hexdigest() + '"'
        left = end - time.monotonic()
        if tag != seen or left <= 0:
            return data, tag
        with changed:
            changed.wait_for(lambda: changes != start, left)


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        try:
            if self.path == '/' and self.command == 'GET':
                return self.reply(200, (ROOT / 'desk.html').read_bytes(), 'text/html')
            if self.path.startswith('/photo/') and self.command == 'GET':
                with closing(sqlite3.connect(DB)) as db:
                    row = db.execute('SELECT data FROM photos WHERE id=?', (self.path[7:],)).fetchone()
                # A photo never changes under its id, so apps can keep it.
                return self.reply(200, row[0], 'image/jpeg', cache='public, max-age=31536000, immutable') if row \
                    else self.reply(404, b'{"error":"No photo"}')
            size = int(self.headers.get('Content-Length', 0))
            require(0 <= size <= (700000 if self.path in ('/menu', '/papers') else 16384), 'Invalid request size')
            body = json.loads(self.rfile.read(size)) if size else {}
            require(isinstance(body, dict), 'Expected object')
            key = self.headers.get('Authorization', '').removeprefix('Bearer ')
            data, tag = answer(self.command + ' ' + self.path, key, body, self.headers.get('If-None-Match'))
            self.reply(200, data, tag=tag)
        except ConnectionError:
            pass  # The app closed while it was waiting.
        except (KeyError, TypeError, StopIteration, sqlite3.InterfaceError, sqlite3.ProgrammingError):
            self.reply(400, b'{"error":"Invalid request"}')
        except ValueError as e:
            self.reply(400, json.dumps(dict(error=str(e))).encode())

    do_POST = do_GET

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


def tidy():
    while True:
        try:
            forget()
        except sqlite3.Error as e:
            print('Old contact details were not cleared, trying again in an hour:', e, flush=True)
        time.sleep(3600)


if __name__ == '__main__':
    initialize()
    threading.Thread(target=tidy, daemon=True).start()
    server = ThreadingHTTPServer(('127.0.0.1', 8787), Handler)
    print('Staff desk http://127.0.0.1:8787/   Admin key:', ADMIN, flush=True)
    server.serve_forever()
