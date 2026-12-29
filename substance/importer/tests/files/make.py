"""Makes `patch.sbsar`, a graph written for the tests: python3 make.py OPEN_SBSAR_CHECKOUT (needs py7zr).

The format's writer is open-sbsar's tools/write.py. No file of a cooker or of anybody's material goes in here."""
import pathlib
import sys

import py7zr

sys.path.insert(0, str(pathlib.Path(sys.argv[1]) / "tools"))
import write as w  # noqa: E402

SIZE, SEED, TINT, AMOUNT, MODE, LIT, STAMP = 101, 102, 103, 104, 105, 106, 107
COLOR, HEIGHT, STAMPED = 201, 202, 203
FLOAT, FLOAT4, INT, PICTURE, INT2 = 0, 3, 4, 5, 8

SIZED = 1  # in byte 2 of a node: its size comes from a function


def load(uid, kind):
    return w.fn_load(uid, kind)


size = load(SIZE, w.T_I2)
slope = w.Func()
position = slope.sysvar(8, w.T_F2)
x = slope._add(16, w.T_F, [position, 0])
amount = slope._add(2, w.T_F, [AMOUNT, 0])
slope.op(20, w.T_F, x, amount)

nodes = [
    w.Record([w.opword(6, 1, byte2=0x08 | SIZED, byte3=2), w.Fn(0), w.Fn(1)], [size, load(TINT, w.T_F4)]),
    w.Record([w.opword(0x14, 0, byte2=0x48 | SIZED | 1 << 4), 0, 0, w.Fn(0), w.Fn(1)], [size, slope.bytes()]),
    w.Record([w.opword(0x10, 0, byte2=0x08 | SIZED), STAMP, w.Fn(0)], [size]),
]

DESCRIPTION = """<?xml version="1.0" encoding="UTF-8"?>
<sbsdescription formatversion="2.1" asmuid="{asmuid}" cookerbuild="1" content="full"><graphs count="1">
<graph pkgurl="pkg://patch" label="Test patch" author="ditto3D" category="Tests" keywords="patch;test" primaryinput="stamp">
<outputs count="3">
<output uid="{COLOR}" identifier="basecolor" type="5"><outputgui label="Base color"><channels><channel names="baseColor" colorspace="sRGB"/></channels></outputgui></output>
<output uid="{HEIGHT}" identifier="height" type="5"><outputgui label="Height"><channels><channel names="height"/></channels></outputgui></output>
<output uid="{STAMPED}" identifier="stamped" type="5"><outputgui label="Stamped"><channels/></outputgui></output>
</outputs>
<inputs count="7">
<input uid="{SIZE}" identifier="$outputsize" type="8" default="8,8"/>
<input uid="{SEED}" identifier="$randomseed" type="4" default="0"/>
<input uid="{TINT}" identifier="tint" type="3" default="1,0,0,1"><inputgui label="Tint" widget="color" group="look"/></input>
<input uid="{AMOUNT}" identifier="amount" type="0" default="0.5"><inputgui label="Amount" widget="slider" group="look" description="How steep &amp; high it is" visibleif="input[&quot;lit&quot;]==true"><guislider min="0 " max="1 " step="0.01" clamp="on"/></inputgui></input>
<input uid="{MODE}" identifier="mode" type="4" default="1"><inputgui label="Mode" widget="combobox"><guicombobox><guicomboboxitem value="0" text="Flat"/><guicomboboxitem value="1" text="Round"/></guicombobox></inputgui></input>
<input uid="{LIT}" identifier="lit" type="4" default="1"><inputgui label="Lit" widget="togglebutton"/></input>
<input uid="{STAMP}" identifier="stamp" type="5"><inputgui label="Stamp" widget="image"><guiimage colortype="grayscale"/></inputgui></input>
</inputs>
<guigroups><guigroup identifier="look" label="Look"/></guigroups>
<sbspresets count="1"><sbspreset label="Steep blue">
<presetinput identifier="tint" type="3" uid="{TINT}" value="0,0,1,1"/>
<presetinput identifier="renamed_since" type="0" uid="{AMOUNT}" value="1"/>
</sbspreset></sbspresets>
</graph></graphs></sbsdescription>
"""

inputs = [(INT2, SIZE), (FLOAT4, TINT), (FLOAT, AMOUNT), (INT, MODE), (INT, LIT), (PICTURE, STAMP)]
w.SEED_UID = SEED
defaults = [8, 8, 0, w.f32(1), 0, 0, w.f32(1), w.f32(0.5), 1, 1]
program, asmuid = w.assemble(nodes, [(COLOR, 0, 0), (HEIGHT, 1, 0xC0), (STAMPED, 2, 0xC0)], inputs, defaults)
description = DESCRIPTION.format(**{**globals(), "asmuid": asmuid})
with py7zr.SevenZipFile(pathlib.Path(__file__).with_name("patch.sbsar"), "w", filters=[{"id": py7zr.FILTER_COPY}]) as archive:
    archive.set_encoded_header_mode(False)
    archive.writestr(program, "assemblies/content/0000/patch.sbsasm")
    archive.writestr(description, "assemblies/content/0000/patch.xml")
