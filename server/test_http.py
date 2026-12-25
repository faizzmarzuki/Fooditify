import api
import base64
import hashlib
import hmac
import json
import payments
import tempfile
import threading
import time
import unittest
import uuid
from concurrent.futures import ThreadPoolExecutor
from unittest import mock
from urllib.request import Request, urlopen
from urllib.error import HTTPError


# The start of a JPEG of 16 by 16 pixels.
JPEG = b'\xff\xd8\xff\xc0\x00\x11\x08\x00\x10\x00\x10'


class HTTP(unittest.TestCase):
    def test_round_trip(self):
        with tempfile.TemporaryDirectory() as work:
            api.DB = work + '/http.sqlite'
            api.initialize()
            with api.ThreadingHTTPServer(('127.0.0.1', 0), api.Handler) as server:
                threading.Thread(target=server.serve_forever, daemon=True).start()
                base = 'http://127.0.0.1:%d/' % server.server_port
                key = str(uuid.uuid4())

                def send(route, body=None, token=key):
                    request = Request(base + route, json.dumps(body).encode() if body else None,
                                      {'Authorization': 'Bearer ' + token})
                    with urlopen(request, timeout=5) as response:
                        return json.load(response)
                try:
                    self.assertEqual(len(send('menu')), 6)
                    with self.assertRaises(HTTPError):
                        send('staff')
                    data = dict(id=str(uuid.uuid4()), shop='pizza', qty={'pizza':1}, picks={'pizza': dict(dish='pizza', size='10-inch')},
                                pickup=False, to=[3.158, 101.712], total=2700, note='', promo='', phone='0123456789',
                                name='Test', address='Unit 77, KL')
                    order = send('orders', data)
                    self.assertEqual(send('orders', token=api.ADMIN), [dict(order, commission=360)])
                    send('update', dict(id=data['id'], status='Preparing'), api.ADMIN)
                    self.assertEqual(send('orders')[0]['status'], 'Preparing')

                    photo = JPEG + bytes(400000)
                    dish = dict(id=str(uuid.uuid4()), name='New', detail='', price=900, photo=base64.b64encode(photo).decode())
                    send('menu', dict(shop='pizza', add=dish), api.ADMIN)
                    with urlopen(base + 'photo/' + dish['id'], timeout=5) as response:
                        self.assertEqual((response.read(), response.headers['Content-Type']), (photo, 'image/jpeg'))
                    with self.assertRaises(HTTPError):
                        urlopen(base + 'photo/' + str(uuid.uuid4()), timeout=5)
                finally:
                    server.shutdown()

    def test_live(self):
        with tempfile.TemporaryDirectory() as work, ThreadPoolExecutor(4) as pool:
            api.DB = work + '/live.sqlite'
            api.initialize()
            with api.ThreadingHTTPServer(('127.0.0.1', 0), api.Handler) as server:
                threading.Thread(target=server.serve_forever, daemon=True).start()
                base = 'http://127.0.0.1:%d/' % server.server_port
                buyer, other = str(uuid.uuid4()), str(uuid.uuid4())

                def send(route, key, body=None, seen=''):
                    request = Request(base + route, json.dumps(body).encode() if body else None,
                                      {'Authorization': 'Bearer ' + key, 'If-None-Match': seen})
                    with urlopen(request, timeout=10) as response:
                        return json.load(response), response.headers['ETag'], time.monotonic()
                try:
                    oid = str(uuid.uuid4())
                    send('orders', buyer, dict(id=oid, shop='pizza', qty={'pizza': 1}, picks={'pizza': dict(dish='pizza', size='10-inch')}, pickup=False, to=[3.158, 101.712], total=2700,
                                               note='', promo='', phone='0123456789', name='Test', address='Unit 77, KL'))
                    made = send('rider', api.ADMIN, dict(name='Aina'))[0]
                    send('papers', made['token'], dict(phone='0112223333'))
                    for doc in api.PAPERS['rider']:
                        me, *_ = send('papers', made['token'], dict(doc=doc, until=api.today().isoformat(),
                                                                    photo=base64.b64encode(JPEG + bytes(50)).decode()))
                        send('papers', api.ADMIN, dict(rider=made['rider'], doc=doc, ok=True, sent=me['papers'][doc]['sent']))
                    send('shift', made['token'], dict(online=True))
                    with mock.patch.object(api, 'HOLD', 3):
                        waits = [pool.submit(send, path, key, None, send(path, key)[1]) for path, key in
                                 (('orders', buyer), ('offers', made['token']), ('orders', other))]
                        time.sleep(.5)
                        self.assertFalse(any(w.done() for w in waits))
                        send('update', api.ADMIN, dict(id=oid, status='Preparing'))
                        sent = time.monotonic()
                        mine, offers, theirs = (w.result() for w in waits)
                    self.assertEqual(mine[0][0]['status'], 'Preparing')
                    self.assertEqual(offers[0][0]['id'], oid)
                    self.assertLess(max(mine[2], offers[2]) - sent, 1)
                    # Someone else's change wakes nobody. The wait ends with the same answer.
                    self.assertEqual(theirs[0], [])
                    self.assertGreater(theirs[2] - sent, 1.5)
                    # A key replaced during a wait stops working at once.
                    wait = pool.submit(send, 'offers', made['token'], None, send('offers', made['token'])[1])
                    time.sleep(.3)
                    send('rider', api.ADMIN, dict(rider=made['rider']))
                    with self.assertRaises(HTTPError):
                        wait.result(5)
                finally:
                    server.shutdown()

    def test_payment(self):
        stripe = payments.Stripe('key', 'secret')
        with tempfile.TemporaryDirectory() as work, mock.patch.object(payments, 'GATEWAYS', [payments.Test(), stripe]), ThreadPoolExecutor(1) as pool:
            api.DB = work + '/pay.sqlite'
            api.initialize()
            with api.ThreadingHTTPServer(('127.0.0.1', 0), api.Handler) as server:
                threading.Thread(target=server.serve_forever, daemon=True).start()
                base, key = 'http://127.0.0.1:%d' % server.server_port, str(uuid.uuid4())

                def send(route, body=None, seen=''):
                    request = Request(base + route, json.dumps(body).encode() if body else None, {'Authorization': 'Bearer ' + key, 'If-None-Match': seen})
                    with urlopen(request, timeout=10) as response:
                        return json.load(response), response.headers['ETag']

                def order(method):
                    data = dict(id=str(uuid.uuid4()), shop='pizza', qty={'pizza': 1}, picks={'pizza': dict(dish='pizza', size='10-inch')}, pickup=False,
                                to=[3.158, 101.712], total=2700, note='', promo='', phone='0123456789', name='Test', address='Unit 77, KL', method=method)
                    return send('/orders', data)[0]
                try:
                    made = order('fpx')
                    self.assertEqual(made['status'], 'Unpaid')
                    url = send('/pay', dict(id=made['id'], method='fpx'))[0]['url']
                    with urlopen(base + url, timeout=5) as page:
                        self.assertIn(b'RM 27.00', page.read())
                    waiting = pool.submit(send, '/orders', None, send('/orders')[1])
                    time.sleep(.3)
                    self.assertFalse(waiting.done())
                    with urlopen(Request(base + url + '/paid', b''), timeout=5) as page:
                        self.assertTrue(page.url.endswith('/done'))
                        self.assertIn(b'foodify://paid', page.read())
                    live = waiting.result(5)[0][0]
                    self.assertEqual((live['status'], live['paid'], live['cash']), ('Received', True, 0))
                    with urlopen(base + url, timeout=5) as page:
                        self.assertIn(b'over', page.read())

                    # A webhook only counts with the right signature, and then the provider is asked.
                    made = order('card')
                    with mock.patch.object(payments, 'offered', lambda: dict(card=stripe)), mock.patch.object(stripe, 'open', return_value=('cs_1', 'https://pay')):
                        send('/pay', dict(id=made['id'], method='card'))
                    raw = json.dumps(dict(type='checkout.session.completed', data=dict(object=dict(id='cs_1')))).encode()
                    at = str(int(time.time()))

                    def hook(secret):
                        sign = hmac.new(secret, at.encode() + b'.' + raw, hashlib.sha256).hexdigest()
                        with urlopen(Request(base + '/hook/stripe', raw, {'Stripe-Signature': f't={at},v1={sign}'}), timeout=5) as response:
                            return response.status
                    status = lambda: next(o['status'] for o in send('/orders')[0] if o['id'] == made['id'])
                    with mock.patch.object(stripe, 'state', return_value=('paid', 2700)) as state:
                        with self.assertRaises(HTTPError) as bad:
                            hook(b'wrong')
                        self.assertEqual((bad.exception.code, state.called, status()), (400, False, 'Unpaid'))
                        self.assertEqual((hook(b'secret'), status()), (200, 'Received'))
                    # A wrong kind of value gets an answer, not a dropped connection.
                    with self.assertRaises(HTTPError) as bad:
                        send('/apply', dict(shop=5, name='a', area='b', phone='0123456789'))
                    self.assertEqual(bad.exception.code, 400)
                finally:
                    server.shutdown()

    def test_hourly_limit(self):
        with tempfile.TemporaryDirectory() as work, mock.patch.object(api, 'text') as text, mock.patch.dict(api.counted, clear=True), \
                mock.patch.dict(api.HOURLY, {'/code': 5}):
            api.DB = work + '/limit.sqlite'
            api.initialize()
            with api.ThreadingHTTPServer(('127.0.0.1', 0), api.Handler) as server, ThreadPoolExecutor(12) as pool:
                threading.Thread(target=server.serve_forever, daemon=True).start()

                def ask(n, through=None):
                    # Another number and key every time, as someone running up our bill would.
                    request = Request(f'http://127.0.0.1:{server.server_port}/code', json.dumps(dict(phone=f'01112{n:06}')).encode(),
                                      dict({'Authorization': 'Bearer ' + str(uuid.uuid4())}, **({'X-Forwarded-For': through} if through else {})))
                    try:
                        with urlopen(request, timeout=10) as reply:
                            return reply.status
                    except HTTPError as e:
                        return json.load(e)['error']
                try:
                    # At once, and claiming to be someone else each time. The proxy adds the real address last.
                    got = list(pool.map(lambda n: ask(n, f'9.9.9.{n}, 1.2.3.4'), range(12)))
                    self.assertEqual((got.count(200), text.call_count), (5, 5))
                    self.assertIn('Try again in an hour', next(g for g in got if g != 200))
                    self.assertEqual([ask(20, '1.2.3.5'), ask(21)], [200, 200])  # Others can still sign in.
                    six = [ask(30 + n, f'2001:db8:1:2::{n + 1}') for n in range(6)]  # One home, many addresses.
                    self.assertEqual((six[:5], six[5] == 200, ask(40, '2001:db8:1:3::1')), ([200] * 5, False, 200))
                    self.assertEqual((ask(41, '::ffff:5.5.5.5'), ask(42, '::ffff:1.2.3.4') == 200), (200, False))
                    with mock.patch.object(api, 'hour', 0):  # The next hour.
                        self.assertEqual(ask(50, '1.2.3.4'), 200)
                finally:
                    server.shutdown()
