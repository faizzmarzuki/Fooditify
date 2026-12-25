"""Parts for the Foodify illustrations: shapes, people, the scooter, food and streets.

Light always comes from the top left, so every form is darker on its right and lower edge,
also when a person faces left. Parts stand on y=0 unless their note says otherwise.
"""
import math
from zlib import crc32

INK, COCOA, BARK, UMBER = '#2A2320', '#523700', '#7A5526', '#3B2A1A'
STRAW, HONEY, MANGO, AMBER, OCHRE = '#FFE5A8', '#FFCF5E', '#FFB81C', '#EF9A0A', '#C97700'
CORAL, SAMBAL, BRICK, WINE = '#F0705A', '#D7371B', '#AE2913', '#7C1D10'
MINT, LEAF, PANDAN, FOREST = '#A9DBB8', '#4FA873', '#1B7F47', '#115A32'
SKY, DENIM, NAVY = '#7FA3D6', '#3E5C8A', '#2A416A'
WHITE, CREAM, OAT, SAND = '#FFFFFF', '#FFF7E6', '#F6E3BD', '#E3C48C'
GLASS, FROST, STEEL, SLATE = '#BFE0EA', '#E2F3F6', '#B9BEC6', '#7C828E'
WALL, FLOOR, HAZE, DUSK = '#FFEFCB', '#FBDB9A', '#FCE0A2', '#F5CF82'

# base, shade, blush, line
LIGHT = ('#F9D0AA', '#E6AC82', '#F4A48A', '#B87048')
TAN = ('#E2A679', '#C48456', '#DB8560', '#8F5231')
BROWN = ('#BD7F54', '#9B643E', '#B86444', '#6B3B20')
DEEP = ('#8F5C3D', '#70452C', '#934B35', '#472615')

side = 1  # -1 while a person who faces left is drawn, so the shade stays on the right


def n(v):
    return f'{v:.1f}'.rstrip('0').rstrip('.').replace('-0', '0') if abs(v) < .05 else f'{v:.1f}'.replace('.0', '')


def p(d, fill='none', stroke=None, w=0, o=1):
    s = f' stroke="{stroke}" stroke-width="{w}" stroke-linecap="round" stroke-linejoin="round"' if stroke else ''
    a = f' {"fill" if fill != "none" else "stroke"}-opacity="{o}"' if o != 1 else ''
    return f'<path d="{d}" fill="{fill}"{s}{a}/>'


def c(x, y, r, fill, o=1):
    return e(x, y, r, r, fill, o)


def e(x, y, rx, ry, fill, o=1):
    a = f' fill-opacity="{o}"' if o != 1 else ''
    return f'<ellipse cx="{x}" cy="{y}" rx="{rx}" ry="{ry}" fill="{fill}"{a}/>'


def r(x, y, w, h, fill, rx=0, o=1):
    a = f' fill-opacity="{o}"' if o != 1 else ''
    return f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}"{a}/>'


def box(x, y, w, h, q=0):
    """A rounded rectangle as path data."""
    q = min(q, w/2, h/2)
    a = f'a{n(q)} {n(q)} 0 0 1 ' if q else 'l'
    return (f'M{n(x+q)} {n(y)}h{n(w-2*q)}{a}{n(q)} {n(q)}v{n(h-2*q)}{a}{n(-q)} {n(q)}'
            f'h{n(2*q-w)}{a}{n(-q)} {n(-q)}v{n(2*q-h)}{a}{n(q)} {n(-q)}Z')


def oval(x, y, rx, ry):
    return f'M{n(x-rx)} {n(y)}A{n(rx)} {n(ry)} 0 1 0 {n(x+rx)} {n(y)}A{n(rx)} {n(ry)} 0 1 0 {n(x-rx)} {n(y)}Z'


def g(body, x=0, y=0, s=1, cls='', turn=0, flip=False):
    k = f' class="{cls}"' if cls else ''
    t = f' rotate({turn})' if turn else ''
    z = f'{-s} {s}' if flip else s
    # Outer group places, inner group animates, so CSS transforms never fight the layout.
    return f'<g transform="translate({n(x)} {n(y)}){t} scale({z})">' + (f'<g{k}>{body}</g></g>' if cls else f'{body}</g>')


def part(name, body, x=0, y=0):
    """Something motion.py can move, turning and growing around x,y. A leading dot takes the person's name."""
    return f'<g data-part="{name}" data-pivot="{n(x)} {n(y)}">{body}</g>'


def clip(d, body):
    key = f'k{crc32(d.encode()):x}'
    return f'<g clip-path="url(#{key})"><clipPath id="{key}"><path d="{d}"/></clipPath>{body}</g>'


def form(d, base, dark, dx=-6, dy=-4, on=''):
    """A solid: dark edge away from the light, and surface detail kept inside its outline."""
    return p(d, dark) + clip(d, g(p(d, base), dx*side, dy) + on)


# --- People -----------------------------------------------------------------------------

class Limb:
    """An arm or leg bent once, thinner towards its end."""

    def __init__(self, a, b, z, widths, soft=.34):
        self.w = widths
        q = [(b[0]+(a[0]-b[0])*soft, b[1]+(a[1]-b[1])*soft), (b[0]+(z[0]-b[0])*soft, b[1]+(z[1]-b[1])*soft)]
        pts = [(a[0]+(q[0][0]-a[0])*i/8, a[1]+(q[0][1]-a[1])*i/8) for i in range(8)]
        for i in range(9):
            t = i/8
            pts.append(tuple((1-t)**2*q[0][j] + 2*t*(1-t)*b[j] + t*t*q[1][j] for j in (0, 1)))
        pts += [(q[1][0]+(z[0]-q[1][0])*i/8, q[1][1]+(z[1]-q[1][1])*i/8) for i in range(1, 9)]
        self.pts, self.at = pts, [0]
        for u, v in zip(pts, pts[1:]):
            self.at.append(self.at[-1] + math.dist(u, v))

    def point(self, t):
        want = t * self.at[-1]
        i = next((i for i, d in enumerate(self.at[1:]) if d >= want - 1e-6), len(self.pts)-2)
        (x, y), (u, v) = self.pts[i], self.pts[i+1]
        size = self.at[i+1] - self.at[i] or 1
        k = (want - self.at[i]) / size
        return x+(u-x)*k, y+(v-y)*k, (u-x)/size, (v-y)/size

    def width(self, t):
        a, b, z = self.w
        return a+(b-a)*t*2 if t < .5 else b+(z-b)*(t*2-1)

    def turn(self):
        return math.degrees(math.atan2(self.point(1)[3], self.point(1)[2]))

    def path(self, t0=0, t1=1, grow=0, cut=False, start=False):
        up, down, steps = [], [], max(2, round(7*(t1-t0)))
        for i in range(steps+1):
            t = t0+(t1-t0)*i/steps
            x, y, dx, dy = self.point(t)
            h = (self.width(t)+grow)/2
            up.append((x+dy*h, y-dx*h))
            down.append((x-dy*h, y+dx*h))
        end = f'L{n(down[-1][0])} {n(down[-1][1])}' if cut else self.cap(t1, grow, down[-1])
        back = self.cap(t0, grow, up[0]) + 'Z' if start or not t0 else 'Z'
        return f'M{n(up[0][0])} {n(up[0][1])}{curve(up)}{end}{curve(down[::-1])}{back}'

    def cap(self, t, grow, to):
        h = n((self.width(t)+grow)/2)
        return f'A{h} {h} 0 0 1 {n(to[0])} {n(to[1])}'


def curve(pts):
    """Smooth line through points, as cubic segments after the first point."""
    out = ''
    for i in range(len(pts)-1):
        a, b, z, y = pts[max(i-1, 0)], pts[i], pts[i+1], pts[min(i+2, len(pts)-1)]
        out += f'C{n(b[0]+(z[0]-a[0])/6)} {n(b[1]+(z[1]-a[1])/6)} {n(z[0]-(y[0]-b[0])/6)} {n(z[1]-(y[1]-b[1])/6)} {n(z[0])} {n(z[1])}'
    return out


def hand(kind, skin):
    """Wrist at 0,0, fingers towards +x, thumb up."""
    base, dark, _, line = skin
    def finger(d, w=6.2):
        return p(d, 'none', base, w)
    if kind == 'open':
        return (finger('M7 -5L10 -16', 6.4) + finger('M12 -5L25 -11') + finger('M13 -2L29 -4') + finger('M13 2L28 4') + finger('M11 5L23 11', 5.6)
                + form('M-4 -7C3 -9 12 -10 16 -6C19 -1 18 6 14 8C8 11 2 9 -4 7Z', base, dark, -2, -3) + p('M17 -5L20 -6.4M18 -1L21 -1.4M17.5 3L20 3.4', 'none', dark, 1.6))
    if kind == 'hold':
        return (form('M-4 -7C4 -9 12 -8 17 -6L28 -4C32 -3 32 2 28 3.4C20 7 8 10 -4 7Z', base, dark, 0, -3.4)
                + form('M3 -4C3 -12 8 -17 12 -15C15 -13 12 -7 14 -4C10 0 5 0 3 -4Z', base, dark, -1.5, -1.5))
    if kind == 'point':
        return finger('M12 -5L31 -6', 6.4) + hand('fist', skin)
    # A fist, for handles, phones and bars.
    return (form('M-4 -7C3 -10 14 -12 19 -8C23 -4 23 5 19 9C13 12 3 10 -4 7Z', base, dark, -2, -3)
            + p('M12 -3.6L21 -4.4M12.5 .8L22 .6M12 5L20.5 5.4', 'none', dark, 1.7) + p('M4 -7C8 -11 14 -9 13 -3', 'none', line, 1.6, .5))


FACE = 'M-25 -10C-26 -34 -10 -42 5 -42C22 -42 31 -29 30 -12C30 -4 31.5 2 30 10C28 25 18 35 8 35C-6 35 -16 27 -21 14C-24 7 -25 0 -25 -10Z'
VEILED = 'M-15 -8C-16 -28 -4 -37 8 -37C24 -37 31 -25 30 -10C31 2 30.5 8 29 14C26 27 18 34 9 34C-2 34 -10 27 -13 16C-14.5 8 -15 0 -15 -8Z'


def features(skin, mood, hair):
    base, dark, blush, line = skin
    brow = UMBER if hair in (WHITE, '#C9C6C2') else hair
    f = e(-1, 11, 6.4, 4.4, blush, .8) + e(26, 10, 3.6, 4, blush, .8)
    f += p('M17 -3C19 2 22 6 16.5 8', 'none', line, 2.2)
    eyes = e(6, -5, 3.3, 4.3, INK) + e(23, -5, 3, 4.3, INK) + c(5, -6.6, 1.1, WHITE) + c(22.2, -6.6, 1.1, WHITE)
    eyes = part('.eyes', eyes, 14, -4)
    shut = p('M1.5 -4C4 -8.5 9 -8.5 11 -4M19 -4C21 -8.5 25.5 -8.5 27 -4', 'none', INK, 2.6)
    brows = p('M0 -15C3 -18.5 8 -18.5 11 -16M20 -16C22 -18.5 26 -18 28 -15.5', 'none', brow, 2.6)
    grin = 'M4 15C11 18.5 20 18.5 26 14C26 23 21 27.5 15 27.5C9 27.5 5 23 4 15Z'
    if mood in ('laugh', 'joy'):
        return f + (shut if mood == 'joy' else eyes) + brows + p(grin, '#7E2418') + clip(grin, e(15, 28, 8, 5, CORAL) + p('M2 13L28 12L27 18.5C19 21 11 21 4 19.5Z', WHITE))
    if mood == 'worry':
        brows = p('M0 -14C3 -17 7 -19 11 -19M20 -19C23 -19 26 -17 28 -14', 'none', brow, 2.6)
        return f + eyes + brows + p('M9 22C13 17.5 18 17.5 22 21', 'none', INK, 2.6)
    if mood == 'oh':
        return f + eyes + g(brows, 0, -3) + e(16, 21, 4.6, 5.6, '#7E2418') + e(16, 24, 2.8, 2, CORAL)
    if mood == 'rest':
        lids = p('M1.5 -5C4 -1.5 9 -1.5 11 -5M19 -5C21 -1.5 25.5 -1.5 27 -5', 'none', INK, 2.6)
        return f + lids + brows + p('M9 19C13 22 18 22 22 18.5', 'none', INK, 2.6)
    if mood == 'down':
        # Eyes on something held lower down.
        eyes = p('M1.5 -6C4 -2 9 -2 11 -6M19 -6C21 -2 25.5 -2 27 -6', 'none', INK, 2.8) + p('M3 -3L1 -1M26 -3L28 -1', 'none', INK, 1.6)
        return f + eyes + brows + p('M7 17C12 23 20 23 24 16.5', 'none', INK, 2.6)
    return f + eyes + brows + p('M6 16.5C11 23 20 23 25 15.5', 'none', INK, 2.7) + p('M4.5 15.5L7 17.5', 'none', INK, 2)


def head(who, mood):
    """Faces right. Centre of the skull on 0,0, the neck ends near y=50."""
    skin, style, hair = who['skin'], who['hair'], who.get('tint', INK)
    base, dark, _, line = skin
    shine = who.get('shine', '#5A4A44')
    cloth = who.get('veil')
    neck = p('M-17 8L-18 52C-8 62 8 62 15 52L13 26Z', base) + p('M-17 12L-17 30C-6 42 8 44 14 38L13 26Z', dark)
    if cloth:
        light, mid, deep = cloth
        o = form('M-33 2C-40 -34 -20 -53 6 -53C31 -53 42 -33 38 -6C37 10 36 22 31 32C36 44 48 50 54 62C34 88 -28 92 -52 66C-40 52 -30 36 -33 2Z', mid, deep, -7, -4,
                 p('M-30 34C-22 54 10 64 40 54M-38 58C-20 76 14 78 40 68', 'none', deep, 3) + p('M-24 -24C-20 -38 -8 -46 4 -46', 'none', light, 4))
        o += p('M-19 -8C-20 -32 -6 -42 8 -42C27 -42 35 -28 34 -10C35 6 34 12 32 18C28 32 20 39 9 39C-4 39 -14 30 -17 17C-18.5 8 -19 0 -19 -8Z', deep)
        o += form(VEILED, base, dark, -4, -2, p('M-20 -20C-8 -34 18 -36 34 -24L34 -40L-20 -40Z', dark))
    else:
        o = neck + form(FACE, base, dark, -5, -2)
    o += features(skin, mood, hair)
    if style == 'helmet':
        shell, stripe = who.get('shell', (CREAM, OAT, SAMBAL))[:2], who.get('shell', (CREAM, OAT, SAMBAL))[2]
        o += p('M-20 16C-14 28 -4 36 7 37', 'none', COCOA, 4) + clip(VEILED if cloth else FACE, p('M-26 -20C2 -26 22 -26 36 -16L34 -7C22 -16 4 -16 -12 -7Z', dark, o=.75))
        o += form('M-38 8C-46 -36 -24 -63 8 -63C36 -63 47 -40 43 -16C30 -25 6 -26 -10 -18C-15 -6 -15 8 -13 22C-18 31 -32 29 -35 20Z', *shell, -6, -5,
                  p('M-42 -24C-30 -46 20 -52 46 -30L46 -42C24 -64 -30 -58 -46 -36Z', stripe) + p('M-31 -6C-33 -14 -32 -20 -30 -25', 'none', WHITE, 4) + p('M-22 -43C-16 -51 -8 -55 0 -56', 'none', CORAL, 3.4))
        o += form('M-13 -20C4 -35 32 -34 46 -20C50 -16 48 -9 43 -11C28 -21 8 -22 -9 -13C-14 -12 -16 -17 -13 -20Z', NAVY, '#1B2B49', -3, -3, p('M0 -25C10 -29 22 -28 30 -24', 'none', SKY, 3))
        return o + c(-20, -6, 4.5, COCOA) + c(-20, -6, 1.8, STEEL)
    if cloth:
        return o
    ear = form(oval(-22, 2, 7, 9), base, dark, -1.5, -1) + p('M-25 -1C-21 -4 -18 0 -21 5', 'none', line, 1.7)
    if style == 'short':
        o += form('M-29 0C-36 -18 -34 -46 -6 -51C18 -56 37 -42 33 -17C28 -26 20 -31 9 -30C-3 -26 -13 -26 -18 -16C-18 -9 -20 -4 -22 0Z', hair, '#120E0C', -4, -3,
                  p('M-22 -28C-16 -40 -4 -45 8 -45M-12 -28C-4 -35 6 -38 18 -37', 'none', shine, 2.6)) + ear
    elif style == 'curly':
        o += form('M-28 2C-40 -8 -38 -28 -30 -34C-30 -48 -14 -56 -4 -52C6 -60 24 -56 28 -46C38 -40 38 -24 32 -18C24 -28 12 -30 4 -28C-6 -26 -14 -24 -18 -14C-18 -8 -20 -2 -22 2Z', hair, '#120E0C', -4, -3,
                  p('M-24 -30C-22 -38 -14 -42 -8 -40M0 -46C6 -50 14 -48 18 -42M-6 -34C0 -38 8 -38 12 -34', 'none', shine, 2.6)) + ear
        if who.get('beard'):
            o += p('M-22 6C-22 26 -6 42 9 42C22 42 32 28 31 10C28 14 26 12 23 11C18 9 10 10 6 13C0 16 -8 14 -14 6C-17 2 -21 2 -22 6Z', hair)
            o += p('M6 17C11 23 20 23 25 16', WHITE, None) if mood in ('laugh', 'joy') else p('M8 19C12 23 19 23 23 18', 'none', base, 2.4)
    elif style == 'grey':
        o += form('M-28 4C-38 -14 -34 -40 -12 -46C10 -52 32 -46 32 -22C22 -34 0 -36 -14 -26C-18 -18 -19 -6 -22 2Z', '#D8D4CF', '#A9A39D', -4, -3, p('M-22 -26C-16 -36 -4 -40 8 -40', 'none', WHITE, 2.8)) + ear
        o += p('M5 12C10 8 14 10 16 11C18 10 22 8 27 11C24 16 19 15 16 14C13 15.5 8 16 5 12Z', '#D8D4CF')
        o += p('M-20 -6L-3 -6', 'none', COCOA, 2) + p(oval(6, -5, 8.6, 8) + oval(23, -5, 7, 8), 'none', COCOA, 2) + p('M14.5 -6L16 -6', 'none', COCOA, 2)
    elif style in ('bob', 'bun', 'long'):
        o += form('M-30 6C-40 -18 -34 -50 -4 -53C24 -56 38 -38 33 -12C30 -24 24 -32 14 -34C2 -24 -8 -20 -17 -18C-17 -8 -18 0 -21 8Z', hair, '#120E0C', -4, -3,
                  p('M-24 -24C-20 -38 -8 -46 6 -46M-16 -26C-8 -30 2 -35 10 -41', 'none', shine, 2.6))
        o += (ear + c(-22, 12, 2.4, HONEY)) if style == 'bun' else p('M-30 0C-34 16 -30 26 -24 30C-18 26 -17 10 -18 -14Z', hair)
    if who.get('band'):
        light, mid, deep = who['band']
        o += form('M-32 -16C-34 -44 -12 -56 6 -55C28 -54 38 -36 34 -18C22 -30 -8 -32 -32 -16Z', mid, deep, -5, -4, ''.join(c(x, y, 2.4, light) for x, y in ((-20, -30), (-8, -42), (6, -35), (18, -44), (24, -31))))
        o += form('M-30 -14C-40 -14 -48 -6 -46 2C-38 4 -32 -2 -28 -10Z', mid, deep, -2, -2)
    return o


def hair_back(who):
    hair = who.get('tint', INK)
    if who['hair'] == 'bun':
        return form(oval(-24, -44, 16, 15), hair, '#120E0C', -4, -3, p('M-34 -46C-32 -54 -24 -57 -18 -54', 'none', '#5A4A44', 2.4))
    if who['hair'] == 'bob':
        return form('M-30 -20C-42 10 -38 32 -28 40C-10 46 6 42 14 34L10 -20Z', hair, '#120E0C', -4, -3)
    if who['hair'] == 'long':
        return form('M-30 -20C-44 14 -46 50 -40 84C-26 94 -4 92 8 84L16 -20Z', hair, '#120E0C', -4, -3, p('M-32 20C-36 44 -34 62 -32 76', 'none', '#5A4A44', 2.6))
    return ''


TORSO = 'M-32 4C-34 -30 -36 -52 -43 -84C-46 -102 -36 -110 -17 -115L15 -115C33 -110 43 -101 41 -84C37 -52 35 -30 34 4C14 9 -14 9 -32 4Z'
SLIM = 'M-31 4C-35 -18 -26 -40 -30 -62C-38 -80 -40 -104 -16 -113L14 -113C36 -105 37 -80 30 -62C27 -40 36 -18 33 4C14 9 -14 9 -31 4Z'
KURUNG = 'M-38 62C-37 20 -28 -34 -31 -62C-39 -82 -40 -104 -16 -113L14 -113C36 -105 38 -82 31 -62C29 -34 40 20 42 62C18 70 -14 70 -38 62Z'


def bloom(x, y, s, petal, heart, turn=0):
    """A batik flower, the pattern Foodify's customers wear."""
    return g(''.join(e(n(6.5*math.cos(a)), n(6.5*math.sin(a)), 4.6, 4.6, petal) for a in (math.radians(i*72-90) for i in range(5))) + c(0, 0, 3, heart), x, y, s, turn=turn)


def dress(who):
    """Clothes on the chest, hip on 0,0."""
    light, mid, deep = who['top']
    style, shape = who.get('wear', 'tee'), {'kurung': KURUNG}.get(who.get('wear'), SLIM if who.get('slim') else TORSO)
    on = p('M-30 -20C-20 -14 -12 -14 -4 -18M30 -44C22 -38 16 -38 10 -40', 'none', deep, 2.6, .55)
    if style == 'jacket':
        on = p('M-50 -90C-20 -78 20 -78 50 -90L50 -120L-50 -120Z', NAVY) + p('M-48 -89C-20 -77 20 -77 48 -89', 'none', CREAM, 3)
        on += p('M-48 -46C-16 -40 16 -40 48 -46L48 -32C16 -26 -16 -26 -48 -32Z', CREAM) + p('M14 -46L50 -48L50 -30L16 -28Z', OAT)
        on += p('M8 -112L9 10', 'none', deep, 2.6) + p('M-28 -14L-12 -11M20 -11L32 -14', 'none', deep, 3)
    if style == 'kurung':
        on = ''.join(bloom(x, y, s, light, HONEY, t) for x, y, s, t in ((-18, -78, .9, 0), (16, -66, .8, 20), (-8, -40, 1, 40), (22, -22, .9, 10), (-20, -2, .9, 30), (8, 16, 1, 0), (-24, 38, .9, 50), (28, 42, .9, 20)))
        on += p('M-40 52C-14 60 18 60 44 52', 'none', light, 3)
    if style == 'batik':
        on = ''.join(bloom(x, y, s, light, HONEY, t) for x, y, s, t in ((-24, -84, 1, 0), (24, -76, 1, 20), (-10, -52, .8, 40), (26, -36, .9, 10), (-24, -24, 1, 30), (14, -8, .9, 0)))
        on += p('M6 -112L7 10', 'none', deep, 2.4)
    if style == 'stripe':
        on = ''.join(p(f'M-50 {y}C-16 {y+7} 16 {y+7} 50 {y}', 'none', light, 6) for y in (-88, -68, -48, -28, -8))
    o = form(shape, mid, deep, -8, -3, on)
    if style in ('batik', 'shirt'):
        o += p('M-16 -116L4 -98L-14 -90L-24 -108Z', light) + p('M14 -116L6 -98L20 -92L24 -108Z', light)
    elif style == 'jacket':
        o += p('M-20 -112C-16 -122 14 -122 20 -112L16 -100C6 -94 -8 -94 -16 -100Z', '#1F3152')
    elif style != 'kurung':
        o += p('M-17 -114C-8 -103 8 -103 15 -114', 'none', light, 4)
    if who.get('apron'):
        light, mid, deep = who['apron']
        o += p('M-20 -88L-14 -114M18 -88L12 -114', 'none', mid, 5)
        o += form('M-22 -90C-8 -86 8 -86 20 -90C22 -70 30 -56 38 -48L40 26C16 34 -14 34 -36 26L-36 -48C-28 -56 -23 -70 -22 -90Z', mid, deep, -7, -3, p('M-16 -32C-6 -28 10 -28 20 -32L20 -12C10 -6 -6 -6 -16 -12Z', deep, o=.55) + p('M-16 -32C-6 -28 10 -28 20 -32', 'none', light, 2.6))
    if who.get('towel'):
        o += form('M-30 -108C-24 -114 -16 -114 -10 -110C-8 -80 -10 -58 -12 -44L-34 -46C-34 -70 -36 -92 -30 -108Z', WHITE, OAT, -4, -2, p('M-36 -56L-10 -54M-36 -62L-10 -60', 'none', SAMBAL, 2))
    return o


def shoe(x, y, who, turn=0):
    light, mid, deep = who.get('shoes', (WHITE, CREAM, SAND))
    s = form('M-11 -20C-6 -17 4 -17 9 -20C13 -12 22 -8 30 -5C35 -3 35 3 33 4L-13 4C-15 -4 -14 -13 -11 -20Z', mid, deep, -3, -3, p('M9 -13L15 -10M5 -9L11 -6', 'none', deep, 2))
    return g(s + r(-14, 1, 49, 6, light if light != WHITE else '#EFE7DA', 3), x, y, turn=turn)


def arm(who, shoulder, reach, name, item, bend):
    """name is .near or .far. A bent arm is cut at the elbow, so .near2 and .far2 can turn there."""
    elbow, wrist, kind = reach[:3]
    light, mid, deep = who['top']
    skin, long, wear = who['skin'], who.get('sleeve', .5), who.get('wear')
    limb = Limb(shoulder, elbow, wrist, (25, 20, 13.5) if not who.get('slim') else (22, 17, 12))
    turn = (reach[3] if len(reach) > 3 and reach[3] is not None else limb.turn())
    x, y = limb.pts[-1]
    band = ''
    if wear == 'jacket':
        band = p(limb.path(.56, .68, 9, cut=True), CREAM) + p(limb.path(.93, 1, 9, cut=True), NAVY)
    if wear == 'stripe':
        band = ''.join(p(limb.path(t, t+.07, 9, cut=True), light) for t in (.1, .26, .42))
    if wear in ('kurung', 'batik'):
        band = ''.join(bloom(limb.point(t)[0]+j, limb.point(t)[1], .8, light, HONEY) for t, j in ((.12, -3), (.36, 4), (.62, -2), (.86, 2)) if t < long)

    def stretch(t0, t1):
        o, end = '', min(long, t1)
        if long < .95:
            o = form(limb.path(t0, t1, start=True), skin[0], skin[1], -4, -3)
        if end - t0 < .05:
            return o
        o += form(limb.path(t0, end, 7, cut=end == long, start=True), mid, deep, -5, -3, band)
        return o + (p(limb.path(max(long-.05, 0), long, 8, cut=True), NAVY if wear == 'jacket' else deep if wear != 'stripe' else mid) if end == long else '')
    o = item + g(hand(kind, skin), x, y, turn=n(turn))
    if bend:
        o = part(name+'2', o + stretch(.5, 1), *limb.point(.5)[:2]) + stretch(0, .5)
    else:
        o += stretch(0, 1)
    return part(name, o, *shoulder)


def person(who, near, far, x=0, y=0, s=1, lean=0, tilt=0, mood='smile', legs=((-15, -92), (-26, -18), (22, -94), (22, -18)),
           hip=(0, -170), flip=False, behind=None, held=None, feet=(0, 0), nod=(0, 0), cls='', bend=''):
    """Full figure, feet on y=0, about 385 tall, facing right unless flipped.

    near and far are arms: elbow, wrist, hand kind, then optionally the hand's angle and thumb-down.
    legs is near knee, near ankle, far knee, far ankle, or None when something hides them.
    bend names the arms that turn at the elbow: 'near', 'far' or both.
    behind and held are props (body, x, y, scale, turn) drawn under the far hand and under the near hand.
    """
    global side
    side = -1 if flip else 1
    a = math.radians(lean)
    def up(px, py):
        return hip[0]+px*math.cos(a)-py*math.sin(a), hip[1]+px*math.sin(a)+py*math.cos(a)
    def prop(item):
        body, px, py, ps, *turn = item
        return g(body, px, py, ps, turn=-turn[0] if turn and flip else turn[0] if turn else 0, flip=flip)
    neck = up(0, -118)
    skull = (neck[0]+2+nod[0], neck[1]-42+nod[1])
    o = arm(who, up(30 if not who.get('slim') else 24, -96), far, '.far', prop(behind) if behind else '', 'far' in bend) if far else ''
    o = part('.body', o + part('.head', g(hair_back(who), *skull, turn=tilt), *neck), *hip)
    if legs:
        light, mid, deep = who.get('legs', (SKY, DENIM, NAVY))
        nk, na, fk, fa = legs
        if who.get('wear') == 'kurung':
            o += shoe(na[0], na[1]+11, who, feet[0]) + shoe(fa[0], fa[1]+11, who, feet[1])
            o += form(f'M{hip[0]-30} {hip[1]+30}C{hip[0]-32} {hip[1]+90} {na[0]-22} {na[1]-40} {na[0]-20} {na[1]+2}C{na[0]+10} {na[1]+12} {fa[0]-10} {fa[1]+12} {fa[0]+20} {fa[1]+2}C{fa[0]+22} {fa[1]-40} {hip[0]+36} {hip[1]+90} {hip[0]+34} {hip[1]+30}Z', mid, deep, -10, -2, p(f'M{hip[0]+4} {hip[1]+60}L{hip[0]+8} {fa[1]+12}', 'none', deep, 4))
        else:
            for px, knee, ankle, t in ((16, fk, fa, feet[1]), (-14, nk, na, feet[0])):
                limb = Limb((hip[0]+px, hip[1]-2), knee, ankle, (37, 28, 21))
                o += shoe(ankle[0], ankle[1]+11, who, t) + form(limb.path(cut=True), mid if px < 0 else deep, deep if px < 0 else who.get('far', '#1E3052'), -6, -2)
                o += p(limb.path(.94, 1, 3, cut=True), light if px < 0 else mid)
    face = part('.head', g(head(who, mood), *skull, turn=tilt), *neck)
    front = arm(who, up(-31 if not who.get('slim') else -24, -96), near, '.near', prop(held) if held else '', 'near' in bend) if near else ''
    # A veil falls over the shoulder, unless the hand is up at the face.
    top = front + face if who.get('veil') and near and near[1][1] > neck[1] else face + front
    o += part('.body', g(dress(who), *hip, turn=lean) + top, *hip)
    side = 1
    return part('.', g(o, x, y, s, cls, flip=flip), x, y).replace('data-part="."', f'data-part="{who["name"]}"').replace('data-part=".', f'data-part="{who["name"]}.')


# --- The bag, the scooter and the box ---------------------------------------------------

def smile(x, y, s=1, fill=CREAM):
    """Foodify's own mark: two dots over a wide smile."""
    return g(p('M-26 0Q0 22 26 0', 'none', fill, 8) + c(-13, -15, 5, fill) + c(13, -15, 5, fill), x, y, s)


def bagface(mood):
    f = e(-25, 7, 6.5, 4.2, '#F27F4E', .85) + e(21, 7, 6, 4.2, '#F27F4E', .85)
    if mood == 'rest':
        return f + p('M-19 -4C-16 0 -11 0 -8 -4M5 -4C8 0 13 0 16 -4', 'none', INK, 3) + p('M-6 8C-3 11 1 11 4 8', 'none', INK, 3)
    if mood == 'joy':
        d = 'M-10 4C-5 7 3 7 8 4C8 13 4 17 -1 17C-6 17 -10 13 -10 4Z'
        return f + p('M-20 -3C-17 -9 -11 -9 -8 -3M5 -3C8 -9 14 -9 17 -3', 'none', INK, 3) + p(d, '#7E2418') + clip(d, e(-1, 17, 6, 4, CORAL))
    f += part('bag.eyes', e(-14, -4, 3.6, 4.6, INK) + e(11, -4, 3.6, 4.6, INK) + c(-15, -6, 1.3, WHITE) + c(10, -6, 1.3, WHITE), -1, -3)
    if mood == 'oh':
        return f + e(-1, 10, 4, 5, '#7E2418')
    if mood == 'worry':
        return f + p('M-20 -14L-11 -17M8 -17L17 -14', 'none', INK, 2.6) + p('M-8 13C-4 8 2 8 6 13', 'none', INK, 3)
    return f + p('M-10 6C-6 13 4 13 8 6', 'none', INK, 3)


def bag(mood='smile', cls='', full=False):
    """The smiling paper bag, about 116 wide and 160 tall."""
    b = p('M-24 -122C-26 -164 26 -168 26 -126', 'none', OCHRE, 6)
    b += p('M-50 -118L-22 -130L64 -122L40 -114Z', '#A86200')
    if full:
        b += g(p('M-20 4L-26 -34C-12 -40 -4 -30 2 -14L4 4Z', LEAF) + p('M-6 4L4 -40C18 -40 22 -22 14 4Z', PANDAN) + p('M-8 0L-20 -26M6 0L8 -28', 'none', MINT, 2.4), 6, -118)
        b += form(box(26, -146, 22, 30, 5), WHITE, OAT, -5, 0, r(26, -138, 22, 12, SAMBAL))
    b += p('M40 -114L64 -122L68 -8L48 2Z', OCHRE) + p('M40 -114L53 -66L48 2Z', '#B56C00')
    b += form('M-50 -118L40 -114L48 2C16 4 -20 4 -48 0C-46 -40 -48 -80 -50 -118Z', MANGO, AMBER, -7, -5,
              p('M-50 -119L40 -115L41 -104L-50 -108Z', HONEY) + p('M-42 -84C-40 -54 -41 -30 -40 -12', 'none', HONEY, 5) + p('M26 -92L32 -78L28 -60M-30 -10L-14 -14', 'none', AMBER, 3))
    b += p('M-28 -112C-30 -158 22 -160 20 -110', 'none', AMBER, 6.5) + p('M-26 -122C-24 -140 -12 -148 -2 -148', 'none', HONEY, 2.4)
    b += g(bagface(mood), -1, -52, 1.12)
    return part('bag', g(b, cls=cls) if cls else b)


def wheel(x, flat=False):
    w = c(0, 0, 36, INK) + p('M-29 -8A30 30 0 0 1 -8 -29', 'none', '#5D534D', 4) + c(0, 0, 25, SLATE) + c(-1, -1, 23, '#DDE1E6')
    w += part('wheel.back' if x < 0 else 'wheel.front', ''.join(g(p('M-3 -5L-4.5 -21L4.5 -21L3 -5Z', SLATE), turn=t) for t in range(0, 360, 60))) + c(0, 0, 9, INK) + c(-1, -1, 4, STEEL)
    if not flat:
        return g(w, x, -36, cls='wheel')
    return p(f'M{x-42} -6C{x-46} 2 {x-36} 3 {x-20} 3L{x+24} 3C{x+40} 3 {x+46} 0 {x+40} -8Z', INK) + g(w, x, -32)


def scooter(flat=False):
    """Side view facing right, about 300 long. Returns (behind the rider's legs, in front of them)."""
    o = p('M104 -36L90 -92', 'none', SLATE, 9) + p('M102 -40L90 -88', 'none', STEEL, 3)
    o += form('M-66 -66L-16 -60L-8 -26L-44 -20L-84 -30Z', SLATE, '#59606C', -4, -4, p('M-52 -50L-28 -47M-54 -41L-26 -38', 'none', STEEL, 3))
    under, o = part('chassis', o, 0, -36) + wheel(-92, flat) + wheel(104), ''
    o += form('M-136 -45C-138 -52 -132 -54 -126 -53L-26 -40C-18 -38 -18 -26 -26 -26L-122 -33C-130 -34 -135 -38 -136 -45Z', STEEL, SLATE, 0, -4, p('M-124 -48L-40 -37', 'none', WHITE, 2.6))
    o += form('M-154 -114C-160 -100 -150 -84 -138 -76C-128 -90 -70 -96 -52 -62L-42 -44L-4 -44L10 -104C-40 -116 -100 -124 -154 -114Z', SAMBAL, BRICK, -7, -5,
              p('M-140 -103C-96 -106 -50 -102 -14 -88', 'none', CORAL, 5) + p('M-60 -74C-44 -70 -30 -58 -22 -44L-2 -44L4 -84C-18 -72 -40 -74 -60 -74Z', BRICK))
    o += form('M-160 -110C-160 -118 -148 -120 -142 -116L-140 -98C-150 -94 -158 -100 -160 -110Z', HONEY, AMBER, -2, -2)
    o += form('M-132 -112C-134 -128 -114 -131 -98 -130L-28 -127C-10 -126 6 -120 10 -106C-30 -100 -90 -104 -132 -112Z', '#6A4A2C', UMBER, -4, -5, p('M-118 -123L-40 -120', 'none', '#9A7449', 3.5))
    o += form('M-50 -48L74 -48C82 -46 82 -34 72 -33L-36 -33C-46 -35 -50 -40 -50 -48Z', BRICK, WINE, -2, -6)
    o += p('M72 -178L46 -199', 'none', INK, 7) + p('M46 -199L24 -202', 'none', INK, 10)
    # The leg shield stands in front of the knees.
    f = form('M40 -46C52 -54 54 -84 54 -112C55 -140 58 -156 66 -170L86 -172C90 -142 104 -112 103 -84C102 -64 90 -46 74 -40Z', SAMBAL, BRICK, -9, -3,
              p('M70 -160C68 -120 72 -90 64 -62', 'none', CORAL, 5) + p('M84 -128C92 -108 94 -92 90 -76', 'none', CREAM, 6))
    f += form('M58 -40C58 -76 84 -90 110 -87C138 -83 152 -62 151 -42C151 -37 142 -36 139 -42C134 -60 120 -70 104 -70C88 -70 76 -58 72 -40C70 -35 58 -34 58 -40Z', SAMBAL, BRICK, -4, -5, p('M74 -66C82 -78 98 -82 112 -80', 'none', CORAL, 4))
    f += p('M66 -178L56 -218', 'none', INK, 3.5) + form(oval(53, -223, 13, 9), '#4A413C', INK, -2, -2, e(51, -224, 8, 5, GLASS))
    f += form('M54 -170C52 -190 76 -198 94 -188C104 -182 104 -166 94 -162C80 -158 62 -160 54 -170Z', SAMBAL, BRICK, -4, -4, p('M62 -180C68 -186 76 -188 84 -187', 'none', CORAL, 3.5))
    f += form('M92 -188C104 -186 108 -166 96 -162C90 -168 89 -180 92 -188Z', '#FFF3C4', HONEY, -2, -2)
    return under + part('chassis', o, 0, -36), part('chassis', f, 0, -36)


def crate():
    """The delivery box on the rack, over the back wheel."""
    b = p('M-168 -122L-88 -122M-150 -122L-140 -112M-104 -122L-100 -116', 'none', INK, 6)
    b += form(box(-196, -218, 104, 94, 10), NAVY, '#1E3052', -14, -3, p('M-196 -150L-92 -150L-92 -138L-196 -138Z', CREAM) + p('M-106 -150L-92 -150L-92 -138L-106 -138Z', OAT) + p('M-186 -196L-186 -164', 'none', SKY, 4))
    b += smile(-147, -176, .9, HONEY)
    lid = form(box(-201, -230, 114, 20, 8), DENIM, NAVY, -10, -5, p('M-190 -223L-130 -223', 'none', SKY, 3.5)) + r(-154, -216, 20, 10, STEEL, 3)
    return b + lid


def ride(who, mood='smile', near=None, far=None, tilt=0, look=None, turn=0):
    """A rider under way, wheels on y=0."""
    back, front = scooter()
    man = person(who, near or ((30, -56), (80, -84), 'fist', -6), far or ((58, -66), (94, -88), 'fist', -6), -52, -128, .86, lean=11, tilt=tilt, mood=mood,
                 legs=((70, 4), (60, 62), (82, -4), (78, 62)), hip=(0, 0), feet=(0, 4))
    return part('ride', g(back + part('chassis', crate() + man, 0, -36) + front, cls='bob', turn=turn), -92, 0)


def parked():
    back, front = scooter()
    return p('M-30 -36L-44 2', 'none', INK, 6) + back + part('chassis', crate(), 0, -36) + front


# --- Food ---------------------------------------------------------------------------------

def steam(x, y, s=1, fill=WHITE):
    return g(''.join(part(f'steam{i+1}', p(f'M{i*24} 0C{i*24-14} -16 {i*24+14} -30 {i*24} {-48-(i == 0)*12}', 'none', fill, 6, .9), i*24, 0) for i in (-1, 0, 1)), x, y, s, cls='steam')


def noodles(x, y, s=1, cls=''):
    """A bowl of curry mee, base on 0,0, about 200 wide."""
    b = e(0, -72, 98, 24, '#F2EADB') + e(0, -71, 90, 19, OCHRE) + e(-4, -73, 82, 15, '#E07A1F')
    b += p('M-70 -74C-50 -96 -22 -84 -6 -72M-60 -68C-34 -92 -4 -90 16 -70M-30 -66C-8 -86 24 -88 40 -72', 'none', HONEY, 6) + p('M-50 -74C-36 -84 -20 -82 -10 -74', 'none', STRAW, 3)
    b += form(oval(38, -80, 21, 14), WHITE, OAT, -2, -2) + form(oval(39, -81, 10, 7.5), MANGO, AMBER, -2, -2)
    b += form('M-34 -84C-36 -100 -18 -106 -8 -98C0 -90 -6 -80 -14 -78C-8 -86 -14 -94 -22 -92C-28 -90 -26 -84 -24 -80Z', CORAL, SAMBAL, -2, -2)
    b += p('M66 -70C62 -84 72 -92 84 -92C86 -80 78 -70 66 -70Z', PANDAN) + p('M60 -72C50 -82 54 -94 62 -98C70 -90 70 -80 60 -72Z', LEAF)
    bowl = 'M-98 -72C-60 -46 60 -46 98 -72C98 -30 66 -8 40 -4L40 0L-40 0L-40 -4C-66 -8 -98 -30 -98 -72Z'
    b += form(bowl, WHITE, '#E9DFCD', -14, -4, p('M-96 -52C-54 -26 54 -26 96 -52', 'none', PANDAN, 4) + ''.join(bloom(i*30, -26+abs(i)*5, .95, SAMBAL, HONEY, i*20) for i in (-2, -1, 0, 1, 2)))
    return g(b, x, y, s, cls)


def lemak(x, y, s=1, cls='', open_=False):
    """Nasi lemak: rice, egg, cucumber, anchovies and sambal on a banana leaf. Closed, it is the paper packet."""
    if not open_:
        b = form('M-52 0L-30 -46C-22 -66 -6 -84 2 -88C12 -80 30 -56 36 -44L54 0C20 5 -20 5 -52 0Z', '#D9A366', '#B97F42', -9, -4,
                 p('M2 -88C-4 -60 -12 -24 -8 4M2 -88C16 -60 26 -30 30 2', 'none', '#B97F42', 3) + p('M-30 -28C-24 -44 -16 -58 -8 -68', 'none', '#F0C68E', 4))
        b += form('M-14 -78C-24 -92 -12 -100 0 -92C12 -102 26 -92 16 -78C8 -72 -6 -72 -14 -78Z', LEAF, PANDAN, -3, -3) + p('M-14 -76C-4 -70 8 -70 16 -76', 'none', SAMBAL, 4)
        return g(b, x, y, s, cls)
    b = form('M-104 -14C-90 -30 -40 -36 6 -34C54 -34 92 -28 106 -12C90 2 40 8 -4 7C-50 6 -92 0 -104 -14Z', LEAF, PANDAN, -4, -4, p('M-100 -13C-40 -18 40 -18 102 -12', 'none', MINT, 2.5))
    b += form('M-46 -16C-46 -52 -20 -62 -2 -62C20 -62 42 -50 42 -16C20 -8 -26 -8 -46 -16Z', WHITE, OAT, -10, -3, ''.join(e(a, b_, 3.6, 2, OAT) for a, b_ in ((-24, -30), (-8, -44), (6, -28), (-14, -18), (18, -40), (24, -20))))
    b += form('M26 -14C22 -30 44 -38 58 -32C74 -28 76 -12 62 -8C48 -4 30 -6 26 -14Z', SAMBAL, BRICK, -4, -4, p('M38 -24C44 -29 52 -29 58 -26', 'none', CORAL, 3.5))
    b += form(oval(-62, -18, 22, 14), WHITE, OAT, -2, -2) + form(oval(-62, -19, 11, 8), MANGO, AMBER, -2, -2)
    b += ''.join(form(oval(a, -6+i*2, 12, 8), MINT, LEAF, -1, -3) for i, a in enumerate((-20, -6, 8)))
    return g(b, x, y, s, cls)


def teh(x, y, s=1, cls=''):
    """Teh tarik in a glass mug."""
    b = p('M22 -56C46 -58 46 -18 20 -20', 'none', '#A9CDD8', 7)
    b += form('M-28 -72L28 -72L23 0L-23 0Z', FROST, GLASS, -7, -2, p('M-25 -58L25 -58L21 -6L-20 -6Z', '#D08A4E') + p('M8 -58L26 -58L20 -4L6 -4Z', '#B46F36') + p('M-28 -64L28 -64L26 -48C14 -42 -14 -42 -26 -48Z', '#F7DDB9') + p('M-15 -40L-13 -14', 'none', '#EBB584', 4))
    b += form(oval(0, -70, 28, 8), '#FFF1DC', '#F0CFA4', -3, -2, c(-8, -71, 2.4, WHITE) + c(6, -69, 3, WHITE))
    return g(b, x, y, s, cls)


def kopi(x, y, s=1):
    """Kopitiam cup and saucer with a green flower."""
    b = form(oval(0, -5, 48, 9), WHITE, OAT, -4, -3) + p('M26 -40C46 -42 46 -14 20 -14', 'none', OAT, 6)
    b += form('M-30 -48L30 -48C30 -22 18 -8 10 -7L-10 -7C-18 -8 -30 -22 -30 -48Z', WHITE, OAT, -7, -2, bloom(-4, -28, 1.05, LEAF, SAMBAL) + p('M-30 -44L30 -44', 'none', PANDAN, 2.6))
    return g(b + form(oval(0, -48, 30, 8), WHITE, OAT, -1, -1) + e(0, -47, 24, 5.5, '#5A3014'), x, y, s)


def leafy(x, y, s=1):
    """A monstera-like plant in a clay pot."""
    def frond(turn, size, fill, dark):
        return g(form('M0 0C-30 -14 -34 -56 0 -84C34 -56 30 -14 0 0Z', fill, dark, -5, -3, p('M0 0L0 -74M0 -20L-16 -34M0 -20L16 -34M0 -42L-14 -56M0 -42L14 -56', 'none', dark, 2.6)), 0, -62, size, turn=turn)
    b = p('M0 -44C-6 -70 -20 -80 -34 -90M0 -44C4 -74 20 -84 36 -92M0 -40L2 -96', 'none', PANDAN, 5)
    b += frond(-62, .85, PANDAN, FOREST) + frond(62, .85, PANDAN, FOREST) + frond(-28, 1.1, LEAF, PANDAN) + frond(30, 1.05, LEAF, PANDAN) + frond(2, 1.2, '#6CBF8B', LEAF)
    b = part('plant', b, 0, -46) + form('M-30 -50L30 -50L22 0L-22 0Z', '#D9764A', '#B2562F', -8, -2) + form(box(-35, -58, 70, 14, 5), '#E88D60', '#C2663A', -6, -3)
    return g(b, x, y, s)


def palm(x, y, s=1):
    b = form('M-7 0C0 -60 -8 -110 -2 -160L8 -160C6 -110 16 -60 11 0Z', '#A9763C', BARK, -4, 0, ''.join(p(f'M-10 {a}L16 {a-5}', 'none', BARK, 3) for a in range(-140, 0, 22)))
    top = ''
    for dx, dy, up, f, d in ((-84, 14, -44, PANDAN, FOREST), (86, 10, -46, PANDAN, FOREST), (-70, 52, -14, LEAF, PANDAN), (72, 50, -16, LEAF, PANDAN), (-66, -34, -74, LEAF, PANDAN), (70, -38, -78, LEAF, PANDAN)):
        top += form(f'M2 -160Q{dx*.5} {-160+up} {dx} {-160+dy}Q{dx*.62} {-160+up*.35+dy*.3+10} {n(dx*.4)} {n(-160+up*.3+16)}Q{n(dx*.2)} -152 2 -160Z', f, d, -3, -5)
    return g(b + part('palm', top, 3, -156), x, y, s)


# --- Places -------------------------------------------------------------------------------

BLOB = 'M58 372C40 250 96 140 214 112C300 92 352 56 460 62C590 68 694 128 730 236C764 336 756 452 690 506C640 546 540 552 400 552C250 552 150 556 104 506C72 470 62 420 58 372Z'


def stage(back='', wall=WALL, floor=FLOOR, line=452):
    """The scene's ground: a soft shape holding a far view and a floor."""
    return p(BLOB, wall) + clip(BLOB, back + (p(f'M0 {line}L800 {line}L800 600L0 600Z', floor) if floor else ''))


def shadow(x, y, rx, ry=None, o=.16):
    return e(x, y, rx, ry or n(rx*.09+3), COCOA, o)


def cloud(x, y, s=1, fill=WHITE):
    return part(f'cloud{x}', g(p('M-60 0C-90 0 -88 -36 -58 -34C-54 -66 -6 -68 2 -40C24 -56 54 -38 46 -18C68 -18 66 0 50 0Z', fill), x, y, s, 'float'), x, y)


def skyline(x, y, s=1, near=HAZE, far='#FFE8B8', lit=WALL):
    """Kuala Lumpur far away: city blocks, the needle tower and the two towers with their bridge."""
    def tower(dx):
        t = p(f'M{dx-24} 0L{dx-24} -150L{dx-19} -150L{dx-19} -200L{dx-13} -200L{dx-13} -236L{dx-7} -236L{dx} -270L{dx+7} -236L{dx+13} -236L{dx+13} -200L{dx+19} -200L{dx+19} -150L{dx+24} -150L{dx+24} 0Z', near) + p(f'M{dx} -268L{dx} -300', 'none', near, 3)
        return t + ''.join(p(f'M{dx-12} {-a}L{dx+12} {-a}', 'none', lit, 3) for a in (30, 56, 82, 108, 134, 166))
    def block(a, w, h, f, roof=0):
        b = p(f'M{a} 0L{a} {-h}L{a+w} {-h-roof}L{a+w} 0Z', f)
        return b + ''.join(p(f'M{a+10+i*14} {-h+18}L{a+10+i*14} -20', 'none', lit, 3) for i in range(max(1, (w-12)//14)) if f == near)
    back = block(-340, 70, 120, far, 14) + block(-206, 60, 172, far) + block(-96, 60, 128, far) + block(96, 64, 178, far, -12) + block(214, 70, 156, far, 16) + block(330, 60, 110, far)
    needle = p('M-156 0L-151 -196L-143 -196L-138 0Z', near) + p('M-172 -206C-170 -216 -124 -216 -122 -206C-128 -192 -166 -192 -172 -206Z', near) + p('M-162 -214L-147 -240L-132 -214Z', near) + p('M-147 -238L-147 -278', 'none', near, 3)
    front = block(-290, 66, 92, near) + block(-108, 48, 80, near) + block(116, 56, 110, near) + block(186, 62, 78, near) + block(270, 72, 124, near)
    return g(back + needle + front + tower(-32) + tower(44) + r(-12, -140, 36, 8, near), x, y, s)


def shutters(x, y, fill, dark):
    return (r(x-17, y-4, 34, 62, CREAM, 3) + form(box(x-14, y, 28, 54, 2), fill, dark, -4, -2, p(f'M{x} {y}L{x} {y+54}', 'none', dark, 2.5)
            + ''.join(p(f'M{x-10} {y+a}L{x-3} {y+a}M{x+3} {y+a}L{x+10} {y+a}', 'none', dark, 2) for a in (10, 19, 28, 37, 46))))


def shophouse(x, y, s=1, tones=(CREAM, OAT, LEAF, PANDAN), inside='', roof=(CORAL, '#D9583F', BRICK), w=200, top=True):
    """A two-storey Malaysian shophouse. The ground floor is left open for `inside`."""
    wall, dark, fill, deep = tones
    h = -330 if top else -176
    b = form(f'M{-w/2} 0L{-w/2} {h}L{w/2} {h}L{w/2} 0Z', wall, dark, -12, 0)
    if top:
        b += form(f'M{-w/2-12} {h}L{-w/2+10} {h-46}L{w/2-10} {h-46}L{w/2+12} {h}Z', roof[1], roof[2], -6, -5, ''.join(p(f'M{a} {h}L{n(a*.9)} {h-46}', 'none', roof[2], 2.5) for a in range(-w//2+6, w//2, 18)))
        b += r(-w/2-12, h-4, w+24, 9, dark, 3)
        k = 3 if w > 170 else 2
        b += ''.join(shutters((i-(k-1)/2)*w/k*.94, h+36, fill, deep) for i in range(k))
        b += ''.join(p(f'M{n((i-(k-1)/2)*w/k*.94-15)} {h+27}Q{n((i-(k-1)/2)*w/k*.94)} {h+12} {n((i-(k-1)/2)*w/k*.94+15)} {h+27}', 'none', dark, 4) for i in range(k))
        b += r(-w/2, -212, w, 8, dark)
    return g(b + inside, x, y, s)


def awning(x, y, w, drop=44, a=SAMBAL, b=CREAM, da=BRICK, db=OAT, k=7):
    """Striped cloth with a scalloped hem, hung from x,y to the right."""
    q = w/k
    o = ''
    for i in range(k):
        x0, f, d = x+i*q, (a, b)[i % 2], (da, db)[i % 2]
        o += p(f'M{n(x0)} {y}h{n(q)}V{y+drop}A{n(q/2)} {n(q/2.6)} 0 0 1 {n(x0)} {y+drop}Z', f) + p(f'M{n(x0)} {y+drop-9}h{n(q)}V{y+drop}A{n(q/2)} {n(q/2.6)} 0 0 1 {n(x0)} {y+drop}Z', d)
    return o


def shopfront(open_=True, sign=NAVY, wide=300):
    """A single-storey corner restaurant, base on 0,0, about 330 wide and 290 tall."""
    b = form(f'M{-wide/2} 0L{-wide/2} -214L{wide/2} -214L{wide/2} 0Z', CREAM, OAT, -14, 0)
    b += p(f'M{-wide/2} -30h{wide}V0h{-wide}Z', '#D8876A') + p(f'M{-wide/2} -30h{wide}M{-wide/2} -15h{wide}', 'none', '#C0694C', 2.5) + ''.join(p(f'M{a} -30v15m18 0v15', 'none', '#C0694C', 2.5) for a in range(-130, 140, 36))
    # Window on the counter, then the door.
    b += r(-134, -148, 170, 108, BARK, 6)
    if open_:
        b += r(-126, -140, 154, 92, '#FFD98F') + clip(box(-126, -140, 154, 92), p('M-126 -100L28 -100', 'none', OCHRE, 5) + form(box(-112, -122, 16, 20, 3), SAMBAL, BRICK, -3, -2) + form(box(-90, -126, 14, 24, 3), LEAF, PANDAN, -3, -2) + form(box(-70, -120, 18, 18, 3), WHITE, OAT, -3, -2)
             + ''.join(p(f'M{a} -140L{a} -124', 'none', BARK, 3) + form(f'M{a-15} -112C{a-15} -128 {a+15} -128 {a+15} -112Z', SAMBAL, BRICK, -3, -2) + e(a, -111, 9, 3, WHITE) for a in (-20, 10)))
        b += p('M-126 -140L-84 -140L-126 -84Z', WHITE, o=.35)
    else:
        b += form(box(-126, -140, 154, 92), STEEL, SLATE, -8, 0, ''.join(p(f'M-126 {a}h154', 'none', SLATE, 2.5) for a in range(-130, -48, 11)))
    b += form(box(-142, -48, 186, 13, 4), '#A9763C', BARK, -4, -4)
    b += r(54, -156, 84, 156, BARK, 5) + form(box(60, -150, 72, 150, 2), LEAF if open_ else PANDAN, PANDAN if open_ else FOREST, -7, -2, r(70, -140, 52, 64, '#FFE3A3' if open_ else '#35506F', 4) + p('M72 -138L98 -138L72 -100Z', WHITE, o=.4 if open_ else .14)) + c(70, -60, 4.5, HONEY)
    b += form(box(-wide/2-14, -290, wide+28, 78, 12), DENIM if sign == NAVY else sign, sign, -8, -8) + smile(0, -252, 1, HONEY)
    b += awning(-wide/2-10, -212, wide+20, 34 if open_ else 12, k=9)
    return b


def table(x, y, s=1, w=200):
    """A round marble kopitiam table on its bentwood foot."""
    b = p(f'M0 -96L0 -20', 'none', UMBER, 14) + p('M0 -26C-14 -14 -40 -10 -52 0M0 -26C14 -14 40 -10 52 0', 'none', UMBER, 9) + p('M-3 -90L-3 -30', 'none', BARK, 4)
    b += form(f'M{-w/2} -104C{-w/2} -84 {w/2} -84 {w/2} -104L{w/2} -98C{w/2-6} -76 {-w/2+6} -76 {-w/2} -98Z', '#7A5230', UMBER, -8, -2)
    b += form(oval(0, -106, w/2, 17), WHITE, '#E4DED6', -3, -3, p(f'M{-w*.35} -108C{-w*.2} -114 {-w*.1} -102 {w*.02} -106M{w*.12} -112C{w*.2} -106 {w*.28} -110 {w*.36} -104', 'none', '#D5CFC8', 2.5))
    return g(b, x, y, s)


def stool(x, y, s=1, fill=SAMBAL, dark=BRICK):
    b = form('M-24 -58L24 -58L32 0L20 0L15 -30L-15 -30L-20 0L-32 0Z', fill, dark, -7, 0)
    return g(b + form(oval(0, -60, 28, 8), CORAL if fill == SAMBAL else fill, fill if fill == SAMBAL else dark, -2, -2), x, y, s)


# --- Things -------------------------------------------------------------------------------

def phone(body, w=170, h=320, s=1):
    """A phone seen from the front. body is drawn on its screen, whose middle is 0,0."""
    d = box(-w/2+9, -h/2+9, w-18, h-18, 17)
    return form(box(-w/2, -h/2, w, h, 26), '#3A322E', INK, -4, -3) + p(d, WHITE) + clip(d, body) + r(-20, -h/2+15, 40, 8, INK, 4)


def streets(w=170, h=320, land='#F6EFDF'):
    return (r(-w/2, -h/2, w, h, land) + p(f'M{-w/2} {-h*.36}L{-w*.1} {-h*.4}L{-w*.2} {-h*.1}L{-w/2} {-h*.06}Z', MINT) + p(f'M{w*.14} {h*.12}L{w/2} {h*.08}L{w/2} {h*.34}L{w*.2} {h*.36}Z', GLASS)
            + p(f'M{-w/2} {-h*.02}L{w/2} {-h*.1}M{-w/2} {h*.3}L{w/2} {h*.02}M{-w*.12} {-h/2}L{-w*.2} {h/2}M{w*.26} {-h/2}L{w*.1} {h/2}M{-w/2} {-h*.28}L{w/2} {-h*.32}', 'none', WHITE, 12))


def pin(x, y, s=1, cls='float', fill=(CORAL, SAMBAL, BRICK)):
    light, mid, deep = fill
    return part(f'pin{x}', g(form('M0 0C-14 -30 -42 -46 -42 -80A42 42 0 0 1 42 -80C42 -46 14 -30 0 0Z', mid, deep, -7, -4, p('M-30 -84C-29 -98 -20 -108 -8 -111', 'none', light, 6)) + form(oval(0, -80, 18, 18), WHITE, OAT, -3, -3), x, y, s, cls), x, y)


def coin(x, y, s=1, cls='float', turn=0):
    return part(f'coin{x}', g(p(oval(3, 2, 24, 24), OCHRE) + form(oval(0, 0, 24, 24), HONEY, AMBER, -3, -3) + p(oval(0, 0, 16, 16), 'none', AMBER, 3) + g(smile(0, 4, .3, OCHRE)), x, y, s, cls, turn), x, y)


def spark(x, y, s=1, fill=MANGO):
    return part(f'spark{x}', g(p('M0 -20C2 -6 6 -2 20 0C6 2 2 6 0 20C-2 6 -6 2 -20 0C-6 -2 -2 -6 0 -20Z', fill), x, y, s, 'float'), x, y)


def star(x, y, s=1, turn=0, tones=(HONEY, MANGO, AMBER)):
    d = 'M0 -32C3 -32 9 -14 12 -11C15 -9 33 -9 34 -5C35 -1 19 9 18 13C17 17 24 32 21 34C17 37 4 25 0 25C-4 25 -17 37 -21 34C-24 32 -17 17 -18 13C-19 9 -35 -1 -34 -5C-33 -9 -15 -9 -12 -11C-9 -14 -3 -32 0 -32Z'
    return part(f'star{x}', g(form(d, tones[1], tones[2], -4, -4, p('M-18 -4C-12 -4 -8 -8 -5 -16', 'none', tones[0], 4)), x, y, s, 'float', turn), x, y)


def heart(x, y, s=1, cls='float', turn=0):
    return part(f'heart{x}', g(form('M0 34C-54 0 -46 -38 -21 -38C-8 -38 0 -28 0 -20C0 -28 8 -38 21 -38C46 -38 54 0 0 34Z', SAMBAL, BRICK, -5, -4, p('M-32 -14C-31 -24 -26 -28 -19 -28', 'none', CORAL, 6)), x, y, s, cls, turn), x, y)


def disc(x, y, s, tones, mark, cls=''):
    """A round badge with a white mark."""
    return part(f'disc{x}', g(form(oval(0, 0, 34, 34), tones[0], tones[1], -4, -4) + p(mark, 'none', WHITE, 8), x, y, s, cls), x, y)


TICK, CROSS, PLUS, BANG = 'M-15 1L-5 12L16 -11', 'M-12 -12L12 12M12 -12L-12 12', 'M-14 0L14 0M0 -14L0 14', 'M0 -16L0 3M0 15L0 15.5'
GOOD, BAD, WARN = (LEAF, PANDAN), (SAMBAL, BRICK), (MANGO, AMBER)


def lines(x, y, *widths, fill=OAT, gap=20, h=8):
    return ''.join(r(x, y+i*gap, w, h, fill, 4) for i, w in enumerate(widths))


def receipt(w, h, on=''):
    """Paper slip with a torn foot, base on 0,0."""
    k = w/8
    foot = ''.join(f'L{n(w/2-(i+.5)*k)} 0L{n(w/2-(i+1)*k)} -10' for i in range(8))
    return form(f'M{-w/2} -10L{-w/2} {-h}L{w/2} {-h}L{w/2} -10{foot}Z', WHITE, OAT, -8, -2, on)


def paper(w, h, on=''):
    return form(box(-w/2, -h/2, w, h, 10), WHITE, OAT, -7, -5, on)


def card(tones=(SKY, DENIM, NAVY), w=190, h=120):
    light, mid, deep = tones
    return form(box(-w/2, -h/2, w, h, 14), mid, deep, -7, -5, p(f'M{w*.1} {-h/2}C{w*.02} {-h*.1} {w*.2} {h*.3} {w/2} {h*.34}L{w/2} {-h/2}Z', light, o=.45)) + form(box(-w/2+18, -20, 34, 25, 5), HONEY, AMBER, -3, -2, p(f'M{-w/2+18} -8h34M{-w/2+35} -20v25', 'none', OCHRE, 1.8)) + lines(-w/2+18, 24, 84, fill=WHITE) + smile(w/2-34, 30, .5, HONEY)


def cat(mood='rest', tones=(HONEY, AMBER, OCHRE)):
    """A street cat curled up, base on 0,0, about 120 wide."""
    light, mid, deep = tones
    tail = part('cat.tail', p('M44 -16C74 -8 76 -36 60 -42', 'none', deep, 11), 46, -15)
    b = form('M-34 0C-46 -30 -10 -52 20 -48C54 -44 62 -14 50 0Z', mid, deep, -6, -5, p('M10 -48L14 -34M24 -47L27 -34M37 -42L38 -30', 'none', deep, 5))
    h = form('M-62 -28C-64 -44 -62 -56 -58 -60C-52 -58 -46 -52 -43 -48L-29 -48C-26 -53 -20 -58 -14 -60C-10 -54 -10 -40 -12 -28C-14 -10 -58 -10 -62 -28Z', mid, deep, -4, -4, p('M-40 -49L-39 -41M-33 -49L-34 -41', 'none', deep, 4) + e(-37, -19, 12, 8, light))
    eyes = 'M-53 -31C-51 -27 -46 -27 -44 -31M-30 -31C-28 -27 -23 -27 -21 -31' if mood == 'rest' else ''
    h += p(eyes, 'none', INK, 2.6) if eyes else part('cat.eyes', e(-48, -32, 3, 4, INK) + e(-26, -32, 3, 4, INK), -37, -31)
    h += p('M-40 -24L-34 -24L-37 -21Z', BRICK) + p('M-37 -21C-38 -17 -43 -17 -44 -19M-37 -21C-36 -17 -31 -17 -30 -19', 'none', INK, 2)
    return part('cat', tail + part('cat.body', b) + part('cat.head', h, -30, -12))


def handy(tones=(SLATE, INK)):
    """A phone in someone's hand, seen from behind."""
    return form(box(-15, -28, 30, 56, 7), '#4A413C', INK, -3, -2, p('M-9 -21L-9 -14', 'none', SLATE, 5))


def clipboard(on, w=190, h=270):
    """Base on 0,0, the paper's middle is 0,-h/2."""
    b = form(box(-w/2, -h, w, h, 14), '#C98A4B', '#A46A31', -8, -5) + form(box(-w/2+13, -h+20, w-26, h-34, 5), WHITE, OAT, -5, -4)
    return b + form(box(-34, -h-13, 68, 32, 9), SLATE, '#59606C', -4, -5, p('M-24 -%d L6 -%d' % (h+5, h+5), 'none', STEEL, 4)) + on


def hourglass(x, y, s=1):
    glass = 'M-26 -92C-26 -62 -6 -58 -6 -48C-6 -38 -26 -34 -26 -4L26 -4C26 -34 6 -38 6 -48C6 -58 26 -62 26 -92Z'
    b = form(glass, FROST, GLASS, -5, 0, part('sand.top', p('M-22 -76C-6 -80 8 -72 22 -76C20 -62 4 -58 1 -46L-1 -46C-4 -58 -20 -62 -22 -76Z', MANGO), 0, -46) + part('sand.low', p('M-26 0C-22 -22 -6 -26 0 -28C8 -26 22 -20 26 0Z', MANGO) + p('M8 -24C16 -20 24 -16 26 0L10 0Z', AMBER)) + part('sand.flow', p('M0 -50L0 -10', 'none', MANGO, 3), 0, -50))
    b += p('M-18 -84C-18 -72 -12 -66 -8 -62', 'none', WHITE, 4)
    return part('glass', g(b + form(box(-34, -102, 68, 13, 5), '#A9763C', BARK, -5, -4) + form(box(-34, -7, 68, 13, 5), '#A9763C', BARK, -5, -4), x, y, s), x, y-48*s)


def lens(x, y, s=1, turn=0, on=''):
    """A magnifying glass, the lens centred on 0,0."""
    b = p('M40 40L82 84', 'none', UMBER, 22) + p('M42 40L80 80', 'none', '#A9763C', 12) + p('M34 34L46 46', 'none', STEEL, 15)
    ring = oval(0, 0, 50, 50)
    return g(b + p(ring, FROST) + clip(ring, on + p('M-60 10L10 -60L34 -60L-60 34Z', WHITE, o=.55)) + p(ring, 'none', NAVY, 11) + p('M-42 -20A47 47 0 0 1 -18 -43', 'none', SKY, 5), x, y, s, turn=turn)


def saji(x, y, s=1, turn=0):
    """Tudung saji, the woven cover that keeps flies off the food. Its rim is on y=0."""
    d = 'M-112 0C-96 -52 -40 -92 -8 -100L8 -100C40 -92 96 -52 112 0C60 16 -60 16 -112 0Z'
    weave = ''.join(p(f'M{a} 22L{n(a*.12)} -100', 'none', f, 12) for a, f in zip(range(-108, 130, 36), (SAMBAL, MANGO, PANDAN, SAMBAL, MANGO, PANDAN, SAMBAL)))
    weave += p('M-74 -46C-34 -32 34 -32 74 -46', 'none', CREAM, 8) + p('M-104 -8C-50 10 50 10 104 -8', 'none', CREAM, 8) + p('M-40 -82C-20 -74 20 -74 40 -82', 'none', CREAM, 6)
    return g(form(d, HONEY, AMBER, -9, 0, weave + p('M34 -100C70 -76 84 -40 90 20L130 20L120 -90Z', WINE, o=.24)) + form(oval(0, -104, 11, 9), SAMBAL, BRICK, -2, -2), x, y, s, turn=turn)


def wok(x, y, s=1):
    """On its flame, base of the flame on 0,0."""
    b = part('flame', p('M-40 0C-56 -20 -34 -34 -38 -52C-18 -40 -20 -26 -12 -20C-14 -40 0 -46 2 -62C18 -46 16 -30 18 -22C26 -30 26 -40 36 -50C38 -34 54 -20 40 0Z', SAMBAL)) + part('flame2', p('M-26 0C-32 -14 -20 -20 -22 -32C-8 -24 -8 -14 0 -12C2 -24 8 -28 10 -36C22 -20 32 -14 26 0Z', HONEY))
    pan = p('M-92 -98L-150 -112', 'none', UMBER, 13) + p('M-94 -101L-146 -114', 'none', BARK, 4)
    food = p('M-86 -100C-70 -128 -40 -134 -10 -126C20 -140 66 -128 84 -100Z', HONEY) + p('M-66 -104C-50 -124 -26 -124 -8 -112M-20 -106C0 -130 28 -126 44 -108', 'none', AMBER, 5)
    food += form(oval(-34, -116, 13, 9), CORAL, SAMBAL, -2, -2) + form(oval(30, -118, 12, 8), CORAL, SAMBAL, -2, -2) + p('M-10 -112C-8 -128 6 -132 12 -126C10 -114 2 -108 -10 -112ZM54 -108C56 -120 66 -122 72 -116C70 -108 62 -104 54 -108Z', LEAF)
    return g(b + part('pan', pan + p(oval(0, -104, 96, 21), UMBER) + part('food', food, 0, -100) + form('M-98 -104C-40 -92 40 -92 98 -104C94 -66 50 -44 0 -44C-50 -44 -94 -66 -98 -104Z', '#4A413C', INK, -10, -6, p('M-78 -84C-64 -68 -44 -60 -24 -58', 'none', SLATE, 5)), -30, -92), x, y, s)


def register(x, y, s=1, open_=True):
    """A cash till, base on 0,0, about 220 wide."""
    b = form(box(-46, -196, 92, 46, 9), '#4A413C', INK, -5, -4, r(-36, -188, 72, 29, MINT, 4)) + smile(0, -170, .42, PANDAN) + r(-8, -152, 16, 18, INK)
    b += form('M-74 -140L58 -140L86 -52L-96 -52Z', CORAL, SAMBAL, -8, -4)
    b += ''.join(form(box(-62+i*30-j*5, -128+j*23, 23+j, 16, 4), f, d, -2, -3) for j in range(3) for i, (f, d) in enumerate(((CREAM, SAND), (CREAM, SAND), (CREAM, SAND), (HONEY, AMBER))))
    b += form(box(-108, -56, 212, 56, 9), SAMBAL, BRICK, -9, -5)
    if open_:
        b += p('M-92 -40L88 -40L100 -14L-104 -14Z', WINE) + p('M-46 -40L-52 -14M0 -40L0 -14M44 -40L50 -14', 'none', BRICK, 4)
        b += part('drawer', form(box(-114, -20, 224, 32, 7), CORAL, SAMBAL, -7, -4) + form(box(-22, -9, 40, 9, 4), HONEY, AMBER, -2, -3))
    return g(b, x, y, s)


def bell(x, y, s=1, turn=0, cls='float'):
    b = part('bell.clap', form(oval(0, 8, 13, 13), AMBER, OCHRE, -2, -3), 0, -70)
    b += form('M0 -104C8 -104 12 -98 11 -92C38 -84 44 -62 44 -40C44 -18 52 -10 60 -2C62 4 58 8 52 8L-52 8C-58 8 -62 4 -60 -2C-52 -10 -44 -18 -44 -40C-44 -62 -38 -84 -11 -92C-12 -98 -8 -104 0 -104Z', MANGO, AMBER, -9, -4, p('M-28 -36C-28 -58 -22 -70 -10 -76', 'none', STRAW, 7) + p('M-54 -8C-20 -2 20 -2 54 -8', 'none', OCHRE, 3))
    return part('bell', g(b, x, y, s, cls, turn), x, y-104*s)


def note(x, y, s=1, turn=0, tones=(MINT, LEAF)):
    """A banknote with a hibiscus and no words."""
    return g(form(box(-70, -36, 140, 72, 7), *tones, -5, -4, p(box(-60, -27, 120, 54, 4), 'none', tones[1], 2.6) + c(0, 0, 21, CREAM) + bloom(0, 0, 1.7, SAMBAL, HONEY)), x, y, s, turn=turn)


def wallet(x, y, s=1, turn=0):
    b = note(-4, -74, .8, -6) + note(10, -66, .8, 4, ('#F5B9A8', CORAL))
    return g(b + form(box(-72, -72, 144, 78, 12), '#8A5A30', '#6A4220', -8, -5, p(box(-64, -64, 122, 61, 8), 'none', '#A9763C', 2.6)) + form('M34 -48L78 -48L78 -18L34 -18C18 -18 18 -48 34 -48Z', '#A9763C', BARK, -4, -4) + c(38, -33, 5, HONEY), x, y, s, turn=turn)


def terminal(x, y, s=1, screen='', turn=0):
    """A card reader, base on 0,0."""
    b = form(box(-56, -196, 112, 196, 18), '#5D6470', '#3F4651', -9, -5) + form(box(-42, -182, 82, 72, 8), FROST, GLASS, -3, -3) + g(screen, -1, -146)
    b += ''.join(form(box(-40+i*28, -98+j*22, 22, 15, 4), f, d, -2, -2) for j in range(3) for i, (f, d) in enumerate(((CREAM, SAND),)*3))
    return g(b + form(box(-40, -31, 22, 15, 4), SAMBAL, BRICK, -2, -2) + form(box(-12, -31, 22, 15, 4), HONEY, AMBER, -2, -2) + form(box(16, -31, 22, 15, 4), LEAF, PANDAN, -2, -2), x, y, s, turn=turn)


def cone(x, y, s=1):
    b = form('M-10 -88L10 -88L34 -8L-34 -8Z', '#F47B3C', '#D15C22', -8, 0, p('M-40 -60L40 -60L40 -44L-40 -44ZM-40 -32L40 -32L40 -20L-40 -20Z', CREAM))
    return part('cone', g(b + form(box(-46, -12, 92, 13, 5), '#D15C22', '#A84314', -4, -4), x, y, s), x, y)


def lamp(x, y, drop=90, s=1, fill=(CORAL, SAMBAL, BRICK)):
    """A hanging shade, the ceiling on y."""
    return part(f'lamp{x}', g(p(f'M0 0L0 {drop}', 'none', UMBER, 4) + e(0, drop+36, 40, 7, STRAW) + form(f'M-46 {drop+36}C-46 {drop+4} -16 {drop} -10 {drop-6}L10 {drop-6}C16 {drop} 46 {drop+4} 46 {drop+36}C20 {drop+42} -20 {drop+42} -46 {drop+36}Z', fill[1], fill[2], -7, -3, p(f'M-32 {drop+26}C-28 {drop+14} -20 {drop+10} -12 {drop+8}', 'none', fill[0], 5)), x, y, s), x, y)


def lantern(x, y, s=1, drop=30):
    return part(f'lantern{x}', g(p(f'M0 {-drop}L0 -34M0 34L0 58', 'none', AMBER, 4) + form(oval(0, 0, 38, 31), SAMBAL, BRICK, -7, -4, p('M-14 -34C-26 -12 -26 12 -14 34M14 -34C26 -12 26 12 14 34', 'none', BRICK, 3) + p('M-26 -10C-24 -18 -20 -22 -14 -24', 'none', CORAL, 5)) + form(box(-16, -37, 32, 9, 3), HONEY, AMBER, -2, -3) + form(box(-16, 28, 32, 9, 3), HONEY, AMBER, -2, -3), x, y, s), x, y-drop*s)


def counter(y, x0=70, x1=730, base=560, tones=('#C98A4B', '#A46A31', '#8A5424')):
    """A wooden counter across the front."""
    top, front, dark = tones
    b = form(box(x0+16, y+10, x1-x0-32, base-y-10, 6), front, dark, -16, 0, ''.join(p(f'M{a} {y+40}L{a} {base-18}', 'none', dark, 3) for a in range(x0+80, x1-40, 74)) + p(f'M{x0} {y+20}L{x1} {y+20}L{x1} {y+34}L{x0} {y+34}Z', dark, o=.55))
    return b + form(box(x0, y, x1-x0, 24, 8), top, front, -4, -9, p(f'M{x0+16} {y+6}L{x0+150} {y+6}', 'none', '#E3AE75', 4))
