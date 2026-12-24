"""Foodify development service. Bind to loopback only."""
import hashlib
import json
import os
import re
import secrets
import sqlite3
from contextlib import closing
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

ROOT = Path(__file__).resolve().parent
MENU = ROOT.parent / 'android/app/src/main/assets/menu.json'
DB = os.getenv('FOODIFY_DB', str(ROOT / 'foodify.sqlite'))
ADMIN = os.getenv('FOODIFY_ADMIN') or secrets.token_urlsafe(32)
SHOPS = {s['id']: s for s in json.loads(MENU.read_text())}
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
        """)
        for sid, shop in SHOPS.items():
            db.execute('INSERT OR IGNORE INTO shops VALUES(?,?,?)',
                       (sid, json.dumps(shop), None))


def checkout(body, shop):
    qty = body['qty']
    require(isinstance(qty, dict) and qty and all(
        type(n) is int and 1 <= n <= 20 for n in qty.values()), 'Check quantities')
    lines = [i for i in shop['items'] if i['id'] in qty and not i.get('sold')]
    require(not shop.get('closed') and len(lines) == len(qty), 'Menu changed. Refresh your bag.')
    subtotal = sum(qty[i['id']] * i['price'] for i in lines)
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
                summary=', '.join(f"{qty[i['id']]} × {i['name']}" for i in lines),
                created=datetime.now(timezone.utc).isoformat(timespec='seconds'))


def handle(db, route, key, body):
    if route == 'GET /menu':
        return [json.loads(r[0]) for r in db.execute('SELECT data FROM shops ORDER BY rowid')]
    require(re.fullmatch('[a-zA-Z0-9_-]{32,128}', key), 'Access denied')
    owner = digest(key)
    admin = secrets.compare_digest(key, ADMIN)
    if route.startswith('POST '):
        db.execute('BEGIN IMMEDIATE')
    seller = db.execute('SELECT id FROM shops WHERE seller=?', (owner,)).fetchone()
    staff = admin or seller
    if route == 'GET /staff':
        require(staff, 'Invalid staff key')
        return dict(admin=admin, shop='' if admin else seller[0])
    if route == 'GET /orders':
        clause, args = ('', ()) if admin else (
            (' WHERE shop=?', seller) if seller else (' WHERE owner=?', (owner,)))
        return [json.loads(r[0]) for r in db.execute(
            'SELECT data FROM orders' + clause + ' ORDER BY rowid DESC', args)]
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
            if 'item' in body:
                item = next(i for i in shop['items'] if i['id'] == body['item'])
                require(type(body['price']) is int and 0 < body['price'] <= 100000, 'Invalid price')
                item.update(price=body['price'], sold=bool(body['sold']))
            else:
                shop['closed'] = bool(body['closed'])
            db.execute('UPDATE shops SET data=? WHERE id=?', (json.dumps(shop), sid))
            return shop
        oid = body['id']
        require(not staff and re.fullmatch('[a-fA-F0-9-]{36}', oid), 'Invalid buyer or ID')
        req = digest(json.dumps(body, sort_keys=True))
        old = db.execute('SELECT owner,data,request FROM orders WHERE id=?', (oid,)).fetchone()
        if old:
            require(old[0] == owner and old[2] == req, 'Order changed. Check order history.')
            return json.loads(old[1])
        order = checkout(body, shop)
        db.execute('INSERT INTO orders VALUES(?,?,?,?,?)', (oid, owner, sid, json.dumps(order), req))
        return order
    require(route == 'POST /update', 'Unknown route')
    row = db.execute('SELECT owner,shop,data FROM orders WHERE id=?', (body['id'],)).fetchone()
    require(row and (row[0] == owner or admin or seller == (row[1],)), 'Access denied')
    order = json.loads(row[2])
    stage = order['status']
    if 'rating' in body:
        require(owner == row[0] and stage == 'Completed' and type(body['rating']) is int
                and 1 <= body['rating'] <= 5, 'Rating unavailable')
        order['rating'] = body['rating']
    elif body['status'] == 'Cancelled' and stage == 'Received':
        order['status'] = 'Cancelled'
    else:
        steps = [s for s in STEPS if not order['pickup'] or s != 'On the way']
        require(staff and stage in steps[:-1] and body['status'] == steps[steps.index(stage)+1],
                'Status changed. Refresh orders.')
        order['status'] = body['status']
    db.execute('UPDATE orders SET data=? WHERE id=?', (json.dumps(order), body["id"]))
    return order


class Handler(BaseHTTPRequestHandler):
    def do_GET(self):
        try:
            if self.path == '/' and self.command == 'GET':
                return self.reply(200, (ROOT / 'desk.html').read_bytes(), 'text/html')
            size = int(self.headers.get('Content-Length', 0))
            require(0 <= size <= 16384, 'Invalid request size')
            body = json.loads(self.rfile.read(size)) if size else {}
            require(isinstance(body, dict), 'Expected object')
            key = self.headers.get('Authorization', '').removeprefix('Bearer ')
            with closing(sqlite3.connect(DB)) as db, db:
                result = handle(db, self.command + ' ' + self.path, key, body)
            self.reply(200, json.dumps(result).encode())
        except (KeyError, TypeError, StopIteration, sqlite3.InterfaceError, sqlite3.ProgrammingError):
            self.reply(400, b'{"error":"Invalid request"}')
        except ValueError as e:
            self.reply(400, json.dumps(dict(error=str(e))).encode())

    do_POST = do_GET

    def reply(self, code, data, mime='application/json'):
        self.send_response(code)
        self.send_header('Content-Type', mime + '; charset=utf-8')
        self.send_header('Cache-Control', 'no-store')
        self.send_header('X-Frame-Options', 'DENY')
        self.send_header('Content-Length', str(len(data)))
        self.end_headers()
        self.wfile.write(data)


if __name__ == '__main__':
    initialize()
    server = ThreadingHTTPServer(('127.0.0.1', 8787), Handler)
    print('Staff desk http://127.0.0.1:8787/   Admin key:', ADMIN, flush=True)
    server.serve_forever()
