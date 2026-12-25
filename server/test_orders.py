import base64
import api
import io
import tempfile
import time
import unittest
import uuid
import json
import sqlite3
from contextlib import closing
from datetime import datetime, timedelta, timezone
from unittest.mock import patch
from concurrent.futures import ThreadPoolExecutor


# The start of a JPEG of 16 by 16 pixels.
JPEG = b'\xff\xd8\xff\xc0\x00\x11\x08\x00\x10\x00\x10'


class Orders(unittest.TestCase):
    jpeg = base64.b64encode(JPEG + bytes(50)).decode()

    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        api.DB = temp.name + '/test.sqlite'
        api.initialize()
        self.user = str(uuid.uuid4())
        self.other = str(uuid.uuid4())
        self.order = dict(id=str(uuid.uuid4()), shop='burger', qty=dict(burger=2, fries=2),
                          name='Test', phone='0123456789', address='Unit 7, KLCC', note='',
                          pickup=False, total=4880, promo='FEAST5', to=[3.158, 101.712])
        self.seller = self.call('assign', dict(shop='burger'), api.ADMIN)['token']

    def call(self, path, data=None, user=None):
        route = ('GET /' if data is None else 'POST /') + path
        with closing(sqlite3.connect(api.DB)) as db, db:
            return api.handle(db, route, user or self.user, data or {})

    def test_past_pages(self):
        def place(status, user=None, days=0):
            oid = str(uuid.uuid4())
            self.call('orders', dict(self.order, id=oid, note='Gate 12'), user)
            when = (datetime.now(timezone.utc) - timedelta(days=days)).isoformat(timespec='seconds')
            with closing(sqlite3.connect(api.DB)) as db, db:
                db.execute("UPDATE orders SET data=json_set(data,'$.status',?,'$.created',?) WHERE id=?", (status, when, oid))
            return oid
        live = place('Ready')
        past = [place(('Completed', 'Cancelled')[n % 2]) for n in range(api.PAGE + 5)][::-1]
        place('Completed', self.other)
        ids = lambda path, user=None: [o['id'] for o in self.call(path, user=user)]
        # An order still going is never pushed out by newer ones that ended.
        self.assertEqual(ids('orders'), past[:api.PAGE] + [live])
        self.assertEqual(ids(f'orders/{api.PAGE * 2}'), past + [live])
        self.assertEqual(ids('orders/3', self.seller)[1:], past[:2] + [live])
        self.assertEqual(ids('orders/3', api.ADMIN), ids('orders/3', self.seller))
        for path in ('orders/', 'orders/-1', 'orders/x', 'orders/99999'):
            with self.assertRaises(ValueError):
                self.call(path)

    def test_old_details_cleared(self):
        def place(status, days):
            oid = str(uuid.uuid4())
            self.call('orders', dict(self.order, id=oid, name='Aina', note='Gate 12'))
            self.call('chat', dict(id=oid, text='Call 0123', message=str(uuid.uuid4())))
            when = (datetime.now(timezone.utc) - timedelta(days=days)).isoformat(timespec='seconds')
            with closing(sqlite3.connect(api.DB)) as db, db:
                db.execute("UPDATE orders SET data=json_set(data,'$.status',?,'$.created',?) WHERE id=?", (status, when, oid))
            return oid
        def read():
            with closing(sqlite3.connect(api.DB)) as db:
                return ({i: json.loads(d) for i, d in db.execute('SELECT id,data FROM orders')},
                        [r[0] for r in db.execute('SELECT oid FROM chat')])
        old = [place(s, api.KEEP + 1) for s in ('Completed', 'Cancelled')]
        kept = [place('Completed', api.KEEP - 1), place('Ready', api.KEEP + 1)]
        before, _ = read()
        api.forget()
        api.forget()
        after, chat = read()
        for oid in old:
            gone = {k: v for k, v in before[oid].items() if k not in ('phone', 'address', 'to', 'path')}
            self.assertEqual(after[oid], dict(gone, name='Customer', note=''))
        for oid in kept:
            self.assertEqual(after[oid], before[oid])
        self.assertCountEqual(chat, kept)
        # Everyone can still open it, and the customer can still rate it.
        self.call('rate', dict(id=old[0], who='staff', stars=4))
        for user in (self.user, self.seller, api.ADMIN):
            self.assertEqual(len(self.call('orders', user=user)), 4)

    def test_parallel_retry(self):
        with ThreadPoolExecutor(4) as pool:
            orders = list(pool.map(lambda _: self.call('orders', self.order), range(6)))
        self.assertEqual(len(self.call('orders')), 1)
        self.assertTrue(all(o == orders[0] for o in orders))
        with self.assertRaises(ValueError):
            self.call('orders', dict(self.order, note='change'))

    def test_delivery(self):
        order = self.call('orders', self.order)
        self.assertEqual(order['total'], 4880)
        self.assertEqual(self.call('orders', user=self.other), [])
        self.assertEqual(self.call('orders', user=self.seller), [dict(order, commission=762)])
        change = dict(id=order['id'], status='Preparing')
        with self.assertRaises(ValueError):
            self.call('update', change)
        with self.assertRaises(ValueError):
            self.call('update', dict(change, status='Cancelled'), self.other)
        for stage in api.STEPS[1:]:
            self.call('update', dict(change, status=stage), self.seller)
        self.assertEqual(self.call('update', dict(id=order['id'], rating=5))['rating'], 5)
        with self.assertRaises(ValueError):
            self.call('update', dict(change, status='Cancelled'))

    def test_pickup(self):
        o = self.call('orders', dict(self.order, pickup=True, total=4580, address=''))
        for stage in ['Preparing','Ready','Completed']:
            self.call('update', dict(id=o['id'], status=stage), self.seller)
        self.assertEqual(self.call('orders')[0]['status'], 'Completed')

    def test_cancel(self):
        o = self.call('orders', self.order)
        self.call('update', dict(id=o['id'], status='Cancelled'))
        self.assertEqual(self.call('orders')[0]['status'], 'Cancelled')

    def test_rejections(self):
        for change in [dict(total=1), dict(qty=dict(burger=-1)), dict(qty=dict(pizza=1)),
                       dict(address=''), dict(to=None), dict(to=[91, 0]), dict(phone='bad'), dict(promo='bogus'),
                       dict(qty=dict(burger=1), total=1690)]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                self.call('orders', dict(self.order, **change))
        self.assertEqual(self.call('orders'), [])

    def test_promo(self):
        def order(price, total, promo='FEAST5'):
            self.call('menu', dict(shop='burger', item='burger', price=price), self.seller)
            return self.call('orders', dict(self.order, id=str(uuid.uuid4()), qty=dict(burger=1), promo=promo, pickup=True, total=total))
        with self.assertRaisesRegex(ValueError, 'RM 50'):
            order(4999, 4499)
        price = lambda o: [o[k] for k in ('food', 'fee', 'discount', 'total')]
        self.assertEqual([price(order(4999, 4999, '')), price(order(5000, 4500))], [[4999, 0, 0, 4999], [5000, 0, 500, 4500]])
        self.assertEqual(price(self.call('orders', dict(self.order, qty=dict(burger=1), total=4800))), [5000, 300, 500, 4800])
        # The smallest order with the code still covers the rider or walker, however far it is.
        for kind, far in (('rider', 121), ('walker', 16)):
            for km in (n / 10 for n in range(far)):
                self.assertGreaterEqual(api.delivery(dict(fee=0), km) + 5000 * api.COMMISSION // 100 - 500, api.pay(kind, km))

    def test_seller_and_availability(self):
        with self.assertRaises(ValueError):
            self.call('menu', dict(shop='pizza', closed=True), self.seller)
        with self.assertRaises(ValueError):
            self.call('assign', dict(shop='pizza'), self.seller)
        item = dict(shop='burger', item='burger', price=2000, sold=False)
        self.call('menu', item, self.seller)
        with self.assertRaisesRegex(ValueError, 'Price changed'):
            self.call('orders', self.order)
        self.call('menu', dict(item, sold=True), self.seller)
        with self.assertRaisesRegex(ValueError, 'Menu changed'):
            self.call('orders', self.order)
        self.call('assign', dict(shop='burger'), api.ADMIN)
        with self.assertRaises(ValueError):
            self.call('menu', item, self.seller)

    def test_menu_parts(self):
        def burger():
            return next(i for s in self.call('menu') if s['id'] == 'burger' for i in s['items'] if i['id'] == 'burger')
        self.call('menu', dict(shop='burger', item='burger', price=2150), self.seller)
        self.assertEqual((burger()['price'], burger().get('sold', False)), (2150, False))
        self.call('menu', dict(shop='burger', item='burger', sold=True), self.seller)
        self.assertEqual((burger()['price'], burger()['sold']), (2150, True))
        for bad in ({}, dict(price=0), dict(price=100001), dict(price=True), dict(price='5'), dict(sold='no')):
            with self.assertRaises(ValueError):
                self.call('menu', dict(bad, shop='burger', item='burger'), self.seller)
        self.assertEqual((burger()['price'], burger()['sold']), (2150, True))

    def test_dishes(self):
        def items(shop='burger'):
            return next(s for s in self.call('menu') if s['id'] == shop)['items']
        def photos():
            with closing(sqlite3.connect(api.DB)) as db:
                return [r[0] for r in db.execute('SELECT id FROM photos')]
        jpeg = base64.b64encode(JPEG + bytes(50)).decode()
        dish = dict(id=str(uuid.uuid4()), name=' Nasi  lemak, large ', detail='', price=1250, photo=jpeg)
        for user in (self.user, self.other):
            with self.assertRaises(ValueError):
                self.call('menu', dict(shop='burger', add=dish), user)
        with self.assertRaises(ValueError):
            self.call('menu', dict(shop='pizza', add=dish), self.seller)
        for bad in (dict(name=' '), dict(name='x' * 61), dict(name='sea salt FRIES'), dict(price=0), dict(id='../desk'),
                    dict(photo=''), dict(photo=base64.b64encode(b'<script>').decode()),
                    dict(photo=base64.b64encode(JPEG + bytes(500000)).decode())):
            with self.assertRaises(ValueError):
                self.call('menu', dict(shop='burger', add=dict(dish, **bad)), self.seller)
        self.assertEqual((len(items()), photos()), (2, []))
        for _ in range(2):  # The second is a retry.
            self.call('menu', dict(shop='burger', add=dish), self.seller)
        self.assertEqual([i['name'] for i in items()][2:], ['Nasi lemak, large'])
        order = dict(self.order, qty={dish['id']: 2}, pickup=True, promo='', total=2500)
        self.assertEqual(self.call('orders', order)['summary'], '2 × Nasi lemak, large')

        self.call('menu', dict(shop='pizza', remove=dish['id']), api.ADMIN)
        self.assertEqual(photos(), [dish['id']])
        for _ in range(2):
            self.call('menu', dict(shop='burger', remove=dish['id']), self.seller)
        self.assertEqual((len(items()), photos()), (2, []))
        self.assertEqual(self.call('orders')[0]['summary'], '2 × Nasi lemak, large')
        with self.assertRaises(ValueError):
            self.call('orders', dict(order, id=str(uuid.uuid4())))
        with self.assertRaises(ValueError):
            self.call('menu', dict(shop='burger', item=dish['id'], sold=True), self.seller)

    def test_edit_dish(self):
        def fries():
            return self.call('menu')[0]['items'][1]

        def edit(user=self.seller, **data):
            return self.call('menu', dict(dict(shop='burger', item='fries', name='Fries', detail=''), **data), user)

        def photos():
            with closing(sqlite3.connect(api.DB)) as db:
                return db.execute('SELECT id,data FROM photos').fetchall()
        one, two = (JPEG + bytes(n) for n in (5, 6))
        before = fries()
        for bad in (dict(user=self.user), dict(name=' '), dict(name='double CHEDDAR stack'), dict(detail='x' * 201),
                    dict(detail=None), dict(photo=''), dict(photo=base64.b64encode(b'<svg>').decode())):
            with self.subTest(bad=bad), self.assertRaises((ValueError, TypeError)):
                edit(**bad)
        self.assertEqual((fries(), photos()), (before, []))
        edit(name=' Crinkle  fries ', detail=' Hot ')
        self.assertEqual(fries(), dict(before, name='Crinkle fries', detail='Hot'))
        edit(photo=base64.b64encode(one).decode())  # The dish's own name is not a clash.
        first = fries()['photo']
        edit(photo=base64.b64encode(two).decode())
        self.assertNotEqual(fries()['photo'], first)
        self.assertEqual(photos(), [(fries()['photo'], two)])
        edit(name='Chips')
        self.assertEqual(photos(), [(fries()['photo'], two)])
        self.call('menu', dict(shop='burger', remove='fries'), self.seller)
        self.assertEqual(photos(), [])

    def test_sales(self):
        def add(created, total=1000, status='Completed', shop='burger'):
            oid = str(uuid.uuid4())
            order = dict(id=oid, shop=shop, status=status, total=total, created=created + '+00:00')
            with closing(sqlite3.connect(api.DB)) as db, db:
                db.execute('INSERT INTO orders VALUES(?,?,?,?,?)', (oid, 'x', shop, json.dumps(order), 'x'))

        def at(text):
            with patch.object(api, 'now', lambda: datetime.fromisoformat(text + '+08:00')):
                return [(d['orders'], d['total']) for d in self.call('sales', user=self.seller)]
        # 21 December 2026 is a Monday. Midnight in Malaysia is 16:00 the day before in UTC.
        add('2026-12-20T15:59:59')  # Sunday, last week.
        add('2026-12-20T16:00:00', 100)
        add('2026-12-21T15:59:59', 20)
        add('2026-12-21T16:00:00', 3000)
        add('2026-12-23T04:00:00', 500)
        for status in ('Received', 'Preparing', 'Ready', 'On the way', 'Cancelled'):
            add('2026-12-23T04:00:00', status=status)
        add('2026-12-23T04:00:00', shop='pizza')
        self.assertEqual(at('2026-12-23T18:00'), [(2, 120), (1, 3000), (1, 500)])
        self.assertEqual(at('2026-12-27T23:59'), [(2, 120), (1, 3000), (1, 500)] + [(0, 0)] * 4)
        self.assertEqual(at('2026-12-28T00:00'), [(0, 0)])
        for user in (self.user, api.ADMIN, self.rider()):
            with self.subTest(user=user[:4]), self.assertRaises(ValueError):
                self.call('sales', user=user)

    def test_trips(self):
        mine, other = self.rider(), self.rider()

        def carry(rider, *steps):
            oid = self.cooking()
            self.call('accept', dict(id=oid), rider)
            if steps:
                self.call('update', dict(id=oid, status='Ready'), self.seller)
                code = next(o['code'] for o in self.call('orders', user=self.seller) if o['id'] == oid)
                self.call('update', dict(id=oid, status='On the way', code=code), rider)
                self.call('update', dict(id=oid, status='Completed'), rider)
            return oid
        carry(other, 'all')
        self.assertEqual(self.call('trips', user=mine)[-1], dict(orders=0, total=0, pay=0))
        carry(mine, 'all')
        carry(mine, 'all')
        self.call('release', dict(id=carry(mine)), mine)
        carry(mine)  # Accepted, and still in hand.
        self.assertEqual(self.call('trips', user=mine)[-1], dict(orders=2, total=9760, pay=1000))
        self.assertEqual(self.call('trips', user=other)[-1], dict(orders=1, total=4880, pay=500))
        for user in (self.user, self.seller, api.ADMIN):
            with self.subTest(user=user[:4]), self.assertRaises((ValueError, KeyError)):
                self.call('trips', user=user)

    def test_pay(self):
        rider = [(0, 500), (2, 500), (2.1, 508), (3, 580), (5, 740), (12, 1300)]
        walker = [(0, 400), (.5, 400), (.8, 445), (1, 475), (1.5, 550)]
        for kind, table in (('rider', rider), ('walker', walker)):
            for km, sen in table:
                self.assertEqual(api.pay(kind, km), sen, (kind, km))
        # One hundredth of a degree north is 1.11 km, or 1.4 km by road.
        self.assertEqual(api.distance([3.14, 101.7], [3.15, 101.7]), 1.4)

    def test_fee(self):
        shop = next(s for s in self.call('menu') if s['id'] == 'burger')
        self.assertEqual((shop['fee'], shop['rate']), (300, dict(free=2, km=80, far=12)))
        for km, sen in ((0, 300), (2, 300), (2.1, 380), (3, 380), (3.1, 460), (12, 1100)):
            self.assertEqual(api.delivery(shop, km), sen, km)
        # However far it is, the extra covers what the rider earns for the extra distance.
        for tenths in range(121):
            km = tenths / 10
            self.assertGreaterEqual(api.delivery(shop, km) - shop['fee'], api.pay('rider', km) - api.pay('rider', 0))
        # A shop that charges less, or nothing, still costs RM 3.
        self.assertEqual([api.delivery(dict(shop, fee=fee), km) for fee in (0, 250, 450) for km in (0, 6)], [300, 620, 300, 620, 450, 770])
        self.assertEqual(api.shown(dict(shop, fee=0))['fee'], 300)
        far = dict(self.order, to=[shop['lat'] + .03, shop['lng']])  # 4.3 km, so three further km.
        with self.assertRaisesRegex(ValueError, 'Price changed'):
            self.call('orders', far)
        self.assertEqual(self.call('orders', dict(far, total=5120))['total'], 5120)
        self.call('orders', dict(far, id=str(uuid.uuid4()), pickup=True, total=4580))

    def test_commission(self):
        # Two at RM 18.90 and two at RM 6.50. The discount and the delivery fee don't change the commission, and part of a sen goes to the shop.
        mine = self.call('orders', self.order)
        self.assertNotIn('commission', mine)
        ticket = next(o for o in self.call('orders', user=self.seller) if o['id'] == mine['id'])
        self.assertEqual((ticket['food'], ticket['commission']), (5080, 762))
        self.assertEqual([next(s for s in self.call('menu', user=u) if s['id'] == 'burger').get('commission') for u in (self.user, self.seller)], [None, 15])
        rider, before = self.rider(), self.call('sales', user=self.seller)[-1]
        self.assertEqual((before['food'], before['commission']), (0, 0))
        self.call('update', dict(id=mine['id'], status='Cancelled'), self.seller)
        with patch.object(api, 'COMMISSION', 20):
            oid = self.cooking(pickup=True, total=4580)
        self.call('update', dict(id=oid, status='Ready'), self.seller)
        self.call('update', dict(id=oid, status='Completed'), self.seller)
        # Only what was handed over counts, at the percent it was ordered at.
        self.assertEqual(self.call('sales', user=self.seller)[-1], dict(orders=1, total=4580, food=5080, commission=1016))
        oid = self.cooking()
        self.call('accept', dict(id=oid), rider)
        self.assertNotIn('commission', next(o for o in self.call('orders', user=rider) if o['id'] == oid))

    def test_route(self):
        home = api.SHOPS['burger']
        a, b = [home['lat'], home['lng']], [home['lat'] + .02, home['lng'] + .01]
        rider, line = self.rider(), [a, [a[0] + .02, a[1]], b]

        def carried():
            oid = self.cooking(to=b, total=5040)
            self.call('accept', dict(id=oid), rider)
            self.call('update', dict(id=oid, status='Ready'), self.seller)
            code = next(o['code'] for o in self.call('orders', user=self.seller) if o['id'] == oid)
            self.call('update', dict(id=oid, status='On the way', code=code), rider)
            return oid

        def seen(user):
            return next(o for o in self.call('orders', user=user) if o['id'] == oid)
        oid = carried()  # Without a routing server the line is an arc, so nobody is placed on it.
        self.call('shift', dict(lat=a[0], lng=a[1]), rider)
        far = seen(self.user)
        self.assertEqual((far['path'][0], far['path'][-1], far['road'], 'step' in far), ([round(n, 5) for n in a], [round(n, 5) for n in b], False, False))
        self.call('shift', dict(lat=b[0], lng=b[1]), rider)
        near = seen(self.user)
        self.assertTrue(time.time() < near['arrive'] <= far['arrive'] and near['arrive'] % 300 == 0)
        self.call('update', dict(id=oid, status='Completed'), rider)
        self.assertIn('path', seen(self.user))
        for user in (rider, self.seller):  # The line ends at the customer's door.
            self.assertFalse({'to', 'path'} & set(seen(user)))

        reply = json.dumps(dict(routes=[dict(distance=4310, geometry=dict(coordinates=[[x, y] for y, x in line]))])).encode()
        with patch.object(api, 'ROUTES', 'http://roads'), patch('urllib.request.urlopen', return_value=io.BytesIO(reply)):
            oid = carried()
        self.assertEqual((seen(self.user)['km'], seen(self.user)['road']), (4.3, True))  # A longer road does not change the fee.
        for place, step in (([a[0] + .01, a[1] + .0002], .5), (b, 2), ([a[0] + .01, a[1] - .002], None)):
            self.call('shift', dict(lat=place[0], lng=place[1]), rider)
            self.assertEqual(seen(self.user)['step'], step)
        self.call('update', dict(id=oid, status='Completed'), rider)
        with patch.object(api, 'ROUTES', 'http://roads'), patch('urllib.request.urlopen', side_effect=OSError):
            oid = self.cooking(to=b, total=5040)
        self.assertFalse(seen(self.user)['road'])

    def test_walker_and_rider(self):
        home = api.SHOPS['burger']
        near, far = [home['lat'] + .005, home['lng']], [home['lat'] + .03, home['lng']]
        walker, rider = self.rider(kind='walker'), self.rider()
        close, away = self.cooking(to=near), self.cooking(to=far, total=5120)
        self.assertEqual([(o['id'], o['km'], o['pay']) for o in self.call('offers', user=walker)], [(close, .7, 430)])
        self.assertEqual([o['pay'] for o in self.call('offers', user=rider)], [500, 684])
        with self.assertRaisesRegex(ValueError, 'no longer available'):
            self.call('accept', dict(id=away), walker)
        self.assertEqual(self.call('accept', dict(id=close), walker)['pay'], 430)
        for user in (self.user, self.seller):
            self.assertNotIn('pay', next(o for o in self.call('orders', user=user) if o['id'] == close))
        self.call('release', dict(id=close), walker)
        self.assertEqual(self.call('accept', dict(id=close), rider)['pay'], 500)
        for place in ([home['lat'] + 1, home['lng']], [91, 0], ['3', '101'], [True, 1], 'x'):
            with self.subTest(place=place), self.assertRaises(ValueError):
                self.cooking(to=place)

    def test_papers(self):
        made = self.call('rider', dict(name='Aina'), api.ADMIN)
        key = made['token']
        with self.assertRaisesRegex(ValueError, 'phone'):
            self.call('shift', dict(online=True), key)
        self.call('papers', dict(phone='0112223333'), key)
        soon = (api.today() + timedelta(days=1)).isoformat()
        for doc in api.PAPERS['rider']:
            with self.assertRaisesRegex(ValueError, 'documents'):
                self.call('shift', dict(online=True), key)
            sent = self.call('papers', dict(doc=doc, photo=self.jpeg, until=soon), key)['papers'][doc]['sent']
            with self.assertRaises((ValueError, KeyError)):  # Nobody approves their own.
                self.call('papers', dict(rider=made['rider'], doc=doc, ok=True, sent=sent), key)
            self.call('papers', dict(rider=made['rider'], doc=doc, ok=True, sent=sent), api.ADMIN)
        self.assertTrue(self.call('shift', dict(online=True), key)['online'])
        path = f"paper/{made['rider']}/ic"
        self.assertEqual(self.call(path, user=api.ADMIN)['photo'], self.jpeg)
        for user in (self.user, self.seller, key):
            for route in (path, 'riders', 'reports'):
                with self.subTest(route=route), self.assertRaises(ValueError):
                    self.call(route, user=user)
        # A renewal, even a refused one, never cancels the approval before it.
        late = (api.today() + timedelta(days=9)).isoformat()
        sent = []
        for _ in range(2):
            me = self.call('papers', dict(doc='licence', photo=self.jpeg, until=late), key)
            self.assertEqual(me['missing'], [])
            sent.append(me['papers']['licence']['sent'])
        with self.assertRaisesRegex(ValueError, 'new photo'):  # The admin was looking at the one before.
            self.call('papers', dict(rider=made['rider'], doc='licence', ok=True, sent=sent[0]), api.ADMIN)
        self.assertEqual(self.call('papers', dict(rider=made['rider'], doc='licence', ok=False, sent=sent[1]), api.ADMIN)['missing'], [])
        oid = self.cooking()
        later = api.now() + timedelta(days=2)
        with patch.object(api, 'now', lambda: later):
            self.assertEqual(self.call('shift', user=key)['missing'], ['licence', 'roadtax', 'insurance'])
            with self.assertRaisesRegex(ValueError, 'expired'):
                self.call('accept', dict(id=oid), key)
            with self.assertRaisesRegex(ValueError, 'expired'):
                self.call('papers', dict(doc='licence', photo=self.jpeg, until=soon), key)

    def test_photo_size(self):
        sized = lambda tall, wide: b'\xff\xd8\xff\xe0\x00\x04ab\xff\xc2\x00\x11\x08' + tall.to_bytes(2, 'big') + wide.to_bytes(2, 'big') + bytes(9)
        self.assertTrue(api.picture(base64.b64encode(sized(2000, 750))))
        for bad in (sized(65500, 65500), sized(10, 2001), sized(0, 10), b'\xff\xd8\xff' + bytes(50), b'\xff\xd8' + b'\xff' * 50, JPEG[:9]):
            with self.assertRaisesRegex(ValueError, 'another photo'):
                api.picture(base64.b64encode(bad))

    def test_chat_rate_report(self):
        rider, stranger = self.rider(), self.rider()
        self.call('menu', dict(shop='burger', phone='0399998888'), self.seller)
        oid = self.cooking()
        chat, order = 'chat/' + oid, lambda user: next(o for o in self.call('orders', user=user) if o['id'] == oid)

        def say(user, text='Hi', message=None):
            return self.call('chat', dict(id=oid, text=text, message=message or str(uuid.uuid4())), user)
        with self.assertRaises(ValueError):
            say(rider)  # Not theirs until they accept.
        self.call('accept', dict(id=oid), rider)
        once = str(uuid.uuid4())
        for _ in range(2):
            say(self.user, 'Gate code 12', once)
        say(self.seller, 'Packing now')
        say(rider, 'On my way')
        for user in (self.user, self.seller, rider, api.ADMIN):
            self.assertEqual([m['who'] for m in self.call(chat, user=user)], ['buyer', 'staff', 'rider'])
        for user in (self.other, stranger):
            with self.assertRaises(ValueError):
                self.call(chat, user=user)
            with self.assertRaises(ValueError):
                say(user)
        for text in ('', '  ', 'x' * 501, 5):
            with self.assertRaises(ValueError):
                say(self.user, text)
        self.assertEqual((order(self.user)['riderPhone'], order(self.user)['shopPhone']), ('0112223333', '0399998888'))
        self.assertEqual((order(rider)['phone'], order(rider)['shopPhone']), ('0123456789', '0399998888'))
        with self.assertRaises(ValueError):
            self.call('rate', dict(id=oid, who='rider', stars=5))
        self.call('update', dict(id=oid, status='Ready'), self.seller)
        code = order(self.seller)['code']
        self.call('update', dict(id=oid, status='On the way', code=code), rider)
        self.call('update', dict(id=oid, status='Completed'), rider)
        # Finished: no more messages, and no phone numbers to call.
        for user in (self.user, self.seller, rider):
            self.assertEqual(self.call(chat, user=user), [])
            with self.assertRaisesRegex(ValueError, 'closed'):
                say(user)
            self.assertFalse(order(user).keys() & {'riderPhone', 'shopPhone'})
        self.assertNotIn('phone', order(self.seller))
        self.assertNotIn('phone', order(rider))
        self.assertEqual(len(self.call(chat, user=api.ADMIN)), 3)
        parts = dict(buyer=self.user, staff=self.seller, rider=rider)
        for me, key in parts.items():
            for who in parts:
                if who == me:
                    with self.assertRaises(ValueError):
                        self.call('rate', dict(id=oid, who=who, stars=5), key)
                else:
                    self.call('rate', dict(id=oid, who=who, stars=4), key)
                    self.call('report', dict(id=oid, who=who, text='Rude'), key)
            self.assertEqual(order(key)['rated'], {w: 4 for w in parts if w != me})
        self.assertEqual(order(self.user)['rating'], 4)
        self.assertEqual(len(self.call('reports', user=api.ADMIN)), 6)
        for bad in (dict(stars=0), dict(stars=6), dict(stars=True)):
            with self.assertRaises(ValueError):
                self.call('rate', dict(bad, id=oid, who='rider'))
        with self.assertRaises(ValueError):
            self.call('report', dict(id=oid, who='rider', text='x'), self.other)

    def test_shop_photo(self):
        def send(data, user=self.seller):
            return self.call('menu', dict(shop='burger', photo=base64.b64encode(data).decode()), user)

        def photos():
            with closing(sqlite3.connect(api.DB)) as db:
                return db.execute('SELECT id,data FROM photos').fetchall()
        one, two = (JPEG + bytes(n) for n in (5, 6))
        rider, oid = self.rider(), self.cooking()
        self.assertEqual(self.call('offers', user=rider)[0]['photo'], 'burger')
        before = self.call('menu')
        for bad in ((one, self.user), (one, rider), (b'<svg>',), (b'',), (one + bytes(500000),)):
            with self.subTest(bad=bad[0][:5]), self.assertRaises(ValueError):
                send(*bad)
        self.assertEqual((self.call('menu'), photos()), (before, []))
        first = send(one)['photo']
        second = send(two)['photo']
        self.assertNotEqual(first, second)
        self.assertEqual(photos(), [(second, two)])
        self.assertEqual(self.call('menu')[0], dict(before[0], photo=second))  # Nothing else changed.
        self.assertEqual(self.call('offers', user=rider)[0]['photo'], second)
        self.assertEqual(self.call('accept', dict(id=oid), rider)['photo'], second)
        self.assertEqual(self.call('orders', user=rider)[0]['photo'], second)

    def test_options(self):
        menu = dict(shop='burger', item='burger', sizes=[dict(name=' Single ', price=0), dict(name='Double', price=600)],
                    extras=[dict(name='Cheese', price=200), dict(name='Egg', price=150)])
        for bad in (dict(sizes=menu['sizes'][:1]), dict(sizes=[dict(name='A', price=0), dict(name='a', price=1)]),
                    dict(extras=[dict(name='', price=0)]), dict(extras=[dict(name='Egg', price=-1)]),
                    dict(extras=[dict(name='Egg', price=True)]), dict(extras=[dict(name=str(n), price=0) for n in range(21)])):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                self.call('menu', dict(menu, **bad), self.seller)
        with self.assertRaises(ValueError):
            self.call('menu', menu, self.user)
        self.call('menu', menu, self.seller)
        self.call('menu', dict(shop='burger', item='burger', sold=False), self.seller)  # Leaves the choices alone.

        note = 'no onion), 9 × Sea salt fries'
        picks = {'a': dict(dish='burger', size='Double', extras=['Egg', 'Cheese'], note=note),
                 'b': dict(dish='burger', size='Single')}
        order = dict(self.order, qty=dict(fries=1, a=2, b=1), picks=picks, pickup=True, promo='',
                     total=2 * (1890 + 600 + 350) + 1890 + 650)
        for bad in (dict(total=order['total'] - 1), dict(qty=dict(burger=1), picks={}), dict(picks=dict(picks, c={'dish': 'burger'})),
                    dict(picks=dict(picks, b=dict(dish='burger', size='Huge'))), dict(picks=dict(picks, b=dict(dish='pizza'))),
                    dict(picks=dict(picks, a=dict(picks['a'], extras=['Egg', 'Egg']))),
                    dict(picks=dict(picks, a=dict(picks['a'], extras=['Gold']))),
                    dict(picks=dict(picks, a=dict(picks['a'], note='x' * 141)))):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                self.call('orders', dict(order, **bad))
        self.assertEqual(self.call('orders'), [])
        placed = self.call('orders', order)
        self.assertEqual(placed['summary'], '2 × Double cheddar stack (Double, Cheese, Egg), '
                         '1 × Double cheddar stack (Single), 1 × Sea salt fries')
        ticket = self.call('orders', user=self.seller)[0]['lines']
        self.assertEqual((len(ticket), ticket[0]['note']), (3, note))
        self.assertEqual(self.call('orders', order)['id'], placed['id'])  # A retry.
        with closing(sqlite3.connect(api.DB)) as db:
            self.assertNotIn(note, str(api.view(db, dict(placed, status='Ready'), 'rider')))

    def test_shop_answers(self):
        self.call('orders', self.order)
        accept = dict(id=self.order['id'], status='Preparing', mins=15)
        for bad in (0, 500, '15', True):
            with self.assertRaisesRegex(ValueError, 'minutes'):
                self.call('update', dict(accept, mins=bad), self.seller)
        start = int(time.time())
        self.call('update', accept, self.seller)
        seen = self.call('orders')[0]
        self.assertEqual((seen['status'], seen['mins']), ('Preparing', 15))
        self.assertAlmostEqual(seen['due'], start + 900, delta=5)
        late = dict(self.order, id=str(uuid.uuid4()))
        self.call('orders', late)
        decline = dict(id=late['id'], status='Cancelled', reason='Too busy')
        with self.assertRaisesRegex(ValueError, 'reason'):
            self.call('update', dict(decline, reason=' '), self.seller)
        self.call('update', decline, self.seller)
        self.assertEqual(self.call('orders')[0]['reason'], 'Too busy')

    def rider(self, online=True, kind='rider'):
        made = self.call('rider', dict(name='Aina', kind=kind), api.ADMIN)
        key = made['token']
        if online:
            self.call('papers', dict(phone='0112223333'), key)
            for doc in api.PAPERS[kind]:
                me = self.call('papers', dict(doc=doc, photo=self.jpeg, until=api.today().isoformat()), key)
                self.call('papers', dict(rider=made['rider'], doc=doc, ok=True, sent=me['papers'][doc]['sent']), api.ADMIN)
            self.call('shift', dict(online=True, lat=3.147, lng=101.711), key)
        return key

    def cooking(self, **change):
        order = dict(self.order, id=str(uuid.uuid4()), **change)
        self.call('orders', order)
        self.call('update', dict(id=order['id'], status='Preparing'), self.seller)
        return order['id']

    def test_rider_trip(self):
        rider, oid = self.rider(), self.cooking()
        offer = self.call('offers', user=rider)
        self.assertEqual([o['id'] for o in offer], [oid])
        self.assertFalse({'name', 'phone', 'address', 'note'} & set(offer[0]))
        trip = self.call('accept', dict(id=oid), rider)
        self.assertEqual(self.call('accept', dict(id=oid), rider), trip)
        self.assertEqual(trip['address'], 'Unit 7, KLCC')
        self.assertEqual(self.call('offers', user=rider), [])
        for hidden in (trip, self.call('orders')[0], self.call('orders', user=rider)[0]):
            self.assertNotIn('code', hidden)
        self.assertNotIn('lat', self.call('orders')[0])
        away = dict(id=oid, status='On the way')
        with self.assertRaises(ValueError):
            self.call('update', dict(id=oid, status='Ready'), rider)
        self.call('update', dict(id=oid, status='Ready'), self.seller)
        code = self.call('orders', user=self.seller)[0]['code']
        for user, body in [(self.seller, dict(away, code=code)), (api.ADMIN, dict(away, code=code)),
                           (self.user, dict(away, code=code)), (rider, away),
                           (rider, dict(away, code='wrong'))]:
            with self.subTest(body=body), self.assertRaises(ValueError):
                self.call('update', body, user)
        self.call('update', dict(away, code=code), rider)
        self.assertEqual(self.call('orders')[0]['lat'], 3.147)
        with self.assertRaisesRegex(ValueError, 'Finish'):
            self.call('shift', dict(online=False), rider)
        with self.assertRaises(ValueError):
            self.call('release', dict(id=oid), rider)
        with self.assertRaises(ValueError):
            self.call('update', dict(id=oid, status='Completed'), self.seller)
        self.call('update', dict(id=oid, status='Completed'), rider)
        self.assertNotIn('lat', self.call('orders')[0])
        self.assertNotIn('phone', self.call('orders', user=rider)[0])
        self.assertEqual(self.call('update', dict(id=oid, rating=5))['rating'], 5)
        self.assertNotIn('lat', self.call('shift', dict(online=False), rider))

    def test_rider_isolation(self):
        first, second, oid = self.rider(), self.rider(), self.cooking()
        self.call('accept', dict(id=oid), first)
        self.assertEqual(self.call('orders', user=second), [])
        self.assertEqual(self.call('offers', user=second), [])
        for path, body in [('accept', dict(id=oid)), ('release', dict(id=oid)),
                           ('update', dict(id=oid, status='Ready')), ('update', dict(id=oid, rating=1)),
                           ('assign', dict(shop='burger')), ('rider', dict(name='X')),
                           ('menu', dict(shop='burger', closed=True)), ('orders', self.order)]:
            with self.subTest(path=path), self.assertRaises(ValueError):
                self.call(path, body, second)
        for user in (self.user, self.seller):
            for path, body in [('rider', dict(name='X')), ('accept', dict(id=oid)),
                               ('release', dict(id=oid)), ('shift', dict(online=True))]:
                with self.subTest(path=path), self.assertRaises(ValueError):
                    self.call(path, body, user)

    def test_rider_race(self):
        riders, oid = [self.rider() for _ in range(4)], self.cooking()

        def accept(key):
            try:
                return self.call('accept', dict(id=oid), key)
            except ValueError:
                return None
        with ThreadPoolExecutor(4) as pool:
            self.assertEqual(sum(map(bool, pool.map(accept, riders))), 1)

    def test_rider_limits(self):
        off, on = self.rider(online=False), self.rider()
        one, two = self.cooking(), self.cooking()
        self.cooking(pickup=True, total=4580)
        self.assertEqual(self.call('offers', user=off), [])
        self.assertEqual({o['id'] for o in self.call('offers', user=on)}, {one, two})
        with self.assertRaisesRegex(ValueError, 'online'):
            self.call('accept', dict(id=one), off)
        self.call('accept', dict(id=one), on)
        with self.assertRaisesRegex(ValueError, 'current'):
            self.call('accept', dict(id=two), on)
        self.call('release', dict(id=one), on)
        self.call('accept', dict(id=two), on)
        for place in [dict(lat=91, lng=0), dict(lat='3', lng=0), dict(lat=float('nan'), lng=0)]:
            with self.subTest(place=place), self.assertRaises(ValueError):
                self.call('shift', dict(online=True, **place), on)

    def test_rider_late_position(self):
        rider, place = self.rider(), dict(lat=3.15, lng=101.7)
        self.assertEqual(self.call('shift', place, rider)['lat'], 3.15)
        self.call('shift', dict(online=False), rider)
        late = self.call('shift', place, rider)
        self.assertFalse(late['online'])
        self.assertNotIn('lat', late)

    def test_rider_code_limit(self):
        first, second, oid = self.rider(), self.rider(), self.cooking()
        self.call('update', dict(id=oid, status='Ready'), self.seller)

        def collect(key, right=False):
            code = self.call('orders', user=self.seller)[0]['code'] if right else 'wrong'
            try:
                return self.call('update', dict(id=oid, status='On the way', code=code), key)['status']
            except ValueError as e:
                return str(e)
        self.call('accept', dict(id=oid), first)
        with ThreadPoolExecutor(4) as pool:
            said = list(pool.map(lambda _: collect(first), range(8)))
        self.assertEqual(said.count('Check the pickup code'), api.TRIES)
        self.assertIn('Too many', collect(first, right=True))
        self.assertNotIn('tries', self.call('orders', user=first)[0])
        # Handing the order back gives no new tries, but another rider can take it.
        self.call('release', dict(id=oid), first)
        self.assertEqual(self.call('offers', user=first), [])
        with self.assertRaisesRegex(ValueError, 'no longer'):
            self.call('accept', dict(id=oid), first)
        self.call('accept', dict(id=oid), second)
        for _ in range(api.TRIES):
            collect(second)
        # An admin removing the rider clears that rider's count only.
        self.call('release', dict(id=oid), api.ADMIN)
        self.assertEqual(self.call('offers', user=first), [])
        self.call('accept', dict(id=oid), second)
        self.assertEqual(collect(second, right=True), 'On the way')

    def test_rider_key_replaced(self):
        made = self.call('rider', dict(name='Aina'), api.ADMIN)
        fresh = self.call('rider', dict(rider=made['rider']), api.ADMIN)['token']
        self.assertEqual(self.call('shift', user=fresh)['name'], 'Aina')
        with self.assertRaises(ValueError):
            self.call('shift', user=made['token'])

    def test_halal(self):
        def shop(user=None):
            return self.call('menu', user=user)[0]

        def send(user=self.seller, **data):
            return self.call('menu', dict(data, shop='burger'), user)

        def until(days):
            return (api.today() + timedelta(days=days)).isoformat()
        first, second = dict(number='TEST 1-01', until=until(0)), dict(number='TEST 1-02', until=until(700))
        for bad in (dict(first, until=until(-1)), dict(first, until=until(2000)), dict(first, until='soon'), dict(first, number='<b>')):
            with self.assertRaises(ValueError):
                send(halal=bad)
        send(halal=first)
        # Customers see nothing, and shops cannot approve themselves.
        self.assertFalse(shop().keys() & {'halal', 'claim'})
        self.assertEqual(shop(self.seller)['claim'], first)
        self.assertNotIn('claim', shop(self.call('assign', dict(shop='pizza'), api.ADMIN)['token']))
        with self.assertRaises(ValueError):
            send(check=first, ok=True)
        send(api.ADMIN, check=first, ok=True)
        self.assertEqual(shop()['halal'], first)
        # A renewal keeps the old one, and an answer about another certificate is refused.
        send(halal=second)
        self.assertEqual(shop()['halal'], first)
        with self.assertRaisesRegex(ValueError, 'changed'):
            send(api.ADMIN, check=first, ok=True)
        send(api.ADMIN, check=second, ok=False)
        self.assertTrue(shop(self.seller)['claim']['refused'])
        self.assertEqual(shop()['halal'], first)
        tomorrow = api.today() + timedelta(days=1)
        with patch.object(api, 'today', lambda: tomorrow):
            self.assertNotIn('halal', shop())
            self.assertIn('halal', shop(self.seller))
        send(halal=None)
        self.assertFalse(shop(self.seller).keys() & {'halal', 'claim'})

    def test_hours(self):
        def send(hours, user=self.seller):
            return self.call('menu', dict(shop='burger', hours=hours), user)

        def at(text):  # 21 December 2026 is a Monday.
            with patch.object(api, 'now', lambda: datetime.fromisoformat(text + '+08:00')):
                return self.call('menu')[0].get('shut', '')
        day, night = ['09:00', '17:30'], ['18:00', '02:00']
        for bad in ([], [None] * 7, [day] * 6, [['9:00', '17:00']] * 7, [['24:00', '01:00']] * 7, [day + day] * 7, 'always', {}):
            with self.subTest(bad=bad), self.assertRaises(ValueError):
                send(bad) if bad != [] and bad != {} else api.week(bad)
        with self.assertRaises(ValueError):
            send([day] * 7, self.user)
        send([day, None, day, day, night, None, ['00:00', '00:00']])
        for when, says in (('2026-12-21T08:59', 'Opens at 9:00 AM'), ('2026-12-21T09:00', ''), ('2026-12-21T17:29', ''),
                           ('2026-12-21T17:30', 'Opens Wednesday at 9:00 AM'), ('2026-12-22T12:00', 'Opens tomorrow at 9:00 AM'),
                           ('2026-12-25T17:00', 'Opens at 6:00 PM'), ('2026-12-26T01:59', ''),  # Friday night runs into Saturday.
                           ('2026-12-26T02:00', 'Opens tomorrow at 12:00 AM'), ('2026-12-27T23:59', ''),
                           ('2026-12-28T00:00', 'Opens at 9:00 AM')):
            self.assertEqual(at(when), says, when)
        with patch.object(api, 'now', lambda: datetime.fromisoformat('2026-12-22T12:00+08:00')):
            with self.assertRaisesRegex(ValueError, 'Stack & Co. is closed. Opens tomorrow'):
                self.call('orders', self.order)
            send([day] * 7)
            self.assertEqual(self.call('orders', self.order)['status'], 'Received')
            # Pausing still works, and what a customer is told about the time is never stored.
            self.call('menu', dict(shop='burger', closed=True), self.seller)
        self.assertNotIn('shut', send(None))
        self.assertTrue(self.call('menu')[0]['closed'])

    def test_vegetarian(self):
        shop = self.call('menu', dict(shop='burger', item='fries', veg=False), self.seller)
        self.assertEqual((shop['items'][1]['veg'], shop['items'][1]['price']), (False, 650))
        with self.assertRaises(ValueError):
            self.call('menu', dict(shop='burger', item='fries', veg='yes'), self.seller)
