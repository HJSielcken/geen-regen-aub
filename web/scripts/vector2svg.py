"""Turns the app's weather and fact icons (Android vector drawables) into SVG files for the web page.

Run from web/: python3 scripts/vector2svg.py. The icons are Meteocons by Bas Milius (MIT) and
Material Symbols (Apache 2.0), as in the app.
"""

import pathlib
import xml.etree.ElementTree as ET

A = '{http://schemas.android.com/apk/res/android}'
ANDROID = pathlib.Path(__file__).resolve().parents[2] / 'android/feature'
# The weather icons and facts, and the few icons of the home screen and the map the page uses.
SOURCES = {
    'forecast': ('wx_', 'ic_fact_'),
    'home': ('ic_expand', 'ic_map', 'ic_my_location', 'ic_place', 'ic_ride_', 'ic_settings', 'ic_star.'),
    'map': ('ic_back', 'ic_close', 'ic_layer_'),
}
OUT = pathlib.Path(__file__).resolve().parents[1] / 'src/icons'


def color(value: str) -> tuple[str, float]:
    v = value.lstrip('#')
    if len(v) == 8:
        return '#' + v[2:], int(v[:2], 16) / 255
    return '#' + v, 1.0


def convert(path: pathlib.Path) -> str:
    root = ET.parse(path).getroot()
    vw, vh = root.get(A + 'viewportWidth'), root.get(A + 'viewportHeight')
    defs: list[str] = []
    body: list[str] = []
    fact = path.name.startswith('ic_')

    def paint(el: ET.Element, attr: str, svg_attr: str) -> str:
        for child in el:
            if child.tag == '{http://schemas.android.com/aapt}attr' and child.get('name') == 'android:' + attr:
                g = child.find('gradient')
                gid = f'g{len(defs)}'
                stops = ''.join(
                    f'<stop offset="{s.get(A + "offset")}" stop-color="{color(s.get(A + "color"))[0]}"/>'
                    for s in g.findall('item')
                )
                defs.append(
                    f'<linearGradient id="{gid}" gradientUnits="userSpaceOnUse" x1="{g.get(A + "startX")}" '
                    f'y1="{g.get(A + "startY")}" x2="{g.get(A + "endX")}" y2="{g.get(A + "endY")}">{stops}</linearGradient>'
                )
                return f' {svg_attr}="url(#{gid})"'
        value = el.get(A + attr)
        if value is None:
            return f' {svg_attr}="none"' if svg_attr == 'fill' else ''
        if fact:
            return f' {svg_attr}="currentColor"'
        c, alpha = color(value)
        out = f' {svg_attr}="{c}"'
        if alpha < 1:
            out += f' {svg_attr}-opacity="{alpha:.3f}"'
        return out

    def walk(el: ET.Element, out: list[str]) -> None:
        for child in el:
            if child.tag == 'group':
                t = []
                if child.get(A + 'translateX') or child.get(A + 'translateY'):
                    t.append(f'translate({child.get(A + "translateX", "0")} {child.get(A + "translateY", "0")})')
                inner: list[str] = []
                walk(child, inner)
                out.append(f'<g transform="{" ".join(t)}">' + ''.join(inner) + '</g>' if t else ''.join(inner))
            elif child.tag == 'path':
                attrs = f' d="{child.get(A + "pathData")}"'
                attrs += paint(child, 'fillColor', 'fill')
                attrs += paint(child, 'strokeColor', 'stroke')
                for a, s in (('strokeWidth', 'stroke-width'), ('strokeMiterLimit', 'stroke-miterlimit')):
                    if child.get(A + a):
                        attrs += f' {s}="{child.get(A + a)}"'
                for a, s in (('strokeLineCap', 'stroke-linecap'), ('strokeLineJoin', 'stroke-linejoin')):
                    if child.get(A + a):
                        attrs += f' {s}="{child.get(A + a)}"'
                if child.get(A + 'fillType') == 'evenOdd':
                    attrs += ' fill-rule="evenodd"'
                out.append(f'<path{attrs}/>')

    walk(root, body)
    d = f'<defs>{"".join(defs)}</defs>' if defs else ''
    return f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {vw} {vh}">{d}{"".join(body)}</svg>\n'


def main() -> None:
    OUT.mkdir(exist_ok=True)
    for module, prefixes in SOURCES.items():
        for path in sorted((ANDROID / module / 'src/main/res/drawable').glob('*.xml')):
            if path.name.startswith(prefixes):
                (OUT / (path.stem + '.svg')).write_text(convert(path))


if __name__ == '__main__':
    main()
