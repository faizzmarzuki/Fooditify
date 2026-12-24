import api
import tempfile
import unittest
import uuid
import sqlite3
from contextlib import closing
from concurrent.futures import ThreadPoolExecutor


class Orders(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        api.DB = temp.name + '/test.sqlite'
        api.initialize()
        self.user = str(uuid.uuid4())
        self.other = str(uuid.uuid4())
        self.order = dict(id=str(uuid.uuid4()), shop='burger', qty=dict(burger=1, fries=1),
                          name='Test', phone='0123456789', address='Unit 7, KLCC', note='',
                          pickup=False, total=2340, promo='FEAST5')
        self.seller = self.call('assign', dict(shop='burger'), api.ADMIN)['token']

    def call(self, path, data=None, user=None):
        route = ('GET /' if data is None else 'POST /') + path
        with closing(sqlite3.connect(api.DB)) as db, db:
            return api.handle(db, route, user or self.user, data or {})

    def test_parallel_retry(self):
        with ThreadPoolExecutor(4) as pool:
            orders = list(pool.map(lambda _: self.call('orders', self.order), range(6)))
        self.assertEqual(len(self.call('orders')), 1)
        self.assertTrue(all(o == orders[0] for o in orders))
        with self.assertRaises(ValueError):
            self.call('orders', dict(self.order, note='change'))

    def test_delivery(self):
        order = self.call('orders', self.order)
        self.assertEqual(order['total'], 2340)
        self.assertEqual(self.call('orders', user=self.other), [])
        self.assertEqual(self.call('orders', user=self.seller), [order])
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
        o = self.call('orders', dict(self.order, pickup=True, total=2040, address=''))
        for stage in ['Preparing','Ready','Completed']:
            self.call('update', dict(id=o['id'], status=stage), self.seller)
        self.assertEqual(self.call('orders')[0]['status'], 'Completed')

    def test_cancel(self):
        o = self.call('orders', self.order)
        self.call('update', dict(id=o['id'], status='Cancelled'))
        self.assertEqual(self.call('orders')[0]['status'], 'Cancelled')

    def test_rejections(self):
        for change in [dict(total=1), dict(qty=dict(burger=-1)), dict(qty=dict(pizza=1)),
                       dict(address=''), dict(phone='bad'), dict(promo='bogus'),
                       dict(qty=dict(burger=1), total=1690)]:
            with self.subTest(change=change), self.assertRaises(ValueError):
                self.call('orders', dict(self.order, **change))
        self.assertEqual(self.call('orders'), [])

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
