import argparse
import io
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

from PIL import Image, ImageColor, ImageDraw


HEIGHT = 22
BACKGROUND_ALPHA = round(255 * 0.75)
SEGMENTS = (
    (1, 6, 4, 6), (5, 7, 5, 10), (5, 12, 5, 15), (1, 16, 4, 16),
    (0, 12, 0, 15), (0, 7, 0, 10), (1, 11, 4, 11),
)
NUMBERS = ('012345', '12', '01634', '01236', '1256', '05236', '054236', '012', '0123456', '012356')


def body(width):
    tile = Image.new('RGBA', (width, HEIGHT), (*ImageColor.getrgb('#140c27'), BACKGROUND_ALPHA))
    draw = ImageDraw.Draw(tile)
    for y, color in ((0, '#4f367d'), (1, '#253662'), (3, '#201331'),
                     (18, '#1e1232'), (20, '#4a255d'), (21, '#643567')):
        draw.line((0, y, width - 1, y), fill=(*ImageColor.getrgb(color), BACKGROUND_ALPHA))
    draw.line((0, 1, min(2, width - 1), 1), fill='#507ce8')
    draw.line((max(0, width - 3), 20, width - 1, 20), fill='#cb49aa')
    if width >= 6:
        draw.point((4, 2), fill='#64d8ff')
        draw.point((2, 19), fill='#f76fc9')
    return tile


def cap(mirror=False):
    tile = body(7)
    draw = ImageDraw.Draw(tile)
    curve = (6, 5, 4, 3, 2, 2, 1, 1, 0, 0, 0)
    outer, inner = ('#f64bc4', '#ff9ee7') if mirror else ('#6876ff', '#6ceeff')
    halo = '#622c8d' if mirror else '#25446f'
    for y, inset in enumerate(curve + curve[::-1]):
        if inset:
            draw.line((0, y, inset - 1, y), fill=(0, 0, 0, 0))
        draw.point((inset, y), fill=outer if 2 <= y < HEIGHT - 2 else '#814ba5')
        if inset < tile.width - 1:
            draw.point((inset + 1, y), fill=inner if 4 <= y < HEIGHT - 4 else halo)
        if inset < tile.width - 2:
            draw.point((inset + 2, y), fill=halo)
        if y in (6, 9, 12, 15) and inset < tile.width - 3:
            draw.point((inset + 3, y), fill=outer)
        if y in (3, 18) and inset < tile.width - 3:
            draw.line((inset + 2, y, inset + 3, y), fill=inner)
    return tile.transpose(Image.Transpose.FLIP_LEFT_RIGHT) if mirror else tile


def punctuation():
    tile = body(3)
    draw = ImageDraw.Draw(tile)
    for y in (8, 13):
        draw.rectangle((1, y, 2, y + 1), fill='#aa346f')
        draw.point((1, y), fill='#ff9ada')
    return tile


def digit(number):
    tile = body(7)
    draw = ImageDraw.Draw(tile)
    enabled = NUMBERS[number]
    for i, (x1, y1, x2, y2) in enumerate(SEGMENTS):
        if str(i) in enabled:
            if x1 == x2:
                inner = x1 + 1 if x1 == 0 else x1 - 1
                draw.line((inner, y1 + 1, inner, y2 - 1), fill='#962962')
            else:
                draw.line((x1 + 1, y1 + 1, x2 - 1, y1 + 1), fill='#962962')
            draw.line((x1, y1, x2, y2), fill='#ff82cf')
        else:
            draw.line((x1, y1, x2, y2), fill=(*ImageColor.getrgb('#281634'), BACKGROUND_ALPHA))
    return tile


def strip(tiles):
    image = Image.new('RGBA', (sum(tile.width for tile in tiles), HEIGHT))
    x = 0
    for tile in tiles:
        image.paste(tile, (x, 0))
        x += tile.width
    output = io.BytesIO()
    image.save(output, format='PNG', optimize=True)
    return output.getvalue()


def bitmap(name, chars):
    return {'type': 'bitmap', 'file': f'raceclock:font/{name}.png', 'height': HEIGHT, 'ascent': 7, 'chars': [chars]}


def write_pack(source: Path, output: Path):
    output.parent.mkdir(parents=True, exist_ok=True)
    font = {'providers': [
        bitmap('caps', '\ue100\ue101'), bitmap('colon', '\ue102'),
        bitmap('digits', ''.join(chr(0xe110 + value) for value in range(10))),
        {'type': 'space', 'advances': {'\ue103': -1}},
    ]}
    with ZipFile(source) as wool, ZipFile(output, 'w') as pack:
        for name in wool.namelist():
            if name != 'pack.mcmeta':
                pack.writestr(wool.getinfo(name), wool.read(name), compress_type=ZIP_STORED if name.endswith('.ogg') else ZIP_DEFLATED)
        metadata = json.loads(wool.read('pack.mcmeta'))
        metadata['pack']['description'] = '竞速计时与羊毛争夺 · 霓虹计时器、比分牌和音乐'
        additions = {
            'pack.mcmeta': json.dumps(metadata, ensure_ascii=False).encode(),
            'assets/raceclock/font/timer.json': json.dumps(font).encode(),
            'assets/raceclock/textures/font/caps.png': strip([cap(), cap(True)]),
            'assets/raceclock/textures/font/colon.png': strip([punctuation()]),
            'assets/raceclock/textures/font/digits.png': strip([digit(value) for value in range(10)]),
        }
        for name, content in additions.items():
            pack.writestr(ZipInfo(name), content, compress_type=ZIP_DEFLATED)
    with ZipFile(source) as wool, ZipFile(output) as pack:
        if pack.testzip() is not None or any(pack.read(name) != wool.read(name) for name in wool.namelist() if name != 'pack.mcmeta'):
            raise RuntimeError('Combined resource pack did not preserve the WoolClash assets')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description='Combine RaceClock assets with the existing WoolClash resource ZIP.')
    parser.add_argument('woolclash_pack', type=Path)
    parser.add_argument('output', type=Path)
    arguments = parser.parse_args()
    write_pack(arguments.woolclash_pack, arguments.output)
