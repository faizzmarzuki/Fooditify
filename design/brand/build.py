"""Builds Foodify's logos and app icons. Run: python3 design/brand/build.py (needs macOS, fontTools and Pillow)

customer.svg, shop.svg and rider.svg are the mascots, one per app. The word is set straight in Caprasimo.
Writes logo-*.svg and icon-*.svg here, then the Android, iOS and staff desk copies.
"""
import json
import re
import subprocess
import tempfile
from pathlib import Path
from urllib.parse import quote
from xml.etree import ElementTree

from fontTools.misc.transform import Transform
from fontTools.pens.boundsPen import BoundsPen
from fontTools.pens.recordingPen import DecomposingRecordingPen, RecordingPen
from fontTools.pens.svgPathPen import SVGPathPen
from fontTools.pens.transformPen import TransformPen
from fontTools.svgLib.path import parse_path
from fontTools.ttLib import TTFont
from PIL import Image

HERE = Path(__file__).resolve().parent
ROOT = HERE.parents[1]
APPS = 'customer', 'shop', 'rider'
MANGO, INK, PAPER, NIGHT = '#FFB81C', '#1A1917', '#F5F4F2', '#141312'
KERN = {'Fo': -105}  # the only pair in the word that Caprasimo adjusts


def shapes(app):
    """The mascot as (outline, colour, stroke width). `face` is ink that sits on mango, so it stays dark at night."""
    out = []

    def walk(node, m, fill, face):
        a, tag = node.attrib, node.tag.split('}')[1]
        for kind, args in re.findall(r'(\w+)\(([^)]*)\)', a.get('transform', '')):
            v = [float(i) for i in args.split()]
            if kind == 'rotate':
                x, y = v[1:] or (0, 0)
                m = m.translate(x, y).rotate(v[0]*3.141592653589793/180).translate(-x, -y)
            else:
                m = getattr(m, kind)(*v)
        fill = a.get('fill', fill)
        # The strap is the one ink part of the scooter drawn over mango.
        face = face or a.get('id') == 'face' or a.get('d') == 'M87 375H173'
        if tag in ('svg', 'g'):
            stroke.append({**stroke[-1], **{k: a[k] for k in ('stroke', 'stroke-width') if k in a}})
            for k in node:
                walk(k, m, fill, face)
            stroke.pop()
            return
        if tag == 'ellipse':
            x, y, rx, ry = (float(a[k]) for k in ('cx', 'cy', 'rx', 'ry'))
            d = f'M{x-rx} {y}A{rx} {ry} 0 1 1 {x+rx} {y}A{rx} {ry} 0 1 1 {x-rx} {y}Z'
        elif tag == 'rect':
            x, y, w, h, r = (float(a[k]) for k in ('x', 'y', 'width', 'height', 'rx'))
            d = f'M{x+r} {y}H{x+w-r}A{r} {r} 0 0 1 {x+w} {y+r}V{y+h-r}A{r} {r} 0 0 1 {x+w-r} {y+h}H{x+r}A{r} {r} 0 0 1 {x} {y+h-r}V{y+r}A{r} {r} 0 0 1 {x+r} {y}Z'
        else:
            d = a['d']
        line = {**stroke[-1], **a}
        pen = RecordingPen()
        parse_path(d, TransformPen(pen, m))
        paint = line.get('stroke') or fill
        out.append((pen, 'mango' if paint == MANGO else 'face' if face else 'ink', float(line['stroke-width'])*m[0] if 'stroke' in line else 0))

    stroke = [{}]
    walk(ElementTree.parse(HERE / f'{app}.svg').getroot(), Transform(), '#000', False)
    return out


def bounds(parts):
    boxes = []
    for pen, _, wide in parts:
        b = BoundsPen(None)
        pen.replay(b)
        boxes.append((b.bounds[0]-wide/2, b.bounds[1]-wide/2, b.bounds[2]+wide/2, b.bounds[3]+wide/2))
    return tuple(f(b[i] for b in boxes) for i, f in enumerate((min, min, max, max)))


def placed(parts, m):
    out = []
    for pen, paint, wide in parts:
        new = RecordingPen()
        pen.replay(TransformPen(new, m))
        out.append((new, paint, wide*m[0]))
    return out


def fit(parts, size, box):
    """Centres the drawing in a square of `size`, no wider or taller than `box`."""
    x0, y0, x1, y1 = bounds(parts)
    s = box/max(x1-x0, y1-y0)
    return placed(parts, Transform().translate(size/2, size/2).scale(s).translate(-(x0+x1)/2, -(y0+y1)/2))


def word():
    font = TTFont(HERE / 'Caprasimo-Regular.ttf')
    glyphs, names, x, out = font.getGlyphSet(), font.getBestCmap(), 0, []
    for a, b in zip('Foodify', 'oodify '):
        pen = DecomposingRecordingPen(glyphs)
        glyphs[names[ord(a)]].draw(TransformPen(pen, (1, 0, 0, -1, x, 0)))
        out.append((pen, 'ink', 0))
        x += glyphs[names[ord(a)]].width + KERN.get(a+b, 0)
    return out


def logo(app):
    """Mascot, then the word, on a 100-unit-high strip."""
    parts = shapes(app)
    x0, y0, x1, y1 = bounds(parts)
    s = 100/(y1-y0)
    mascot = placed(parts, Transform().scale(s).translate(-x0, -y0))
    w = word()
    left, top, right, _ = bounds(w)
    size = 60/-top  # the f's height; the y hangs below
    text = placed(w, Transform().translate((x1-x0)*s+12-left*size, 78).scale(size))
    return mascot+text, (x1-x0)*s+12+(right-left)*size


def outline(pen, places=1):
    svg = SVGPathPen(None, ntos=lambda v: f'{v:.{places}f}'.rstrip('0').rstrip('.') if places and v % 1 else str(int(v)))
    pen.replay(svg)
    return svg.getCommands()


def svg(parts, w, h, colours, before='', label='Foodify', places=2):
    body = ''.join(
        f'<path d="{outline(pen, places)}" ' + (f'fill="none" stroke="{colours[c]}" stroke-width="{wide:.2f}" stroke-linecap="round" stroke-linejoin="round"/>' if wide else f'fill="{colours[c]}" fill-rule="evenodd"/>')
        for pen, c, wide in parts)
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {w:g} {h:g}" width="{w:g}" height="{h:g}" role="img" aria-label="{label}">{before}{body}</svg>\n'


def vector(parts, w, h, wide, high, colours):
    body = ''.join(
        f'\n    <path android:pathData="{outline(pen, 2)}" ' + (f'android:strokeColor="{colours[c]}" android:strokeWidth="{s:.2f}" android:strokeLineCap="round" android:strokeLineJoin="round"/>' if s else f'android:fillColor="{colours[c]}" android:fillType="evenOdd"/>')
        for pen, c, s in parts)
    return (f'<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="{wide:g}dp" android:height="{high:g}dp" '
            f'android:viewportWidth="{w:g}" android:viewportHeight="{h:g}">{body}\n</vector>\n')


def picture(source, target):
    """SVG to PNG by way of JPEG, which drops the alpha channel the App Store rejects."""
    with tempfile.TemporaryDirectory() as t:
        flat, page = Path(t) / 'a.jpg', Path(t) / 'a.svg'
        page.write_text(source)
        subprocess.run(['sips', '-s', 'format', 'jpeg', '-s', 'formatOptions', '100', page, '--out', flat], check=True, capture_output=True)
        subprocess.run(['sips', '-s', 'format', 'png', flat, '--out', target], check=True, capture_output=True)


def write(path, text):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_text(text)


def swap(path, pattern, new):
    text, n = re.subn(pattern, lambda _: new, path.read_text(), flags=re.S)
    assert n == 1, (path, pattern, n)
    path.write_text(text)


DAY = dict(mango=MANGO, ink=INK, face=INK)
DARK = dict(DAY, ink=PAPER)
INFO = {'author': 'xcode', 'version': 1}
DARK_ONLY = [{'appearance': 'luminosity', 'value': 'dark'}]

if __name__ == '__main__':
    for app in APPS:
        res, core = ROOT / f'android/{app}/src/main/res', ROOT / 'android/core/src/main/res'
        assets = ROOT / 'ios' / app.capitalize() / 'Assets.xcassets'
        parts, w = logo(app)
        w = round(w, 1)
        write(HERE / f'logo-{app}.svg', svg(parts, w, 100, DAY))
        write(HERE / f'logo-{app}-dark.svg', svg(parts, w, 100, DARK))
        # Shop and rider replace the customer logo that core ships with.
        write((core if app == 'customer' else res) / 'drawable/logo.xml', vector(parts, w, 100, round(w*.48), 48, dict(mango='@color/mango', ink='@color/logo', face='@color/onmango')))
        folder = assets / 'Logo.imageset'
        write(folder / 'logo.svg', svg(parts, w, 100, DAY))
        write(folder / 'logo-dark.svg', svg(parts, w, 100, DARK))
        write(folder / 'Contents.json', json.dumps({'images': [{'filename': 'logo.svg', 'idiom': 'universal'}, {'filename': 'logo-dark.svg', 'idiom': 'universal', 'appearances': DARK_ONLY}], 'info': INFO, 'properties': {'preserves-vector-representation': True}})+'\n')

        square = fit(shapes(app), 1024, 760)
        day, night = (svg(square, 1024, 1024, c, f'<path fill="{ground}" d="M0 0H1024V1024H0Z"/>') for c, ground in ((DAY, '#FFFFFF'), (DARK, NIGHT)))
        write(HERE / f'icon-{app}.svg', day)
        folder = assets / 'AppIcon.appiconset'
        picture(day, folder / 'Icon.png')
        picture(night, folder / 'Icon-dark.png')
        one = {'idiom': 'universal', 'platform': 'ios', 'size': '1024x1024'}
        write(folder / 'Contents.json', json.dumps({'images': [{'filename': 'Icon.png', **one}, {'filename': 'Icon-dark.png', **one, 'appearances': DARK_ONLY}], 'info': INFO})+'\n')

        # Launchers show the middle 72 of 108 and may cut it to a circle of 66.
        small = fit(shapes(app), 108, 54)
        write(res / 'drawable/icon.xml', vector(small, 108, 108, 108, 108, DAY))
        # Themed icons take one tint, so mango becomes a lighter shade of it. A picture, because shapes would show through each other.
        with tempfile.TemporaryDirectory() as t:
            grey = Path(t) / 'a.png'
            picture(svg(fit(shapes(app), 432, 216), 432, 432, dict(mango='#8C8C8C', ink='#000000', face='#000000'), '<path fill="#FFFFFF" d="M0 0H432V432H0Z"/>'), grey)
            shade = Image.open(grey).convert('L').resize((432, 432)).point(lambda v: 255-v)
            mono = Image.new('LA', (432, 432), 0)
            mono.putalpha(shade)
            (res / 'drawable-xxxhdpi').mkdir(exist_ok=True)
            mono.save(res / 'drawable-xxxhdpi/icon_mono.png')
        write(res / 'mipmap-anydpi-v26/ic_launcher.xml', '''<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
    <background android:drawable="@android:color/white"/>
    <foreground android:drawable="@drawable/icon"/>
    <monochrome android:drawable="@drawable/icon_mono"/>
</adaptive-icon>
''')

    desk = ROOT / 'server/desk.html'
    parts, w = logo('customer')
    drawn = svg(parts, round(w, 1), 100, dict(mango='var(--mango)', ink='var(--ink)', face='var(--onmango)'), places=1)
    swap(desk, r'<symbol id="logo".*?</symbol>', re.sub(r'^<svg [^>]*>(.*)</svg>\n$', rf'<symbol id="logo" viewBox="0 0 {w:.1f} 100">\1</symbol>', drawn))
    small = svg(fit(shapes('customer'), 32, 28), 32, 32, DAY, f'<path fill="#fff" d="M9 0H23A9 9 0 0 1 32 9V23A9 9 0 0 1 23 32H9A9 9 0 0 1 0 23V9A9 9 0 0 1 9 0Z"/>').strip().replace('"', "'")
    swap(desk, r'(?<=<link rel="icon" href=")[^"]*', 'data:image/svg+xml,'+quote(small, safe=" ='/:"))
    print('Logos and icons written')
