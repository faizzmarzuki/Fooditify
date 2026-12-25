import json
import sqlite3
import time
import unittest
import uuid
from contextlib import closing, redirect_stdout
from datetime import timedelta, timezone
from io import StringIO
from unittest.mock import patch

import api
import payments
import test_orders


class Money(unittest.TestCase):
    jpeg = test_orders.Orders.jpeg
    call, rider, cooking = test_orders.Orders.call, test_orders.Orders.rider, test_orders.Orders.cooking

    def setUp(self):
        test_orders.Orders.setUp(self)
        self.gateway = payments.Test()
        self.gateway.known = {}
        swap = patch.object(payments, 'GATEWAYS', [self.gateway])
        swap.start()
        self.addCleanup(swap.stop)

    def sql(self, *q):
        with closing(sqlite3.connect(api.DB)) as db, db:
            return db.execute(*q).fetchall()

    def later(self, oid, **change):
        for k, v in change.items():
            self.sql(f"UPDATE orders SET data=json_set(data,'$.{k}',?) WHERE id=?", (v, oid))

    def buy(self, method='fpx', **more):
        order = self.call('orders', dict(self.order, id=str(uuid.uuid4()), method=method, **more))
        ref = self.call('pay', dict(id=order['id'], method=method))['url'].rsplit('/', 1)[1]
        return order['id'], ref

    def owed(self):
        return [(p['due'], p['refunded']) for p in self.call('payments', user=api.ADMIN)]

    def mine(self, oid, user=None):
        return next(o for o in self.call('orders', user=user) if o['id'] == oid)

    def test_pay_online(self):
        oid, ref = self.buy()
        self.assertEqual(self.call('pay', dict(id=oid, method='fpx'))['url'].rsplit('/', 1)[1], ref)
        self.assertEqual(self.mine(oid)['status'], 'Unpaid')
        self.assertEqual(self.call('orders', user=self.seller), [])
        # Only the provider can say it is paid.
        self.assertEqual(self.call('paid', dict(id=oid))['status'], 'Unpaid')
        for user in (self.other, self.seller):
            with self.assertRaises(ValueError):
                self.call('pay', dict(id=oid, method='card'), user)
        self.gateway.known[ref][0] = 'paid'
        api.learn('test', ref)
        api.learn('test', ref)
        ticket = self.mine(oid, self.seller)
        self.assertEqual((ticket['status'], ticket['paid'], ticket['method'], ticket['cash']), ('Received', True, 'fpx', 0))
        with self.assertRaises(ValueError):
            self.call('pay', dict(id=oid, method='card'))
        self.assertNotIn('refund', self.mine(oid))
        self.call('update', dict(id=oid, status='Cancelled'))
        self.assertEqual(self.mine(oid)['refund'], dict(sen=4880, done=False))
        api.repay()
        api.repay()
        self.assertEqual((self.mine(oid)['refund'], self.owed()), (dict(sen=4880, done=True), [(0, 4880)]))

    def test_money_we_cannot_use_goes_back(self):
        # Paid after the order closed.
        oid, ref = self.buy()
        self.later(oid, until=time.time() - 1)
        api.expire()
        self.assertEqual((self.mine(oid)['status'], self.mine(oid)['reason']), ('Cancelled', 'It wasn’t paid in time'))
        self.assertEqual(self.call('orders', user=self.seller), [])
        self.gateway.known[ref][0] = 'paid'
        api.chase()
        self.assertEqual(self.owed(), [(4880, 0)])
        # Paid twice, in two ways.
        oid, first = self.buy()
        second = self.call('pay', dict(id=oid, method='card'))['url'].rsplit('/', 1)[1]
        for ref in (first, second):
            self.gateway.known[ref][0] = 'paid'
            api.learn('test', ref)
        self.assertEqual(self.mine(oid)['status'], 'Received')
        self.assertEqual(self.owed()[:2], [(4880, 0), (0, 0)])
        # Not all of it.
        oid, ref = self.buy()
        self.gateway.known[ref] = ['paid', 4000]
        api.learn('test', ref)
        self.assertEqual((self.mine(oid)['status'], self.owed()[0]), ('Unpaid', (4000, 0)))

    def test_cash_limit(self):
        last = [dict(self.order, id=str(uuid.uuid4())) for _ in range(api.CASH)]
        for order in last:
            self.call('orders', order)
        self.assertEqual(self.call('orders', last[0])['id'], last[0]['id'])  # A retry isn't one more.
        with self.assertRaisesRegex(ValueError, '3 cash orders.*pay online'):
            self.call('orders', dict(self.order, id=str(uuid.uuid4())))
        # Starting to pay online and then changing to cash is no way around it.
        oid, _ = self.buy()
        with self.assertRaisesRegex(ValueError, 'cash orders'):
            self.call('pay', dict(id=oid, method='cash'))
        self.assertEqual(self.mine(oid)['status'], 'Unpaid')
        self.call('orders', dict(self.order, id=str(uuid.uuid4())), self.other)
        self.call('update', dict(id=last[0]['id'], status='Cancelled'))
        self.assertEqual(self.call('pay', dict(id=oid, method='cash'))['status'], 'Received')

    def test_change_to_cash(self):
        oid, ref = self.buy(leave=True)
        with self.assertRaises(ValueError):
            self.call('orders', dict(self.order, id=str(uuid.uuid4()), leave=True))
        order = self.call('pay', dict(id=oid, method='cash'))
        self.assertEqual((order['status'], order['method'], order['cash'], order['leave']), ('Received', 'cash', 4880, False))
        # The page was still open and got paid after all.
        self.gateway.known[ref][0] = 'paid'
        api.learn('test', ref)
        self.assertEqual((self.owed(), self.mine(oid)['refund']), ([(4880, 0)], dict(sen=4880, done=False)))
        # Or it is closed first.
        oid, ref = self.buy()
        self.call('update', dict(id=oid, status='Cancelled'))
        api.chase()
        self.assertEqual((self.gateway.known[ref][0], self.owed()[0]), ('failed', (0, 0)))

    def test_refund_by_hand_and_in_part(self):
        oid, ref = self.buy()
        self.gateway.known[ref][0] = 'paid'
        api.learn('test', ref)
        pid = self.call('payments', user=api.ADMIN)[0]['id']
        for user, sen in ((self.user, 100), (self.seller, 100), (api.ADMIN, 4881), (api.ADMIN, 0), (api.ADMIN, 1.5)):
            with self.assertRaises(ValueError):
                self.call('refund', dict(payment=pid, sen=sen), user)
        self.call('refund', dict(payment=pid, sen=500), api.ADMIN)
        with patch.object(self.gateway, 'refund', side_effect=OSError):
            api.repay()
        self.assertEqual(self.owed(), [(500, 0)])
        with patch.object(self.gateway, 'refund', return_value=False):
            api.repay()
            api.repay()
        self.assertEqual(self.call('payments', user=api.ADMIN)[0]['byhand'], 1)
        self.call('repaid', dict(payment=pid), api.ADMIN)
        self.assertEqual(self.owed(), [(0, 500)])
        # Cancelling gives back only the rest.
        self.call('update', dict(id=oid, status='Cancelled', reason='Out of rice'), self.seller)
        self.assertEqual(self.owed(), [(4380, 500)])

    def test_methods(self):
        self.assertEqual([m['id'] for m in self.call('methods')], [*payments.NAMES, 'cash'])
        with patch.object(payments, 'GATEWAYS', []):
            self.assertEqual(self.call('methods'), [dict(id='cash', name='Cash', detail='Pay when you get your food')])
            with self.assertRaises(ValueError):
                self.buy()

    def test_shop_does_not_answer(self):
        oid = self.call('orders', self.order)['id']
        api.expire()
        self.assertEqual(self.mine(oid)['status'], 'Received')
        self.later(oid, until=time.time() - 1)
        api.expire()
        self.assertEqual(self.mine(oid)['reason'], 'The shop didn’t answer in time')

    def code(self, phone, user=None):
        self.sql('UPDATE codes SET at=at-60')
        with redirect_stdout(StringIO()) as out:
            self.call('code', dict(phone=phone), user)
        return out.getvalue().split(': ', 1)[1][:6]

    def test_sign_in(self):
        before = self.call('orders', self.order)['id']
        code = self.code('012-345 6789')
        with self.assertRaises(ValueError):
            self.call('code', dict(phone='0123456789'))
        with self.assertRaises(ValueError):
            self.call('login', dict(phone='0123456789', code='x' + code))
        self.assertEqual(self.call('login', dict(phone='0123456789', code=code)), dict(phone='+60123456789'))
        self.assertEqual(self.call('me'), dict(phone='+60123456789'))
        self.assertEqual(self.mine(before)['status'], 'Received')
        with self.assertRaises(ValueError):  # Each code works once.
            self.call('login', dict(phone='0123456789', code=code), self.other)
        # A second phone sees the same orders, with those it made as a guest.
        guest = self.call('orders', dict(self.order, id=str(uuid.uuid4())), self.other)['id']
        self.call('login', dict(phone='+60123456789', code=self.code('+60123456789')), self.other)
        for user in (self.user, self.other):
            self.assertEqual({o['id'] for o in self.call('orders', user=user)}, {before, guest})
        self.call('logout', {}, self.other)
        self.assertEqual((self.call('orders', user=self.other), self.call('me', user=self.other)), ([], dict(phone='')))
        for phone in ('123', '0312345678', '+6591234567', None):
            with self.assertRaises(ValueError):
                self.call('code', dict(phone=phone))

    def test_code_limits(self):
        code = self.code('0123456789')
        for _ in range(api.TRIES):
            with self.assertRaisesRegex(ValueError, 'right'):
                self.call('login', dict(phone='0123456789', code='no'))
        with self.assertRaisesRegex(ValueError, 'Too many'):
            self.call('login', dict(phone='0123456789', code=code))
        for _ in range(4):
            code = self.code('0123456789')
        with self.assertRaisesRegex(ValueError, 'tomorrow'):
            self.code('0123456789')
        self.sql('UPDATE codes SET at=at-600')
        with self.assertRaisesRegex(ValueError, 'new code'):
            self.call('login', dict(phone='0123456789', code=code))

    def test_rider_signs_up(self):
        key, body = str(uuid.uuid4()), dict(phone='0111234567', role='rider')
        body['code'] = self.code('0111234567', key)
        self.assertEqual(self.call('login', body, key), dict(new=True))
        me = self.call('login', dict(body, name='Siti', kind='walker'), key)
        self.assertEqual((me['name'], me['kind'], me['missing']), ('Siti', 'walker', ['ic', 'selfie']))
        with self.assertRaises(ValueError):
            self.call('shift', dict(online=True), key)
        # On a new phone it is the same rider, and the old phone is signed out.
        new = str(uuid.uuid4())
        self.assertEqual(self.call('login', dict(body, code=self.code('0111234567', new)), new)['id'], me['id'])
        self.assertEqual(self.call('shift', user=new)['name'], 'Siti')
        with self.assertRaises(ValueError):
            self.call('shift', user=key)

    def test_erase(self):
        oid = self.call('orders', self.order)['id']
        self.call('login', dict(phone='0123456789', code=self.code('0123456789')))
        with self.assertRaises(ValueError):
            self.call('erase', {})
        self.call('update', dict(id=oid, status='Cancelled'))
        self.call('erase', {})
        self.assertEqual((self.call('orders'), self.call('me')), ([], dict(phone='')))
        kept = json.loads(self.sql('SELECT data FROM orders')[0][0])
        self.assertEqual((kept['name'], kept['total'], 'phone' in kept, 'address' in kept), ('Customer', 4880, False, False))
        rider = self.rider()
        rid = self.call('shift', user=rider)['id']
        self.call('erase', {}, rider)
        gone = next(r for r in self.call('riders', user=api.ADMIN) if r['id'] == rid)
        self.assertEqual((gone['name'], 'phone' in gone, self.sql('SELECT COUNT(*) FROM papers')), ('Former rider', False, [(0,)]))
        with self.assertRaises(ValueError):
            self.call('shift', user=rider)

    def test_weeks(self):
        # Food RM 50.80, commission RM 7.62, delivery RM 3, discount RM 5, rider RM 5.
        rider = self.rider()
        def finish(oid, own=False, **more):
            if not own:
                self.call('accept', dict(id=oid), rider)
                code = self.mine(oid, self.seller)['code']
            self.call('update', dict(id=oid, status='Ready'), self.seller)
            who = self.seller if own else rider
            self.call('update', dict(id=oid, status='On the way', **({} if own else dict(code=code))), who)
            self.call('update', dict(id=oid, status='Completed', **more), who)
        finish(self.cooking())
        due = lambda user: self.call('weeks', user=user)[0]['due']
        self.assertEqual((due(self.seller), due(rider)), (5080 - 762, 500 - 4880))
        # The shop brings one itself and keeps the cash.
        finish(self.cooking(), own=True)
        self.assertEqual(due(self.seller), 2 * (5080 - 762) + 300 - 4880)
        # Paid online, so nobody holds cash.
        oid, ref = self.buy()
        self.gateway.known[ref][0] = 'paid'
        api.learn('test', ref)
        self.call('update', dict(id=oid, status='Preparing'), self.seller)
        finish(oid)
        self.assertEqual(due(rider), 1000 - 4880)
        self.assertEqual(self.call('trips', user=rider)[-1], dict(orders=2, total=4880, pay=1000))
        # This week can't be settled yet, last week can.
        self.assertEqual(self.call('settle', user=api.ADMIN), [])
        self.sql("UPDATE orders SET data=json_set(data,'$.created',strftime('%Y-%m-%dT%H:%M:%S+00:00',json_extract(data,'$.created'),'-7 days'))")
        owed = self.call('settle', user=api.ADMIN)
        self.assertEqual([(o['kind'], o['orders'], o['settled']) for o in owed], [('shop', 3, False), ('rider', 2, False)])
        for user in (self.seller, rider):
            with self.assertRaises(ValueError):
                self.call('settle', dict(who=owed[0]['who'], week=owed[0]['week']), user)
        self.call('settle', dict(who=owed[0]['who'], week=owed[0]['week']), api.ADMIN)
        self.assertEqual([w['settled'] for w in self.call('weeks', user=self.seller)[:3]], [False, True, False])

    def test_nearest_rider_first(self):
        near, far = self.rider(), self.rider()
        self.call('shift', dict(lat=3.2, lng=101.75), far)
        oid = self.cooking()
        seen = lambda user: [o['id'] for o in self.call('offers', user=user)]
        self.assertEqual((seen(near), seen(far)), ([oid], []))
        self.assertEqual(self.call('offers', user=near)[0]['area'], [3.16, 101.71])
        self.assertNotIn('address', self.call('offers', user=near)[0])
        self.assertFalse(self.mine(oid, self.seller)['norider'])
        self.later(oid, open=time.time() - api.TURN - 1)
        self.assertEqual(seen(far), [oid])
        self.later(oid, open=time.time() - api.LONELY - 1)
        self.assertTrue(self.mine(oid, self.seller)['norider'])
        # A nearer rider who is busy doesn't hold it back.
        self.call('accept', dict(id=oid), near)
        new = self.cooking()
        self.assertEqual(seen(far), [new])

    def test_problem_and_proof(self):
        rider, second = self.rider(), self.rider()
        oid = self.cooking()
        self.call('accept', dict(id=oid), rider)
        with self.assertRaises(ValueError):
            self.call('problem', dict(id=oid, kind='closed'))
        self.call('problem', dict(id=oid, kind='closed'), rider)
        self.assertEqual(self.call('orders', user=rider), [])
        report = self.call('reports', user=api.ADMIN)[0]
        self.assertEqual((report['kind'], report['about']), ('closed', 'staff'))
        self.call('accept', dict(id=oid), second)
        self.call('update', dict(id=oid, status='Ready'), self.seller)
        self.assertTrue(self.mine(oid, self.seller)['near'])
        self.call('update', dict(id=oid, status='On the way', code=self.mine(oid, self.seller)['code']), second)
        self.assertNotIn('near', self.mine(oid))
        self.call('shift', dict(lat=3.158, lng=101.712), second)
        self.assertTrue(self.mine(oid)['near'])
        self.assertEqual(self.call('problem', dict(id=oid, kind='unreachable'), second)['problem'], 'unreachable')
        with self.assertRaises(ValueError):
            self.call('update', dict(id=oid, status='Cancelled'), self.seller)
        done = self.call('update', dict(id=oid, status='Completed', photo=self.jpeg), second)
        self.assertTrue(done['proof'] and 'problem' not in done)
        for user in (self.user, second, api.ADMIN):
            self.assertEqual(self.call('proof/' + oid, user=user)['photo'], self.jpeg)
        for user in (self.other, self.seller):
            with self.assertRaises(ValueError):
                self.call('proof/' + oid, user=user)
        self.later(oid, created='2026-01-01T00:00:00+00:00')
        api.forget()
        self.assertEqual(self.sql('SELECT * FROM proofs'), [])

    def test_left_at_the_door(self):
        rider = self.rider()
        oid, ref = self.buy(leave=True)
        self.gateway.known[ref][0] = 'paid'
        api.learn('test', ref)
        self.call('update', dict(id=oid, status='Preparing'), self.seller)
        self.call('accept', dict(id=oid), rider)
        self.call('update', dict(id=oid, status='Ready'), self.seller)
        self.call('update', dict(id=oid, status='On the way', code=self.mine(oid, self.seller)['code']), rider)
        with self.assertRaisesRegex(ValueError, 'photo'):
            self.call('update', dict(id=oid, status='Completed'), rider)
        self.call('update', dict(id=oid, status='Completed', photo=self.jpeg), rider)

    def test_apply_help_section(self):
        self.call('apply', dict(shop='Warung Ani', name='Ani', area='Bangsar', phone='0123456789'))
        self.assertEqual(self.call('applies', user=api.ADMIN)[0]['phone'], '+60123456789')
        with self.assertRaises(ValueError):
            self.call('applies')
        self.assertEqual(set(self.call('help')), {'contact', 'customer', 'shop', 'rider', 'privacy', 'terms'})
        self.assertIn(b'Privacy policy', api.policy())
        shop = self.call('menu', dict(shop='burger', item='burger', section='  Mains '), self.seller)
        self.assertEqual(shop['items'][0]['section'], 'Mains')

    def paid(self, **more):
        oid, ref = self.buy(**more)
        self.gateway.known[ref][0] = 'paid'
        api.learn('test', ref)
        return oid, ref

    def test_refund_answer_lost(self):
        oid, _ = self.paid()
        pid, taken = self.call('payments', user=api.ADMIN)[0]['id'], {}

        def refund(ref, sen, key, *_):
            taken[key] = sen
            if len(taken) == 1 and not lost:
                lost.append(key)
                raise TimeoutError
            return True
        lost = []
        self.call('refund', dict(payment=pid, sen=500), api.ADMIN)
        with patch.object(self.gateway, 'refund', refund):
            api.repay()  # Taken, but we never heard.
            self.call('update', dict(id=oid, status='Cancelled'))
            api.repay()
            api.repay()
        self.assertEqual((sum(taken.values()), self.owed()), (4880, [(0, 4880)]))

    def test_repaid_only_by_hand(self):
        oid, _ = self.paid()
        self.call('update', dict(id=oid, status='Cancelled'))
        with self.assertRaisesRegex(ValueError, 'by hand'):
            self.call('repaid', dict(payment=self.call('payments', user=api.ADMIN)[0]['id']), api.ADMIN)
        self.assertEqual(self.owed(), [(4880, 0)])

    def test_odd_answer_stops_nobody(self):
        first, bad = self.buy()
        second, _ = self.buy()
        def state(ref):
            if ref == bad:
                raise AttributeError
            return 'paid', 4880
        with patch.object(self.gateway, 'state', state):
            api.chase()
            self.assertEqual(self.call('paid', dict(id=first))['status'], 'Unpaid')
        self.assertEqual(self.mine(second)['status'], 'Received')
        with patch.object(self.gateway, 'open', side_effect=json.JSONDecodeError('Expecting value', '', 0)):
            with self.assertRaisesRegex(ValueError, 'couldn’t open'):
                self.call('pay', dict(id=first, method='card'))
        # One that is down is asked once, not for every payment.
        self.buy()
        with patch.object(self.gateway, 'state', side_effect=TimeoutError) as asked:
            api.chase()
        self.assertEqual(asked.call_count, 1)

    def test_paid_while_we_were_down(self):
        oid, ref = self.buy()
        self.later(oid, until=time.time() - 60)
        self.sql('UPDATE payments SET at=at-3600')
        self.gateway.known[ref][0] = 'paid'
        with patch.object(api.time, 'sleep', side_effect=KeyboardInterrupt), self.assertRaises(KeyboardInterrupt):
            api.tidy()
        self.assertEqual((self.mine(oid)['status'], self.owed()), ('Received', [(0, 0)]))

    def test_settle_waits_for_the_last_order(self):
        last = (api.now() - timedelta(days=7)).astimezone(timezone.utc).isoformat(timespec='seconds')
        done, going = self.cooking(), self.cooking()
        self.later(done, status='Completed', created=last)
        self.later(going, created=last)
        week = self.call('settle', user=api.ADMIN)[0]
        body = dict(who=week['who'], week=week['week'])
        with self.assertRaisesRegex(ValueError, 'still going'):
            self.call('settle', body, api.ADMIN)
        # Another shop's order doesn't hold this one up.
        self.sql("UPDATE orders SET data=json_set(data,'$.shop','sushi') WHERE json_extract(data,'$.status')!='Completed'")
        self.call('settle', body, api.ADMIN)
        self.sql('DELETE FROM settled')
        self.sql("UPDATE orders SET data=json_set(data,'$.shop','burger')")
        self.call('update', dict(id=going, status='Cancelled', reason='x'), api.ADMIN)
        self.call('settle', body, api.ADMIN)

    def test_weeks_without_the_new_fields(self):
        oid = self.cooking()
        self.sql("UPDATE orders SET data=json_remove(json_set(data,'$.status','Completed'),'$.food','$.fee','$.commission','$.cash','$.method')")
        self.assertEqual(self.call('weeks', user=self.seller)[0]['due'], 0)  # It brought the food and kept the cash.

    def test_cancelled_hides_the_customer(self):
        rider, oid = self.rider(), self.cooking()
        self.call('accept', dict(id=oid), rider)
        self.call('update', dict(id=oid, status='Cancelled', reason='x'), api.ADMIN)
        self.assertFalse({'name', 'phone', 'address', 'note', 'to', 'path'} & set(self.mine(oid, rider)))

    def test_rider_signs_out(self):
        key = str(uuid.uuid4())
        body = dict(phone='0111234567', role='rider', name='Siti', kind='rider')
        self.call('login', dict(body, code=self.code('0111234567')), key)
        self.call('logout', {}, key)
        with self.assertRaises(ValueError):
            self.call('shift', user=key)
        self.assertEqual(self.call('login', dict(body, code=self.code('0111234567')), key)['name'], 'Siti')
        # A rider with only an admin's key could never come back.
        old = self.rider()
        self.call('logout', {}, old)
        self.call('shift', user=old)

    def test_order_while_signing_in(self):
        code, real = self.code('0123456789'), api.path_to

        def slow(*places):
            self.call('login', dict(phone='0123456789', code=code))
            return real(*places)
        with patch.object(api, 'path_to', slow):
            oid = self.call('orders', self.order)['id']
        self.assertEqual(self.mine(oid)['id'], oid)

    def test_problem_goes_to_someone_else(self):
        near, far, oid = self.rider(), self.rider(), self.cooking()
        self.call('shift', dict(lat=3.2, lng=101.75), far)
        self.call('accept', dict(id=oid), near)
        self.call('problem', dict(id=oid, kind='breakdown'), near)
        self.assertEqual([len(self.call('offers', user=u)) for u in (near, far)], [0, 1])

    def test_gone_rider_holds_nothing_back(self):
        near, far, oid = self.rider(), self.rider(), self.cooking()
        self.call('shift', dict(lat=3.2, lng=101.75), far)
        self.call('offers', user=near)
        self.assertEqual(self.call('offers', user=far), [])
        rid = self.call('shift', user=near)['id']
        with patch.dict(api.asked, {rid: time.time() - 61}):
            self.assertEqual(self.call('offers', user=far)[0]['id'], oid)

    def test_nothing_personal_stays(self):
        def send(route, user, **body):
            api.answer('POST /' + route, user, body, None)
        rider = self.rider()
        road = [[3.1 + n / 1e5, 101.7] for n in range(400)]  # Long enough to spill over to other pages of the file.
        with patch.object(api, 'path_to', return_value=dict(km=1.7, road=True, path=road)):
            order = dict(self.order, name='Zulaikha', address='Lorong Rahsia 9', qty=dict(a=2, fries=2),
                         picks=dict(a=dict(dish='burger', note='Zulaikha, no nuts')), note='Zulaikha')
            send('orders', self.user, **order)
        oid = order['id']
        send('update', self.seller, id=oid, status='Preparing')
        send('accept', rider, id=oid)
        send('chat', self.user, id=oid, text='Zulaikha here', message=str(uuid.uuid4()))
        send('chat', rider, id=oid, text='Rahim here', message=str(uuid.uuid4()))
        send('report', self.user, id=oid, who='staff', text='Call Zulaikha')
        send('report', rider, id=oid, who='staff', text='Call Rahim')
        send('apply', self.user, shop='Kedai Zulaikha', name='Zulaikha', area='Bangsar', phone='0123456789')
        send('update', self.seller, id=oid, status='Ready')
        send('update', rider, id=oid, status='On the way', code=self.mine(oid, self.seller)['code'])
        send('update', rider, id=oid, status='Completed', photo=self.jpeg)
        send('erase', rider)
        self.assertEqual([m[0] for m in self.sql("SELECT json_extract(data,'$.text') FROM chat")], ['Zulaikha here'])
        code = self.code('0123456789')
        send('login', self.user, phone='0123456789', code=code)
        send('erase', self.user)
        with open(api.DB, 'rb') as f:
            raw = f.read()
        for word in ('Zulaikha', 'Rahim', 'Lorong Rahsia', '123456789', '3.10399'):
            self.assertNotIn(word.encode(), raw, word)
        self.assertEqual(len(self.call('reports', user=api.ADMIN)), 2)

    def test_many_orders_use_the_indexes(self):
        plans = []

        def plan(sql):
            if sql.startswith('SELECT') and 'FROM orders' in sql:
                plans.append(sql)
        rider = self.rider()
        with closing(api.connect()) as db:
            db.set_trace_callback(plan)
            for route, user in (('orders', self.user), ('orders', self.seller), ('orders', rider), ('offers', rider), ('weeks', self.seller), ('trips', rider)):
                api.handle(db, 'GET /' + route, user, {})
            db.set_trace_callback(None)
            self.assertGreater(len(plans), 6)
            for sql in plans:
                for step in db.execute('EXPLAIN QUERY PLAN ' + sql):
                    self.assertFalse(step[3].startswith('SCAN orders') and 'INDEX' not in step[3], sql)


if __name__ == '__main__':
    unittest.main()
