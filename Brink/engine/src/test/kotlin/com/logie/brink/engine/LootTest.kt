package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LootTest {
    private val dots = HouseVisit.parseDots(File("../app/src/main/assets/house_rooms/dots.json").readText())
    private fun hood(seed: Long = 42L) = Neighborhood.parse(File("../app/src/main/assets/map/houses.json").readText(), null, seed)

    @Test fun `the houses hold ammo and medicine, all with a picture`() {
        val n = hood(); val found = ArrayList<ItemType>(); var things = 0; var empty = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots) ?: continue
            repeat(v.rooms.size) { for (f in v.room.fixtures) { val c = v.contents(f); things++; if (c.isEmpty()) empty++; found += c }; v.step(1) }
        }
        assertTrue(things > 50)
        assertTrue(empty in things / 8..things * 3 / 5, "$empty of $things empty")
        assertTrue(found.any { it.kind == ItemKind.AMMO }); assertTrue(found.any { it.kind == ItemKind.HEAL }); assertTrue(Items.herb in found); assertTrue(found.all { it.sprite != null })
    }

    @Test fun `what is taken goes into the bag and stays gone until a new game`() {
        val n = hood()
        fun firstFull(): Pair<HouseVisit, Fixture> {
            for (h in n.houses) {
                val v = HouseVisit.of(n, h, dots) ?: continue
                repeat(v.rooms.size) { v.room.fixtures.firstOrNull { v.contents(it).isNotEmpty() }?.let { return v to it }; v.step(1) }
            }
            error("nothing to find")
        }
        val (v, f) = firstFull(); val before = v.contents(f).toList(); val bag = Inventory()
        assertTrue(v.take(f, 0, bag)); assertEquals(before[0], bag.slots[0]); assertEquals(before.size - 1, v.contents(f).size)
        // a second visit to the same house finds it as it was left
        val again = HouseVisit.of(n, v.house, dots)!!; while (again.room.roomId != v.room.roomId) again.step(1)
        assertEquals(before.size - 1, again.contents(f).size)
        val full = Inventory(1).apply { add(Items.knife) }
        if (v.contents(f).isNotEmpty()) { assertFalse(v.take(f, 0, full)); assertEquals(before.size - 1, v.contents(f).size) }
        n.reroll(42L)
        val fresh = HouseVisit.of(n, v.house, dots)!!; while (fresh.room.roomId != v.room.roomId) fresh.step(1)
        assertEquals(before, fresh.contents(f))
    }

    @Test fun `medicine cabinets hold medicine, and rooms gone through hold less but what was missed is better`() {
        val rnd = Random(3)
        assertTrue(List(300) { Loot.roll(rnd, "Medicine Cabinet") }.flatten().all { it.kind == ItemKind.HEAL || it == Items.antiseptic || it == Gear.razor })
        fun haul(state: RoomState) = List(4000) { Loot.roll(rnd, "Dresser", state, RoomKind.MASTER) }
        val tidy = haul(RoomState.TIDY); val wrecked = haul(RoomState.RANSACKED); val bloody = haul(RoomState.BLOODY)
        // an untouched thing seldom disappoints; one already gone through is empty about half the time
        assertTrue(tidy.count { it.isEmpty() } < 4000 * 0.2); assertTrue(wrecked.count { it.isEmpty() } > 4000 * 0.4)
        assertTrue(tidy.sumOf { it.size } > bloody.sumOf { it.size } && bloody.sumOf { it.size } > wrecked.sumOf { it.size })
        assertTrue(tidy.all { it.size in 0..3 } && wrecked.all { it.size in 0..2 } && bloody.all { it.size in 0..3 })
        fun good(l: List<List<ItemType>>) = l.flatten().let { all -> all.count { it in Loot.rare.map { r -> r.first } } / all.size.toDouble() }
        assertTrue(good(tidy) < good(wrecked) && good(wrecked) < good(bloody))
    }

    @Test fun `what is found matches the place`() {
        val rnd = Random(11)
        fun all(name: String, kind: RoomKind?) = List(3000) { Loot.roll(rnd, name, RoomState.TIDY, kind) }.flatten()
        fun share(name: String, kind: RoomKind?, of: (ItemType) -> Boolean) = all(name, kind).let { l -> l.count(of) / l.size.toDouble() }
        // kitchens: food and water, and knives and matches in the drawers
        assertTrue(share("Fridge", RoomKind.KITCHEN) { it.kind == ItemKind.FOOD } > 0.85)
        assertTrue(Gear.water in all("Pantry", RoomKind.KITCHEN)); assertTrue(all("Drawer", RoomKind.KITCHEN).let { Items.knife in it && Gear.matches in it })
        // bathrooms: pills, dressings, antiseptic, a razor; never a gun
        val bath = all("Cabinet", RoomKind.BATH)
        assertTrue(listOf(Items.painkillers, Gear.bandages, Items.antiseptic, Gear.razor).all { it in bath }); assertTrue(bath.none { Items.gun(it) != null || it.kind == ItemKind.AMMO })
        // bedrooms: clothes and batteries, and in a nightstand now and then a handgun, a box of rounds or a cash box
        assertTrue(share("Closet", RoomKind.MASTER) { it === Gear.clothes } > 0.15)
        assertTrue(all("Nightstand", RoomKind.MASTER).let { Gear.handgun in it && ItemCatalog.get("hand_gun_bullets") in it && Gear.cashBox in it && Supplies.batteries in it })
        // garages, sheds and tool chests: tools, parts, fuel, boards, the heavy blades, rope and tape
        val garage = all("Shelves", RoomKind.GARAGE) + all("Toolbox", RoomKind.GARAGE) + all("Shed", RoomKind.YARD)
        assertTrue(listOf(Gear.toolKit, Gear.spareParts, Gear.fuel, Gear.boards, Gear.crowbar, Gear.machete, Gear.axe, Gear.rope, Gear.ductTape).all { it in garage })
        // living rooms: batteries, a radio, binoculars, books; cars: fuel, a road map, a tyre iron
        assertTrue(all("TV Stand", RoomKind.LIVING).let { l -> listOf(Supplies.batteries, Gear.radio, Gear.binoculars, Gear.books).all { it in l } })
        assertTrue(share("Car", RoomKind.GARAGE) { it === Gear.fuel || it === Gear.roadMap || it === Gear.tyreIron } > 0.45)
        // the names are read for what they are: a vanity is not a van, nor a cart a car
        assertEquals(Loot.Place.BATHROOM, Loot.place("Vanity Drawers", RoomKind.BATH)); assertEquals(Loot.Place.KITCHEN, Loot.place("Cart", RoomKind.KITCHEN))
        assertEquals(Loot.Place.CAR, Loot.place("Minivan", RoomKind.GARAGE)); assertEquals(Loot.Place.TOOLS, Loot.place("Truck Toolbox", RoomKind.GARAGE))
        // everything found has a picture and a sort of gun has the rounds it takes
        assertTrue((garage + bath).all { it.sprite != null })
        for (g in listOf(Gear.handgun, Gear.shotgun, Gear.rifle)) assertTrue(Loot.ammoFor(g)!!.id in Items.gun(g)!!.ammo)
        assertEquals(listOf("handgun", "shotgun", "rifle"), listOf(Gear.handgun, Gear.shotgun, Gear.rifle).map { Items.gun(it)!!.type })
    }

    @Test fun `rare finds turn up at the rates intended`() {
        val rnd = Random(21); val spray = ItemCatalog.get("first_aid_spray")!!
        fun rate(name: String, kind: RoomKind, state: RoomState, of: (ItemType) -> Boolean): Double {
            val l = List(30000) { Loot.roll(rnd, name, state, kind) }.flatten(); return l.count(of) / l.size.toDouble() }
        // a bathroom only gives a spray off the rare list: 2 of its 5 parts there
        assertEquals(Loot.RARE * 2 / 5.0, rate("Medicine Cabinet", RoomKind.BATH, RoomState.TIDY) { it === spray }, 0.004)
        assertEquals(Loot.MISSED * 2 / 5.0, rate("Medicine Cabinet", RoomKind.BATH, RoomState.RANSACKED) { it === spray }, 0.006)
        assertEquals(Loot.FALLEN * 2 / 5.0, rate("Medicine Cabinet", RoomKind.BATH, RoomState.BLOODY) { it === spray }, 0.008)
        // a garage shelf only gives a gun off the rare list: 5 of its 22 parts there
        val guns = Loot.rareAt(Loot.Place.GARAGE).let { r -> r.filter { Items.gun(it.first) != null }.sumOf { it.second } / r.sumOf { it.second }.toDouble() }
        assertEquals(5 / 22.0, guns, 1e-9)
        assertEquals(Loot.RARE * guns, rate("Shelves", RoomKind.GARAGE, RoomState.TIDY) { Items.gun(it) != null }, 0.003)
        // a gun cabinet always holds a gun and rounds for it
        repeat(500) { val c = Loot.roll(rnd, Loot.GUN_CABINET, RoomState.RANSACKED); val g = Items.gun(c[0])!!
            assertTrue(c.size in 2..4); assertTrue(c[1].id in g.ammo) }
    }

    @Test fun `some houses keep a locked gun cabinet that takes a pick or a pry bar`() {
        val n = hood(); var cabinets = 0; var houses = 0
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots) ?: continue; houses++
            repeat(v.rooms.size) {
                v.room.fixtures.filter { it.name == Loot.GUN_CABINET }.forEach { f ->
                    cabinets++
                    assertTrue(v.locked(f)); assertTrue(Items.gun(v.contents(f)[0]) != null)
                    assertFalse(v.forceable(f, Inventory().apply { add(Items.knife) })); assertTrue(v.forceable(f, Inventory().apply { add(Gear.crowbar) }))
                }
                v.step(1)
            }
        }
        assertTrue(cabinets in 1..houses / 3, "$cabinets cabinets in $houses houses")
    }

    @Test fun `households carry the gear they are armed with`() {
        assertEquals(listOf(Gear.handgun, ItemCatalog.get("hand_gun_bullets")), Survivors.gear(Arms.PISTOL))
        assertEquals(listOf(Gear.shotgun, ItemCatalog.get("shotgun_shells")), Survivors.gear(Arms.SHOTGUN))
        assertEquals(listOf(Items.knife), Survivors.gear(Arms.KNIFE)); assertTrue(Survivors.gear(Arms.FISTS).isEmpty())
        val fam = listOf(Survivor("a", true, Arms.PISTOL, 1), Survivor("b", true, Arms.BAT, 2), Survivor("c", false, Arms.FISTS, 3))
        assertEquals(listOf(Gear.handgun, ItemCatalog.get("hand_gun_bullets"), Gear.bat), Survivors.gear(fam))
        // on a real street, an armed household has its arms in what it carries
        val n = hood()
        for (h in n.houses) HouseVisit.of(n, h, dots, emptyList(), listOf("p1", "p2", "p3", "p4"), Random(1))
        for (b in n.bands.home.values.filterNotNull()) for (m in b.adults) assertTrue(b.loot.containsAll(Survivors.gear(m.arms)), "${m.arms} ${b.loot.map { it.id }}")
    }

    @Test fun `rooms hold zombies by their state and each is a different one`() {
        val ids = (1..36).map { "z$it" }; val rnd = Random(9)
        fun groups(state: RoomState) = List(4000) { HouseZombies.roll(rnd, state, ids) }
        val tidy = groups(RoomState.TIDY); val wrecked = groups(RoomState.RANSACKED); val bloody = groups(RoomState.BLOODY)
        assertTrue(tidy.all { it.size in 0..2 } && wrecked.all { it.size in 0..4 } && bloody.all { it.size in 3..5 })
        assertEquals(0.2, tidy.sumOf { it.size } / 4000.0, 0.03); assertEquals(1.0, wrecked.sumOf { it.size } / 4000.0, 0.06); assertEquals(4.0, bloody.sumOf { it.size } / 4000.0, 0.06)
        for (g in tidy + wrecked + bloody) assertTrue(g.size - g.toSet().size <= 1, "$g")
        assertTrue(bloody.any { it.size != it.toSet().size })
    }

    @Test fun `a zombie put down stays down until a new game`() {
        val n = hood(); val ids = (1..36).map { "z$it" }
        for (h in n.houses) {
            val v = HouseVisit.of(n, h, dots, ids) ?: continue
            repeat(v.rooms.size) {
                if (v.zombies.isNotEmpty()) {
                    val before = v.zombies.toList(); v.killed(before[0])
                    assertEquals(before.drop(1), v.zombies)
                    val never = object : Random() { override fun nextBits(bitCount: Int) = -1 ushr (32 - bitCount) }
                    val again = HouseVisit.of(n, h, dots, ids, rnd = never)!!; while (again.room.roomId != v.room.roomId) again.step(1)
                    assertEquals(before.drop(1), again.zombies)
                    n.reroll(42L)
                    val fresh = HouseVisit.of(n, h, dots, ids)!!; while (fresh.room.roomId != v.room.roomId) fresh.step(1)
                    assertEquals(before, fresh.zombies); return
                }
                v.step(1)
            }
        }
        error("no zombies anywhere")
    }

    @Test fun `a fight with one zombie takes about three or four blows`() {
        for (kind in ZombieKind.values()) {
            var turns = 0
            for (seed in 0 until 400) {
                val p = Player("T"); val inv = Inventory().apply { add(Items.knife); toggleEquip(0) }
                val b = Battle(p, inv, listOf(Enemy(kind, "m", kind.label)), Random(seed)); b.start()
                while (b.state == BattleState.COMMAND) { p.health = 100; b.attack(0); turns++ }
            }
            assertTrue(turns / 400f in 3f..4.3f, "$kind ${turns / 400f}")
        }
    }
}
