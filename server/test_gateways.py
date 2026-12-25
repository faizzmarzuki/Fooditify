import hashlib
import hmac
import io
import json
import os
import subprocess
import sys
import time
import unittest
import urllib.error
import urllib.parse
from unittest.mock import patch

import payments


class Gateways(unittest.TestCase):
    """Against the requests and answers in each provider's documentation, not the real services."""

    def setUp(self):
        self.sent, self.answers = [], {}
        swap = patch('urllib.request.urlopen', self.reply)
        swap.start()
        self.addCleanup(swap.stop)

    def reply(self, request, timeout):
        body = request.data and request.data.decode()
        if body and 'form' in request.headers['Content-type']:
            body = dict(urllib.parse.parse_qsl(body))
        self.sent.append((request.get_method(), request.full_url, json.loads(body) if isinstance(body, str) else body, request.headers))
        answer = self.answers[request.full_url.rsplit('/v1/', 1)[1]]
        if isinstance(answer, int):
            raise urllib.error.HTTPError(request.full_url, answer, 'no', {}, io.BytesIO(b'{}'))
        return io.BytesIO(json.dumps(answer).encode())

    def test_stripe(self):
        g = payments.Stripe('sk', 'whsec_x')
        self.answers['checkout/sessions'] = dict(id='cs_1', url='https://checkout.stripe.com/1')
        self.assertEqual(g.open('p1', 4880, 'https://x/done'), ('cs_1', 'https://checkout.stripe.com/1'))
        _, _, body, headers = self.sent[0]
        self.assertEqual((body['line_items[0][price_data][unit_amount]'], body['line_items[0][price_data][currency]'], headers['Idempotency-key'],
                          headers['Authorization']), ('4880', 'myr', 'p1', 'Basic c2s6'))
        page = dict(status='complete', payment_status='unpaid', currency='myr', amount_total=4880, payment_intent='pi_1')
        for change, want in ((dict(), ('open', 0)), (dict(payment_status='paid'), ('paid', 4880)), (dict(status='expired'), ('failed', 0)),
                             (dict(payment_status='paid', currency='usd'), ('open', 0))):
            self.answers['checkout/sessions/cs_1'] = dict(page, **change)
            self.assertEqual(g.state('cs_1'), want)
        self.answers['refunds'] = dict(id='re_1')
        self.assertTrue(g.refund('cs_1', 500, 'k', 0))
        self.assertEqual(self.sent[-1][2], dict(payment_intent='pi_1', amount='500', reason='requested_by_customer'))
        self.answers['refunds'] = dict(id='re_1', status='failed')
        self.assertFalse(g.refund('cs_1', 500, 'k', 0))
        self.answers['refunds'] = 400
        self.assertFalse(g.refund('cs_1', 500, 'k', 0))
        self.answers['refunds'] = 503
        with self.assertRaises(OSError):
            g.refund('cs_1', 500, 'k', 0)

        raw = json.dumps(dict(type='checkout.session.completed', data=dict(object=dict(id='cs_1')))).encode()
        def sign(at, secret='whsec_x'):
            return {'Stripe-Signature': f't={at},v1=old,v1=' + hmac.new(secret.encode(), f'{at}.'.encode() + raw, hashlib.sha256).hexdigest()}
        now = int(time.time())
        self.assertEqual(g.heard(sign(now), raw), 'cs_1')
        for headers, body in ((sign(now - 301), raw), (sign(now, 'other'), raw), (sign(now), raw + b' '), ({}, raw), ({'Stripe-Signature': 'v1=a'}, raw)):
            with self.assertRaises(ValueError):
                g.heard(headers, body)

    def test_curlec(self):
        g = payments.Curlec('id', 'pw', 'hook')
        self.answers['payment_links/'] = dict(id='plink_1', short_url='https://rzp.io/1')
        self.assertEqual(g.open('p1', 4880, 'https://x/done'), ('plink_1', 'https://rzp.io/1'))
        body = self.sent[0][2]
        self.assertEqual((body['amount'], body['currency'], body['accept_partial'], body['reference_id']), (4880, 'MYR', False, 'p1'))
        self.assertGreater(body['expire_by'], time.time() + 900)
        for status, want in (('created', ('open', 0)), ('paid', ('paid', 4880)), ('expired', ('failed', 0)), ('cancelled', ('failed', 0))):
            self.answers['payment_links/plink_1'] = dict(status=status, currency='MYR', amount_paid=4880, payments=[dict(payment_id='pay_1')])
            self.assertEqual(g.state('plink_1'), want)
        self.answers['payments/pay_1/refund'] = dict(id='rfnd_1')
        self.assertTrue(g.refund('plink_1', 500, 'key-0123456', 0))
        self.assertEqual((self.sent[-1][2], self.sent[-1][3]['X-refund-idempotency']), (dict(amount=500), 'key-0123456'))
        raw = json.dumps(dict(event='payment_link.paid', payload=dict(payment_link=dict(entity=dict(id='plink_1'))))).encode()
        good = {'X-Razorpay-Signature': hmac.new(b'hook', raw, hashlib.sha256).hexdigest()}
        self.assertEqual(g.heard(good, raw), 'plink_1')
        for headers, body in ((good, raw + b' '), ({}, raw)):
            with self.assertRaises(ValueError):
                g.heard(headers, body)

    def test_hitpay(self):
        g = payments.HitPay('key', 'salt', 'sandbox')
        self.answers['payment-requests'] = dict(id='r1', url='https://securecheckout.sandbox.hit-pay.com/r1')
        self.assertEqual(g.open('p1', 4805, 'https://x/done')[0], 'r1')
        self.assertTrue(self.sent[0][1].startswith('https://api.sandbox.hit-pay.com/v1/'))
        self.assertEqual(self.sent[0][2]['amount'], '48.05')
        self.answers['payment-requests/r1'] = dict(status='completed', currency='myr', amount='48.05', payments=[
            dict(id='a', status='failed'), dict(id='b', status='succeeded')])
        self.assertEqual(g.state('r1'), ('paid', 4805))
        self.answers['refund'] = {}
        self.assertTrue(g.refund('r1', 4805, 'k', 0))
        self.assertEqual(self.sent[-1][2], dict(payment_id='b', amount=48.05))
        # After part went back it has another status, and the rest can still go back.
        page = self.answers['payment-requests/r1']
        page['payments'][1].update(status='partially_refunded', refunded_amount='5.00')
        self.assertTrue(g.refund('r1', 4305, 'k', 500))
        self.assertEqual(self.sent[-1][2]['amount'], 43.05)
        # The answer to that got lost, but the money went.
        page['payments'][1].update(status='refunded', refunded_amount='48.05')
        sent = len(self.sent)
        self.assertTrue(g.refund('r1', 4305, 'k', 500))
        self.assertEqual(len(self.sent), sent + 1)  # Only looked.
        page['payments'] = []
        self.assertFalse(g.refund('r1', 4805, 'k', 0))
        self.answers['payment-requests/r1'] = dict(page, amount='1,048.05')
        self.assertEqual(g.state('r1'), ('paid', 104805))
        self.answers['payment-requests/r1'] = 404
        self.assertEqual(g.state('r1'), ('failed', 0))
        self.answers['payment-requests/r1'] = {}
        g.close('r1')
        self.assertEqual(self.sent[-1][0], 'DELETE')
        raw = json.dumps(dict(id='r1', reference_number='p1')).encode()
        self.assertEqual(g.heard({'Hitpay-Signature': hmac.new(b'salt', raw, hashlib.sha256).hexdigest()}, raw), 'r1')
        with self.assertRaises(ValueError):
            g.heard({'Hitpay-Signature': ''}, raw)

    def test_which_gateway(self):
        s, c, h = payments.Stripe('a', 'b'), payments.Curlec('a', 'b', 'c'), payments.HitPay('a', 'b')
        for have, want in (([s, c, h], ['stripe', 'curlec', 'curlec', 'curlec']), ([s], ['stripe'] * 3), ([h], ['hitpay'] * 4), ([], [])):
            with patch.object(payments, 'GATEWAYS', have):
                self.assertEqual([g.name for g in payments.offered().values()], want)

    def test_start_up(self):
        def names(**env):
            done = subprocess.run([sys.executable, '-c', 'import payments;print([g.name for g in payments.GATEWAYS])'], capture_output=True, text=True,
                                  cwd=os.path.dirname(payments.__file__), env=dict(PATH=os.environ['PATH'], **env))
            return done.stdout.strip() if not done.returncode else done.stderr
        self.assertEqual(names(), '[]')
        self.assertEqual(names(FOODIFY_PAY='test'), "['test']")
        self.assertIn('FOODIFY_URL', names(FOODIFY_STRIPE='a:b'))
        # The test page can never sit next to a real gateway.
        self.assertEqual(names(FOODIFY_STRIPE='a:b', FOODIFY_CURLEC='a:b:c', FOODIFY_PAY='test', FOODIFY_URL='https://x'), "['stripe', 'curlec']")


if __name__ == '__main__':
    unittest.main()
