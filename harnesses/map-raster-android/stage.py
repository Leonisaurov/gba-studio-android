#!/usr/bin/env python3
"""Build an isolated Android debug tree for a deterministic, authored cartridge."""
from hashlib import sha256
from pathlib import Path
import re
import shutil
import struct
import sys

size, map_head, layout, grid = 0x4000, 0x100, 0x140, 0x200
primary, secondary, events, warp = 0x300, 0x320, 0x340, 0x360
primary_attr, secondary_attr, names = 0x400, 0xE00, 0x1000
group_root, layout_root, map_table = 0x1100, 0x1120, 0x1140
read_head, read_layout, read_grid = 0x1180, 0x11A0, 0x11C0
read_events, read_objects, read_warp, read_bg = 0x1200, 0x1220, 0x1240, 0x1260
read_connections, read_link, border = 0x1280, 0x12A0, 0x12C0
bad_head, bad_layout = 0x1300, 0x1320
raster_p, raster_s, raster_bad = 0x1400, 0x1420, 0x1440
primary_meta, secondary_meta = 0x1500, 0x16a0
primary_palette, secondary_palette = 0x1700, 0x1800
primary_tiles, secondary_tiles = 0x1A00, 0x1D80


def lz_literals(raw):
    suffix = bytearray(struct.pack("<I", 0x10 | len(raw) << 8))
    for begin in range(0, len(raw), 8):
        suffix.append(0)
        suffix.extend(raw[begin:begin + 8])
    suffix.extend(bytes((-len(suffix)) & 3))
    return suffix


def cartridge():
    data = bytearray(size)
    write32 = lambda at, val: struct.pack_into("<I", data, at, val)
    address = lambda off: 0x08000000 + off
    data[0xA0:0xAC] = b"RASTER LAB  "
    data[0xAC:0xB0] = b"SYN1"
    data[0xB2], data[0xBC] = 0x96, 1
    data[0xBD] = (-0x19 - sum(data[0xA0:0xBD])) & 255
    write32(map_head, address(layout))
    write32(map_head + 4, address(events))
    write32(layout, 12)
    write32(layout + 4, 9)
    write32(layout + 8, address(border))
    write32(layout + 12, address(grid))
    data[layout + 24:layout + 26] = bytes((1, 1))
    struct.pack_into('<H', data, map_head + 18, 1)
    write32(layout + 16, address(primary))
    write32(layout + 20, address(secondary))
    data[secondary + 1] = 1
    write32(primary + 20, address(primary_attr))
    write32(secondary + 20, address(secondary_attr))
    # Ordinary authored floor plus a single non-normal metatile and a warp.
    write32(primary_attr + 4 * 7, 0x6F)
    data[events + 1] = 1
    write32(events + 8, address(warp))
    struct.pack_into("<HHBBBB", data, warp, 10, 2, 3, 0, 0, 0)
    for y in range(9):
        for x in range(12):
            value = 0x3000 | (0x400 if x in (0,11) or y in (0,8) else 0)
            if (x, y) == (2, 2):
                value = 0x3007
            if (x, y) == (8, 7):
                value = 0x3034
            if (x, y) == (9, 6):
                value = 0x3065
            struct.pack_into("<H", data, grid + 2 * (12 * y + x), value)
    data[names + 11:names + 13] = bytes((0xBB, 0xFF))
    # Fill three distinct authored maps in group 4: raster (0),
    # original edit routing (1), and structurally valid raster refusal (2).
    for group in range(5):
        write32(group_root + 4 * group, address(map_table))
    write32(map_table, address(read_head))
    write32(map_table + 4, address(map_head))
    write32(map_table + 8, address(bad_head))
    write32(layout_root, address(layout))
    write32(layout_root + 4, address(read_layout))
    write32(layout_root + 8, address(bad_layout))
    write32(read_head, address(read_layout))
    write32(read_head + 4, address(read_events))
    write32(read_head + 12, address(read_connections))
    struct.pack_into("<H", data, read_head + 18, 2)
    data[read_layout:read_layout + 28] = data[layout:layout + 28]
    write32(read_layout, 6)
    write32(read_layout + 4, 4)
    write32(read_layout + 12, address(read_grid))
    write32(read_layout + 16, address(raster_p))
    write32(read_layout + 20, address(raster_s))
    struct.pack_into("<H", data, read_grid + 2, 640)
    struct.pack_into("<H", data, read_grid + 2 * (6 + 2), 0x5412)
    data[read_events:read_events + 4] = bytes((1, 1, 0, 1))
    write32(read_events + 4, address(read_objects))
    write32(read_events + 8, address(read_warp))
    write32(read_events + 16, address(read_bg))
    data[read_objects] = 1
    struct.pack_into("<HH", data, read_objects + 4, 1, 1)
    struct.pack_into("<HHBBBB", data, read_warp, 5, 3, 0, 0, 1, 4)
    struct.pack_into("<HH", data, read_bg, 4, 2)
    write32(read_connections, 1)
    write32(read_connections + 4, address(read_link))
    data[read_link] = 3
    struct.pack_into("<i", data, read_link + 4, -2)
    data[read_link + 8:read_link + 10] = bytes((4, 1))
    data[bad_head:bad_head + 28] = data[read_head:read_head + 28]
    write32(bad_head, address(bad_layout))
    struct.pack_into("<H", data, bad_head + 18, 3)
    data[bad_layout:bad_layout + 28] = data[read_layout:read_layout + 28]
    write32(bad_layout + 20, address(raster_bad))

    for ptr, role, metro, count, pal, tiles in (
        (raster_p, 0, primary_meta, 19, primary_palette, primary_tiles),
        (raster_s, 1, secondary_meta, 1, secondary_palette, secondary_tiles),
        (raster_bad, 1, secondary_meta, 1, secondary_palette, secondary_tiles),
    ):
        data[ptr:ptr + 2] = bytes((1, role))
        write32(ptr + 4, address(tiles))
        write32(ptr + 8, address(pal))
        write32(ptr + 12, address(metro))
        write32(ptr + 20, address(metro + 16 * count))
    # Only fallback bank has a callback; its structure remains readable.
    write32(raster_bad + 16, address(0x1F00) | 1)
    for q in range(4):
        struct.pack_into("<H", data, primary_meta + q * 2, 1)
        struct.pack_into("<H", data, secondary_meta + q * 2, 0x7280)
    struct.pack_into("<H", data, primary_palette + 2, 31)
    struct.pack_into("<H", data, secondary_palette + 7 * 32 + 2, 31 << 10)
    raw = bytearray(21 * 32)
    raw[32:64] = bytes((0x11,)) * 32
    z = lz_literals(raw)
    data[primary_tiles:primary_tiles + len(z)] = z
    z = lz_literals(bytes((0x11,)) * 32)
    data[secondary_tiles:secondary_tiles + len(z)] = z
    return bytes(data)


def single(text, pattern, value):
    result, count = re.subn(pattern, lambda _: value, text, flags=re.M)
    if count != 1:
        raise ValueError(f"expected one profile anchor, found {count}: {pattern}")
    return result


def profile_swaps(tree, fixture):
    digest = sha256(fixture).hexdigest()
    reader = tree / "core/src/main/java/studio/gba/core/FireRedMapReader.java"
    text = reader.read_text(encoding="utf-8")
    for pattern, value in [
        (r"REV1_LENGTH = [^;]+;", f"REV1_LENGTH = {size};"),
        (r"BEDROOM_LAYOUT = 0x[0-9a-f]+L;", f"BEDROOM_LAYOUT = 0x08000000L+{layout};"),
        (r"PALLET_BEDROOM = 0x[0-9a-f]+L;", f"PALLET_BEDROOM = 0x08000000L+{map_head};"),
        (r'REV1_SHA256 = "[0-9a-f]{64}";', f'REV1_SHA256 = "{digest}";'),
        (r"h\[0xac\] != '[A-Z0-9]' \|\| h\[0xad\] != '[A-Z0-9]' \|\| h\[0xae\] != '[A-Z0-9]' \|\| h\[0xaf\] != '[A-Z0-9]'",
         "h[0xac] != 'S' || h[0xad] != 'Y' || h[0xae] != 'N' || h[0xaf] != '1'"),
    ]:
        text = single(text, pattern, value)
    reader.write_text(text, encoding="utf-8")
    catalog = tree / "core/src/main/java/studio/gba/core/FireRedMapCatalog.java"
    text = catalog.read_text(encoding="utf-8")
    for pattern, value in [
        (r"GROUP_ROOT = 0x[0-9a-f]+L;", f"GROUP_ROOT = 0x08000000L+{group_root};"),
        (r"LAYOUT_ROOT = 0x[0-9a-f]+L;", f"LAYOUT_ROOT = 0x08000000L+{layout_root};"),
        (r"COUNTS = \{[^}]+\};", "COUNTS = {1,1,1,1,3};"),
    ]:
        text = single(text, pattern, value)
    catalog.write_text(text, encoding="utf-8")
    writer = tree / "core/src/main/java/app/gbafangame/editor/FangameEditor.java"
    text = writer.read_text(encoding="utf-8")
    text = single(text,
                  r'FIRE_RED=new Profile\("[A-Z0-9]+",[^;]+\);',
                  f'FIRE_RED=new Profile("SYN1",1,{size},{names},2,"{digest}");')
    writer.write_text(text, encoding="utf-8")


def stage(src, dest):
    if src == dest or dest.exists() or src in dest.parents:
        raise ValueError("staged test copy must be a new directory outside checkout")
    dest.mkdir(mode=0o700)
    excluded = shutil.ignore_patterns(".git", ".gradle", ".cxx", "build", "local.properties", "*.jks",
                                       "*.keystore", "*.apk", "*.gba", "*.sav", "*.bps", "*.pem", "*.key")
    for rel in ("app", "core", "gradle"):
        shutil.copytree(src / rel, dest / rel, ignore=excluded)
    for rel in ("build.gradle", "settings.gradle", "gradle.properties", "gradlew", "tools/build-gba-engine.sh"):
        out = dest / rel
        out.parent.mkdir(exist_ok=True, parents=True)
        shutil.copy2(src / rel, out)
    fixture = cartridge()
    profile_swaps(dest, fixture)
    qa = src / "harnesses/map-raster-android"
    tests = dest / "app/src/androidTest"
    (tests / "java").mkdir(parents=True, exist_ok=True)
    (tests / "assets").mkdir(parents=True, exist_ok=True)
    shutil.copy2(qa / "MapRasterRunner.java", tests / "java")
    (tests / "assets/authored.gba").write_bytes(fixture)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: stage.py CHECKOUT NEW_TEMP_DIR")
    stage(*(Path(p).resolve() for p in sys.argv[1:]))
