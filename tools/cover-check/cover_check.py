#!/usr/bin/env python3
"""Checks exported copies from Cover and Stamp without using any of Ember's own code.

    cover_check.py make DIR            write pairs of originals and DIR/cases.json
    cover_check.py verify DIR OUT...   check the copies that a client wrote to each OUT folder

Each case is a pair of pictures that differ only in a made-up number. The number is then covered.
If the two exported copies are the same file, byte for byte, then nothing about the number can be
left in them, however well hidden. On top of that this looks for the usual leftovers: metadata,
an embedded small picture, text, bytes after the end, and covers that are not solid.

Needs Pillow and numpy. The pictures are drawn here and show nobody's data.
"""
import io
import json
import pathlib
import struct
import sys

import numpy as np
from PIL import Image, ImageDraw, ImageFont, ImageOps, PngImagePlugin

NUMBERS = ("4821 9930 1175", "7756 1204 6038")
MARKS = [b"EMBERTESTCAMERA", b"EMBERTESTAUTHOR", b"EMBERTESTXMP", b"EMBERTESTCOMMENT", b"EMBERTESTVIDEO", b"ftypmp42"]
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

# name, upright size, format, options for saving, EXIF orientation
CASES = [
    ("plain", (1400, 1000), "JPEG", {"quality": 90, "subsampling": 0}, 1),
    ("phone-photo", (1800, 2400), "JPEG", {"quality": 85, "subsampling": 2}, 1),
    ("strongly-compressed", (1280, 960), "JPEG", {"quality": 30, "subsampling": 2}, 1),
    ("progressive", (1500, 1100), "JPEG", {"quality": 75, "subsampling": 2, "progressive": True}, 1),
    ("odd-size", (1237, 877), "JPEG", {"quality": 70, "subsampling": 2}, 1),
    ("small", (420, 300), "JPEG", {"quality": 60, "subsampling": 2}, 1),
    ("grey", (1200, 900), "JPEG-L", {"quality": 80}, 1),
    ("large-48mp", (6000, 8000), "JPEG", {"quality": 82, "subsampling": 2}, 6),
    ("wide", (7001, 1203), "JPEG", {"quality": 80, "subsampling": 2}, 1),
    ("screenshot", (1080, 2340), "PNG", {}, 1),
    ("see-through", (1000, 800), "PNG-A", {}, 1),
    *[(f"turned-{n}", (1333, 1801), "JPEG", {"quality": 80, "subsampling": 2}, n) for n in range(2, 9)],
]
UNDO = {2: Image.Transpose.FLIP_LEFT_RIGHT, 3: Image.Transpose.ROTATE_180, 4: Image.Transpose.FLIP_TOP_BOTTOM, 5: Image.Transpose.TRANSPOSE,
        6: Image.Transpose.ROTATE_90, 7: Image.Transpose.TRANSVERSE, 8: Image.Transpose.ROTATE_270}


def draw(size, number, seed):
    """A document: paper with grain, a public line, the number, and a frame."""
    rng = np.random.default_rng(seed)
    width, height = size
    grain = rng.normal(0, 5, (height // 2 + 1, width // 2 + 1, 1)).repeat(2, 0).repeat(2, 1)[:height, :width]
    shade = np.linspace(238, 214, width)[None, :, None]
    paper = (shade + grain + np.array([0, -2, -9])).clip(0, 255).astype("uint8")
    picture = Image.fromarray(paper)
    pen, unit = ImageDraw.Draw(picture), min(width, height) / 20
    font = ImageFont.truetype(FONT, int(unit * 1.5))
    pen.rectangle((unit, unit, width - unit, height - unit), outline=(60, 70, 90), width=max(1, int(unit / 12)))
    pen.text((2 * unit, 3 * unit), "PUBLIC LINE", fill=(25, 30, 40), font=font)
    at = (2 * unit, 10 * unit)
    pen.text(at, number, fill=(20, 28, 70), font=font)
    return picture, pen.textbbox(at, number, font=font)


def metadata(small):
    exif = Image.Exif()
    exif[0x010F], exif[0x0110], exif[0x013B] = "EMBERTESTCAMERA", "EMBERTESTCAMERA", "EMBERTESTAUTHOR"
    exif.get_ifd(0x8825).update({1: "N", 2: (12.0, 34.0, 56.0), 3: "E", 4: (77.0, 12.0, 34.0)})
    return exif


def save(picture, kind, options, orientation, path):
    if orientation in UNDO:
        picture = picture.transpose(UNDO[orientation])
    exif = metadata(picture)
    exif[0x0112] = orientation
    out = io.BytesIO()
    if kind.startswith("PNG"):
        text = PngImagePlugin.PngInfo()
        text.add_text("Author", "EMBERTESTAUTHOR")
        text.add_itxt("XML:com.adobe.xmp", "<x>EMBERTESTXMP</x>")
        if kind == "PNG-A":
            # The number is also hidden in fully transparent pixels, where no viewer shows it.
            alpha = Image.new("L", picture.size, 255)
            ImageDraw.Draw(alpha).rectangle((0, 0, picture.width, picture.height // 12), fill=0)
            picture = picture.convert("RGBA")
            picture.putalpha(alpha)
        picture.save(out, "PNG", pnginfo=text, exif=exif)
        data = out.getvalue()
    else:
        if kind.endswith("-L"):
            picture = picture.convert("L")
        picture.save(out, "JPEG", exif=exif, comment=b"EMBERTESTCOMMENT", xmp=b"<x:xmpmeta>EMBERTESTXMP</x:xmpmeta>", **options)
        data = out.getvalue()
        # A small picture of the whole page, as cameras embed it, and a video as in motion photos.
        small = io.BytesIO()
        picture.resize((160, 120)).save(small, "JPEG", quality=70)
        payload = b"Exif\0\0EMBERTESTCAMERA" + small.getvalue()
        data = data[:2] + b"\xff\xe5" + struct.pack(">H", len(payload) + 2) + payload + data[2:]
        data += b"\0\0\0\x18ftypmp42EMBERTESTVIDEO" + bytes(500)
    path.write_bytes(data)


def make(folder):
    folder.mkdir(parents=True, exist_ok=True)
    listed = []
    for index, (name, size, kind, options, orientation) in enumerate(CASES):
        boxes = []
        for side, number in zip("ab", NUMBERS):
            picture, box = draw(size, number, index)
            boxes.append(box)
            save(picture, kind, options, orientation, folder / f"{name}-{side}.{'png' if kind.startswith('PNG') else 'jpg'}")
        # Tight around the letters of both numbers, as a careful person would draw it.
        box = [f(edges) for f, edges in zip((min, min, max, max), zip(*boxes))]
        cover = [box[0] / size[0], box[1] / size[1], box[2] / size[0], box[3] / size[1]]
        listed.append({"name": name, "file": ("png" if kind.startswith("PNG") else "jpg"), "size": size, "cover": cover})
    (folder / "cases.json").write_text(json.dumps(listed, indent=1))
    print(len(listed), "pairs in", folder)


def segments(data):
    """Reads a JPEG strictly. Returns the markers, and fails on anything after the end."""
    assert data[:2] == b"\xff\xd8", "not a JPEG"
    at, found = 2, []
    while True:
        assert data[at] == 0xFF, "damaged structure"
        marker = data[at + 1]
        if marker == 0xD9:
            assert at + 2 == len(data), f"{len(data) - at - 2} bytes after the end of the picture"
            return found
        length = struct.unpack(">H", data[at + 2:at + 4])[0]
        found.append((marker, data[at + 4:at + 2 + length]))
        at += 2 + length
        if marker == 0xDA:
            while not (data[at] == 0xFF and data[at + 1] not in (0, *range(0xD0, 0xD8))):
                at += 1


def verify_one(case, originals, copies):
    a, b = (copy.read_bytes() for copy in copies)
    assert a == b, "the copies differ, so something about the covered number is still in them"
    allowed = {0xE0, 0xDB, 0xC0, 0xC2, 0xC4, 0xDD, 0xDA}
    for marker, body in segments(a):
        assert marker in allowed, f"unexpected part FF{marker:02X} with {len(body)} bytes: {body[:24]!r}"
        assert marker != 0xE0 or body[:5] == b"JFIF\0" and body[12:14] == b"\0\0", "an embedded small picture"
    for mark in MARKS + [n.encode() for n in NUMBERS]:
        assert mark not in a, f"found {mark!r}"
    copy = Image.open(io.BytesIO(a))
    assert not copy.getexif() and "icc_profile" not in copy.info and "comment" not in copy.info, "metadata"
    copy = np.asarray(copy.convert("RGB")).astype(int)
    height, width, _ = copy.shape
    upright = ImageOps.exif_transpose(Image.open(originals[0]))
    assert abs(width / height - upright.width / upright.height) < 0.01, "turned the wrong way"
    if upright.mode == "RGBA":
        upright = Image.alpha_composite(Image.new("RGBA", upright.size, "white"), upright)
    expected = np.asarray(upright.convert("RGB").resize((width, height), Image.Resampling.BOX)).astype(int)

    left, top, right, bottom = (edge * length for edge, length in zip(case["cover"], (width, height, width, height)))
    inside = copy[int(top) + 1:int(bottom) - 1, int(left) + 1:int(right) - 1]
    assert inside.max() <= 6, f"the cover is not solid, brightest {inside.max()}"
    # Precise: the painted cover ends within two blocks of where it was drawn.
    room = 34 * max(1, width / upright.width) * width / upright.width + 6
    far = np.ones((height, width), bool)
    far[max(0, int(top - room)):int(bottom + room), max(0, int(left - room)):int(right + room)] = False
    error = np.abs(copy - expected).mean(2)[far].mean()
    assert error < 9, f"the rest of the picture changed, mean difference {error:.1f}"
    return f"{width}x{height}, {len(a) // 1024} KB, rest differs by {error:.1f} of 255"


def verify(folder, outs):
    failed = 0
    for out in outs:
        print(f"== {out}")
        for case in json.loads((folder / "cases.json").read_text()):
            name = case["name"]
            try:
                said = verify_one(case, [folder / f"{name}-{s}.{case['file']}" for s in "ab"], [out / f"{name}-{s}.jpg" for s in "ab"])
                print(f"  ok    {name}: {said}")
            except (AssertionError, OSError) as problem:
                failed += 1
                print(f"  FAIL  {name}: {problem}")
    print("all copies are clean" if not failed else f"{failed} failed")
    return failed


if __name__ == "__main__":
    command, folder, *rest = sys.argv[1:]
    sys.exit(make(pathlib.Path(folder)) if command == "make" else verify(pathlib.Path(folder), [pathlib.Path(p) for p in rest]))
