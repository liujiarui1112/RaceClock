import argparse
import io
import json
from pathlib import Path
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

from PIL import Image, ImageDraw


HEIGHT = 22
SEGMENTS = (
    (1, 4, 4, 4), (4, 5, 4, 10), (4, 12, 4, 17), (1, 18, 4, 18),
    (1, 12, 1, 17), (1, 5, 1, 10), (1, 11, 4, 11),
)
NUMBERS = ('012345', '12', '01634', '01236', '1256', '05236', '054236', '012', '0123456', '012356')


def body(width):
    tile = Image.new('RGBA', (width, HEIGHT), '#160e2a')
    draw = ImageDraw.Draw(tile)
    draw.line((0, 0, width - 1, 0), fill='#48265e')
    draw.line((0, 1, width - 1, 1), fill='#291542')
    draw.line((0, 2, width - 1, 2), fill='#211137')
    draw.line((0, 19, width - 1, 19), fill='#211137')
    draw.line((0, 20, width - 1, 20), fill='#291542')
    draw.line((0, 21, width - 1, 21), fill='#48265e')
    return tile


def cap(mirror=False):
    tile = body(7)
    draw = ImageDraw.Draw(tile)
    for y in range(HEIGHT):
        inset = 3 - min(3, y, HEIGHT - y - 1)
        if inset:
            draw.line((0, y, inset - 1, y), fill=(0, 0, 0, 0))
        draw.point((inset, y), fill='#65418a')
    draw.line((1, 6, 1, 15), fill='#50d1e9')
    draw.line((2, 7, 2, 14), fill='#2d5374')
    draw.line((4, 1, 6, 1), fill='#8d409f')
    draw.line((4, 20, 6, 20), fill='#8d409f')
    return tile.transpose(Image.Transpose.FLIP_LEFT_RIGHT) if mirror else tile


def punctuation():
    tile = body(4)
    draw = ImageDraw.Draw(tile)
    for y in (8, 14):
        draw.point((1, y), fill='#ff67cb')
        draw.point((2, y), fill='#c32e9d')
    return tile


def digit(number):
    tile = body(6)
    draw = ImageDraw.Draw(tile)
    enabled = NUMBERS[number]
    for i, (x1, y1, x2, y2) in enumerate(SEGMENTS):
        if str(i) in enabled:
            draw.line((x1, y1, x2, y2), fill='#ff72cf')
        else:
            draw.line((x1, y1, x2, y2), fill='#331836')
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
