import api
import json
import tempfile
import threading
import unittest
import uuid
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
                    data = dict(id=str(uuid.uuid4()), shop='pizza', qty={'pizza':1},
                                pickup=False, total=2400, note='', promo='', phone='0123456789',
                                name='Test', address='Unit 77, KL')
                    order = send('orders', data)
                    self.assertEqual(send('orders', token=api.ADMIN), [order])
                    send('update', dict(id=data['id'], status='Preparing'), api.ADMIN)
                    self.assertEqual(send('orders')[0]['status'], 'Preparing')
                finally:
                    server.shutdown()
