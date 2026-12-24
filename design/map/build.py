"""Builds Foodify's own map style, light and dark, for both platforms.

    python3 design/map/build.py

Both apps ship the two files this writes. To see a change, serve the project folder
(python3 -m http.server) and open /design/map/preview.html.

The streets are OpenStreetMap data in OpenMapTiles layers. TILES can point at any host
with those layers, so moving to our own server is one line here.
"""
import json, pathlib

# shortcut: OpenFreeMap's free public server has no uptime promise, host our own copy of Malaysia before launch
TILES = 'https://tiles.openfreemap.org/planet'
FONTS = 'https://tiles.openfreemap.org/fonts/{fontstack}/{range}.pbf'
OUT = pathlib.Path(__file__).resolve().parents[2]/'android/core/src/main/assets'

# Quiet on purpose: the pins and the route are the only strong things on the map.
DAY = dict(land='#F3F2EF', town='#EFEDE9', green='#DCE9D3', water='#C3DAE6', building='#E7E4DE', edge='#E2DFD9',
           street='#FFFFFF', main='#FFFFFF', fast='#FFE7B3', fastedge='#EFCF8B', rail='#D5D1CA', text='#6B6862', big='#3A3835', halo='#F7F6F4', wet='#5E8CA3')
NIGHT = dict(land='#191817', town='#1D1C1A', green='#1C271C', water='#13222C', building='#23211F', edge='#191817',
             street='#2C2A27', main='#383531', fast='#54431F', fastedge='#2A2415', rail='#33302C', text='#9A958C', big='#D6D2CA', halo='#191817', wet='#5F8296')

def zoom(*stops):
    return ['interpolate', ['exponential', 1.5], ['zoom'], *stops]

def style(name, c):
    src = {'source': 'streets'}
    def fill(i, layer, color, f=None, **more):
        return {'id': i, 'type': 'fill', **src, 'source-layer': layer, 'paint': {'fill-color': color}, **({'filter': f} if f else {}), **more}
    def road(i, classes, color, width, **more):
        return {'id': i, 'type': 'line', **src, 'source-layer': 'transportation', 'layout': {'line-cap': 'round', 'line-join': 'round'},
                'filter': ['all', ['match', ['get', 'class'], classes, True, False], ['!=', ['get', 'brunnel'], 'tunnel']],
                'paint': {'line-color': color, 'line-width': zoom(*width)}, **more}
    def text(i, layer, f, size, color, **more):
        layout = {'text-field': ['coalesce', ['get', 'name:latin'], ['get', 'name']], 'text-font': ['Noto Sans Regular'],
                  'text-size': size, 'text-max-width': 7, 'text-padding': 12, **more.pop('layout', {})}
        return {'id': i, 'type': 'symbol', **src, 'source-layer': layer, 'filter': f, 'layout': layout,
                'paint': {'text-color': color, 'text-halo-color': c['halo'], 'text-halo-width': 1.4}, **more}
    minor, middle, main, fast = ['minor', 'service'], ['tertiary', 'secondary'], ['primary'], ['motorway', 'trunk']
    kind = lambda *names: ['match', ['get', 'class'], list(names), True, False]
    return {'version': 8, 'name': name, 'glyphs': FONTS, 'sources': {'streets': {'type': 'vector', 'url': TILES,
                'attribution': '<a href="https://openfreemap.org">OpenFreeMap</a> <a href="https://www.openmaptiles.org/">© OpenMapTiles</a> <a href="https://www.openstreetmap.org/copyright">© OpenStreetMap</a>'}},
            'layers': [
        {'id': 'land', 'type': 'background', 'paint': {'background-color': c['land']}},
        fill('town', 'landuse', c['town'], kind('residential', 'commercial', 'retail', 'industrial')),
        fill('wood', 'landcover', c['green'], kind('wood', 'grass')),
        fill('park', 'park', c['green']),
        fill('pitch', 'landuse', c['green'], kind('pitch', 'cemetery')),
        fill('water', 'water', c['water']),
        {'id': 'river', 'type': 'line', **src, 'source-layer': 'waterway', 'paint': {'line-color': c['water'], 'line-width': zoom(10, 1, 16, 6)}},
        fill('building', 'building', c['building'], minzoom=15),
        {'id': 'rail', 'type': 'line', **src, 'source-layer': 'transportation', 'filter': kind('rail', 'transit'), 'minzoom': 13,
         'paint': {'line-color': c['rail'], 'line-width': 1.2, 'line-dasharray': [4, 3]}},
        road('middle-edge', middle, c['edge'], (11, .8, 14, 6, 17, 17), minzoom=11),
        road('main-edge', main, c['edge'], (9, 1, 14, 8, 17, 22), minzoom=9),
        road('minor', minor, c['street'], (13, .7, 15, 3, 17, 11), minzoom=13),
        road('middle', middle, c['street'], (11, .5, 14, 4.2, 17, 14.5), minzoom=11),
        road('main', main, c['main'], (9, .6, 14, 6, 17, 19)),
        road('fast-edge', fast, c['fastedge'], (7, 1, 14, 8.5, 17, 24)),
        road('fast', fast, c['fast'], (7, .6, 14, 6.5, 17, 21)),
        text('water-name', 'water_name', ['has', 'name'], 11, c['wet'], minzoom=12),
        text('street-name', 'transportation_name', kind(*minor, *middle, *main, *fast), zoom(13, 10, 17, 13), c['text'], minzoom=14,
             layout={'symbol-placement': 'line', 'symbol-spacing': 420, 'text-rotation-alignment': 'map'}),
        text('area-name', 'place', kind('suburb', 'quarter', 'neighbourhood', 'village'), zoom(11, 11, 15, 14), c['text'], minzoom=11, maxzoom=16),
        text('town-name', 'place', kind('city', 'town'), zoom(6, 12, 12, 17), c['big'], maxzoom=14, layout={'text-font': ['Noto Sans Bold']}),
    ]}

if __name__ == '__main__':
    for name, colors in (('map_light', DAY), ('map_dark', NIGHT)):
        (OUT/f'{name}.json').write_text(json.dumps(style(name, colors), indent=1, ensure_ascii=False)+'\n')
