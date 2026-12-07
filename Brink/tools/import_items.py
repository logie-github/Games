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
 ("item_003","Hand Gun Bullets","AMMO","A box of handgun bullets."),
 ("item_004","First Aid Spray","HEAL","A spray can of medical aerosol. Restores full health.",100),
 ("item_005","Small Key","KEY","A small plain key."),
 ("item_006","Virgin Heart","MISC","A large cut red jewel."),
 ("item_007","Ornate Box (Brown)","MISC","A carved box. The lid will not open."),
 ("item_008","Browning HP","WEAPON","A semi-automatic handgun."),
 ("item_009","Rocket Launcher","WEAPON","A tube-style rocket launcher with a grip."),
 ("item_010","Green Herb","HEAL","A green herb. Restores some health.",40),
 ("item_011","Key Ring","KEY","A wire ring with a key on it."),
 ("item_012","Unicorn Medal","MISC","A bronze medal embossed with a unicorn."),
 ("item_013","Ornate Box (Bronze)","MISC","A carved box. The lid will not open."),
 ("item_014","H&K VP70","WEAPON","A compact polymer handgun."),
 ("item_015","Shotgun Shells","AMMO","A tin of shotgun shells."),
 ("item_016","Red Herb","PART","A red herb. Better combined with something."),
 ("item_017","Spade Key","KEY","A key with a spade-shaped bow."),
 ("item_018","Valve Handle","PART","A red valve handle."),
 ("item_019","Blue Block A","MISC","A blue block. One of a matching pair."),
 ("item_020","Magnum Parts","PART","Parts for upgrading a magnum pistol."),
 ("item_021","Machine Gun Bullets","AMMO","A loaded magazine for a submachine gun."),
 ("item_022","Blue Herb","PART","A blue herb."),
 ("item_023","Diamond Key","KEY","A key with a diamond-shaped bow."),
 ("item_024","Cord","PART","A length of coiled cord."),
 ("item_025","Blue Block B","MISC","A blue block. One of a matching pair."),
 ("item_026","H&K VP70 Burst","WEAPON","The VP70 with its stock fitted for burst fire."),
 ("item_027","Pouch (Grey)","MISC","A grey pouch with a brass clasp."),
 ("item_028","Map Piece 1","MISC","A folded piece of a map. Green area."),
 ("item_029","Heart Key","KEY","A key with a heart-shaped bow."),
 ("item_030","Square Crank","PART","A crank with a square socket."),
 ("item_031","Blue Lockbox","MISC","A blue lockbox with an engraved lid."),
 ("item_032","Bow Gun","WEAPON","A compact crossbow."),
 ("item_033","Pouch (Red)","MISC","A red pouch with a brass clasp."),
 ("item_034","Map Piece 2","MISC","A folded piece of a map. Green area."),
 ("item_035","Club Key","KEY","A key with a club-shaped bow."),
 ("item_036","Gold Cogwheel","PART","A toothed gold cogwheel."),
 ("item_037","Plastic Bomb","PART","A block of plastic explosive."),
 ("item_038","Remington M1100-P","WEAPON","A short pump-action shotgun."),
 ("item_039","Pouch (Tan)","MISC","A tan pouch with a brass clasp."),
 ("item_040","Map Piece 3","MISC","A folded piece of a map. Red and green areas."),
 ("item_041","Blue Card Key","KEY","A blue access card."),
 ("item_042","Manhole Opener","TOOL","A hooked steel rod for lifting manhole covers."),
 ("item_043","Dynamite and Detonator","PART","A stick of dynamite and a detonator."),
 ("item_044","Shotgun Parts","PART","Parts for upgrading a shotgun."),
 ("item_045","Steel Tube","PART","A length of steel tube."),
 ("item_046","Map Piece 4","MISC","A folded piece of a map. Blue and green areas."),
 ("item_047","Red Card Key","KEY","A red access card."),
 ("item_048","Wolf Medal","MISC","A silver medal embossed with a wolf."),
 ("item_049","Bomb & Det.","PART","Plastic explosive wired to a detonator."),
 ("item_050","Remington M1100","WEAPON","A shotgun with a wooden fore-end."),
 ("item_051","Grenade Rounds","AMMO","A grenade round for a launcher."),
 ("item_052","Map Piece 5","MISC","A folded piece of a map. Green and blue areas."),
 ("item_053","Tagged Key","KEY","A key on a wooden tag."),
 ("item_054","Eagle Medal","MISC","A gold medal embossed with an eagle."),
 ("item_055","Camera Unit","MISC","A grey camera unit."),
 ("item_056","M79 Grenade Launcher","WEAPON","A single-shot grenade launcher."),
 ("item_057","Shotgun Shells (Loose)","AMMO","A loose shotgun shell."),
 ("item_058","Map Piece 6","MISC","A folded piece of a map. Brown area."),
 ("item_059","Car Key (Red)","KEY","A car key with a red head."),
 ("item_060","Rifle Scope","PART","A scope for a rifle."),
 ("item_061","Folding Multitool","TOOL","A multitool with a blue handle."),
 ("item_062","Desert Eagle 50A.E","WEAPON","A heavy magnum pistol."),
 ("item_063","Lighter","TOOL","A brass lighter."),
 ("item_064","Car Key (Yellow)","KEY","A car key with a yellow head."),
 ("item_065","Power Drill","TOOL","A cordless power drill."),
 ("item_066","Blue Flashlight","TOOL","A blue flashlight."),
 ("item_067","Hand Gun Parts","PART","Parts for upgrading a handgun."),
 ("item_068","Lockpick","TOOL","A bent length of wire for picking simple locks."),
 ("item_069","Staff ID Card","KEY","A red staff identification card."),
 ("item_070","MO Disk","MISC","A magneto-optical disk in a case."),
 ("item_071","Bishop Plug","PART","A black chess-piece plug shaped like a bishop."),
 ("item_072","Desert Eagle 50A.E (Alt)","WEAPON","A heavy magnum pistol."),
 ("item_073","Picture","MISC","A photograph."),
 ("item_074","Electronic Key","KEY","A silver key with a black electronic head."),
 ("item_075","Joint N Plug","PART","A heavy plug on a blue cord."),
 ("item_076","King Plug","PART","A gold chess-piece plug shaped like a king."),
 ("item_077","Colt S.A.A.","WEAPON","A single-action revolver."),
 ("item_078","Picture (2)","MISC","A photograph."),
 ("item_079","Handheld Scanner","TOOL","A handheld scanner."),
 ("item_080","Joint S Plug","PART","A heavy plug on a red cord."),
 ("item_081","Rook Plug","PART","A gold chess-piece plug shaped like a rook."),
 ("item_082","Browning HP (Silver)","WEAPON","A silver handgun with wooden grips."),
 ("item_083","Stone Disc","MISC","A round disc of dark stone."),
 ("item_084","Brass Key","KEY","A brass key with a square head."),
 ("item_085","Explosives Bundle","PART","A bundle of explosives."),
 ("item_086","Knight Plug","PART","A black chess-piece plug shaped like a knight."),
 ("item_087","MAC11 Sub Machine Gun","WEAPON","A compact submachine gun."),
 ("item_088","Film","MISC","A roll of film in a canister."),
 ("item_089","Ornate Key","KEY","A key with a spoon-shaped bow."),
 ("item_090","Vaccine Cart","PART","A cartridge of purple fluid in a clear tube."),
 ("item_091","Flamethrower","WEAPON","A flamethrower with hazard stripes."),
 ("item_092","Mounted Launcher","WEAPON","A launcher on a red stand."),
 ("item_093","Gatling Gun","WEAPON","A multi-barrel rotary gun."),
 ("item_094","Rocket Launcher (Alt)","WEAPON","A shoulder-fired launcher."),
 ("demo_001","Lantern","TOOL","A small oil lantern."),
 ("demo_002","Grey Key","KEY","A plain grey key."),
 ("demo_003","Browning HP (Alt)","WEAPON","A semi-automatic handgun."),
 ("demo_004","H&K VP70 Burst (Alt)","WEAPON","The VP70 with its stock fitted for burst fire."),
 ("demo_005","White Cable","PART","A coil of white cable."),
 ("demo_006","Ink Bottle","PART","A small bottle of dark ink."),
 ("demo_007","Hand Gun Parts (Alt)","PART","Parts for upgrading a handgun."),
 ("demo_008","Desert Eagle 50A.E Custom","WEAPON","A chrome magnum pistol."),
 ("demo_009","Green Keycard","KEY","A green and white access card."),
 ("demo_010","Red Vial","PART","A small vial of red liquid."),
 ("demo_011","Shotgun Parts (Alt)","PART","Parts for upgrading a shotgun."),
 ("demo_012","Compact Rifle","WEAPON","A compact rifle."),
 ("demo_013","Yellow Keycard","KEY","A yellow and white access card."),
 ("demo_014","Green Vial","PART","A small vial of green liquid."),
 ("demo_015","Machine Pistol Parts","PART","The loose parts of a machine pistol."),
 ("demo_016","Ornate Box (Dark)","MISC","A carved box. The lid will not open."),
 ("demo_017","Wristwatch","MISC","A wristwatch with a white face."),
 ("demo_018","Tactical SMG","WEAPON","A submachine gun with a long barrel."),
 ("demo_019","Blue Case","MISC","A flat blue case with an engraved lid."),
 ("demo_020","Aerosol Can","PART","A white aerosol can."),
 ("demo_021","Gatling Gun (Alt)","WEAPON","A multi-barrel rotary gun."),
 ("demo_022","Ornate Box (Olive)","MISC","A carved box. The lid will not open."),
 ("demo_023","Long Key","KEY","A long key with a small bow."),
 ("demo_024","Spark Shot","WEAPON","A twin-barrelled electric weapon."),
 ("demo_025","Ornate Box (Gold)","MISC","A carved box. The lid will not open."),
 ("demo_026","Ornate Key (Loop)","KEY","A key with a looped bow."),
 ("demo_027","Magnum Bullets","AMMO","A magnum round."),
 ("demo_028","Long Magazine","AMMO","A long flat magazine."),
 ("demo_029","Flat Key","KEY","A wide, flat key."),
 ("demo_030","Ornate Key (Heart)","KEY","A key with a heart-shaped bow."),
 ("demo_031","Machine Gun Bullets (Alt)","AMMO","A loaded magazine for a submachine gun."),
 ("demo_032","Shotgun Shells (Long)","AMMO","A long red shotgun shell."),
 ("demo_033","Shotgun Shells (Short)","AMMO","A short red shotgun shell."),
 ("demo_034","Ornate Key (Silver)","KEY","A silver key with an ornate bow."),
 ("demo_035","Flame Rounds","AMMO","A flame round for a launcher."),
 ("demo_036","Plug Base (Dark)","PART","The body of a chess-piece plug, without its head."),
 ("demo_037","Plug Base (Gold)","PART","The body of a chess-piece plug, without its head."),
 ("demo_038","Plug Base (Red)","PART","The body of a chess-piece plug, without its head."),
 ("demo_039","Plug Base (Black)","PART","The body of a chess-piece plug, without its head."),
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
