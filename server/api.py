"""Foodify development service. Bind to loopback only."""
import base64
import hashlib
import json
import os
import re
import secrets
import sqlite3
import threading
import time
from contextlib import closing
from datetime import date, datetime, timedelta, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MENU = ROOT.parent / 'android/core/src/main/assets/menu.json'
DB = os.getenv('FOODIFY_DB', str(ROOT / 'foodify.sqlite'))
ADMIN = os.getenv('FOODIFY_ADMIN') or secrets.token_urlsafe(32)
SHOPS = {s['id']: s for s in json.loads(MENU.read_text())}
HOLD = 25
TRIES = 5
changed = threading.Condition()
changes = 0
STEPS = ['Received', 'Preparing', 'Ready', 'On the way', 'Completed']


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
        CREATE TABLE IF NOT EXISTS shops
        (id TEXT PRIMARY KEY, data TEXT, seller TEXT);
        CREATE TABLE IF NOT EXISTS riders
        (id TEXT PRIMARY KEY, data TEXT, key TEXT UNIQUE);
        CREATE TABLE IF NOT EXISTS photos
        (id TEXT PRIMARY KEY, data BLOB);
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
    seen = dict(shop)
    if shut(shop):
        seen['shut'] = shut(shop)
    if staff:
        return seen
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


def checkout(body, shop):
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
    fee = 0 if body['pickup'] else shop['fee']
    require(body['promo'] == '' or (body['promo'] == 'FEAST5' and subtotal >= 2500),
            'FEAST5 requires RM 25 in food')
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
    return dict(fields, id=body['id'], shop=shop['id'], qty=qty, pickup=body['pickup'],
                promo=body['promo'], total=total, status='Received', rating=0,
                picks=picks, lines=list(lines),
                summary=', '.join(f"{l['qty']} × {l['name']}" + (f" ({', '.join(l['chosen'])})" if l['chosen'] else '')
                                  for l in lines),
                created=datetime.now(timezone.utc).isoformat(timespec='seconds'))


def sales(db, sid):
    """Completed orders for each day of this week, from Monday to today. An order counts on the Malaysian day it was placed."""
    monday = now().replace(hour=0, minute=0, second=0, microsecond=0) - timedelta(days=now().weekday())
    days = [dict(orders=0, total=0) for _ in range(now().weekday() + 1)]
    for row in db.execute("SELECT data FROM orders WHERE shop=? AND json_extract(data,'$.status')='Completed'"
                          " AND json_extract(data,'$.created')>=?",
                          (sid, monday.astimezone(timezone.utc).isoformat(timespec='seconds'))):
        order = json.loads(row[0])
        day = days[min((datetime.fromisoformat(order['created']) - monday).days, len(days) - 1)]
        day['orders'] += 1
        day['total'] += order['total']
    return days


def view(db, order, role):
    """The parts of an order this role may see."""
    seen = dict(order)
    seen.pop('tries', None)
    if role != 'staff':
        # The shop shows the code; the rider types it in to prove they are at the counter.
        seen.pop('code', None)
    if role == 'rider':
        seen['photo'] = front(db, order['shop'])
        # Notes are for the kitchen.
        seen.pop('lines', None)
        seen.pop('picks', None)
    if role == 'rider' and order['status'] == 'Completed':
        for k in ('name', 'phone', 'address', 'note'):
            seen.pop(k)
    if role != 'rider' and order.get('rider'):
        rider = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (order['rider'],)).fetchone()[0])
        seen['riderName'] = rider['name']
        if order['status'] == 'On the way' and 'lat' in rider:
            seen.update(lat=rider['lat'], lng=rider['lng'])
    return seen


def trips(db, rider):
    return [json.loads(r[0]) for r in db.execute(
        "SELECT data FROM orders WHERE json_extract(data,'$.rider')=? ORDER BY rowid DESC", (rider,))]


def active(db, rider):
    return any(o['status'] != 'Completed' for o in trips(db, rider))


def ride(db, route, rider, body):
    """Routes for a signed-in rider."""
    me = json.loads(db.execute('SELECT data FROM riders WHERE id=?', (rider,)).fetchone()[0])
    if route == 'GET /shift':
        return me
    if route == 'GET /orders':
        return [view(db, o, 'rider') for o in trips(db, rider)]
    if route == 'POST /shift':
        # Without online this is only a new position. One that arrives late cannot put the rider back online.
        online = body['online'] if 'online' in body else me['online']
        require(type(online) is bool, 'Choose online or offline')
        require(online or 'online' not in body or not active(db, rider), 'Finish your delivery before going offline')
        me = dict(id=rider, name=me['name'], online=online)
        if online and 'lat' in body:
            place = body['lat'], body['lng']
            require(all(type(n) in (int, float) for n in place)
                    and abs(place[0]) <= 90 and abs(place[1]) <= 180, 'Invalid location')
            me.update(lat=place[0], lng=place[1])
        db.execute('UPDATE riders SET data=? WHERE id=?', (json.dumps(me), rider))
        return me
    if route == 'GET /offers':
        # No customer details until the rider accepts.
        return [dict({k: o[k] for k in ('id', 'shop', 'status', 'summary', 'created')}, photo=front(db, o['shop']))
                for o in (json.loads(r[0]) for r in db.execute('SELECT data FROM orders ORDER BY rowid'))
                if waiting(o, rider)] if me['online'] else []
    require(route == 'POST /accept', 'Access denied')
    row = db.execute('SELECT data FROM orders WHERE id=?', (body['id'],)).fetchone()
    require(row, 'This delivery is no longer available')
    order = json.loads(row[0])
    if order.get('rider') != rider:
        require(me['online'], 'Go online first')
        require(waiting(order, rider), 'This delivery is no longer available')
        require(not active(db, rider), 'Finish your current delivery first')
        order.update(rider=rider, code=f'{secrets.randbelow(10000):04}')
        db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), order['id']))
    return view(db, order, 'rider')


def waiting(order, rider):
    return (not order['pickup'] and not order.get('rider') and order['status'] in ('Preparing', 'Ready')
            and order.get('tries', {}).get(rider, 0) < TRIES)


def handle(db, route, key, body):
    if route == 'GET /menu':
        seen = digest(key)
        return [shown(json.loads(data), seen in (seller, digest(ADMIN)))
                for data, seller in db.execute('SELECT data,seller FROM shops ORDER BY rowid')]
    require(re.fullmatch('[a-zA-Z0-9_-]{32,128}', key), 'Access denied')
    owner = digest(key)
    admin = secrets.compare_digest(key, ADMIN)
    if route.startswith('POST '):
        db.execute('BEGIN IMMEDIATE')
    seller = db.execute('SELECT id FROM shops WHERE seller=?', (owner,)).fetchone()
    staff = admin or seller
    found = db.execute('SELECT id FROM riders WHERE key=?', (owner,)).fetchone()
    rider = found[0] if found else ''
    role = 'staff' if staff else 'rider' if rider else 'buyer'
    if rider and route != 'POST /update' and route != 'POST /release':
        return ride(db, route, rider, body)
    if route == 'GET /staff':
        require(staff, 'Invalid staff key')
        return dict(admin=admin, shop='' if admin else seller[0])
    if route == 'GET /sales':
        require(seller, 'Access denied')
        return sales(db, seller[0])
    if route == 'GET /orders':
        clause, args = ('', ()) if admin else (
            (' WHERE shop=?', seller) if seller else (' WHERE owner=?', (owner,)))
        return [view(db, json.loads(r[0]), role) for r in db.execute(
            'SELECT data FROM orders' + clause + ' ORDER BY rowid DESC', args)]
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
        me = dict(id=rid, name=body['name'].strip(), online=False)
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
        order = checkout(body, shop)
        db.execute('INSERT INTO orders VALUES(?,?,?,?,?)', (oid, owner, sid, json.dumps(order), req))
        return order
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
        del order['rider'], order['code']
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
            require(0 <= size <= (700000 if self.path == '/menu' else 16384), 'Invalid request size')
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


if __name__ == '__main__':
    initialize()
    server = ThreadingHTTPServer(('127.0.0.1', 8787), Handler)
    print('Staff desk http://127.0.0.1:8787/   Admin key:', ADMIN, flush=True)
    server.serve_forever()
