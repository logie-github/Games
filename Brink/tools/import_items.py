"""Imports the item sprite sheet into app assets and generates the item catalog.

usage: python3 tools/import_items.py <dir with item_NNN.png / demo_NNN.png>

Sprites are 40x30 on an opaque dark-blue backdrop. The backdrop is flood-filled from the
border to transparent, the result is written to app/src/main/assets/items/<id>.png and the
Kotlin catalog engine/.../ItemCatalog.kt is regenerated from the table below.
"""
import re, sys
from collections import deque
from pathlib import Path
from PIL import Image

ROOT = Path(__file__).resolve().parent.parent
OUT = ROOT / "app/src/main/assets/items"
KT = ROOT / "engine/src/main/kotlin/com/logie/brink/engine/ItemCatalog.kt"

# (sprite, name, kind, description[, heal])
T = [
 ("item_003","Handgun Ammo","AMMO","A box of handgun rounds."),
 ("item_004","Spray Can","PART","A can with a green label."),
 ("item_005","Small Key","KEY","A small plain key."),
 ("item_006","Red Jewel","MISC","A large cut red jewel."),
 ("item_007","Ornate Box (Brown)","MISC","A carved box. The lid will not open."),
 ("item_008","Service Pistol","WEAPON","A semi-automatic pistol."),
 ("item_009","Launcher Tube","PART","A black launcher tube with a grip."),
 ("item_010","Green Herb","HEAL","A green herb. Eaten raw, it restores some health.",40),
 ("item_011","Key Ring","KEY","A wire ring with a key on it."),
 ("item_012","Bronze Medallion","MISC","A heavy bronze medallion."),
 ("item_013","Ornate Box (Bronze)","MISC","A carved box. The lid will not open."),
 ("item_014","Compact Pistol","WEAPON","A small, light pistol."),
 ("item_015","Shotgun Shell Box","AMMO","A green tin of shotgun shells."),
 ("item_016","Red Herb","PART","A red herb. Better combined with something."),
 ("item_017","Green Gem Key","KEY","A key with a green stone set in the bow."),
 ("item_018","Steering Wheel","PART","A red steering wheel on a short column."),
 ("item_019","Blue Block A","MISC","A blue block. One of a matching pair."),
 ("item_020","Gun Frame Parts","PART","A frame and a rail. Part of a firearm."),
 ("item_021","Handgun Magazine","AMMO","A loaded pistol magazine."),
 ("item_022","Blue Herb","PART","A blue herb."),
 ("item_023","Pink Gem Key","KEY","A key with a pink stone set in the bow."),
 ("item_024","Coiled Cable","PART","A length of coiled cable."),
 ("item_025","Blue Block B","MISC","A blue block. One of a matching pair."),
 ("item_026","Suppressed Pistol","WEAPON","A pistol with a bulky suppressor."),
 ("item_027","Pouch (Grey)","MISC","A grey pouch with a brass clasp."),
 ("item_028","Map Piece 1","MISC","A folded piece of a map. Green area."),
 ("item_029","Red Gem Key","KEY","A key with a red stone set in the bow."),
 ("item_030","Crank Handle","PART","A bent crank handle."),
 ("item_031","Blue Lockbox","MISC","A blue lockbox with an engraved lid."),
 ("item_032","Crossbow","WEAPON","A compact crossbow."),
 ("item_033","Pouch (Red)","MISC","A red pouch with a brass clasp."),
 ("item_034","Map Piece 2","MISC","A folded piece of a map. Green area."),
 ("item_035","Clover Key","KEY","A key with a clover-shaped bow."),
 ("item_036","Brass Gear","PART","A toothed brass gear."),
 ("item_037","Wrapped Parcel","MISC","A parcel wrapped in brown paper."),
 ("item_038","Pump Shotgun","WEAPON","A short pump-action shotgun."),
 ("item_039","Pouch (Tan)","MISC","A tan pouch with a brass clasp."),
 ("item_040","Map Piece 3","MISC","A folded piece of a map. Red and green areas."),
 ("item_041","Blue Keycard","KEY","A blue and white access card."),
 ("item_042","Crowbar","TOOL","A thin steel crowbar."),
 ("item_043","Dynamite and Detonator","PART","A stick of dynamite and a detonator."),
 ("item_044","Shotgun (Disassembled)","PART","The barrel and stock of a shotgun, separated."),
 ("item_045","Steel Tube","PART","A length of steel tube."),
 ("item_046","Map Piece 4","MISC","A folded piece of a map. Blue and green areas."),
 ("item_047","Red Keycard","KEY","A red and white access card."),
 ("item_048","Silver Medallion","MISC","A silver medallion."),
 ("item_049","Explosive Pack","PART","A block of explosive with a detonator."),
 ("item_050","Double-Barrel Shotgun","WEAPON","A shotgun with two barrels."),
 ("item_051","Gas Cylinder","PART","A small cylinder with a red band."),
 ("item_052","Map Piece 5","MISC","A folded piece of a map. Green and blue areas."),
 ("item_053","Tagged Key","KEY","A key on a wooden tag."),
 ("item_054","Gold Emblem","MISC","A gold emblem."),
 ("item_055","Camera Unit","MISC","A grey camera unit."),
 ("item_056","Grenade Launcher","WEAPON","A single-shot grenade launcher."),
 ("item_057","Shotgun Shell","AMMO","A single red shotgun shell."),
 ("item_058","Map Piece 6","MISC","A folded piece of a map. Brown area."),
 ("item_059","Car Key (Red)","KEY","A car key with a red head."),
 ("item_060","Rifle Scope","PART","A scope for a rifle."),
 ("item_061","Folding Multitool","TOOL","A multitool with a blue handle."),
 ("item_062","Magnum Pistol","WEAPON","A heavy pistol with a long barrel."),
 ("item_063","Lighter","TOOL","A brass lighter."),
 ("item_064","Car Key (Yellow)","KEY","A car key with a yellow head."),
 ("item_065","Power Drill","TOOL","A cordless power drill."),
 ("item_066","Blue Flashlight","TOOL","A blue flashlight."),
 ("item_067","Pistol Slide Parts","PART","A slide and spring parts for a pistol."),
 ("item_068","Wire Loop","PART","A loop of thin wire."),
 ("item_069","Staff ID Card","KEY","A red staff identification card."),
 ("item_070","Hard Drive","MISC","A hard drive in a metal case."),
 ("item_071","Launcher Round (Black)","AMMO","A black launcher round."),
 ("item_072","Wood-Grip Pistol","WEAPON","A pistol with wooden grips."),
 ("item_073","Photograph (Two People)","MISC","A photo of two people."),
 ("item_074","Electronic Key","KEY","A silver key with a black electronic head."),
 ("item_075","Power Plug (Blue Cord)","PART","A heavy plug with a blue cord."),
 ("item_076","Launcher Round (Gold)","AMMO","A gold launcher round."),
 ("item_077","Revolver","WEAPON","A six-shot revolver."),
 ("item_078","Photograph (Portrait)","MISC","A portrait photo."),
 ("item_079","Handheld Scanner","TOOL","A handheld scanner."),
 ("item_080","Power Plug (Red Cord)","PART","A heavy plug with a red cord."),
 ("item_081","Launcher Round (Brass)","AMMO","A brass launcher round."),
 ("item_082","Silver Pistol","WEAPON","A silver pistol with wooden grips."),
 ("item_083","Stone Disc","MISC","A round disc of dark stone."),
 ("item_084","Brass Key","KEY","A brass key with a square head."),
 ("item_085","Explosives Bundle","PART","A bundle of explosives."),
 ("item_086","Launcher Round (Curved)","AMMO","A curved black launcher round."),
 ("item_087","Submachine Gun","WEAPON","A compact submachine gun."),
 ("item_088","Cell and Film Canister","PART","A battery cell next to a film canister."),
 ("item_089","Ornate Key","KEY","A key with a spoon-shaped bow."),
 ("item_090","Chemical Tube","PART","A tube filled with purple liquid."),
 ("item_091","Heavy Cannon","WEAPON","A heavy cannon with hazard stripes."),
 ("item_092","Rocket Launcher","WEAPON","A rocket launcher on a red stand."),
 ("item_093","Minigun","WEAPON","A multi-barrel rotary gun."),
 ("item_094","Shoulder Launcher","WEAPON","A shoulder-fired launcher."),
 ("demo_001","Lantern","TOOL","A small oil lantern."),
 ("demo_002","Grey Key","KEY","A plain grey key."),
 ("demo_003","Grey Pistol","WEAPON","A grey semi-automatic pistol."),
 ("demo_004","Tactical Pistol","WEAPON","A pistol with an extended grip."),
 ("demo_005","White Cable","PART","A coil of white cable."),
 ("demo_006","Ink Bottle","PART","A small bottle of dark ink."),
 ("demo_007","Pistol Parts","PART","The loose parts of a pistol."),
 ("demo_008","Chrome Magnum","WEAPON","A chrome heavy pistol."),
 ("demo_009","Green Keycard","KEY","A green and white access card."),
 ("demo_010","Red Vial","PART","A small vial of red liquid."),
 ("demo_011","Shotgun Parts","PART","The loose parts of a shotgun."),
 ("demo_012","Compact Rifle","WEAPON","A compact rifle."),
 ("demo_013","Yellow Keycard","KEY","A yellow and white access card."),
 ("demo_014","Green Vial","PART","A small vial of green liquid."),
 ("demo_015","Machine Pistol Parts","PART","The loose parts of a machine pistol."),
 ("demo_016","Ornate Box (Dark)","MISC","A carved box. The lid will not open."),
 ("demo_017","Wristwatch","MISC","A wristwatch with a white face."),
 ("demo_018","Tactical SMG","WEAPON","A submachine gun with a long barrel."),
 ("demo_019","Blue Case","MISC","A flat blue case with an engraved lid."),
 ("demo_020","Aerosol Can","PART","A white aerosol can."),
 ("demo_021","Rotary Gun","WEAPON","A multi-barrel rotary gun."),
 ("demo_022","Ornate Box (Olive)","MISC","A carved box. The lid will not open."),
 ("demo_023","Long Key","KEY","A long key with a small bow."),
 ("demo_024","Twin Launcher","WEAPON","A launcher with twin barrels."),
 ("demo_025","Ornate Box (Gold)","MISC","A carved box. The lid will not open."),
 ("demo_026","Ornate Key (Loop)","KEY","A key with a looped bow."),
 ("demo_027","Magazine (Black)","AMMO","A black magazine."),
 ("demo_028","Long Magazine","AMMO","A long flat magazine."),
 ("demo_029","Flat Key","KEY","A wide, flat key."),
 ("demo_030","Ornate Key (Heart)","KEY","A key with a heart-shaped bow."),
 ("demo_031","Magazine (Ribbed)","AMMO","A ribbed magazine."),
 ("demo_032","Shotgun Shell (Long)","AMMO","A long red shotgun shell."),
 ("demo_033","Shotgun Shell (Short)","AMMO","A short red shotgun shell."),
 ("demo_034","Ornate Key (Silver)","KEY","A silver key with an ornate bow."),
 ("demo_035","Gas Cylinder (Red)","PART","A red gas cylinder."),
 ("demo_036","Rocket (Dark)","AMMO","A dark rocket with a red tip."),
 ("demo_037","Rocket (Gold)","AMMO","A gold rocket."),
 ("demo_038","Rocket (Red)","AMMO","A red rocket."),
 ("demo_039","Rocket (Black)","AMMO","A black rocket."),
]

def key_out(im):
    """Makes the dark-blue backdrop transparent, reached from the border only."""
    im = im.convert("RGBA"); w, h = im.size; px = im.load()
    bg = lambda p: p[0] <= 24 and p[1] <= 12 and 50 <= p[2] <= 120
    seen = set(); q = deque()
    for x in range(w):
        for y in (0, h - 1): q.append((x, y))
    for y in range(h):
        for x in (0, w - 1): q.append((x, y))
    while q:
        x, y = q.popleft()
        if (x, y) in seen or not (0 <= x < w and 0 <= y < h) or not bg(px[x, y]): continue
        seen.add((x, y)); px[x, y] = (0, 0, 0, 0)
        q.extend(((x+1, y), (x-1, y), (x, y+1), (x, y-1)))
    return im

def main(src):
    src = Path(src); OUT.mkdir(parents=True, exist_ok=True)
    key_out(Image.open(src / "item_002.png")).save(OUT / "knife.png")   # the existing Kitchen Knife
    ids = {}; lines = []
    for row in T:
        sprite, name, kind, desc = row[:4]; heal = row[4] if len(row) > 4 else 0
        i = re.sub(r"[^a-z0-9]+", "_", name.lower()).strip("_")
        if i in ids: i += "_" + sprite[-3:]
        ids[i] = sprite
        key_out(Image.open(src / f"{sprite}.png")).save(OUT / f"{i}.png")
        extra = f", heal = {heal}" if heal else ""
        lines.append(f'        ItemType("{i}", "{name}", "{desc}", ItemKind.{kind}{extra}, sprite = "{i}"),')
    KT.write_text(
        "package com.logie.brink.engine\n\n"
        "/** Generated by tools/import_items.py from the item sprite sheet. */\n"
        "object ItemCatalog {\n    val all: List<ItemType> = listOf(\n" + "\n".join(lines) + "\n    )\n"
        "    private val byId: Map<String, ItemType> = all.associateBy { it.id }\n"
        "    fun get(id: String): ItemType? = byId[id]\n}\n")
    print(len(T), "items written")

if __name__ == "__main__": main(sys.argv[1])
