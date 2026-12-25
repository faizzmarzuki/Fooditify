"""How each illustration moves. build.py writes this into both apps, so they play the same thing.

A scene is {part: [track, ...]}. Parts are named in kit.py and build.py with part().
A track is (property, start, every, keys): keys are (seconds, change from the still picture, ease),
start is when it begins, every repeats it after that many seconds, 0 plays it once.
Properties: x y (drawing units), r (degrees, clockwise), sx sy (0.1 is 10% larger), o (-1 is invisible).
Tracks on the same property add up. Eases: s in and out, o out, i in, b out with a small overshoot, l even.
Entrances end within a second. Loops use different lengths, so nothing moves in step.
"""


def t(prop, *keys, start=0, every=0):
    return prop, start, every, [(k[0], k[1], k[2] if len(k) > 2 else 's') for k in keys]


def mix(*scenes):
    out = {}
    for scene in scenes:
        for name, tracks in scene.items():
            out.setdefault(name, []).extend(tracks)
    return out


# --- People -----------------------------------------------------------------------------

def blink(who, start=1.4, every=4.3):
    """Now and then a second blink follows the first."""
    again = every*1.62
    return {who+'.eyes': [t('sy', (0, 0), (.07, -.92, 'i'), (.18, 0, 'o'), (again, 0), (again+.07, -.92, 'i'), (again+.18, 0, 'o'), (again+.3, 0), (again+.37, -.92, 'i'), (again+.48, 0, 'o'), start=start, every=every*2.7)]}


def breathe(who, start=0, every=3.7, by=.012, nod=1.2):
    """The chest rises, the head follows a little later."""
    return {who+'.body': [t('sy', (0, 0), (every*.45, by), (every, 0), start=start, every=every)],
            who+'.head': [t('r', (0, 0), (every*.5, nod), (every, 0), start=start+.35, every=every)]}


def wave(who, arm, up=1, every=5.2, start=1.05, once=False):
    """From the shoulder, with the forearm late. up is 1 for an arm on the right of the picture, -1 on the left."""
    a = f'{who}.{arm}'
    e = 0 if once else every
    return {a: [t('r', (0, up*62), (.12, up*66, 'o'), (.62, 0, 'b')), t('r', (0, 0), (.22, up*5), (.5, up*-3), (.8, up*4), (1.1, up*-2), (1.5, 0), start=start, every=e)],
            a+'2': [t('r', (0, up*34), (.2, up*40, 'o'), (.82, 0, 'b')), t('r', (0, 0), (.3, up*17), (.58, up*-13), (.88, up*15), (1.18, up*-9), (1.6, 0), start=start, every=e)]}


def person(who, start=1.4, every=4.3, **k):
    return mix(blink(who, start, every), breathe(who, every=every*.86, **k))


def turn(name, by, start=1, every=6, hold=1.2):
    """Turns a little, holds, and comes back."""
    return {name: [t('r', (0, 0), (.12, -by*.18, 'o'), (.6, by), (.6+hold, by), (1.3+hold, 0), start=start, every=every)]}


# --- Things -----------------------------------------------------------------------------

def bob(name, by=-6, every=3.4, start=0):
    return {name: [t('y', (0, 0), (every*.5, by), (every, 0), start=start, every=every)]}


def sway(name, by=1.6, every=5, start=0):
    return {name: [t('r', (0, 0), (every*.27, by), (every*.74, -by*.8), (every, 0), start=start, every=every)]}


def pop(name, start=.1):
    return {name: [t('sx', (0, -1), (.42, 0, 'b'), start=start), t('sy', (0, -1), (.42, 0, 'b'), start=start), t('o', (0, -1), (.1, 0, 'l'), start=start)]}


def drop(name, by=90, start=.1):
    """Falls, squashes on landing, settles."""
    return {name: [t('y', (0, -by), (.36, 0, 'i'), (.5, -by*.1, 'o'), (.64, 0, 'i'), start=start), t('o', (0, -1), (.1, 0, 'l'), start=start),
                   t('sy', (.34, 0), (.42, -.12, 'o'), (.54, .05), (.72, 0), start=start), t('sx', (.34, 0), (.42, .08, 'o'), (.54, -.03), (.72, 0), start=start)]}


def slide(name, x=0, y=0, start=0, long=.6):
    return {name: [t('x', (0, x), (long, 0, 'o'), start=start), t('y', (0, y), (long, 0, 'o'), start=start), t('o', (0, -1), (long*.4, 0, 'l'), start=start)]}


def nudge(name, start=2, every=6, by=5):
    """A short shake with less each time."""
    return {name: [t('r', (0, 0), (.09, by), (.22, -by*.8), (.36, by*.5), (.5, -by*.25), (.64, 0), start=start, every=every)]}


def steam(start=0):
    out = {}
    for i, every in enumerate((2.9, 3.3, 3.1)):
        out[f'steam{i}'] = [t('y', (0, 14), (every, -26, 'l'), start=start+i*.37, every=every), t('o', (0, -1), (every*.3, 0), (every*.6, 0), (every, -1), start=start+i*.37, every=every),
                            t('sx', (0, 0), (every*.25, -.5), (every*.6, .4), (every, 0), start=start+i*.37, every=every), t('o', (0, -1), (.01, 0, 'l'), start=start+i*.37)]
    return out


def bag(start=1.9, every=5.1, sad=False):
    """Blinks and breathes. A sad bag sinks, sighs and stays low for a moment."""
    out = mix({'bag.eyes': blink('x', start, every)['x.eyes']})
    if sad:
        return mix(out, {'bag': [t('sy', (0, .05), (.9, 0)), t('sy', (0, 0), (.7, .018), (1.9, -.035), (3.2, -.035), (4.4, 0), start=1.2, every=6.4), t('sx', (0, 0), (.7, -.006), (1.9, .014), (3.2, .014), (4.4, 0), start=1.2, every=6.4)]})
    return mix(out, {'bag': [t('sy', (0, 0), (every*.4, .014), (every*.8, 0), start=.4, every=every*.8)]})


def cat(asleep=False, start=.8):
    out = {'cat.tail': [t('r', (0, 0), (.28, 13), (.62, -10), (.95, 6), (1.3, 0), (2.5, 0), (2.75, 9), (3.1, 0), start=start, every=5.7)],
           'cat.body': [t('sy', (0, 0), (1.7 if asleep else 1.2, .035), (3.8 if asleep else 2.6, 0), every=4.1 if asleep else 2.8)]}
    if asleep:
        return mix(out, {'cat.head': [t('y', (0, 0), (1.8, -1.6), (3.9, 0), start=.2, every=4.1)]})
    return mix(out, {'cat.eyes': blink('x', start+1, 4.9)['x.eyes']}, turn('cat.head', 7, start+1.6, 7.3, 1.4))


def rolling(speed, s):
    """Wheels that match the road under them. speed is in drawing units a second, s the scooter's size."""
    every = round(6.2832*36*s/speed, 3)
    return {w: [t('r', (0, 0), (every, 360, 'l'), every=every)] for w in ('wheel.back', 'wheel.front')}


def engine():
    return {'chassis': [t('y', (0, 0), (.32, -1.5), (.7, .3), (1.06, -.8), (1.5, 0), every=1.5), t('r', (0, 0), (1.2, -.5), (2.7, 0), every=2.7)]}


def glide(name, by, every):
    """Passes to the left for ever. build.py draws a second copy `by` further on, except where the pattern itself repeats."""
    return {name: [t('x', (0, 0), (every, -by, 'l'), every=every)]}


def sand(every=9.5):
    """Runs through, then the glass turns over and starts again."""
    run = every-1.6
    return {'sand.top': [t('sy', (0, 0), (run, -.97, 'l'), every=every), t('sx', (0, 0), (run, -.5, 'i'), every=every), t('y', (0, -12), (.24, 0, 'i'), every=every)],
            'sand.low': [t('sy', (0, -.95), (run, .1, 'l'), every=every)],
            'sand.flow': [t('o', (0, -1), (.2, -1), (.3, 0, 'l'), (run-.1, 0), (run, -1, 'l'), every=every)],
            'glass': [t('r', (0, 0), (run+.1, 0), (run+.25, -8, 'o'), (every-.2, 185), (every, 180), every=every)]}


# The cook's arm. The pan sits in the hand, so it goes where the hand goes.
TOSS = (0, 0), (.22, 2.5), (.42, -5, 'o'), (.72, 1), (.95, 0), (1.15, 2.2), (1.34, -4.5, 'o'), (1.62, 1), (1.85, 0)

# Tiles: a part drawn twice, this far apart, so it can pass by without a gap.
TILES = {('delivery-hero', 'far'): 1200, ('delivery-hero', 'street'): 1290, ('rider-welcome', 'far'): 960, ('rider-welcome', 'street'): 860}

SCENES = {
    'delivery-hero': mix(rolling(150, 1.18), engine(), glide('dashes', 170, 170/150), glide('street', 1290, 17), glide('far', 1200, 95), {'ride': [t('x', (0, -170), (.95, 0, 'o'))]},
                         blink('amir', 1.6, 4.4), sway('palm', 2, 4.6), wave('uncle', 'near', -1, 3.9), wave('aisyah', 'far', -1, 4.4), sway('lantern208', 4, 3.4), sway('lantern336', 4, 3.9, .3)),
    'welcome': mix(slide('ride', -150, 0, .05, .85), {w: [t('r', (0, -240), (.9, 0, 'o'))] for w in ('wheel.back', 'wheel.front')}, person('mei', 1.5), wave('mei', 'far', 1, 5.6), blink('siti', 2.3, 5),
                   {'chassis': [t('r', (.6, 0), (.8, 1.1), (1.05, -.5), (1.3, 0)), t('y', (0, 0), (.4, -1.2), (.9, 0), every=2.4, start=1.4)]}, {'bag': [t('y', (0, 0), (.1, 0), (.3, -20, 'o'), (.5, 0, 'i'), start=.35), t('sy', (0, 0), (.1, -.08), (.3, .05), (.5, 0), (.58, -.07, 'o'), (.75, 0), start=.35), t('sy', (0, 0), (1.9, .014), (4, 0), start=1.4, every=4.6)]},
                   drop('pin664', 70, .3), bob('heart116', -7, 3.1), {'spark712': [t('r', (0, 0), (.9, 90), start=2, every=5), t('sx', (0, 0), (.4, .3), (.9, 0), start=2, every=5), t('sy', (0, 0), (.4, .3), (.9, 0), start=2, every=5)]}),
    'rider-welcome': mix(rolling(150, 1.3), engine(), glide('dashes', 150, 1), glide('street', 860, 14), glide('far', 960, 85), {'ride': [t('x', (0, -150), (.95, 0, 'o'))]},
                         blink('amir', 1.7, 4.7), {'amir.far': wave('x', 'far', 1, 5.4)['x.far']}, {'amir.head': [t('r', (0, 0), (.5, -4), (1.4, -4), (2, 0), start=1, every=5.4)]}, sway('palm', 2, 4.4)),
    'shop-welcome': mix(person('uncle', 1.3, 4.7), wave('uncle', 'near', -1, 5.9), person('makcik', 2.1, 4.1), wave('makcik', 'near', 1, 5.1, 1.5), steam(), bag(2.7, 5.4)),
    # The toss: the pan dips, flicks up, and the food leaves it, lands late and squashes.
    'shop-kitchen': mix(blink('raju', 1.2, 4.1), steam(.2), bag(2.4, 5.3), {
        'pan': [t('r', (0, 0), (.22, 4), (.42, -9, 'o'), (.72, 1.5), (.95, 0), (1.15, 3.5), (1.34, -8, 'o'), (1.62, 1.5), (1.85, 0), start=.35, every=4.6),
                *(t(q, *((k[0], k[1]*2.2, *k[2:]) for k in TOSS), start=.35, every=4.6) for q in 'xy')],
        'food': [t('y', (0, 0), (.34, 0), (.62, -44, 'o'), (.9, 0, 'i'), (1.27, 0), (1.54, -38, 'o'), (1.8, 0, 'i'), start=.35, every=4.6), t('r', (.34, 0), (.62, 9), (.9, 0), (1.27, 0), (1.54, -8), (1.8, 0), start=.35, every=4.6),
                 t('sy', (.34, 0), (.6, .14), (.86, .04), (.95, -.16, 'o'), (1.15, 0), (1.27, 0), (1.5, .12), (1.78, .04), (1.87, -.14, 'o'), (2.1, 0), start=.35, every=4.6)],
        'raju.far': [t('r', *TOSS, start=.35, every=4.6)],
        'raju.head': [t('r', (0, 0), (.4, 2), (.68, -4), (1.05, 1), (1.6, -3.5), (2.1, 0), start=.4, every=4.6)], 'raju.body': [t('r', (0, 0), (.25, .8), (.5, -1.2), (.95, 0), (1.18, .7), (1.42, -1), (1.95, 0), start=.3, every=4.6)],
        'flame': [t('sy', (0, 0), (.2, .14), (.42, -.08), (.63, .1), (.9, 0), every=.9), t('sx', (0, 0), (.3, -.06), (.6, .05), (.9, 0), every=.9)], 'flame2': [t('sy', (0, 0), (.16, -.14), (.37, .16), (.7, 0), every=.7)]},
        sway('ladle612', 3, 3.8), sway('ladle652', 2.4, 4.3, .4), sway('ladle692', 2.8, 4.9, .7)),
    'doorstep-handover': mix(person('amir', 1.7), breathe('aisyah', every=4.4), turn('amir.head', 4, 1.6, 6.3), {'amir.far': [t('r', (0, 14), (.7, 0, 'b')), t('r', (0, 0), (.6, -3), (1.7, -3), (2.4, 0), start=1.2, every=6.3)], 'aisyah.far': [t('r', (0, -20), (.85, 0, 'b')), t('r', (0, 0), (.7, 3), (1.8, 3), (2.6, 0), start=1.3, every=6.3)]},
                             bag(2.2), pop('heart430', .55), bob('heart430', -8, 2.9, 1), sway('plant', 1.5)),
    # Plays once, then only blinks.
    'order-delivered': mix(blink('ravi', 1.9, 5.2), wave('ravi', 'near', -1, once=True, start=.8), wave('mei', 'near', 1, once=True, start=.95),
                           {'ravi.body': [t('y', (0, 0), (.14, 8), (.36, -12, 'o'), (.6, 0, 'i'), start=.1)], 'mei.body': [t('y', (0, 0), (.14, 8), (.38, -14, 'o'), (.64, 0, 'i'), start=.22)], 'mei.head': [t('r', (0, 0), (.5, 5), (1.1, -3), (1.6, 0), start=.6)]},
                           {'bag': [t('sy', (0, 0), (.12, -.1), (.32, .08, 'o'), (.56, -.07), (.72, .025), (.9, 0), start=.05), t('sx', (0, 0), (.12, .06), (.32, -.04, 'o'), (.56, .05), (.72, -.015), (.9, 0), start=.05), t('y', (.1, 0), (.34, -26, 'o'), (.54, 0, 'i'), start=.05)]},
                           pop('star306', .3), pop('star400', .42), pop('star494', .54), {'star306': [t('r', (0, -50), (.6, 0, 'b'), start=.3)], 'star400': [t('r', (0, 40), (.6, 0, 'b'), start=.42)], 'star494': [t('r', (0, 50), (.6, 0, 'b'), start=.54)]},
                           *({f'bit{i}': [t('y', (0, -60-i % 4*22), (.9, 0, 'o'), start=.02*i), t('r', (0, -150+i*31), (.98, 0, 'o'), start=.02*i), t('o', (0, -1), (.15, 0, 'l'), start=.02*i)]} for i in range(11))),
    # The route's start travels along it to the pin.
    'track-order': mix({'dot': [t('x', (0, 0), (.7, 13, 'i'), (1.8, 93, 'l'), (2.8, 103, 'o'), (4.6, 103), (4.61, 0, 'l'), start=1, every=5.6), t('y', (0, 0), (.7, -82, 'i'), (1.8, -114, 'l'), (2.8, -222, 'o'), (4.6, -222), (4.61, 0, 'l'), start=1, every=5.6), t('o', (4.3, 0), (4.55, -1, 'l'), (4.65, -1), (5, 0, 'l'), start=1, every=5.6)]},
                       slide('ride', -120, 0, 0, .85), {w: [t('r', (0, -160), (.9, 0, 'o'))] for w in ('wheel.back', 'wheel.front')}, {'chassis': [t('y', (0, 0), (.4, -1.2), (.9, 0), start=1.2, every=2.2)]}, blink('amir', 2.6), person('mei', 1.8, 4.8), wave('mei', 'far', -1, 5.6, 3.6), drop('pin650', 70, .25), {'pin52': [t('y', (0, 0), (.2, -12, 'o'), (.4, 0, 'i'), (.52, -4, 'o'), (.64, 0, 'i'), start=3.75, every=5.6)]}),
    'empty-bag': mix(bag(1.6, 4.6, sad=True), pop('bubble404', .2), pop('bubble180', .34), pop('bubble622', .46), bob('bubble180', -7, 4.1, 1), bob('bubble404', -5, 3.6, 1.2), bob('bubble622', -8, 4.6, 1.4)),
    'saved-empty': mix(breathe('aisyah', every=3.4, nod=2.5), {'heart0': [t('sx', (0, 0), (.14, .05, 'o'), (.3, 0), (.44, .035, 'o'), (.7, 0), start=.9, every=2.6), t('sy', (0, 0), (.14, .05, 'o'), (.3, 0), (.44, .035, 'o'), (.7, 0), start=.9, every=2.6)]},
                       pop('heart262', .3), pop('heart540', .42), pop('heart498', .52), bob('heart262', -7, 3.7, 1), bob('heart540', -8, 4.3, 1.1), bob('heart498', -5, 3.2, 1.2)),
    'orders-empty': mix(bag(1.7, 4.9), steam(.3), {'receipt': [t('r', (0, 3), (.7, 0, 'b'))]}, sway('receipt', .6, 6.4, 1)),
    'order-cancelled': mix(person('ravi', 1.5, 4.6, nod=-2.5), {'ravi.near': [t('r', (0, -26), (.7, 0, 'b')), t('r', (0, 0), (.4, 6), (1.3, 6), (1.9, 0), start=2, every=6.8)], 'ravi.far': [t('r', (0, 26), (.75, 0, 'b')), t('r', (0, 0), (.45, -6), (1.3, -6), (1.95, 0), start=2, every=6.8)]},
                           {'receipt': [t('r', (0, 0), (.25, 1.6), (.6, 0), start=.45)]}, pop('disc620', .4), {'bag': [t('sy', (0, 0), (1.9, .025), (4.2, 0), every=4.5)]}),
    'something-wrong': mix(cat(), bag(1.8, 4.8), {'bag': [t('r', (0, -17), (.42, 3, 'i'), (.62, -1.5), (.8, 0)), t('r', (0, 0), (.5, 1.6), (1.1, -.9), (1.7, 0), start=2.4, every=6.1)]},
                           *({n: [t('x', (0, x), (.75, 0, 'o'), start=.15+d), t('y', (0, y), (.75, 0, 'o'), start=.15+d), t('r', (0, r), (.85, 0, 'o'), start=.15+d), t('o', (0, -1), (.12, 0, 'l'), start=.15+d), t('y', (0, 0), (e*.5, -5), (e, 0), start=1.1+d, every=e)]} for n, x, y, r, d, e in (('bun', -70, 60, -90, 0, 3.7), ('orange560', -130, 10, -140, .04, 4.2), ('cup', -140, -60, -60, .08, 3.9), ('packet', -180, -90, -70, .1, 4.6))), pop('burst', .3)),
    # The arcs look for a signal one after the other and give up.
    'no-connection': mix(person('mei', 1.6, 4.7), {'mei.far': [t('r', (0, 0), (.6, -5), (1.4, 5), (2.2, -3), (2.9, 0), start=1, every=6.2)]}, *({f'wifi{i}': [t('o', (0, 0), (.25, -.65), (.75+i*.28, -.65), (1+i*.28, 0), (3.1, 0), start=.6, every=5.2)]} for i in (1, 2, 3)), pop('disc546', .35), cat(), {'plug': [t('r', (0, 0), (.15, 6), (.32, -5), (.5, 3), (.7, 0), start=1.5, every=5.7)]}),
    'search-empty': mix(person('mei', 1.5, 4.4), {'mei.near': [t('r', (0, 0), (.6, 7), (1.6, 7), (2.4, -3), (3, 0), start=1.6, every=6.6)], 'mei.far': [t('r', (0, 16), (.75, 0, 'b'))], 'saji': [t('y', (0, 40), (.75, 0, 'b')), t('r', (0, -16), (.8, 0, 'b')), t('r', (0, 0), (.9, -2.5), (2.1, 1.5), (3.1, 0), start=1.2, every=5.3)]}, cat(), sway('lamp400', 2, 5.4)),
    'sold-out': mix(person('makcik', 1.4, 4.5, nod=2), {'pot': [t('r', (0, -20), (.75, 0, 'b')), t('r', (0, 0), (.1, 4), (.22, -3), (.34, 4), (.46, -3), (.6, 0), start=1.6, every=5.6)], 'makcik.far': [t('r', (0, 0), (.1, 1.5), (.22, -1.2), (.34, 1.5), (.46, -1.2), (.6, 0), start=1.58, every=5.6)]},
                    *({f'crumb{i}': [t('y', (0, 0), (.5, 42, 'i'), (.51, 0, 'l'), start=1.75+i*.12, every=5.6), t('o', (0, 0), (.4, 0), (.5, -1, 'l'), (3.2, -1), (3.6, 0), start=1.75+i*.12, every=5.6)]} for i in range(3)), sway('lamp600', 1.8, 5.2)),
    'shop-open': mix(person('uncle', 1.4, 4.4), {'uncle.far': [t('r', (0, 55), (.12, 58, 'o'), (.75, 0, 'b')), t('r', (0, 0), (.5, -7), (1.1, 3), (1.7, -5), (2.3, 0), start=1.6, every=6)]}, sway('lantern300', 5, 3.7), sway('lantern640', 4.4, 4.2, .4), sway('palm', 2, 5.1), sway('plant', 1.4, 4.4, .6)),
    'shop-closed': mix(cat(asleep=True), {'moon': [t('y', (0, 26), (.95, 0, 'o'))], 'light': [t('o', (0, -1), (.35, -1), (.42, 0, 'l'), (.5, -.8, 'l'), (.62, 0, 'l'))]},
                       {f'spark{x}': [t(q, (0, 0), (.5, -.6), (1.1, 0), start=a, every=e) for q in ('sx', 'sy')] for x, a, e in ((220, 1.2, 4.1), (530, 2.6, 5.3))}),
    'rider-pickup': mix(person('raju', 1.4, 4.3), person('siti', 2.2, 4.9), bag(2.8), {'siti.far': [t('r', (0, -18), (.7, 0, 'b'))], 'raju.near': [t('r', (0, 0), (.4, -5), (1, 0), (1.6, -4), (2.2, 0), start=1.3, every=6.1)]}, pop('disc424', .45), sway('lamp220', 2, 5.5)),
    'menu-empty': mix(person('makcik', 1.5), {'makcik.far': [t('r', (0, 24), (.75, 0, 'b')), t('r', (0, 0), (.5, -5), (1.2, 4), (1.9, 0), start=1.7, every=6.2)]}, pop('disc658', .4), {'disc658': [t(q, (0, 0), (.25, .1), (.6, 0), start=2.4, every=6.2) for q in ('sx', 'sy')]}, sway('plant', 1.4)),
    'sales-empty': mix(person('uncle', 1.5, 4.5), {'drawer': [t('y', (0, -14), (.4, 0, 'b'), start=.15)], 'sprout': [t('sx', (0, -.5), (.9, 0, 'b')), t('sy', (0, -.6), (.9, 0, 'b'))]}, sway('sprout', 3.4, 4.2, 1), sway('lamp420', 1.6, 5.6)),
    'trips-empty': mix(cat(asleep=True), sway('palm', 2, 4.8), drop('pin572', 80, .2), {'cloud236': [t('x', (0, 0), (9, 22), (18, 0), every=18)], 'cloud560': [t('x', (0, 0), (11, -26), (22, 0), every=22)]}),
    'rider-waiting': mix(person('siti', 1.5, 4.6), turn('siti.head', 7, 2.4, 7.4, 1.1), {'siti.far': [t('r', (0, 10), (.7, 0, 'b')), t('r', (0, 0), (.4, -2.5), (.9, 0), start=5.2, every=7.4)]}, sway('palm', 2, 5), {'cloud244': [t('x', (0, 0), (9, 26), (18, 0), every=18)]}),
    'rider-documents': mix(person('siti', 1.5), slide('paper1', 40, 0, .1), slide('paper2', 50, 0, .22), pop('disc702', .5), pop('disc686', .62), bob('paper1', -5, 4.3, 1), bob('paper2', -6, 3.7, 1.2), bob('disc702', -5, 4.3, 1), bob('disc686', -6, 3.7, 1.2)),
    'rider-review': mix(person('amir', 1.6, 4.8), turn('amir.head', 4, 3, 7.2), pop('tick228', .2), pop('tick154', .34), pop('tick80', .48), sand()),
    # Coins fall into the wallet one by one, and it dips as each lands.
    'rider-earnings': mix(breathe('amir', every=3.3), {'amir.near': [t('r', (0, -40), (.65, 0, 'b')), t('r', (0, 0), (.2, 7), (.45, -4), (.8, 0), start=1.1)], 'wallet': [t('y', (.48, 0), (.56, 6, 'o'), (.68, 0), (.76, 5, 'o'), (.9, 0))]}, pop('burst', .5),
                          *({f'coin{x}': [t('y', (0, -h), (.42, 0, 'i'), (.52, -8, 'o'), (.62, 0, 'i'), start=a), t('r', (0, -70), (.62, 0, 'o'), start=a), t('o', (0, -1), (.08, 0, 'l'), start=a)]} for x, h, a in ((400, 120, .06), (360, 90, .16), (496, 90, .26), (430, 70, .34)))),
    'customer-unreachable': mix(person('amir', 1.5, 4.2, nod=2), bag(2.3), {'amir.near': [t('r', (0, 0), (1.1, 2.5), (2.6, -2), (3.8, 0), start=.5, every=4.4)]}, pop('bubble424', .35), {'bubble424': [t(q, (0, 0), (.2, .07), (.45, 0), (.65, .05), (.95, 0), start=1.6, every=4.8) for q in ('sx', 'sy')]}, sway('plant', 1.4)),
    'rider-breakdown': mix({'siti.near': [t('r', (0, 0), (.45, 5), (.9, -2), (1.4, 5), (1.9, 0), start=.6, every=4.4)], 'siti.far': [t('r', (0, 0), (.5, 3), (.95, -1.5), (1.45, 3), (2, 0), start=.66, every=4.4)], 'siti.body': [t('r', (0, 0), (.5, 1.6), (.95, -.6), (1.45, 1.6), (2, 0), start=.6, every=4.4)], 'wheel.back': [t('r', (0, 0), (.5, 14), (.9, 14), (1.45, 30), (2.6, 30), (3.4, 0), start=.66, every=4.4)]}, breathe('siti', nod=2), bag(1.9)),
    'location-permission': mix(person('ravi', 1.7, 4.5), drop('pin470', 130, .05), {'ravi.far': [t('r', (0, 30), (.8, 0, 'b'), start=.1), t('r', (0, 0), (.3, -4), (.6, 2), (.9, -3), (1.3, 0), start=2.6, every=6.8)]}, {'cloud330': [t('x', (0, 0), (9, 20), (18, 0), every=18)]}),
    # The bell rings from its top, the clapper swings late.
    'notifications-permission': mix(breathe('aisyah', every=3.9), wave('aisyah', 'far', 1, 6.9, 2.4), {
        'bell': [t('r', (0, 0), (.14, 15), (.38, -13), (.62, 10), (.86, -7), (1.1, 4), (1.36, 0), start=.25), t('r', (0, 0), (.14, 11), (.38, -10), (.62, 7), (.86, -4), (1.15, 0), start=4.4, every=6.2)],
        'bell.clap': [t('r', (.08, 0), (.26, -20), (.5, 18), (.74, -13), (.98, 8), (1.3, 0), start=.25), t('r', (.08, 0), (.26, -16), (.5, 13), (.74, -9), (1.05, 0), start=4.4, every=6.2)],
        'burst': [t('o', (0, -1), (.4, -1), (.5, 0, 'l'), (1.7, 0), (2, -1)), t('o', (0, 0), (.1, 1, 'l'), (1.2, 1), (1.5, 0), start=4.4, every=6.2)]}, slide('note166', 0, -26, .3, .5), slide('note262', 0, -26, .45, .5)),
    'payment': mix(person('aisyah', 1.5, 4.6), {'aisyah.far': [t('r', (0, 26), (.75, 0, 'b')), t('r', (0, 0), (.6, 14), (1.5, 14), (2.3, 0), start=2.2, every=7)]}, slide('card', 0, -24, .1), slide('cash', 24, 0, .2), slide('phone', 0, 26, .3), pop('disc636', .5), bob('card', -6, 4.2, 1), bob('disc636', -6, 4.2, 1), bob('cash', -5, 3.6, 1.2), bob('phone', -5, 4.7, 1.3)),
    'payment-failed': mix(person('mei', 1.6, 4.4, nod=2), {'card': [t('x', (0, 0), (.3, 16, 'i'), (.42, 0, 'o'))]}, {'terminal': [t('r', (.3, 0), (.4, 1.6), (.54, -1.2), (.7, 0))]}, pop('disc676', .42), pop('burst', .55)),
    'payment-waiting': mix(breathe('ravi', every=4.2, nod=2.4), {'ravi.far': [t('r', (0, 0), (.9, -4), (1.9, -4), (2.9, 0), start=2.2, every=7.6)], 'ring': [t('r', (0, 0), (1.5, 210), (2.6, 360), every=2.8)]}, sand()),
}
