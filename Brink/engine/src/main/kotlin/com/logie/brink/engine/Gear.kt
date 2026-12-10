package com.logie.brink.engine

/**
 * The everyday things of a suburban street that the loot tables hand out ([Loot]), beside the older catalogue
 * ([ItemCatalog], [Items], [Supplies]). Plain names, no makers. Each has a picture of its own under its id in assets/items, drawn by
 * tools/draw_item_icons.py; the handgun shows browning_hp. What each adds to the base is in [Holdings].
 */
object Gear {
    // ---- guns and what they take (see Items.gun)
    val handgun = ItemType("handgun", "Handgun", "A nine-millimetre pistol. Takes handgun bullets, ten to a box.", ItemKind.WEAPON, sprite = "browning_hp")
    val shotgun = ItemType("pump_shotgun", "Pump Shotgun", "A pump-action shotgun. Takes shotgun shells, six to a box.", ItemKind.WEAPON, sprite = "pump_shotgun")
    val rifle = ItemType("hunting_rifle", "Hunting Rifle", "A bolt-action deer rifle. Takes rifle rounds, five to a box.", ItemKind.WEAPON, sprite = "hunting_rifle")
    val rifleRounds = ItemType("rifle_rounds", "Rifle Rounds", "A box of hunting cartridges for a rifle.", ItemKind.AMMO, sprite = "rifle_rounds")

    // ---- things to hit with
    val crowbar = ItemType("crowbar", "Crowbar", "A steel pry bar. Forces a locked cabinet, and hits hard.", ItemKind.WEAPON, sprite = "crowbar", power = 12)
    val machete = ItemType("machete", "Machete", "A long brush blade from somebody's shed.", ItemKind.WEAPON, sprite = "machete", power = 14)
    val axe = ItemType("axe", "Axe", "A splitting axe. Heavy, and it forces a lock.", ItemKind.WEAPON, sprite = "axe", power = 15)
    val tyreIron = ItemType("tyre_iron", "Tyre Iron", "The wheel brace out of a car boot. It pries as well as it hits.", ItemKind.WEAPON, sprite = "tyre_iron", power = 11)
    val bat = ItemType("bat", "Baseball Bat", "An aluminium bat.", ItemKind.WEAPON, sprite = "bat", power = 8)

    // ---- food and medicine
    val water = ItemType("bottled_water", "Bottled Water", "A pack of bottled water. Two portions with whatever is to hand.", ItemKind.FOOD, sprite = "bottled_water")
    val bandages = ItemType("bandages", "Bandages", "Gauze and tape. Stops the bleeding.", ItemKind.HEAL, heal = 25, sprite = "bandages")
    val razor = ItemType("razor", "Razor", "A safety razor and blades. A shave makes a body feel human.", ItemKind.MISC, sprite = "razor")

    // ---- light and power
    val matches = ItemType("matches", "Matches", "A box of kitchen matches. Lights a stove, a lamp or a fire.", ItemKind.MISC, sprite = "matches")
    val fuel = ItemType("fuel_can", "Fuel Can", "A can of petrol, half full.", ItemKind.MISC, sprite = "fuel_can")
    val generatorPart = ItemType("generator_part", "Generator Part", "A starter and regulator for a small generator.", ItemKind.MISC, sprite = "generator_part")

    // ---- tools and materials
    val toolKit = ItemType("tool_kit", "Tool Kit", "Hammer, saw, wrenches and drivers in a case. It forces a lock.", ItemKind.TOOL, sprite = "tool_kit")
    val ductTape = ItemType("duct_tape", "Duct Tape", "A roll of tape. Holds most things together.", ItemKind.PART, sprite = "duct_tape")
    val rope = ItemType("rope", "Rope", "Thirty feet of nylon rope.", ItemKind.MISC, sprite = "rope")
    val boards = ItemType("nails_boards", "Nails and Boards", "Planks and a bag of nails, for the windows.", ItemKind.PART, sprite = "nails_boards")
    val spareParts = ItemType("spare_parts", "Spare Parts", "Hinges, brackets, bolts and springs.", ItemKind.PART, sprite = "spare_parts")

    // ---- the rest of a house
    val clothes = ItemType("warm_clothes", "Warm Clothes", "A coat, a jumper and dry socks.", ItemKind.MISC, sprite = "warm_clothes")
    val cashBox = ItemType("cash_box", "Cash Box", "A locked tin of notes and coins. Money still buys things from some.", ItemKind.MISC, sprite = "cash_box")
    val books = ItemType("books", "Books", "A few paperbacks and a first aid manual.", ItemKind.MISC, sprite = "books")
    val radio = ItemType("radio", "Radio", "A wind-up radio. Some nights there is a voice on it.", ItemKind.MISC, sprite = "radio")
    val binoculars = ItemType("binoculars", "Binoculars", "Field glasses for watching the street.", ItemKind.MISC, sprite = "binoculars")
    val roadMap = ItemType("road_map", "Road Map", "A street atlas of the area, marked in pen.", ItemKind.MISC, sprite = "road_map")

    val all: List<ItemType> = listOf(handgun, shotgun, rifle, rifleRounds, crowbar, machete, axe, tyreIron, bat, water, bandages, razor,
        matches, fuel, generatorPart, toolKit, ductTape, rope, boards, spareParts, clothes, cashBox, books, radio, binoculars, roadMap)

    /** What forces a locked gun cabinet: a pry bar, an axe or the tools for it. */
    val pry = setOf(crowbar.id, axe.id, tyreIron.id, toolKit.id, "power_drill")
}
