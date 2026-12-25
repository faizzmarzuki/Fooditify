"""Draws the Foodify illustration family. Run: python3 design/illustrations/build.py

Writes the SVG masters here, vector drawables for Android and asset catalogs for iOS.
Name one or more scenes to draw only those: python3 design/illustrations/build.py welcome payment
App icons are only written when named, from their hand-drawn masters: icon-customer icon-shop icon-rider.
Their iOS PNGs need macOS, which converts them with sips.

Every scene is built from the same cast, bag, scooter and food in kit.py, so new scenes match.
motion.py says how each scene moves. Add --check to see that the motion files both apps share are current.
Only plain shapes, paths and clip paths: Android vector drawables and Xcode both read them.
Group classes (wheel, bob, steam, float, road) mark the parts design/index.html animates.
"""
import json
import re
import subprocess
import sys
from xml.etree import ElementTree
from pathlib import Path

sys.dont_write_bytecode = True
from kit import *
from motion import SCENES as MOTION, TILES

OUT = Path(__file__).resolve().parent

# --- The cast ---------------------------------------------------------------------------

BLACK = ('#6B5F58', '#453B36', INK)
KHAKI = (SAND, '#C9A46A', '#A07F48')
JACKET = dict(top=(HONEY, MANGO, AMBER), wear='jacket', sleeve=1)
AMIR = dict(name='amir', skin=TAN, hair='helmet', **JACKET)
SITI = dict(name='siti', skin=LIGHT, hair='helmet', veil=(SKY, DENIM, NAVY), slim=True, legs=BLACK, far='#1C1614', **JACKET)
MEI = dict(name='mei', skin=LIGHT, hair='bob', top=(CREAM, CORAL, SAMBAL), wear='stripe', slim=True)
AISYAH = dict(name='aisyah', skin=TAN, hair='', veil=(MINT, LEAF, PANDAN), top=('#FFD9CC', CORAL, SAMBAL), wear='kurung', sleeve=.93, slim=True, legs=(CORAL, SAMBAL, BRICK), shoes=(SAND, '#A9763C', BARK))
RAVI = dict(name='ravi', skin=DEEP, hair='curly', beard=True, top=(MINT, '#2F9A8F', '#1D6E68'), wear='batik', sleeve=.42, legs=KHAKI, far='#86683A')
UNCLE = dict(name='uncle', skin=LIGHT, hair='grey', top=('#F2F8FC', '#CFE3F2', '#A6C4DD'), towel=True, apron=(SKY, DENIM, NAVY), sleeve=.4, legs=BLACK, far='#1C1614')
MAKCIK = dict(name='makcik', skin=BROWN, hair='', veil=(HONEY, MANGO, AMBER), top=(MINT, PANDAN, FOREST), sleeve=.93, slim=True, apron=(WHITE, CREAM, OAT), legs=BLACK, far='#1C1614')
RAJU = dict(name='raju', skin=BROWN, hair='short', band=(CREAM, SAMBAL, BRICK), top=('#DDF2E3', '#A9DBB8', '#7DBF95'), sleeve=.42, apron=(SKY, DENIM, NAVY), legs=BLACK, far='#1C1614')

# Arms: elbow, wrist, hand, then the hand's own angle and thumb-down.
REST, REST2 = ((-50, -214), (-42, -152), 'fist'), ((48, -216), (54, -154), 'fist')
WAVE = ((66, -240), (86, -300), 'open', -78)
HIP = ((-62, -218), (-28, -184), 'fist')
SEAT = ((58, -76), (54, -18), (72, -78), (82, -18))

# --- Backdrops --------------------------------------------------------------------------


def ground(x, y, rx, ry=None, o=.16):
    """Shade under a scene, kept on its floor."""
    return clip(BLOB, shadow(x, y, rx, ry, o))


def outdoors(x=400, s=1, line=452, sky='', **k):
    return stage(skyline(x, line+4, s) + sky + p(f'M0 {line-14}C120 {line-44} 220 {line-34} 330 {line-12}C470 {line-40} 620 {line-44} 800 {line-10}L800 {line+20}L0 {line+20}Z', '#F0C878'), line=line, **k)


def room(on='', line=462):
    """An indoor wall with a dado and a tiled floor."""
    tiles = ''.join(p(f'M{400+(a-400)*1.0} {line}L{n(400+(a-400)*1.7)} 600', 'none', DUSK, 3) for a in range(0, 900, 80)) + p(f'M0 {line+34}L800 {line+34}M0 {line+76}L800 {line+76}', 'none', DUSK, 3)
    return stage(r(0, line-92, 800, 92, HAZE) + r(0, line-98, 800, 8, DUSK) + r(0, line-8, 800, 8, DUSK) + on, line=line) + clip(BLOB, tiles)


def window(x, y, w=150, h=150):
    b = box(x, y, w, h, 6)
    return p(box(x-9, y-9, w+18, h+18, 8), CREAM) + p(b, GLASS) + clip(b, g(skyline(0, 0, .5, '#9CCBDB', '#AFD8E4', '#C9E7EF'), x+w*.55, y+h+6) + p(f'M{x} {y+h*.5}L{x+w*.45} {y}L{x+w*.7} {y}L{x} {y+h*.8}Z', WHITE, o=.4)) + p(f'M{x+w/2} {y}V{y+h}M{x} {y+h/2}H{x+w}', 'none', CREAM, 7) + r(x-16, y+h+6, w+32, 11, OAT, 4)


def tiles(y0=130, y1=400):
    """Patterned kitchen tiles."""
    b = ''.join(r(x, y, 50, 50, CREAM if (x//54+y//54) % 2 else '#FFF1D3', 3) for y in range(y0, y1, 54) for x in range(48, 760, 54))
    return b + ''.join(bloom(x+25, y+25, .8, '#F8D08A', '#F3B95A') for y in range(y0, y1, 54) for x in range(48, 760, 54) if (x//54+y//54) % 4 == 0)


def bubble(x, y, rad, body, tail=()):
    return part(f'bubble{x}', g(c(3, 5, rad, DUSK) + c(0, 0, rad, WHITE) + body, x, y, 1, 'float'), x, y) + ''.join(c(a, b, q, WHITE) for a, b, q in tail)


def door(x, y, s=1, open_=True):
    b = r(-94, -372, 188, 372, BARK, 8) + r(-88, -366, 176, 366, '#A9763C', 5)
    if open_:
        b += r(-76, -354, 152, 354, '#FFD27A') + p('M-76 -354L76 -354L76 -300L-76 -260Z', '#FFE3A3') + r(-76, -40, 152, 40, '#EFB54E')
        b += form('M-76 -354L-112 -376L-112 14L-76 0Z', PANDAN, FOREST, -6, 0, p('M-103 -340L-84 -328L-84 -200L-103 -200ZM-103 -180L-84 -180L-84 -40L-103 -34Z', LEAF))
    else:
        b += form(box(-76, -354, 152, 354, 2), PANDAN, FOREST, -9, -4, ''.join(form(box(a, b_, 56, h, 3), LEAF, '#2F8F57', -3, -3) for a in (-64, 6) for b_, h in ((-338, 130), (-192, 60), (-114, 100)))) + form(oval(58, -166, 8, 8), HONEY, AMBER, -2, -2)
    return g(b, x, y, s)


def slippers(x, y, fill=SAMBAL, dark=BRICK, s=1):
    one = form('M-20 0C-20 -8 -4 -9 8 -8C22 -7 26 0 18 3C4 6 -20 6 -20 0Z', fill, dark, -2, -2) + p('M-2 -3L8 -9L12 0', 'none', CREAM, 3)
    return g(one + g(one, 12, 14), x, y, s)


def burst(x, y, r0, r1, spots, fill=AMBER, w=6):
    return part('burst', p(''.join(f'M{n(x+r0*math.cos(math.radians(a)))} {n(y+r0*math.sin(math.radians(a)))}L{n(x+r1*math.cos(math.radians(a)))} {n(y+r1*math.sin(math.radians(a)))}' for a in spots), 'none', fill, w), x, y)


def confetti():
    spots = ((150, 190, SAMBAL, 20), (232, 118, LEAF, -30), (330, 92, WHITE, 45), (470, 86, CORAL, 10), (566, 120, MANGO, -20), (650, 190, LEAF, 35), (120, 300, MANGO, 60), (690, 300, SAMBAL, -45), (282, 168, HONEY, 15), (610, 250, WHITE, 70), (196, 256, DENIM, -12))
    return ''.join(part(f'bit{i}', g(r(-10, -5, 20, 10, f, 3), x, y, 1, 'float', t), x, y) for i, (x, y, f, t) in enumerate(spots))


def orange(x, y, s=1):
    return part(f'orange{x}', g(form(oval(0, 0, 27, 27), '#FF9A2E', '#DE7410', -5, -5, p('M-16 -6C-15 -13 -11 -17 -5 -18', 'none', '#FFC078', 4)) + p('M0 -25C4 -40 18 -42 26 -36C20 -24 8 -22 0 -25Z', PANDAN), x, y, s), x, y)


def bun(x, y, s=1):
    return g(form('M-34 0C-42 -30 -18 -40 0 -40C18 -40 42 -30 34 0C16 6 -16 6 -34 0Z', '#F1B765', '#D28F3C', -6, -4, p('M-20 -26C-14 -32 -6 -34 2 -34', 'none', '#FFDFA6', 5)), x, y, s)


def plate(x, y, s=1, on=''):
    return g(form(oval(0, -6, 84, 17), WHITE, OAT, -4, -5) + p(oval(0, -8, 58, 10), '#F1E8DA') + on, x, y, s)


def chopsticks(x, y, s=1, turn=0):
    return g(p('M-70 -4L70 -8M-70 6L70 4', 'none', SAMBAL, 6) + p('M-70 -4L-40 -5M-70 6L-40 5.500', 'none', HONEY, 6), x, y, s, turn=turn)


def wifi(x, y, s=1, fill=WHITE):
    return g(part('wifi3', p('M-92 -62C-40 -112 40 -112 92 -62', 'none', fill, 19)) + part('wifi2', p('M-58 -26C-24 -58 24 -58 58 -26', 'none', fill, 19)) + part('wifi1', p('M-26 10C-10 -4 10 -4 26 10', 'none', fill, 19)) + c(0, 40, 13, fill), x, y, s, 'float')


def board(x, y, w=310, h=214):
    """A menu board with three dishes still to be added, top left on x,y."""
    b = p(f'M{x+50} {y+h}L{x+30} {y+h+96}M{x+w-50} {y+h}L{x+w-30} {y+h+96}', 'none', UMBER, 13) + form(box(x, y, w, h, 14), '#8A5A30', '#6A4220', -8, -6)
    q = (w-52)/3
    for i in range(3):
        a = x+16+i*(q+10)
        b += form(box(a, y+18, q, h-38, 8), CREAM, OAT, -4, -4) + p(oval(a+q/2, y+68, 29, 29), 'none', SAND, 4) + p(oval(a+q/2, y+68, 17, 17), OAT) + lines(a+14, y+118, q-28, q-46)
    return b


def produce(x, y, s=1):
    """A market crate of oranges and greens, base on 0,0."""
    b = form('M-58 -50C-70 -84 -40 -100 -26 -92C-14 -108 8 -92 0 -50Z', LEAF, PANDAN, -4, -4, p('M-40 -56L-36 -82M-18 -54L-16 -84', 'none', MINT, 3)) + orange(18, -62, .82) + orange(48, -58, .82) + orange(34, -76, .7)
    return g(b + form(box(-74, -52, 148, 52, 5), '#C98A4B', '#A46A31', -7, -3, p('M-74 -34h148M-74 -17h148', 'none', '#8A5424', 3)), x, y, s)


def bush(x, y, s=1, light=LEAF, dark=PANDAN):
    return g(form('M-70 0C-86 -28 -58 -46 -44 -40C-42 -66 -6 -72 6 -50C24 -64 56 -48 50 -28C74 -26 74 -4 64 0Z', light, dark, -7, -6), x, y, s)


# --- The scenes -------------------------------------------------------------------------

HOUSES = ((CREAM, OAT, LEAF, PANDAN), ('#F9C3AE', '#EBA48B', DENIM, NAVY), ('#BFE3D6', '#9CCFBF', CORAL, SAMBAL), ('#CFE3F2', '#AECDE4', MANGO, AMBER))


def arcade(kind, fill=SAMBAL):
    """What is inside a shophouse's ground floor."""
    b = r(-84, -172, 168, 172, '#7A4A2A') + r(-84, -172, 168, 120, '#FFCF7A')
    if kind == 'cafe':
        b += p('M-84 -120L84 -120', 'none', OCHRE, 5) + ''.join(form(box(a, -140, 14, 20, 3), f, d, -3, -2) for a, f, d in ((-66, SAMBAL, BRICK), (-46, LEAF, PANDAN), (-26, WHITE, OAT), (24, MANGO, AMBER), (46, SAMBAL, BRICK)))
        b += form(box(-84, -62, 168, 62), '#A9763C', BARK, -10, -5)
    else:
        b += ''.join(form(box(a, -150, 36, 150, 2), '#A9763C', BARK, -4, 0, p(f'M{a+8} -138h18v50h-18Z', '#FFE3A3')) for a in (-78, -38, 2, 42))
    return b + awning(-100, -178, 200, 26, fill, CREAM, k=7)


def road(y, h):
    return r(0, y, 1200, h, '#5A4E48') + r(0, y, 1200, 10, CREAM) + r(0, y+10, 1200, 6, SAND)


def hero():
    b = r(0, 0, 1200, 640, MANGO) + c(690, 320, 268, '#FFD873') + c(690, 320, 214, '#FFE9B4')
    b += cloud(120, 92, .9, '#FFE9B4') + cloud(1080, 120, 1, '#FFE9B4') + cloud(486, 96, .7, WHITE) + cloud(900, 190, .7, WHITE)
    b += part('far', skyline(700, 520, 1.2, '#FFC542', '#FFCF60', '#FFDD8C')) + p('M0 500C160 460 340 470 520 494C700 462 940 462 1200 492L1200 540L0 540Z', '#F3A81A')
    b += r(0, 506, 1200, 40, '#F4DDB0')
    street = shophouse(86, 520, 1.05, HOUSES[2], arcade('doors', MANGO)) + shophouse(298, 520, 1.12, HOUSES[0], arcade('cafe'))
    street += shophouse(1120, 520, 1.08, HOUSES[1], arcade('doors', LEAF)) + palm(908, 524, 1.2) + bush(984, 526, .8)
    street += person(UNCLE, ((-58, -240), (-74, -302), 'open', -100), REST2, 432, 530, .58, mood='laugh', bend='near') + lantern(208, 330, .62) + lantern(336, 330, .62)
    street += person(AISYAH, REST, WAVE, 1062, 532, .6, mood='laugh', flip=True, bend='far') + g(cat(), 1144, 534, .55)
    b += part('street', street) + road(534, 106) + part('dashes', g(''.join(r(40+i*170, 594, 96, 9, HONEY, 4) for i in range(-1, 9)), cls='road'))
    return b + g(shadow(-10, 2, 170, 13, .35) + ride(AMIR), 706, 586, 1.18)


SCENES = {
    # The hero carries its own background. Its scooter comes last: design/index.html lifts it out.
    'delivery-hero': (1200, 640, 'A Foodify rider on a red scooter bringing dinner past Malaysian shophouses', hero()),

    'welcome': (800, 600, 'A customer stepping up to a phone that opens onto a street of food shops',
        outdoors(400, 1.05) + bush(118, 470, .9) + bush(700, 474, .9) + ground(400, 530, 300, 20)
        + g(phone(r(-150, -250, 300, 500, '#FFD98C') + c(20, -70, 84, '#FFF3D0') + skyline(10, 60, .66, '#FFC658', '#FFD27A', '#FFE3A1') + g(shophouse(0, 0, 1, HOUSES[0], arcade('cafe'), w=190), -70, 172, .76) + g(shophouse(0, 0, 1, HOUSES[1], arcade('doors', LEAF), w=190), 82, 172, .76)
                  + r(-150, 168, 300, 90, '#E9CE96') + p('M-150 184L150 184', 'none', SAND, 4), 296, 478), 408, 292)
        + awning(244, 92, 328, 40, k=9)
        + g(ride(SITI, 'laugh'), 596, 526, .74)
        + person(MEI, ((-54, -216), (-20, -176), 'fist'), WAVE, 188, 530, 1, mood='laugh', lean=3, legs=((-4, -92), (-42, -22), (32, -98), (46, -18)), feet=(14, 0), bend='far')
        + g(bag('joy', full=True), 336, 540, .8) + pin(664, 214, .7) + heart(116, 262, .5, turn=-12) + spark(712, 292, .8)),

    'rider-welcome': (800, 600, 'A smiling rider setting off at sunrise past the Kuala Lumpur skyline',
        stage(c(430, 300, 190, '#FFE0A0') + c(430, 300, 140, '#FFF6DF') + part('far', skyline(410, 456, 1.15)) + p('M0 440C160 400 300 420 420 440C560 410 680 410 800 434L800 480L0 480Z', '#A9D6A6') + cloud(250, 150, .7) + cloud(596, 158, .7), line=470, floor='#6B5D55')
        + clip(BLOB, r(0, 468, 800, 10, CREAM) + r(0, 478, 800, 5, SAND) + part('dashes', g(''.join(r(60+i*150, 538, 80, 8, HONEY, 4) for i in range(6)), cls='road')))
        + clip(BLOB, part('street', palm(690, 476, 1.05) + bush(610, 476, .7) + shophouse(116, 474, .62, HOUSES[2], arcade('cafe'))))
        + ground(420, 528, 205, 13, .35) + g(ride(AMIR, 'laugh', far=((66, -128), (84, -188), 'open', -74)), 420, 526, 1.3)),

    'shop-welcome': (800, 600, 'Two shop owners waving from the counter of their restaurant',
        stage(tiles(132, 420) + r(96, 236, 170, 12, BARK, 4) + ''.join(form(box(x, 236-h, w, h, 5), f, d, -4, -3) for x, w, h, f, d in ((112, 30, 44, SAMBAL, BRICK), (150, 26, 54, LEAF, PANDAN), (184, 32, 38, WHITE, OAT), (226, 28, 48, MANGO, AMBER)))
              + r(556, 236, 160, 12, BARK, 4) + g(kopi(0, 0), 594, 236, .66) + g(kopi(0, 0), 666, 236, .66), floor=None)
        + person(MAKCIK, ((-58, -236), (-72, -298), 'open', -100), ((50, -214), (10, -196), 'hold'), 496, 660, 1.24, mood='laugh', legs=None, flip=True, tilt=-4, bend='near')
        + person(UNCLE, ((-60, -238), (-78, -300), 'open', -100), ((54, -214), (20, -190), 'fist'), 310, 660, 1.26, mood='laugh', legs=None, tilt=-3, bend='near')
        + form(box(92, 62, 616, 40, 12), DENIM, NAVY, -7, -8) + awning(100, 98, 600, 34, k=13)
        + counter(418) + g(noodles(0, 0), 188, 424, .76) + steam(188, 338, .7) + g(lemak(0, 0, 1, open_=True), 372, 428, .84) + teh(500, 426, .8) + g(bag('smile', full=True), 634, 424, .9)),

    'shop-kitchen': (800, 600, 'A cook tossing noodles in a flaming wok beside a packed order',
        stage(tiles(110, 420) + r(92, 214, 178, 12, BARK, 4) + ''.join(form(box(x, 214-h, w, h, 5), f, d, -4, -3) for x, w, h, f, d in ((106, 30, 46, SAMBAL, BRICK), (144, 28, 36, LEAF, PANDAN), (180, 34, 54, MANGO, AMBER), (222, 30, 42, WHITE, OAT))), floor=None)
        + p('M590 168L714 168', 'none', SLATE, 7) + ''.join(part(f'ladle{x}', p(f'M{x} 168L{x} 214', 'none', STEEL, 6) + form(oval(x, 226, 16, 13), STEEL, SLATE, -3, -3), x, 168) for x in (612, 652)) + part('ladle692', p('M692 168L692 226', 'none', STEEL, 6) + form(box(679, 206, 26, 36, 5), STEEL, SLATE, -4, -3), 692, 168)
        + person(RAJU, ((-28, -204), (30, -186), 'fist', 12), ((78, -232), (122, -268), 'fist', -34), 330, 690, 1.42, lean=3, mood='laugh', legs=None)
        + counter(424) + form(box(420, 398, 220, 28, 6), SLATE, '#59606C', -6, -4) + wok(540, 402, .98)
        + steam(520, 262, 1.05) + g(bag(), 170, 432, .98) + lemak(276, 430, .66)),

    'doorstep-handover': (800, 600, 'A rider handing a food bag to a smiling customer at her door',
        stage(r(0, 0, 800, 470, '#FFE6B4') + r(0, 380, 800, 74, HAZE) + p('M0 380L800 380', 'none', DUSK, 5) + window(120, 170, 120, 130))
        + door(590, 516, 1.02) + ground(260, 528, 86) + e(560, 528, 120, 14, SAMBAL) + e(560, 526, 104, 10, CORAL) + leafy(716, 528, .92)
        + person(AISYAH, REST, ((62, -210), (112, -186), 'hold', -8), 568, 524, 1.02, mood='joy', flip=True)
        + person(AMIR, ((-44, -214), (12, -196), 'hold', -6), ((66, -224), (122, -226), 'fist'), 246, 526, 1.04, behind=(bag(), 136, -90, .82), mood='smile') + slippers(436, 526, DENIM, NAVY, .9) + heart(430, 200, .6)),

    'order-delivered': (800, 600, 'Two friends cheering over a happy bag of food',
        room() + confetti()
        + person(RAVI, ((-54, -240), (-62, -304), 'open', -96), REST2, 206, 676, 1.32, mood='laugh', legs=None, tilt=-4, bend='near') + person(MEI, ((-52, -240), (-64, -304), 'open', -100), REST2, 604, 676, 1.32, mood='joy', flip=True, legs=None, tilt=-4, bend='near')
        + counter(436) + g(bag('joy', cls='bob', full=True), 396, 446, 1.4)
        + star(306, 166, .9, -14) + star(400, 122, 1.3) + star(494, 166, .9, 14) + lemak(212, 446, .92, open_=True) + g(noodles(0, 0), 592, 446, .78)),

    'track-order': (800, 600, 'A rider following the route on a phone map to a customer’s door',
        outdoors(420, 1, sky=cloud(214, 176, .66)) + bush(110, 474, .8) + ground(400, 528, 300, 18)
        + g(shophouse(0, 0, 1, HOUSES[1], arcade('doors', LEAF), w=190), 650, 500, .86) + pin(650, 178, .84)
        + g(phone(streets(236, 420) + p('M-70 120L-54 34L30 14L52 -96', 'none', SAMBAL, 13) + part('dot', c(-70, 120, 14, NAVY) + c(-70, 120, 6, WHITE), -70, 120) + pin(52, -96, .62), 250, 430, 1), 372, 304, turn=-5)
        + person(MEI, ((-52, -218), (-4, -196), 'hold'), WAVE, 570, 528, .8, mood='laugh', flip=True, bend='far') + g(ride(AMIR), 236, 530, .9)),

    'empty-bag': (800, 600, 'An empty paper bag dreaming of noodles, nasi lemak and teh tarik',
        room() + ground(420, 528, 190, 18) + g(bag('worry'), 396, 526, 2)
        + bubble(180, 262, 72, noodles(0, 34, .56), ((262, 316, 10), (288, 340, 6))) + bubble(404, 128, 64, lemak(0, 36, .82), ((400, 204, 7),)) + bubble(622, 250, 72, teh(0, 42, 1.14), ((544, 310, 10), (520, 334, 6)))
        + chopsticks(622, 516, .72, -8)),

    'saved-empty': (800, 600, 'A customer hugging a big heart between two favourite restaurants',
        outdoors(400, .95) + ground(400, 530, 290, 18) + g(shophouse(0, 0, 1, HOUSES[2], arcade('cafe', MANGO), w=190), 172, 508, .96) + g(shophouse(0, 0, 1, HOUSES[1], arcade('doors', LEAF), w=190), 630, 508, .96)
        + person(AISYAH, ((-60, -214), (-14, -186), 'hold', 4), ((58, -210), (44, -168), 'fist'), 398, 534, 1.14, mood='joy', tilt=-7, held=(heart(0, 0, 1, ''), 12, -204, 1.7, 5))
        + heart(262, 186, .56, turn=-14) + heart(540, 170, .66, turn=12) + heart(498, 112, .34, turn=20) + spark(318, 116, .8, WHITE) + spark(560, 256, .8, WHITE)),

    'orders-empty': (800, 600, 'A blank receipt beside the food bag and a cup of kopi, waiting for a first order',
        room(window(560, 140, 130, 130)) + ground(400, 528, 260, 18)
        + part('receipt', g(receipt(230, 380, smile(0, -322, 1.2, AMBER) + p('M-88 -272L88 -272', 'none', OAT, 5) + ''.join(p(oval(-66, y, 21, 21), OAT) + lines(-32, y-14, 116, 76, gap=22, h=9) for y in (-224, -160, -96)) + p('M-88 -52L88 -52', 'none', OAT, 5)), 404, 526, 1, turn=-3), 404, 526)
        + g(bag(), 222, 532, 1.24) + kopi(588, 534, 1.24) + steam(586, 462, .6)),

    'order-cancelled': (800, 600, 'A customer shrugging beside a cancelled receipt',
        room(window(118, 146, 126, 126)) + ground(420, 528, 250, 18)
        + part('receipt', g(receipt(196, 330, lines(-66, -276, 90, 132, 110, 124, 70, gap=28, h=10) + p('M-68 -118L68 -118', 'none', OAT, 5) + lines(-66, -96, 60, fill=SAND, h=12)), 544, 526, 1, turn=5), 544, 526) + disc(620, 240, 1.35, BAD, CROSS, 'float')
        + person(RAVI, ((-62, -218), (-98, -262), 'open', -128), ((62, -218), (96, -262), 'open', -52), 316, 526, 1.08, mood='worry', tilt=-6) + g(bag('rest'), 672, 536, .74)),

    'something-wrong': (800, 600, 'A startled bag tipping over while a cat looks on',
        room(window(540, 140, 140, 126)) + ground(380, 528, 180, 16) + ground(646, 530, 100, 12) + g(bag('oh', full=False), 330, 520, 1.9, turn=17)
        + burst(214, 236, 30, 66, (180, 215, 250)) + orange(560, 330, 1.05) + orange(630, 508) + part('cup', g(teh(0, 0), 566, 424, .92, turn=52), 566, 400) + p('M604 436C632 446 634 470 622 486', 'none', '#D08A4E', 9) + part('bun', bun(478, 246, .9), 478, 230) + part('packet', g(lemak(0, 0), 676, 424, .74, turn=20), 676, 395)
        + g(cat('up'), 162, 532, 1.25) + p('M596 296L612 280M612 324L634 318M516 220L528 200', 'none', AMBER, 6)),

    'no-connection': (800, 600, 'A customer holding up a phone for a signal while a cat plays with the loose cable',
        room() + ground(330, 528, 130, 14) + ground(600, 530, 120, 12)
        + wifi(478, 206, .98, SAND) + disc(546, 246, 1.05, BAD, CROSS)
        + person(MEI, HIP, ((58, -262), (74, -322), 'fist', -76), 256, 528, 1.1, mood='worry', behind=(handy(), 86, -346, 1.1, 14), tilt=-5, lean=2)
        + p('M764 470C700 474 726 512 690 516C664 520 668 492 640 500', 'none', UMBER, 7) + part('plug', form(box(612, 484, 34, 26, 5), '#4A413C', INK, -3, -3) + p('M600 491h14M600 503h14', 'none', SLATE, 5), 640, 500) + g(cat('up'), 540, 532, 1.1, flip=True)),

    'search-empty': (800, 600, 'A customer lifting a woven food cover to find an empty plate while a cat licks its lips',
        room(window(560, 130, 130, 130)) + lamp(400, 62, 30)
        + person(MEI, ((-62, -222), (-74, -272), 'fist', -92), ((72, -236), (110, -282), 'fist', -46), 322, 700, 1.42, mood='oh', legs=None, tilt=4, held=(lens(0, 0, 1, 45), -76, -352, .62))
        + part('saji', g(saji(0, 0), 578, 306, .98, turn=24), 488, 262) + counter(424) + plate(470, 430, 1.2, c(-20, -8, 3, OCHRE) + c(16, -5, 2.6, OCHRE) + p('M-4 -12L8 -10', 'none', OCHRE, 3)) + chopsticks(210, 432, .8, -5)
        + g(cat('up'), 660, 426, .95)),

    'sold-out': (800, 600, 'A shop owner tipping an empty pot over trays with only crumbs left',
        stage(tiles(110, 420) + r(96, 232, 170, 12, BARK, 4) + form(box(116, 188, 32, 44, 5), WHITE, OAT, -4, -3) + form(box(160, 184, 28, 48, 5), LEAF, PANDAN, -4, -3) + form(box(200, 194, 40, 38, 5), CORAL, SAMBAL, -4, -3), floor=None) + lamp(600, 62, 40)
        + part('pot', g(form('M-62 -88L62 -88L56 -8C54 4 -54 4 -56 -8Z', STEEL, SLATE, -12, -4, p('M-44 -74L-40 -18', 'none', WHITE, 7)) + form(oval(0, -88, 62, 15), '#D5D9DF', SLATE, -2, -3) + p(oval(0, -88, 50, 10), '#59606C') + p('M-62 -66h-16v22h18M62 -66h16v22h-18', 'none', '#59606C', 9), 502, 372, 1.12, turn=62), 512, 300)
        + person(MAKCIK, ((-42, -210), (18, -206), 'hold', -10), ((70, -238), (108, -280), 'fist', -28), 350, 694, 1.4, mood='worry', tilt=5, legs=None)
        + counter(424) + ''.join(form(f'M{a-64} 408L{a+64} 408L{a+54} 434L{a-54} 434Z', STEEL, SLATE, -6, -4) + e(a, 408, 64, 13, '#DDE1E6') + e(a, 409, 52, 8, '#C3C8CF') + ''.join(c(a+q, 409+w, 2.8, OCHRE) for q, w in ((-26, 0), (-8, 3), (12, -2), (30, 2))) for a in (190, 340, 640)) + ''.join(part(f'crumb{i}', c(x, y, q, OCHRE)) for i, (x, y, q) in enumerate(((606, 366, 3), (616, 384, 3.4), (612, 350, 2.4))))),

    'shop-open': (800, 600, 'A kopitiam owner welcoming guests to his restaurant',
        outdoors(400, .95) + palm(136, 500, 1.1) + ground(420, 526, 320, 18)
        + g(shopfront(), 470, 512, 1.28) + lantern(300, 262, .7) + lantern(640, 262, .7)
        + person(UNCLE, HIP, ((62, -226), (106, -250), 'open', -26), 214, 530, .94, mood='laugh', flip=False) + table(420, 548, .62, 190) + kopi(398, 486, .48) + stool(520, 552, .72) + leafy(686, 540, .72)),

    'shop-closed': (800, 600, 'A corner restaurant asleep under the moon with a cat on the step',
        stage(skyline(400, 456, 1, '#38527F', '#314A75', '#4C6796') + part('moon', p('M640 96A46 46 0 1 0 676 166A40 40 0 0 1 640 96Z', '#FFE9B4'), 650, 140) + ''.join(c(x, y, q, '#FFE9B4') for x, y, q in ((180, 180, 3.5), (260, 130, 4), (360, 150, 3), (480, 100, 3.5), (110, 270, 3), (700, 250, 3.5), (590, 220, 3), (300, 190, 2.6))) + spark(220, 200, .6, '#FFE9B4') + spark(530, 158, .55, '#FFE9B4'), NAVY, '#22365B')
        + g(shopfront(False), 368, 522, 1.08) + p('M704 534L704 322C704 292 662 292 660 312', 'none', '#7F8BA3', 9) + part('light', clip(BLOB, p('M632 340L590 536L738 536L692 340Z', '#FFE08A', o=.2)), 661, 337) + form('M630 336C630 310 692 310 692 336Z', '#9AA5BA', '#6B7690', -3, -3) + e(661, 337, 27, 6, '#FFE9B4')
        + ground(650, 536, 80, 10, .4) + g(cat(), 646, 536, 1.12) + stool(140, 540, .86) + stool(140, 522, .86)),

    'rider-pickup': (800, 600, 'A cook handing a packed order to a rider over the counter',
        stage(tiles(110, 420) + r(96, 246, 100, 11, BARK, 4) + form(box(106, 206, 28, 40, 5), SAMBAL, BRICK, -4, -3) + form(box(144, 198, 28, 48, 5), LEAF, PANDAN, -4, -3), floor=None) + lamp(220, 62, 36) + clip(BLOB, r(480, 440, 300, 130, FLOOR)) + ground(590, 532, 100)
        + person(RAJU, ((-20, -206), (40, -212), 'hold', -8), ((74, -226), (120, -256), 'fist', -20), 226, 682, 1.34, mood='laugh', legs=None)
        + counter(424, 70, 490) + g(bag(full=True), 428, 430, 1.0)
        + person(SITI, HIP, ((84, -232), (138, -238), 'fist', 4), 592, 532, 1.1, mood='laugh', flip=True, tilt=-3) + disc(424, 178, 1.15, GOOD, TICK, 'float')),

    'menu-empty': (800, 600, 'A shop owner presenting a menu board with room for three dishes',
        room() + ground(420, 528, 300, 18) + board(338, 186, 324, 226) + disc(658, 188, 1.1, WARN, PLUS, 'float')
        + person(MAKCIK, HIP, ((68, -228), (124, -246), 'open', -12), 214, 528, 1.1, mood='laugh', tilt=-3) + produce(500, 540, .92) + leafy(704, 532, .8)),

    'sales-empty': (800, 600, 'A shop owner beside an open, empty till and a jar with its first coin sprouting',
        stage(tiles(110, 420) + r(540, 214, 160, 12, BARK, 4) + g(kopi(0, 0), 584, 214, .66) + g(kopi(0, 0), 656, 214, .66), floor=None) + lamp(420, 62, 24)
        + person(UNCLE, ((-44, -212), (10, -196), 'fist', -6), ((60, -222), (92, -200), 'hold', 6), 262, 690, 1.42, mood='smile', legs=None)
        + counter(424) + register(470, 428, .98)
        + g(form(box(-40, -92, 80, 92, 14), FROST, GLASS, -7, -2) + form('M-34 -40C-10 -46 10 -46 34 -40L34 -10C34 -4 30 -4 26 -4L-26 -4C-30 -4 -34 -4 -34 -10Z', '#8A5A30', '#6A4220', -5, 0) + coin(0, -42, .72, '') + part('sprout', p('M0 -58L0 -118', 'none', PANDAN, 7) + form('M0 -96C-34 -96 -42 -120 -40 -130C-14 -132 0 -118 0 -96Z', LEAF, PANDAN, -3, -3) + form('M0 -114C4 -146 30 -152 44 -148C44 -126 26 -112 0 -114Z', '#6CBF8B', LEAF, -3, -3), 0, -58) + r(-36, -98, 72, 12, STEEL, 5) + p('M-28 -76L-28 -30', 'none', WHITE, 6), 654, 428, 1.02) + kopi(150, 430, .9)),

    'trips-empty': (800, 600, 'A parked scooter at the start of an open road with a cat on the seat',
        stage(skyline(400, 440, 1.02) + p('M0 424C120 392 230 402 340 424C480 396 640 396 800 424L800 470L0 470Z', '#A9D6A6') + cloud(236, 156, .7) + cloud(560, 146, .8), floor='#F2D08A', line=446)
        + clip(BLOB, p('M400 600C450 548 716 546 640 502C580 470 556 474 556 446L588 446C596 462 640 462 710 490C840 548 660 560 640 600Z', '#7A6A60') + ''.join(p(d, 'none', HONEY, q) for d, q in (('M520 592C540 578 566 570 592 562', 7), ('M640 548C662 536 670 524 660 512', 6), ('M630 494C614 486 602 480 592 472', 5))))
        + palm(690, 452, .8) + pin(572, 450, .94) + bush(720, 520, .7) + ground(318, 530, 200, 14, .25) + g(parked(), 312, 528, 1.22) + g(cat(), 270, 378, .84)),

    'rider-waiting': (800, 600, 'A rider with a glass of teh tarik waiting beside her scooter for the next order',
        outdoors(420, 1, sky=cloud(244, 156, .7)) + palm(690, 490, 1.05) + ground(420, 530, 310, 18) + g(parked(), 566, 520, 1.02)
        + stool(214, 536, 1.16) + person(SITI, ((-46, -108), (14, -112), 'fist', -24), ((62, -122), (66, -160), 'fist', -78), 208, 536, 1.1, hip=(0, -78), legs=((60, -84), (56, -18), (76, -86), (88, -18)), behind=(handy(), 74, -182, 1, 12), mood='smile')
        + table(372, 546, .84, 170) + teh(366, 456, .76)),

    'rider-documents': (800, 600, 'A rider holding up her identity card beside checked documents',
        room() + ground(400, 528, 280, 18) + part('paper1', g(paper(170, 216, g(parked(), 6, -14, .36) + lines(-60, 22, 120, 84, 104)), 622, 236, 1, 'float', 6), 622, 236) + disc(702, 146, .82, GOOD, TICK, 'float')
        + part('paper2', g(paper(170, 190, p(box(-60, -70, 120, 74, 6), GLASS) + p('M-60 -14L-24 -44L2 -20L22 -36L60 -4L60 4L-60 4Z', LEAF) + lines(-60, 24, 120, 76)), 606, 428, 1, 'float', -5), 606, 428) + disc(686, 356, .82, GOOD, TICK, 'float')
        + g(form(box(0, 0, 200, 128, 14), WHITE, OAT, -6, -5, r(0, 0, 200, 28, LEAF) + p(box(16, 42, 60, 70, 7), GLASS) + clip(box(16, 42, 60, 70, 7), form('M26 74C24 46 70 46 68 74C70 92 84 100 84 120L10 120C10 100 26 92 26 74Z', DENIM, NAVY, -3, 0) + form(oval(48, 74, 13, 16), LIGHT[0], LIGHT[1], -2, -1)) + lines(92, 50, 88, 60, 74)), 360, 172, 1, turn=-6)
        + person(SITI, HIP, ((66, -232), (110, -266), 'fist', -24), 236, 528, 1.08, mood='laugh', tilt=-3)),

    'rider-review': (800, 600, 'A rider with a cup of kopi waiting while a checklist is reviewed',
        room() + ground(410, 530, 290, 18) + g(clipboard(''.join(part(f'tick{-y}', form(oval(-52, y, 18, 18), a, b, -2, -2) + (p(f'M-60 {y}L-54 {y+6}L-44 {y-7}', 'none', WHITE, 5) if a == LEAF else p(f'M-52 {y-8}V{y}H-45', 'none', WHITE, 5)), -52, y) + lines(-22, y-13, 84, 56, gap=17, h=9) for y, a, b in ((-228, LEAF, PANDAN), (-154, LEAF, PANDAN), (-80, MANGO, AMBER))), 204, 300), 492, 526, 1.14) + hourglass(666, 532, 1.3)
        + person(AMIR, HIP, ((58, -212), (74, -236), 'hold', 0), 232, 530, 1.1, mood='smile', behind=(kopi(0, 0, .66), 94, -240, 1), tilt=2)),

    'rider-earnings': (800, 600, 'A rider cheering as coins drop into a full wallet',
        outdoors(400, 1, sky=cloud(236, 156, .6)) + ground(420, 530, 310, 18) + palm(700, 492, .9) + g(parked(), 590, 522, .98) + part('wallet', wallet(384, 330, .94, -5), 340, 318)
        + person(AMIR, ((-58, -252), (-66, -314), 'fist', -92), ((60, -218), (100, -196), 'hold', 0), 232, 530, 1.1, mood='joy', tilt=-6)
        + coin(360, 196, .96) + coin(430, 146, 1.14, turn=14) + coin(496, 200, .88, turn=-12) + coin(400, 234, .74) + burst(420, 186, 92, 116, (-140, -110, -70, -40)) + spark(570, 130, .8, WHITE)),

    'customer-unreachable': (800, 600, 'A rider phoning at a closed door with the food bag in hand',
        stage(r(0, 0, 800, 470, '#FFE6B4') + r(0, 380, 800, 74, HAZE) + p('M0 380L800 380', 'none', DUSK, 5)) + door(552, 516, 1.02, False) + ground(270, 530, 130) + e(552, 528, 112, 13, SAMBAL) + e(552, 526, 96, 9, CORAL) + leafy(706, 530, .94)
        + person(AMIR, ((-52, -214), (-58, -152), 'fist', 86), ((66, -238), (44, -292), 'fist', -112), 296, 528, 1.08, mood='worry', held=(bag(), -60, -22, .74), behind=(handy(), 38, -312, .92, -14))
        + bubble(424, 156, 46, ''.join(c(a, 0, 7, SLATE) for a in (-20, 0, 20)), ((384, 206, 8),)) + slippers(470, 530, MANGO, AMBER, .9)),

    'rider-breakdown': (800, 600, 'A rider kneeling to fix a flat tyre while the food waits safely on a stool',
        outdoors(420, 1, sky=cloud(236, 160, .7)) + ground(400, 532, 320, 18) + g(''.join(scooter(True)) + crate(), 484, 522, 1.14)
        + stool(690, 538, 1.12) + g(bag(), 690, 472, .8) + cone(116, 530, .84)
        + person(SITI, ((14, -106), (66, -74), 'fist', 12), ((62, -110), (100, -84), 'fist', 10), 232, 540, 1.1, hip=(0, -72), lean=10, legs=((54, -84), (56, -18), (42, -14), (-22, -12)), mood='down')
        + g(p('M-14 0L34 0', 'none', SAMBAL, 11) + p('M34 0L52 0', 'none', '#59606C', 9) + p('M68 -11A12 12 0 1 0 68 11', 'none', '#59606C', 9) + p('M-10 -2L26 -2', 'none', CORAL, 3), 312, 462, 1, turn=12)),

    'location-permission': (800, 600, 'A customer pointing to a big map pin on an unfolded street map',
        stage(skyline(400, 400, .95) + cloud(330, 132, .6) + cloud(610, 150, .6), floor=FLOOR, line=396)
        + ground(420, 540, 300, 16) + p('M172 430L300 408L428 430L556 408L690 430L742 520L584 500L430 524L276 500L104 524Z', SAND) + p('M172 420L300 398L276 488L104 512Z', '#FFF6E0') + p('M300 398L428 420L430 512L276 488Z', '#F3E2BC') + p('M428 420L556 398L584 488L430 512Z', '#FFF6E0') + p('M556 398L690 420L742 510L584 488Z', '#F3E2BC')
        + p('M214 414L300 440L290 470L188 502M300 440L428 466L512 454L560 420M428 466L430 512M512 454L584 488L700 468', 'none', WHITE, 13) + p('M330 408L420 424L420 446L318 430Z', MINT) + p('M600 410L660 420L672 440L584 430Z', GLASS) + p('M196 446L262 456L254 480L164 478Z', MINT)
        + e(470, 462, 40, 9, COCOA, .25) + pin(470, 462, 2.3, '') + person(RAVI, HIP, ((68, -230), (124, -252), 'point', -14), 226, 520, 1.02, mood='laugh') + g(shophouse(0, 0, 1, HOUSES[1], arcade('cafe', LEAF), w=190), 644, 454, .5) + spark(576, 210, 1, WHITE) + spark(300, 220, .7, WHITE)),

    'notifications-permission': (800, 600, 'A customer happily checking order updates beside a ringing bell',
        room() + ground(400, 528, 280, 18)
        + g(phone(r(-140, -240, 280, 480, '#FFE9BE') + c(0, 150, 150, '#FFDD94') + g(bag('joy'), 0, 196, 1.02), 240, 420), 456, 312, turn=4)
        + ''.join(part(f'note{y}', g(form(box(0, 0, 250, 76, 18), WHITE, OAT, -4, -5) + form(oval(40, 37, 23, 23), a, b, -3, -3) + mark + lines(78, 22, 132, 92, gap=22, h=10), x, y, 1, 'float'), x+125, y+38) for x, y, a, b, mark in ((360, 166, LEAF, PANDAN, p('M30 38L38 46L51 30', 'none', WHITE, 6)), (330, 262, MANGO, AMBER, smile(40, 40, .5, WHITE))))
        + bell(664, 170, 1.05, 14) + c(706, 92, 17, SAMBAL) + burst(664, 118, 80, 104, (-160, -140, -20, 0))
        + person(AISYAH, ((-54, -218), (-4, -200), 'hold', -30), ((56, -240), (74, -296), 'open', -74), 226, 528, 1.08, mood='joy', bend='far')),

    'payment': (800, 600, 'A customer choosing between a card, cash and a phone wallet',
        room() + ground(370, 528, 230, 18)
        + part('card', g(card(w=214, h=134), 526, 170, 1, 'float', -7), 526, 170) + disc(636, 112, .9, GOOD, TICK, 'float')
        + part('cash', g(note(14, -14, 1.02, 8, ('#F5B9A8', CORAL)) + note(0, 6, 1.08), 610, 318, 1, 'float'), 610, 318) + coin(702, 380, .9) + coin(660, 402, .8)
        + part('phone', g(phone(r(-80, -150, 160, 300, CREAM) + smile(0, -64, .8, MANGO) + form(box(-46, -30, 92, 92, 10), WHITE, OAT, -3, -3) + ''.join(r(a, b, 22, 22, NAVY, 4) + r(a+6, b+6, 10, 10, WHITE, 2) for a, b in ((-36, -20), (12, -20), (-36, 28))) + ''.join(r(a, b, 8, 8, NAVY, 2) for a, b in ((14, 30), (26, 42), (14, 44), (-6, 12), (4, 22), (-8, -14))), 138, 236), 480, 408, 1, 'float', 5), 480, 408)
        + person(AISYAH, ((-58, -214), (-26, -180), 'fist'), ((66, -236), (106, -278), 'point', -34), 236, 528, 1.1, mood='smile', tilt=-3)),

    'payment-failed': (800, 600, 'A customer puzzled by a card reader that refused the card',
        room(window(118, 146, 126, 126)) + ground(420, 528, 270, 18) + part('terminal', terminal(560, 528, 1.66, p('M-13 -13L13 13M13 -13L-13 13', 'none', SAMBAL, 8), 3), 560, 528)
        + part('card', g(card((CORAL, SAMBAL, BRICK), 150, 96), 470, 216, 1, turn=-14), 405, 240)
        + person(MEI, ((-56, -222), (-34, -286), 'open', -66), ((64, -222), (106, -262), 'fist', -36), 286, 528, 1.08, mood='worry', tilt=-5)
        + disc(676, 206, 1.2, BAD, CROSS, 'float') + burst(676, 206, 58, 78, (-60, -30, 0, 30))),

    'payment-waiting': (800, 600, 'A customer relaxing with kopi while a payment goes through',
        room(window(560, 130, 130, 130)) + ground(400, 532, 300, 18)
        + g(phone(r(-120, -200, 240, 400, CREAM) + c(0, -40, 62, WHITE) + p(oval(0, -40, 62, 62), 'none', OAT, 13) + part('ring', p('M0 -102A62 62 0 1 1 -58.900 -20.800', 'none', LEAF, 13), 0, -40) + g(card(), 0, -40, .36) + lines(-52, 62, 104, gap=22, h=11) + lines(-34, 86, 68, h=11), 208, 372), 440, 296, 1, turn=4)
        + hourglass(656, 532, 1.5) + stool(214, 538, 1.16) + person(RAVI, ((-44, -112), (16, -108), 'fist', -10), ((60, -120), (80, -142), 'hold', 0), 208, 538, 1.12, hip=(0, -78), legs=((60, -84), (56, -18), (76, -86), (88, -18)), behind=(kopi(0, 0, .66), 100, -146, 1), mood='rest')),
}

# --- Files for the apps -----------------------------------------------------------------

ROOT = OUT.parents[1]
DRAWABLE = ROOT / 'android/core/src/main/res/drawable'
ART = ROOT / 'ios/Core/Art.xcassets'


def drawable(node, icon=False):
    """One SVG element as Android vector drawable markup."""
    tag, a = node.tag.split('}')[1], node.attrib
    n = {k: float(v) for k, v in a.items() if re.fullmatch(r'-?[\d.]+', v)}
    if tag == 'clipPath':
        return f'<clip-path android:pathData="{node[0].get("d")}"/>'
    if tag in ('g', 'svg'):
        body = ''.join(drawable(k) for k in list(node)[1 if icon else 0:])
        if icon:
            # Launchers crop to the middle, so shrink the subject into the safe area.
            return f'<group android:pivotX="512" android:pivotY="512" android:scaleX="0.68" android:scaleY="0.68">{body}</group>'
        t = {k: v.split() for k, v in re.findall(r'(\w+)\(([^)]*)\)', a.get('transform', ''))}
        if not t:
            return f'<group>{body}</group>' if 'clip-path' in a else body
        x, y = t['translate']
        turn = f' android:rotation="{t["rotate"][0]}"' if 'rotate' in t else ''
        size = t['scale']
        return f'<group android:translateX="{x}" android:translateY="{y}" android:scaleX="{size[0]}" android:scaleY="{size[-1]}"{turn}>{body}</group>'
    if tag == 'path':
        d = a['d']
    elif tag == 'circle':
        d = oval(n['cx'], n['cy'], n['r'], n['r'])
    elif tag == 'ellipse':
        d = oval(n['cx'], n['cy'], n['rx'], n['ry'])
    else:
        d = box(*(n[k] for k in ('x', 'y', 'width', 'height', 'rx')))
    paint = '' if a['fill'] == 'none' else f' android:fillColor="{a["fill"]}"'
    if 'fill-opacity' in a:
        paint += f' android:fillAlpha="{a["fill-opacity"]}"'
    if 'stroke' in a:
        paint += f' android:strokeColor="{a["stroke"]}" android:strokeWidth="{a["stroke-width"]}" android:strokeLineCap="round" android:strokeLineJoin="round"'
    if 'stroke-opacity' in a:
        paint += f' android:strokeAlpha="{a["stroke-opacity"]}"'
    return f'<path android:pathData="{d}"{paint}/>'


# --- Motion ------------------------------------------------------------------------------
# Both apps bundle the same small file per scene: a tree of parts and clips around still layers.
# Everything is in the scene's own units with nothing nested, so a player needs no SVG knowledge.

SHARED = ROOT / 'android/core/src/main/assets/art'  # the Xcode project bundles Android's assets folder too
FLAT = (1, 0, 0, 1, 0, 0)


def times(m, k):
    a, b, u, v, x, y = m
    q, w, i, j, o, l = k
    return a*q+u*w, b*q+v*w, a*i+u*j, b*i+v*j, a*o+u*l+x, b*o+v*l+y


def placed(m, transform):
    for kind, args in re.findall(r'(\w+)\(([^)]*)\)', transform):
        v = [float(i) for i in args.split()]
        if kind == 'rotate':
            q = math.radians(v[0])
            m = times(m, (math.cos(q), math.sin(q), -math.sin(q), math.cos(q), 0, 0))
        else:
            m = times(m, (1, 0, 0, 1, *v) if kind == 'translate' else (v[0], 0, 0, v[-1], 0, 0))
    return m


def bend(x0, y0, rx, ry, large, sweep, x, y):
    """An arc with upright axes, as cubic segments."""
    dx, dy = (x0-x)/2/rx, (y0-y)/2/ry
    q = dx*dx+dy*dy
    if q > 1:
        rx, ry, dx, dy, q = rx*q**.5, ry*q**.5, dx/q**.5, dy/q**.5, 1
    k = (1 if large != sweep else -1)*max(0, 1/q-1)**.5
    cx, cy = k*dy, -k*dx
    a, z = math.atan2(dy-cy, dx-cx), math.atan2(-dy-cy, -dx-cx)
    ox, oy, turn = cx*rx+(x0+x)/2, cy*ry+(y0+y)/2, z-a
    turn += 2*math.pi if sweep and turn < 0 else -2*math.pi if not sweep and turn > 0 else 0
    steps = max(1, math.ceil(abs(turn)/(math.pi/2)-.001))
    h = 4/3*math.tan(turn/steps/4)
    for i in range(steps):
        u, v = a+turn*i/steps, a+turn*(i+1)/steps
        yield (ox+rx*(math.cos(u)-h*math.sin(u)), oy+ry*(math.sin(u)+h*math.cos(u)), ox+rx*(math.cos(v)+h*math.sin(v)), oy+ry*(math.sin(v)-h*math.cos(v)), ox+rx*math.cos(v), oy+ry*math.sin(v))


def flat(d, m):
    """Path data in scene units, with only M L C and Z. Also its points, for the bounds."""
    out, seen, x, y, sx, sy = [], [], 0, 0, 0, 0
    def add(letter, *v):
        q = [(m[0]*v[i]+m[2]*v[i+1]+m[4], m[1]*v[i]+m[3]*v[i+1]+m[5]) for i in range(0, len(v), 2)]
        seen.extend(q)
        out.append(letter+' '.join(f'{a:.1f} {b:.1f}'.replace('.0', '') for a, b in q))
    for letter, args in re.findall(r'([A-Za-z])([^A-Za-z]*)', d):
        v, up, size = [float(i) for i in re.findall(r'-?\d*\.?\d+', args)], letter.upper(), dict(M=2, L=2, H=1, V=1, C=6, Q=4, A=7, Z=0)[letter.upper()]
        for i in range(0, max(len(v), 1), size or 1):
            k, rel = v[i:i+size], letter != up
            ox, oy = (x, y) if rel else (0, 0)
            if up == 'Z':
                out.append('Z')
                x, y = sx, sy
            elif up in 'ML':
                x, y = k[0]+ox, k[1]+oy
                if up == 'M' and i == 0:
                    sx, sy = x, y
                add('L' if i else up, x, y)
            elif up in 'HV':
                x, y = (k[0]+ox, y) if up == 'H' else (x, k[0]+oy)
                add('L', x, y)
            elif up == 'C':
                k = [q+(oy if j % 2 else ox) for j, q in enumerate(k)]
                add('C', *k)
                x, y = k[4:]
            elif up == 'Q':
                a, b, u, w = [q+(oy if j % 2 else ox) for j, q in enumerate(k)]
                add('C', x+(a-x)*2/3, y+(b-y)*2/3, u+(a-u)*2/3, w+(b-w)*2/3, u, w)
                x, y = u, w
            else:
                u, w = k[5]+ox, k[6]+oy
                if k[0] and k[1] and (abs(u-x) > 1e-6 or abs(w-y) > 1e-6):
                    for c6 in bend(x, y, k[0], k[1], k[3], k[4], u, w):
                        add('C', *c6)
                x, y = u, w
    return ''.join(out), seen


def around(boxes):
    boxes = [b for b in boxes if b]
    return (min(b[0] for b in boxes), min(b[1] for b in boxes), max(b[2] for b in boxes), max(b[3] for b in boxes)) if boxes else None


def pieces(node, m, moves, found, inside):
    """The element as a list of (json, bounds). json has `part`, `clip` with `in`, or a path in `d`."""
    tag, a = node.tag.split('}')[1], node.attrib
    if tag == 'clipPath':
        return []
    if tag in ('g', 'svg'):
        m = placed(m, a.get('transform', ''))
        name = a.get('data-part')
        name = name if name in moves else None
        if name:
            x, y = (float(i) for i in a['data-pivot'].split())
            spot = [round(m[0]*x+m[2]*y+m[4], 1), round(m[1]*x+m[3]*y+m[5], 1)]
            old = found.setdefault(name, (spot, inside))
            assert old[1] == inside and math.dist(old[0], spot) < .5, f'{name} is in two places: {old} {spot, inside}'
        kids = [i for k in node for i in pieces(k, m, moves, found, name or inside)]
        if 'clip-path' in a and kids:
            d, seen = flat(node[0][0].get('d'), m)
            edge = around([(*q, *q) for q in seen])
            hold = around([b for _, b in kids])
            hold = (max(edge[0], hold[0]), max(edge[1], hold[1]), min(edge[2], hold[2]), min(edge[3], hold[3]))
            if hold[0] >= hold[2] or hold[1] >= hold[3]:
                return []
            kids = [({'clip': d, 'in': [k for k, _ in kids]}, hold)]
        return [({'part': name, 'in': [k for k, _ in kids]}, around([b for _, b in kids]))] if name and kids else kids
    v = {k: float(q) for k, q in a.items() if re.fullmatch(r'-?[\d.]+', q)}
    d = a['d'] if tag == 'path' else oval(v['cx'], v['cy'], v['rx'], v['ry']) if tag == 'ellipse' else box(*(v[k] for k in ('x', 'y', 'width', 'height', 'rx')))
    d, seen = flat(d, m)
    if not seen:
        return []
    one, wide = {'d': d}, 0
    if a['fill'] != 'none':
        one['f'] = a['fill']
    if 'stroke' in a:
        wide = v['stroke-width']*math.hypot(m[0], m[1])
        one.update(s=a['stroke'], w=round(wide, 2))
    if 'fill-opacity' in a or 'stroke-opacity' in a:
        one['o'] = v.get('fill-opacity', v.get('stroke-opacity'))
    q = around([(*i, *i) for i in seen])
    return [(one, (q[0]-wide/2, q[1]-wide/2, q[2]+wide/2, q[3]+wide/2))]


def moving(k):
    return 'part' in k or any(moving(i) for i in k.get('in', ()))


def layers(kids):
    """Neighbours that never move become one still layer: `still` with its `box`."""
    out, run = [], []
    def close():
        if run:
            q = around([edges(k) for k in run])
            out.append({'still': list(run), 'box': [math.floor(q[0])-1, math.floor(q[1])-1, math.ceil(q[2]-q[0])+3, math.ceil(q[3]-q[1])+3]})
            run.clear()
    for k in kids:
        if moving(k):
            close()
            out.append({**k, 'in': layers(k['in'])})
        else:
            run.append(k)
    close()
    return out


def edges(k):
    if 'in' in k:
        q = around([edges(i) for i in k['in']])
        if 'clip' in k:
            z = [float(i) for i in re.findall(r'-?[\d.]+', k['clip'])]
            q = max(q[0], min(z[::2])), max(q[1], min(z[1::2])), min(q[2], max(z[::2])), min(q[3], max(z[1::2]))
        return q
    z, w = [float(i) for i in re.findall(r'-?[\d.]+', k['d'])], k.get('w', 0)/2
    return min(z[::2])-w, min(z[1::2])-w, max(z[::2])+w, max(z[1::2])+w


def animate(name, w, h, svg):
    """The scene for the players in ArtMotion.kt and ArtMotion.swift."""
    moves, found = MOTION[name], {}
    root = ElementTree.fromstring(svg)
    tree = layers([k for k, _ in pieces(root, FLAT, moves, found, None)])
    assert found.keys() == moves.keys(), f'{name}: no such part {moves.keys()-found.keys()}'
    parts = {}
    for part_name, tracks in moves.items():
        for prop, start, every, keys in tracks:
            assert prop in ('x', 'y', 'r', 'sx', 'sy', 'o') and all(a[0] < b[0] for a, b in zip(keys, keys[1:])) and all(k[2] in 'soibl' for k in keys), (name, part_name, prop, keys)
            assert not every or keys[-1][0] <= every+.001, (name, part_name, prop, 'longer than its loop')
        parts[part_name] = {'at': found[part_name][0], 'tile': TILES.get((name, part_name), 0),
                            'moves': [{'of': prop, 'start': round(start, 3), 'every': round(every, 3), 'times': [round(k[0], 3) for k in keys], 'to': [round(k[1], 3) for k in keys], 'ease': ''.join(k[2] for k in keys)} for prop, start, every, keys in tracks if any(k[1] for k in keys)]}
    return json.dumps({'w': w, 'h': h, 'parts': parts, 'in': tree}, separators=(',', ':')) + '\n'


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
    check = '--check' in sys.argv  # compares the files on disk, writes nothing
    wanted = [a for a in sys.argv[1:] if a != '--check'] or list(SCENES)
    assert MOTION.keys() == SCENES.keys()
    for name in wanted:
        if name.startswith('icon-'):
            # Square and full-bleed, the stores round the corners.
            export(name, 1024, 1024, (OUT / f'{name}.svg').read_text())
            continue
        w, h, title, body = SCENES[name]
        svg = f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w} {h}" role="img" aria-label="{title}">{body}</svg>\n'
        longest = max(len(d) for d in re.findall(r' d="([^"]*)"', svg))
        assert longest <= 800, f'{name}: Android Studio warns about paths over 800 characters, this one has {longest}'
        motion = animate(name, w, h, svg)
        if check:
            assert (SHARED / f'{name}.json').read_text() == motion, f'{name}.json is out of date, run build.py'
        else:
            SHARED.mkdir(parents=True, exist_ok=True)
            (SHARED / f'{name}.json').write_text(motion)
        if not check:
            svg = re.sub(r' data-(part|pivot)="[^"]*"', '', svg)
            (OUT / f'{name}.svg').write_text(svg)
            export(name, w, h, svg)
    print(len(wanted), 'drawings', 'match the motion file both apps share' if check else f'written to {OUT}')
