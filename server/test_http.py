import api
import base64
import json
import tempfile
import threading
import time
import unittest
import uuid
from concurrent.futures import ThreadPoolExecutor
from unittest import mock
from urllib.request import Request, urlopen
from urllib.error import HTTPError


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

                    photo = b'\xff\xd8\xff' + bytes(400000)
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
                        send('papers', made['token'], dict(doc=doc, until=api.today().isoformat(),
                                                           photo=base64.b64encode(b'\xff\xd8\xff' + bytes(50)).decode()))
                        send('papers', api.ADMIN, dict(rider=made['rider'], doc=doc, ok=True))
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
