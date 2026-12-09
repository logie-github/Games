package com.logie.brink.engine

/**
 * The everyday things of a suburban street that the loot tables hand out ([Loot]), beside the older catalogue
 * ([ItemCatalog], [Items], [Supplies]). Plain names, no makers. None of these has a picture of its own yet: each
 * borrows the nearest one from assets/items (listed in the README). What each adds to the base is in [Holdings].
 */
object Gear {
    // ---- guns and what they take (see Items.gun)
    val handgun = ItemType("handgun", "Handgun", "A nine-millimetre pistol. Takes handgun bullets, ten to a box.", ItemKind.WEAPON, sprite = "browning_hp")
    val shotgun = ItemType("pump_shotgun", "Pump Shotgun", "A pump-action shotgun. Takes shotgun shells, six to a box.", ItemKind.WEAPON, sprite = "remington_m1100")
    val rifle = ItemType("hunting_rifle", "Hunting Rifle", "A bolt-action deer rifle. Takes rifle rounds, five to a box.", ItemKind.WEAPON, sprite = "compact_rifle")
    val rifleRounds = ItemType("rifle_rounds", "Rifle Rounds", "A box of hunting cartridges for a rifle.", ItemKind.AMMO, sprite = "magnum_bullets")

    // ---- things to hit with
    val crowbar = ItemType("crowbar", "Crowbar", "A steel pry bar. Forces a locked cabinet, and hits hard.", ItemKind.WEAPON, sprite = "manhole_opener", power = 12)
    val machete = ItemType("machete", "Machete", "A long brush blade from somebody's shed.", ItemKind.WEAPON, sprite = "knife", power = 14)
    val axe = ItemType("axe", "Axe", "A splitting axe. Heavy, and it forces a lock.", ItemKind.WEAPON, sprite = "knife", power = 15)
    val tyreIron = ItemType("tyre_iron", "Tyre Iron", "The wheel brace out of a car boot. It pries as well as it hits.", ItemKind.WEAPON, sprite = "manhole_opener", power = 11)
    val bat = ItemType("bat", "Baseball Bat", "An aluminium bat.", ItemKind.WEAPON, sprite = "steel_tube", power = 8)

    // ---- food and medicine
    val water = ItemType("bottled_water", "Bottled Water", "A pack of bottled water. Two portions with whatever is to hand.", ItemKind.FOOD, sprite = "aerosol_can")
    val bandages = ItemType("bandages", "Bandages", "Gauze and tape. Stops the bleeding.", ItemKind.HEAL, heal = 25, sprite = "pouch_grey")
    val razor = ItemType("razor", "Razor", "A safety razor and blades. A shave makes a body feel human.", ItemKind.MISC, sprite = "folding_multitool")

    // ---- light and power
    val matches = ItemType("matches", "Matches", "A box of kitchen matches. Lights a stove, a lamp or a fire.", ItemKind.MISC, sprite = "lighter")
    val fuel = ItemType("fuel_can", "Fuel Can", "A can of petrol, half full.", ItemKind.MISC, sprite = "flame_rounds")
    val generatorPart = ItemType("generator_part", "Generator Part", "A starter and regulator for a small generator.", ItemKind.MISC, sprite = "joint_n_plug")

    // ---- tools and materials
    val toolKit = ItemType("tool_kit", "Tool Kit", "Hammer, saw, wrenches and drivers in a case. It forces a lock.", ItemKind.TOOL, sprite = "blue_case")
    val ductTape = ItemType("duct_tape", "Duct Tape", "A roll of tape. Holds most things together.", ItemKind.PART, sprite = "stone_disc")
    val rope = ItemType("rope", "Rope", "Thirty feet of nylon rope.", ItemKind.MISC, sprite = "cord")
    val boards = ItemType("nails_boards", "Nails and Boards", "Planks and a bag of nails, for the windows.", ItemKind.PART, sprite = "square_crank")
    val spareParts = ItemType("spare_parts", "Spare Parts", "Hinges, brackets, bolts and springs.", ItemKind.PART, sprite = "gold_cogwheel")

    // ---- the rest of a house
    val clothes = ItemType("warm_clothes", "Warm Clothes", "A coat, a jumper and dry socks.", ItemKind.MISC, sprite = "pouch_red")
    val cashBox = ItemType("cash_box", "Cash Box", "A locked tin of notes and coins. Money still buys things from some.", ItemKind.MISC, sprite = "blue_lockbox")
    val books = ItemType("books", "Books", "A few paperbacks and a first aid manual.", ItemKind.MISC, sprite = "ornate_box_brown")
    val radio = ItemType("radio", "Radio", "A wind-up radio. Some nights there is a voice on it.", ItemKind.MISC, sprite = "handheld_scanner")
    val binoculars = ItemType("binoculars", "Binoculars", "Field glasses for watching the street.", ItemKind.MISC, sprite = "rifle_scope")
    val roadMap = ItemType("road_map", "Road Map", "A street atlas of the area, marked in pen.", ItemKind.MISC, sprite = "map_piece_3")

    val all: List<ItemType> = listOf(handgun, shotgun, rifle, rifleRounds, crowbar, machete, axe, tyreIron, bat, water, bandages, razor,
        matches, fuel, generatorPart, toolKit, ductTape, rope, boards, spareParts, clothes, cashBox, books, radio, binoculars, roadMap)

    /** What forces a locked gun cabinet: a pry bar, an axe or the tools for it. */
    val pry = setOf(crowbar.id, axe.id, tyreIron.id, toolKit.id, "power_drill")
}
