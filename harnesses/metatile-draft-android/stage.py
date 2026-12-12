#!/usr/bin/env python3
"""Build an isolated Android debug tree for a deterministic, authored cartridge."""
from hashlib import sha256
from pathlib import Path
import re
import shutil
import struct
import sys

size, map_head, layout, grid = 0x2000, 0x100, 0x140, 0x200
primary, secondary, events, warp = 0x300, 0x320, 0x340, 0x360
primary_attr, secondary_attr, names = 0x400, 0xE00, 0x1000


def cartridge():
    data = bytearray(size)
    write32 = lambda at, val: struct.pack_into("<I", data, at, val)
    address = lambda off: 0x08000000 + off
    data[0xA0:0xAC] = b"METATILE  QA"
    data[0xAC:0xB0] = b"SYN1"
    data[0xB2], data[0xBC] = 0x96, 1
    data[0xBD] = (-0x19 - sum(data[0xA0:0xBD])) & 255
    write32(map_head, address(layout))
    write32(map_head + 4, address(events))
    write32(layout, 12)
    write32(layout + 4, 9)
    write32(layout + 12, address(grid))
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
            if (x, y) == (7, 7):
                value = 0x305C
            if (x, y) == (8, 7):
                value = 0x305E
            if (x, y) == (9, 6):
                value = 0x3065
            struct.pack_into("<H", data, grid + 2 * (12 * y + x), value)
    data[names + 11:names + 13] = bytes((0xBB, 0xFF))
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
    # Real UI / profile / planner / BPS; deliberately not a raster decoder test.
    # Stable artificial colors per cell prove thumbnail coordinates without ROM art.
    text = single(text,
        r"            try \{\n                FireRedRasterReader[.]Inspection raster = .*?            \} catch [(]IOException \| IllegalArgumentException noRaster[)] \{\n                return new Preview[(]structure, null, policy[)];\n            \}".replace(".*?", "[\\s\\S]*?"),
        """            int[] fixturePixels=new int[12*16*9*16];
            for(int y=0;y<9*16;y++)for(int x=0;x<12*16;x++){
                int tile=map.cell(x/16,y/16).metatileId;
                fixturePixels[y*12*16+x]=tile==0x5e?0xff14a028:
                    tile==0x5c?0xffa01a29:0xff303040;
            }
            return new Preview(structure,fixturePixels,policy);""")
    reader.write_text(text, encoding="utf-8")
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
    app = dest / "app/build.gradle"
    app.write_text(single(app.read_text(encoding="utf-8"),r"applicationId 'studio[.]gba[.]app'",
                          "applicationId 'studio.gba.app.metatile.romqa'"),encoding="utf-8")
    (dest / "authored-fixture.gba").write_bytes(fixture)
    lab = src / "harnesses/metatile-draft-android"
    test_root = dest / "app/src/androidTest"
    (test_root / "assets").mkdir(parents=True)
    (test_root / "assets/authored.gba").write_bytes(fixture)
    runner = test_root / "java/studio/gba/qa/MetatileDraftRunner.java"
    runner.parent.mkdir(parents=True)
    shutil.copy2(lab / runner.name, runner)


if __name__ == "__main__":
    if len(sys.argv) != 3:
        raise SystemExit("usage: stage.py CHECKOUT NEW_TEMP_DIR")
    stage(*(Path(p).resolve() for p in sys.argv[1:]))
