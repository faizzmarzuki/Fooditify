"""Draws the Foodify illustration family. Run: python3 design/illustrations/build.py

Writes the SVG masters here, vector drawables for Android and asset catalogs for iOS.
The iOS icon PNGs need macOS, which converts them with sips.

Every scene is built from the same rider, people, bag and scooter, so new scenes match.
Only plain shapes and paths: Android Studio's vector importer and Xcode both read them.
Group classes (wheel, bob, steam, float, wave) mark the parts the apps animate.
"""
import json
import re
import subprocess
from pathlib import Path
from xml.etree import ElementTree

OUT = Path(__file__).resolve().parent
MANGO, AMBER, COCOA, INK = '#FFB81C', '#F09A00', '#523700', '#2E1F00'
CREAM, SAND, SAMBAL, BRICK = '#FFF6E0', '#FFE2A0', '#D7371B', '#B52E17'
PANDAN, LEAF, DENIM, WHITE = '#1B7F47', '#5DB37F', '#3E5C8A', '#FFFFFF'
LIGHT, TAN, DEEP = '#F0BE94', '#CF9263', '#8D5A3B'


def p(d, fill='none', stroke=None, w=0):
    s = f' stroke="{stroke}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"' if stroke else ''
    return f'<path d="{d}" fill="{fill}"{s}/>'


def c(x, y, r, fill):
    return f'<circle cx="{x}" cy="{y}" r="{r}" fill="{fill}"/>'


def e(x, y, rx, ry, fill):
    return f'<ellipse cx="{x}" cy="{y}" rx="{rx}" ry="{ry}" fill="{fill}"/>'


def r(x, y, w, h, fill, rx=0):
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}"/>'


def g(body, x=0, y=0, s=1, cls='', turn=0):
    k = f' class="{cls}"' if cls else ''
    t = f' rotate({turn})' if turn else ''
    # Outer group places, inner group animates, so CSS transforms never fight the layout.
    return f'<g transform="translate({x} {y}) scale({s}){t}"><g{k}>{body}</g></g>'


def face(x, y, look=0, happy=True):
    mouth = f'M{x-9+look} {y+9}Q{x+look} {y+21} {x+9+look} {y+9}' if happy else f'M{x-7+look} {y+15}Q{x+look} {y+8} {x+7+look} {y+15}'
    return (c(x-10+look, y-2, 3.2, INK) + c(x+10+look, y-2, 3.2, INK) + p(mouth, 'none', INK, 3)
            + e(x-17+look, y+8, 5, 3.5, '#E8735A') + e(x+17+look, y+8, 5, 3.5, '#E8735A'))


def bag(cls='', smile=True):
    """Paper delivery bag, base centred on 0,0, about 110 wide and 130 tall."""
    b = p('M-22 -126C-22 -160 22 -160 22 -126', 'none', AMBER, 7)
    b += p('M-52 -126L52 -126L58 0L-58 0Z', MANGO) + p('M26 -126L52 -126L58 0L34 0Z', AMBER)
    b += p('M-52 -126L-42 -114L-31 -126L-21 -114L-10 -126L0 -114L10 -126L21 -114L31 -126L42 -114L52 -126L53 -104L-53 -104Z', CREAM)
    b += face(-6, -62, happy=smile)
    return g(b, cls=cls)


def scooter():
    """Side view facing right, wheels resting on y=0."""
    def wheel(x):
        spokes = ''.join(p(d, 'none', '#D9CDB4', 3) for d in ('M-15 0L15 0', 'M0 -15L0 15'))
        return g(c(0, 0, 33, INK) + c(0, 0, 19, '#F3EBDA') + spokes + c(0, 0, 6, COCOA), x, -33, cls='wheel')
    body = p('M82 -84L98 -33', 'none', INK, 10)
    body += p('M-134 -106C-144 -66 -124 -52 -84 -54L-26 -36L62 -36C72 -36 72 -52 60 -54L34 -56C12 -60 6 -82 6 -106Z', SAMBAL)
    body += p('M-26 -36L62 -36C72 -36 72 -52 60 -54L34 -56C20 -58 10 -46 -10 -46Z', BRICK)
    body += p('M50 -38C70 -74 62 -122 78 -156L95 -153C95 -112 104 -78 84 -38Z', SAMBAL)
    body += p('M78 -38C96 -78 88 -112 95 -153C95 -112 104 -78 84 -38Z', BRICK)
    body += p('M60 -44A40 40 0 0 1 134 -42L122 -40A28 28 0 0 0 74 -40Z', SAMBAL)
    body += p('M86 -154L62 -168', 'none', INK, 9) + e(98, -140, 9, 13, CREAM)
    body += r(-130, -121, 142, 17, COCOA, 8) + e(-138, -84, 6, 9, MANGO)
    return wheel(-88), body, wheel(98)


def crate():
    b = r(-186, -214, 92, 94, CREAM, 9) + p('M-112 -214L-103 -214Q-94 -214 -94 -205L-94 -129Q-94 -120 -103 -120L-112 -120Z', SAND)
    return b + r(-186, -214, 92, 15, MANGO, 7) + face(-150, -168) + r(-176, -121, 74, 7, INK)


def rider_on_scooter(shade='#D99A1E'):
    back, body, front = scooter()
    man = p('M-44 -124L20 -114L20 -64', 'none', DENIM, 31) + p('M6 -60Q6 -76 24 -72L46 -58Q50 -48 42 -48L6 -48Z', WHITE)
    man += p('M-76 -112C-82 -162 -64 -212 -30 -213C-6 -213 2 -192 1 -162L-4 -112Z', MANGO)
    man += p('M-78 -138L-2 -138L-3 -124L-77 -124Z', CREAM)
    man += r(-24, -224, 20, 22, TAN, 8) + c(-8, -241, 27, TAN)
    man += c(8, -238, 3.4, INK) + p('M0 -225Q8 -218 14 -227', 'none', INK, 3) + e(-1, -229, 5, 3.5, '#D9694E') + e(20, -237, 5, 5, TAN)
    man += p('M-42 -236C-46 -286 24 -288 24 -250L30 -246Q30 -241 24 -241L-8 -243Q-14 -232 -14 -222L-32 -222Q-41 -226 -42 -236Z', WHITE)
    man += p('M-41 -248C-36 -262 6 -266 23 -254L24 -246L-41 -238Z', SAMBAL)
    man += p('M-28 -186L8 -152L60 -165', 'none', AMBER, 22) + c(64, -167, 10, TAN)
    shadow = e(0, 0, 160, 9, shade)
    return shadow + back + front + g(body + crate() + man, cls='bob')


def person(skin, top, legs=DENIM, hair='short', hands=((-62, -120), (62, -120)), elbows=((-60, -158), (60, -158)),
           shade=INK, extra='', wave=False):
    """Front view, feet on y=0, about 290 tall."""
    o = p('M-18 -104L-20 -14', 'none', legs, 30) + p('M18 -104L20 -14', 'none', legs, 30)
    o += p('M-42 0Q-42 -16 -22 -16L-6 -16L-6 0Z', WHITE) + p('M42 0Q42 -16 22 -16L6 -16L6 0Z', WHITE)
    if hair == 'bun':
        o += c(0, -292, 17, shade)
    if hair == 'long':
        o += p('M-36 -250C-40 -300 40 -300 36 -250L40 -196L-40 -196Z', shade)
    o += p('M-44 -196Q-40 -214 -14 -214L14 -214Q40 -214 44 -196L38 -92L-38 -92Z', top)
    o += r(-11, -230, 22, 24, skin, 9)

    def arm(i):
        sx = -36 if i == 0 else 36
        (ex, ey), (hx, hy) = elbows[i], hands[i]
        a = p(f'M{ex} {ey}L{hx} {hy}', 'none', skin, 17) + p(f'M{sx} -196L{ex} {ey}', 'none', top, 23) + c(hx, hy, 10, skin)
        return g(a, cls='wave') if wave and i == 1 else a
    o += arm(0) + arm(1)
    if hair == 'hijab':
        o += p('M-38 -248C-42 -304 42 -304 38 -248C38 -216 46 -200 34 -186Q0 -168 -34 -186C-46 -200 -38 -216 -38 -248Z', shade)
        o += e(0, -248, 24, 27, skin)
    else:
        o += e(0, -250, 29, 31, skin)
        if hair != 'none':
            o += p('M-31 -250C-38 -296 38 -298 31 -250C28 -266 14 -272 -4 -270C-18 -269 -28 -264 -31 -250Z', shade)
    return o + face(0, -246) + extra


def chef_hat():
    return (p('M-28 -272C-60 -290 -42 -330 -18 -322C-10 -344 22 -342 26 -322C54 -326 56 -286 28 -272Z', WHITE)
            + p('M-29 -284L29 -284L30 -264Q0 -272 -30 -264Z', SAND))


def apron():
    return p('M-24 -188L24 -188L32 -84L-32 -84Z', WHITE) + p('M-16 -140L16 -140L15 -116Q0 -106 -15 -116Z', SAND)


def helmet():
    return (p('M-34 -246C-40 -302 40 -302 34 -246L26 -258L-26 -258Z', WHITE)
            + p('M-34 -254C-32 -272 32 -272 34 -254L30 -256L-30 -256Z', SAMBAL))


def steam(x, y):
    return g(''.join(p(f'M{i*22} 0C{i*22-14} -16 {i*22+14} -28 {i*22} -46', 'none', WHITE, 6) for i in (-1, 0, 1)), x, y, cls='steam')


def palm(x, y, s=1):
    leaves = ''.join(p(f'M0 -130Q{dx*.5} {-130+up} {dx} {-130+dn}Q{dx*.45} {-130+up+24} 0 -130Z', f) for dx, up, dn, f in
                     ((-72, -46, 8, PANDAN), (72, -46, 8, LEAF), (-52, -14, 40, LEAF), (52, -14, 40, PANDAN), (-26, -76, -58, LEAF), (32, -78, -54, PANDAN)))
    return g(p('M-6 0Q4 -70 -4 -130L6 -130Q14 -70 9 0Z', '#A9742F') + leaves, x, y, s)


def cloud(x, y, s=1):
    return g(p('M-60 0C-86 0 -84 -34 -56 -32C-52 -62 -6 -64 0 -38C22 -54 52 -36 44 -18C64 -18 62 0 48 0Z', WHITE), x, y, s, 'float')


def skyline(x, y, s=1, fill='#FFCB57', dark='#FFC03A'):
    def tower(dx):
        t = r(dx-24, -150, 48, 150, fill) + r(dx-20, -198, 40, 50, fill) + r(dx-14, -232, 28, 36, fill)
        t += p(f'M{dx-9} -232L{dx} -262L{dx+9} -232Z', fill) + p(f'M{dx} -262L{dx} -300', 'none', fill, 4)
        return t + r(dx+4, -150, 20, 150, dark) + r(dx+4, -198, 16, 48, dark)
    kl = p('M-176 0L-170 -190L-162 -190L-156 0Z', fill) + e(-166, -196, 25, 15, dark) + p('M-184 -204L-166 -232L-148 -204Z', fill) + p('M-166 -232L-166 -276', 'none', fill, 4)
    blocks = ''.join(r(a, -h, w, h, f) for a, w, h, f in ((-290, 62, 96, fill), (-232, 44, 138, dark), (-126, 50, 104, dark), (102, 56, 128, fill), (154, 48, 88, dark), (204, 66, 150, fill), (268, 52, 104, dark)))
    return g(kl + blocks + tower(-36) + tower(48) + r(-14, -142, 40, 9, dark), x, y, s)


def shopfront(x, y, s=1, open_=True):
    b = r(-150, -210, 300, 210, CREAM, 8) + r(-166, -262, 332, 56, COCOA, 10)
    b += p('M-60 -234Q0 -216 60 -234', 'none', MANGO, 7) + c(-24, -246, 5, MANGO) + c(24, -246, 5, MANGO)
    b += r(-128, -138, 150, 96, '#BFE3EE', 6) + p('M-70 -138L-20 -138L-76 -42L-126 -42Z', '#D8F0F6')
    b += r(42, -146, 82, 146, SAMBAL, 6) + r(54, -132, 58, 62, '#BFE3EE', 4) + c(56, -52, 5, MANGO)
    for i in range(8):
        f = SAMBAL if i % 2 == 0 else WHITE
        x0 = -166 + i*41.5
        b += p(f'M{x0} -206L{x0+41.5} -206L{x0+41.5} -168A20.75 20.75 0 0 1 {x0} -168Z', f)
    b += r(-136, -42, 166, 12, AMBER, 4)
    if open_:
        b += g(p('M-22 -14L0 -30L22 -14', 'none', INK, 3) + r(-38, -14, 76, 34, PANDAN, 7) + face(0, 0), -53, -86, .9, 'float')
    return g(b, x, y, s)


def bowl(x, y, s=1, cls=''):
    b = p('M-84 -58Q-60 -94 -30 -78Q0 -104 32 -78Q62 -92 84 -58Z', '#F6CF6A') + p('M-60 -60Q-40 -82 -18 -62M-10 -60Q14 -88 40 -62', 'none', AMBER, 5)
    b += c(34, -72, 17, WHITE) + c(34, -72, 8, MANGO) + p('M-52 -70Q-44 -92 -26 -84Q-32 -66 -52 -70Z', PANDAN)
    b += p('M-94 -60L94 -60C94 -18 60 0 30 0L-30 0C-60 0 -94 -18 -94 -60Z', SAMBAL) + p('M52 -60L94 -60C94 -18 60 0 30 0L10 0C40 -8 54 -30 52 -60Z', BRICK)
    return g(b + face(-14, -34), x, y, s, cls)


def pin(x, y, s=1, fill=SAMBAL, cls=''):
    return g(p('M0 0C-14 -26 -40 -42 -40 -72A40 40 0 0 1 40 -72C40 -42 14 -26 0 0Z', fill) + c(0, -72, 17, WHITE), x, y, s, cls)


def ground(cx=400, cy=520, rx=340, fill=SAND):
    return e(cx, cy, rx, 34, fill)


def blob(fill=SAND):
    return p('M130 330C90 170 250 70 420 90C610 70 730 190 690 350C680 480 560 520 400 520C250 520 150 470 130 330Z', fill)


def phone_map(x, y, s=1, turn=0):
    b = r(-74, -270, 148, 270, INK, 24) + r(-65, -261, 130, 252, CREAM, 17)
    b += p('M-65 -190L65 -150M-65 -90L65 -110M-24 -261L-10 -9M34 -261L20 -9', 'none', WHITE, 11)
    b += p('M-32 -62L-17 -100L24 -106L30 -160', 'none', SAMBAL, 7) + c(-32, -62, 9, COCOA) + pin(30, -158, .5)
    return g(b, x, y, s, turn=turn)


def confetti():
    spots = ((170, 170, SAMBAL, 20), (250, 110, PANDAN, -30), (340, 150, WHITE, 45), (480, 100, SAMBAL, 10), (560, 160, MANGO, -20), (640, 210, PANDAN, 35), (200, 270, MANGO, 60), (620, 310, SAMBAL, -45), (150, 380, PANDAN, 15), (660, 410, WHITE, 25))
    return ''.join(g(r(-9, -5, 18, 10, f, 3), x, y, 1, 'float', t) for x, y, f, t in spots)


def star(x, y, s, fill=MANGO):
    return g(p('M0 -30L9 -10L30 -8L14 6L19 27L0 16L-19 27L-14 6L-30 -8L-9 -10Z', fill, fill, 6), x, y, s, 'float')


SCENES = {
    # Hero sits on the mango brand ground, so it carries its own background.
    'delivery-hero': (1200, 640, 'A Foodify rider on a red scooter carrying dinner past Kuala Lumpur’s skyline',
        r(0, 0, 1200, 640, MANGO) + c(690, 330, 262, '#FFE9B8') + cloud(180, 130, 1.1) + cloud(1060, 150, .9) + cloud(420, 90, .7)
        + skyline(640, 520, 1.25) + r(0, 520, 1200, 120, COCOA) + r(0, 520, 1200, 14, CREAM)
        + g(''.join(r(40 + i*170, 586, 90, 8, MANGO, 4) for i in range(-1, 9)), cls='road')
        + shopfront(200, 522, 1.02) + palm(420, 524, 1.05) + palm(1130, 524, 1.25) + pin(1000, 500, 1.25, cls='float')
        + g(rider_on_scooter(INK), 700, 582, 1.28)),
    'shop-kitchen': (800, 600, 'A shop owner packing an order beside a steaming wok',
        blob() + r(150, 170, 150, 12, COCOA, 5) + r(168, 118, 34, 52, SAMBAL, 6) + r(212, 130, 30, 40, PANDAN, 6) + r(252, 124, 30, 46, MANGO, 6)
        + g(person(DEEP, SAMBAL, hair='none', hands=((-88, -128), (88, -128)), elbows=((-66, -158), (66, -158)), extra=apron() + chef_hat()), 400, 520, 1.12)
        + r(110, 402, 580, 26, COCOA, 8) + r(130, 428, 540, 96, AMBER, 6) + r(130, 428, 540, 14, '#D98600')
        + p('M166 356L322 356Q314 402 244 402Q174 402 166 356Z', INK) + r(318, 356, 54, 11, INK, 5)
        + p('M180 356Q206 326 240 344Q276 322 308 356Z', '#F6CF6A') + c(222, 346, 9, SAMBAL) + c(262, 344, 9, PANDAN) + steam(244, 322)
        + g(bag(), 556, 403, .98)),
    'doorstep-handover': (800, 600, 'A rider handing a food bag to a smiling customer at the door',
        blob() + r(478, 150, 190, 372, COCOA, 10) + r(492, 164, 162, 358, '#FFD98A', 4) + e(570, 524, 104, 13, SAMBAL)
        + g(person(LIGHT, LEAF, hair='hijab', shade=PANDAN, legs='#7A5A2E', hands=((-86, -150), (60, -118)), elbows=((-62, -150), (62, -156))), 574, 520, 1.12)
        + g(person(TAN, MANGO, hair='none', hands=((-58, -118), (84, -158)), elbows=((-62, -156), (60, -158)), extra=helmet() + r(-43, -150, 86, 13, CREAM)), 268, 520, 1.12)
        + g(bag(), 424, 440, .82, 'float') + palm(120, 522, .85)),
    'empty-bag': (800, 600, 'An empty paper bag wondering what to eat',
        blob() + ground(400, 505, 200, '#FFD37A') + g(bag(smile=False), 400, 505, 2.05)
        + g(c(0, 0, 32, SAMBAL) + p('M0 -30Q4 -46 18 -48', 'none', PANDAN, 6), 206, 262, 1, 'float')
        + g(p('M-42 20L0 -46L42 20Q0 36 -42 20Z', '#F6CF6A') + p('M-42 20Q0 36 42 20L44 29Q0 46 -44 29Z', AMBER) + c(-8, 4, 8, SAMBAL) + c(12, 14, 7, SAMBAL) + c(2, -18, 6, SAMBAL), 604, 236, 1.1, 'float')
        + g(r(-20, -30, 40, 60, WHITE, 6) + r(-20, -6, 40, 36, '#B9703A', 6) + p('M4 -30L14 -58', 'none', SAMBAL, 6), 618, 400, 1.05, 'float')),
    'no-connection': (800, 600, 'A bowl of noodles whose steam looks for a signal',
        blob() + ground(400, 512, 230, '#FFD37A') + bowl(400, 512, 2.0)
        + g(p('M-104 -66Q0 -150 104 -66', 'none', WHITE, 20) + p('M-66 -26Q0 -82 66 -26', 'none', WHITE, 20) + p('M-28 12Q0 -14 28 12', 'none', AMBER, 20), 400, 260, 1, 'float')
        + p('M508 128L300 276', 'none', SAMBAL, 13)),
    'rider-waiting': (800, 600, 'A rider beside a parked scooter waiting for the next delivery',
        blob() + palm(662, 520, 1.3) + ground(400, 520, 300, '#FFD37A') + g(''.join(scooter()) + crate(), 470, 520, 1.12)
        + g(person(DEEP, MANGO, hair='none', hands=((-30, -156), (62, -112)), elbows=((-66, -150), (62, -154)), extra=helmet() + r(-43, -122, 86, 12, CREAM) + r(-46, -186, 25, 42, INK, 5) + r(-43, -183, 19, 34, '#BFE3EE', 3) + c(-30, -150, 9, DEEP)), 212, 520, 1.12)),
    'track-order': (800, 600, 'A phone map leading a delivery to the right door',
        blob() + ground(400, 520, 270, '#FFD37A') + phone_map(400, 520, 1.55) + g(bag(), 600, 520, 1.0, 'float')
        + pin(214, 330, 1.2, cls='float') + g(rider_on_scooter(), 232, 520, .52)),
    'order-delivered': (800, 600, 'A happy food bag surrounded by confetti and stars',
        blob() + confetti() + ground(400, 510, 210, '#FFD37A') + g(bag(cls='bob'), 400, 508, 2.05)
        + star(262, 330, 1.3, SAMBAL) + star(400, 150, 1.6, WHITE) + star(546, 320, 1.3, SAMBAL)),
    'shop-open': (800, 600, 'A friendly corner restaurant open for its first order',
        blob() + palm(170, 522, 1.05) + ground(400, 520, 300, '#FFD37A') + shopfront(414, 520, 1.3)
        + g(bag(), 650, 522, .62)),
    # App icon masters: square and full-bleed, the stores round the corners.
    'icon-customer': (1024, 1024, 'Foodify app icon', r(0, 0, 1024, 1024, MANGO) + g(p('M-22 -126C-22 -160 22 -160 22 -126', 'none', COCOA, 9)
        + p('M-52 -126L52 -126L58 0L-58 0Z', CREAM) + p('M26 -126L52 -126L58 0L34 0Z', SAND) + face(-6, -58), 512, 850, 4.7)),
    'icon-shop': (1024, 1024, 'Foodify Shop app icon', r(0, 0, 1024, 1024, COCOA) + r(212, 420, 600, 400, CREAM, 36) + g(face(0, 0), 512, 660, 6)
        + ''.join(p(f'M{152+i*144} 230L{296+i*144} 230L{296+i*144} 420A72 72 0 0 1 {152+i*144} 420Z', MANGO if i % 2 == 0 else WHITE) for i in range(5))),
    'icon-rider': (1024, 1024, 'Foodify Rider app icon', r(0, 0, 1024, 1024, SAMBAL) + g(e(0, -240, 29, 31, TAN) + face(0, -234)
        + p('M-37 -240C-46 -312 46 -312 37 -240L30 -256L-30 -256Z', WHITE) + p('M-37 -254C-34 -276 34 -276 37 -254L31 -254L-31 -254Z', MANGO), 512, 2170, 6.4)),
}

ROOT = OUT.parents[1]
DRAWABLE = ROOT / 'android/core/src/main/res/drawable'
ART = ROOT / 'ios/Core/Art.xcassets'


def oval(x, y, rx, ry):
    return f'M{x-rx} {y}A{rx} {ry} 0 1 0 {x+rx} {y}A{rx} {ry} 0 1 0 {x-rx} {y}Z'


def drawable(node, icon=False):
    """One SVG element as Android vector drawable markup."""
    tag, a = node.tag.split('}')[1], node.attrib
    n = {k: float(v) for k, v in a.items() if re.fullmatch(r'-?[\d.]+', v)}
    if tag in ('g', 'svg'):
        body = ''.join(drawable(k) for k in list(node)[1 if icon else 0:])
        if icon:
            # Launchers crop to the middle, so shrink the subject into the safe area.
            return f'<group android:pivotX="512" android:pivotY="512" android:scaleX="0.68" android:scaleY="0.68">{body}</group>'
        t = {k: v.split() for k, v in re.findall(r'(\w+)\(([^)]*)\)', a.get('transform', ''))}
        if not t:
            return body
        x, y = t['translate']
        turn = f' android:rotation="{t["rotate"][0]}"' if 'rotate' in t else ''
        size = t['scale'][0]
        return f'<group android:translateX="{x}" android:translateY="{y}" android:scaleX="{size}" android:scaleY="{size}"{turn}>{body}</group>'
    if tag == 'path':
        d = a['d']
    elif tag == 'circle':
        d = oval(n['cx'], n['cy'], n['r'], n['r'])
    elif tag == 'ellipse':
        d = oval(n['cx'], n['cy'], n['rx'], n['ry'])
    else:
        x, y, w, h, q = (n[k] for k in ('x', 'y', 'width', 'height', 'rx'))
        q = min(q, w/2, h/2)
        arc = f'a{q} {q} 0 0 1 ' if q else 'l'
        d = f'M{x+q} {y}h{w-2*q}{arc}{q} {q}v{h-2*q}{arc}{-q} {q}h{2*q-w}{arc}{-q} {-q}v{2*q-h}{arc}{q} {-q}Z'
    paint = '' if a['fill'] == 'none' else f' android:fillColor="{a["fill"]}"'
    if 'stroke' in a:
        paint += f' android:strokeColor="{a["stroke"]}" android:strokeWidth="{a["stroke-width"]}" android:strokeLineCap="round" android:strokeLineJoin="round"'
    return f'<path android:pathData="{d}"{paint}/>'


def export(name, w, h, svg):
    icon = name.startswith('icon-')
    wide, high = (108, 108) if icon else (320, round(320*h/w))
    DRAWABLE.mkdir(parents=True, exist_ok=True)
    (DRAWABLE / (name.replace('-', '_') + '.xml')).write_text(
        f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{wide}dp" android:height="{high}dp" '
        f'android:viewportWidth="{w}" android:viewportHeight="{h}">{drawable(ElementTree.fromstring(svg), icon)}</vector>\n')
    info = {'author': 'xcode', 'version': 1}
    if icon:
        app = ROOT / 'ios' / name[5:].capitalize() / 'Assets.xcassets'
        folder, image = app / 'AppIcon.appiconset', {'filename': 'Icon.png', 'idiom': 'universal', 'platform': 'ios', 'size': '1024x1024'}
        catalog, extra = app, {}
    else:
        folder, image = ART / f'{name}.imageset', {'filename': f'{name}.svg', 'idiom': 'universal'}
        catalog, extra = ART, {'properties': {'preserves-vector-representation': True}}
    folder.mkdir(parents=True, exist_ok=True)
    (catalog / 'Contents.json').write_text(json.dumps({'info': info}) + '\n')
    (folder / 'Contents.json').write_text(json.dumps({'images': [image], 'info': info, **extra}) + '\n')
    if icon:
        # By way of JPEG, which drops the alpha channel the App Store rejects.
        flat = folder / 'Icon.jpg'
        for kind, source, target in (('jpeg', OUT / f'{name}.svg', flat), ('png', flat, folder / 'Icon.png')):
            subprocess.run(['sips', '-s', 'format', kind, '-s', 'formatOptions', '100', source, '--out', target], check=True, capture_output=True)
        flat.unlink()
    else:
        (folder / f'{name}.svg').write_text(svg)


if __name__ == '__main__':
    for name, (w, h, title, body) in SCENES.items():
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" role="img" aria-label="{title}">{body}</svg>\n'
        ElementTree.fromstring(svg)
        (OUT / f'{name}.svg').write_text(svg)
        export(name, w, h, svg)
    print(len(SCENES), 'drawings written to', OUT)
