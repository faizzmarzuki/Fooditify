"""Payment gateways. Customers pay on the provider's own page, so card numbers never reach our apps or server.

Each gateway has a `name`, the `methods` it takes with what to call them, and these calls. Amounts are in sen.
  open(pid, sen, back) -> (ref, url)     starts a payment. pid is ours and never used twice.
  state(ref) -> ('open' | 'paid' | 'failed', sen)     asks the provider, never the customer's phone.
  close(ref)                             stops a page we no longer want paid.
  heard(headers, raw) -> ref or None     the payment a webhook is about, or ValueError when its signature is wrong.
  refund(ref, sen, key, before) -> bool  gives back sen, after `before` was given back already.
                                         False when a person must do it in the provider's dashboard.

Sources for every request are in design/RESEARCH.md.
"""
import base64
import hashlib
import hmac
import json
import os
import time
import urllib.error
import urllib.parse
import urllib.request

NAMES = dict(card='Card', fpx='Online banking (FPX)', wallet='E-wallet', duitnow='DuitNow QR')
# Where phones and providers reach this server, for example https://api.example.com. Real gateways need it.
URL = os.getenv('FOODIFY_URL', '').rstrip('/')


def call(url, headers, data=None, form=False, verb=None):
    if data is not None:
        data = urllib.parse.urlencode(data).encode() if form else json.dumps(data).encode()
        headers = dict(headers, **{'Content-Type': 'application/x-www-form-urlencoded' if form else 'application/json'})
    with urllib.request.urlopen(urllib.request.Request(url, data, headers, method=verb), timeout=10) as reply:
        return json.loads(reply.read() or b'{}')


def signed(secret, message, given):
    want = hmac.new(secret.encode(), message, hashlib.sha256).hexdigest()
    return any(hmac.compare_digest(want, g) for g in given)


def basic(user, password=''):
    return {'Authorization': 'Basic ' + base64.b64encode(f'{user}:{password}'.encode()).decode()}


def told(send):
    """Whether a refund was taken. A provider that refuses it will refuse it again, so then a person has to look."""
    # shortcut: a bank can still bounce a refund days later, listen for the refund events once there are real ones
    try:
        return send().get('status') not in ('failed', 'canceled')
    except urllib.error.HTTPError as e:
        if e.code in (408, 409, 429) or e.code >= 500:
            raise
        print('Refund refused:', e.code, e.read()[:300], flush=True)
        return False


class Stripe:
    """Which methods its page shows is set in the Stripe dashboard."""
    name, api = 'stripe', 'https://api.stripe.com/v1'
    methods = dict(card='Visa, Mastercard, Apple Pay or Google Pay', fpx='Any Malaysian bank', wallet='GrabPay')

    def __init__(self, key, secret):
        self.auth, self.secret = basic(key), secret

    def open(self, pid, sen, back):
        page = call(self.api + '/checkout/sessions', dict(self.auth, **{'Idempotency-Key': pid}), {
            'mode': 'payment', 'success_url': back, 'cancel_url': back, 'client_reference_id': pid, 'expires_at': int(time.time()) + 1860,
            'line_items[0][quantity]': 1, 'line_items[0][price_data][currency]': 'myr', 'line_items[0][price_data][unit_amount]': sen,
            'line_items[0][price_data][product_data][name]': 'Foodify order'}, form=True)
        return page['id'], page['url']

    def get(self, ref):
        return call(f'{self.api}/checkout/sessions/{ref}', self.auth)

    def state(self, ref):
        page = self.get(ref)
        # Complete only means the customer finished. The bank may still be deciding.
        if page['payment_status'] == 'paid' and page['currency'] == 'myr':
            return 'paid', page['amount_total']
        return 'failed' if page['status'] == 'expired' else 'open', 0

    def close(self, ref):
        call(f'{self.api}/checkout/sessions/{ref}/expire', self.auth, {}, form=True)

    def heard(self, headers, raw):
        parts = [p.split('=', 1) for p in headers.get('Stripe-Signature', '').split(',') if '=' in p]
        at = next((v for k, v in parts if k == 't'), '')
        if not at.isdigit() or abs(time.time() - int(at)) > 300 or not signed(self.secret, at.encode() + b'.' + raw, [v for k, v in parts if k == 'v1']):
            raise ValueError('Bad signature')
        event = json.loads(raw)
        return event['data']['object']['id'] if event['type'].startswith('checkout.session.') else None

    def refund(self, ref, sen, key, before):
        paid = self.get(ref)['payment_intent']
        return told(lambda: call(self.api + '/refunds', dict(self.auth, **{'Idempotency-Key': key}), dict(
            payment_intent=paid, amount=sen, reason='requested_by_customer'), form=True))


class Curlec:
    """Curlec by Razorpay, with payment links. The page lets the customer pick the bank or wallet."""
    name, api = 'curlec', 'https://api.razorpay.com/v1'
    methods = dict(fpx='Any Malaysian bank', wallet='Touch ’n Go, GrabPay, Boost or ShopeePay', duitnow='Scan with any bank or wallet app',
                   card='Visa or Mastercard')

    def __init__(self, key, password, secret):
        self.auth, self.secret = basic(key, password), secret

    def open(self, pid, sen, back):
        link = call(self.api + '/payment_links/', self.auth, dict(
            amount=sen, currency='MYR', accept_partial=False, reference_id=pid, description='Foodify order', expire_by=int(time.time()) + 1200,
            callback_url=back, callback_method='get', notify=dict(sms=False, email=False), reminder_enable=False))
        return link['id'], link['short_url']

    def get(self, ref):
        return call(f'{self.api}/payment_links/{ref}', self.auth)

    def state(self, ref):
        link = self.get(ref)
        if link['status'] == 'paid' and link['currency'] == 'MYR':
            return 'paid', link['amount_paid']
        return 'failed' if link['status'] in ('expired', 'cancelled') else 'open', 0

    def close(self, ref):
        call(f'{self.api}/payment_links/{ref}/cancel', self.auth, {})

    def heard(self, headers, raw):
        if not signed(self.secret, raw, [headers.get('X-Razorpay-Signature', '')]):
            raise ValueError('Bad signature')
        link = json.loads(raw)['payload'].get('payment_link')
        return link and link['entity']['id']

    def refund(self, ref, sen, key, before):
        paid = self.get(ref)['payments'][0]['payment_id']
        return told(lambda: call(f'{self.api}/payments/{paid}/refund', dict(self.auth, **{'X-Refund-Idempotency': key}), dict(amount=sen)))


class HitPay:
    """Has a sandbox that plays DuitNow QR, which Curlec's does not."""
    name = 'hitpay'
    methods = dict(card='Visa or Mastercard', fpx='Any Malaysian bank', wallet='Touch ’n Go, GrabPay or ShopeePay', duitnow='Scan with any bank or wallet app')

    def __init__(self, key, secret, sandbox=''):
        self.api = f"https://api.{'sandbox.' if sandbox else ''}hit-pay.com/v1"
        self.auth, self.secret = {'X-BUSINESS-API-KEY': key, 'X-Requested-With': 'XMLHttpRequest'}, secret

    def open(self, pid, sen, back):
        page = call(self.api + '/payment-requests', self.auth, dict(
            amount=f'{sen // 100}.{sen % 100:02}', currency='MYR', reference_number=pid, redirect_url=back, expires_after='30 mins'), form=True)
        return page['id'], page['url']

    def get(self, ref):
        return call(f'{self.api}/payment-requests/{ref}', self.auth)

    def sen(self, amount):
        return round(float(str(amount or 0).replace(',', '')) * 100)

    def state(self, ref):
        try:
            page = self.get(ref)
        except urllib.error.HTTPError as e:
            if e.code != 404:
                raise
            return 'failed', 0  # Gone, because we closed it.
        if page['status'] == 'completed' and page['currency'].upper() == 'MYR':
            return 'paid', self.sen(page['amount'])
        return 'failed' if page['status'] in ('failed', 'expired', 'canceled', 'inactive') else 'open', 0

    def close(self, ref):
        call(f'{self.api}/payment-requests/{ref}', self.auth, verb='DELETE')

    def heard(self, headers, raw):
        if not signed(self.secret, raw, [headers.get('Hitpay-Signature', '')]):
            raise ValueError('Bad signature')
        event = json.loads(raw)
        return event['id'] if 'payments' in event or 'reference_number' in event else None

    def refund(self, ref, sen, key, before):
        paid = next((p for p in self.get(ref)['payments'] if p['status'] in ('succeeded', 'partially_refunded', 'refunded')), None)
        # HitPay doesn't honour the key everywhere yet, so see whether an earlier try got through.
        if paid and self.sen(paid.get('refunded_amount')) >= before + sen:
            return True
        return bool(paid) and told(lambda: call(self.api + '/refund', dict(self.auth, **{'Idempotency-Key': key}), dict(
            payment_id=paid['id'], amount=sen / 100)))


class Test:
    """A stand-in page for trying the apps without an account. No money moves."""
    name, known = 'test', {}
    methods = {m: 'Test only. No money moves.' for m in NAMES}

    def open(self, pid, sen, back):
        self.known[pid] = ['open', sen]
        return pid, f'{URL}/pay/{pid}'

    def state(self, ref):
        return tuple(self.known.get(ref, ('failed', 0)))

    def close(self, ref):
        self.known[ref] = ['failed', 0]

    def heard(self, headers, raw):
        raise ValueError('Test payments have no webhook')

    def refund(self, ref, sen, key, before):
        return True

    def page(self, ref):
        state, sen = self.state(ref)
        head = '<!doctype html><meta charset=utf-8><meta name=viewport content="width=device-width"><title>Test payment</title>' \
               '<style>body{font:18px/1.5 system-ui;color:#1a1917;max-width:420px;margin:40px auto;padding:0 20px}button{font:inherit;font-weight:600;' \
               'width:100%;padding:16px;margin:6px 0;border:0;border-radius:16px;background:#ffb81c;color:inherit}form+form button{background:#eeece8}</style>'
        if state != 'open':
            return (head + '<h1>This payment is over</h1><p>Go back to Foodify.').encode()
        return (head + f'<h1>Test payment</h1><h2>RM {sen / 100:.2f}</h2><p>This page stands in for a real bank or wallet. No money moves.'
                f'<form method=post action="/pay/{ref}/paid"><button>Pay</button></form>'
                f'<form method=post action="/pay/{ref}/failed"><button>Let it fail</button></form>').encode()


def ready():
    """The gateways with keys, best first. Keys look like key:secret and never go in the repository."""
    kinds = dict(FOODIFY_STRIPE=Stripe, FOODIFY_CURLEC=Curlec, FOODIFY_HITPAY=HitPay)
    found = [kind(*os.environ[k].split(':')) for k, kind in kinds.items() if os.getenv(k)]
    if found and not URL.startswith('https://'):
        raise SystemExit('Set FOODIFY_URL to the https:// address of this server, so customers can come back from the payment page.')
    return found or ([Test()] if os.getenv('FOODIFY_PAY') == 'test' else [])


GATEWAYS = ready()


def offered():
    """Each way to pay online now, with the gateway that takes it. Stripe has more for cards, the others more for the rest."""
    best = lambda m: sorted((g for g in GATEWAYS if m in g.methods), key=lambda g: g.name == 'stripe' and m != 'card')
    return {m: best(m)[0] for m in NAMES if best(m)}


def named(name):
    gateway = next((g for g in GATEWAYS if g.name == name), None)
    if not gateway:
        raise ValueError('This way to pay is not set up')
    return gateway
