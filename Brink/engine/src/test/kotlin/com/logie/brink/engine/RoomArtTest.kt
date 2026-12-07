package com.logie.brink.engine

import java.io.File
import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class RoomArtTest {
    @Test fun everyLookHasItsFile() {
        for (a in RoomArtCatalog.all) assertTrue(File("../app/src/main/assets/${a.file}").length() > 10_000, a.id)
        assertEquals(RoomArtCatalog.all.size, RoomArtCatalog.all.map { it.id }.toSet().size)
    }

    @Test fun kidsRoomsGetDifferentLooksAndKeepThem() {
        val seen = mutableSetOf<String>()
        for (seed in 0L until 300L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            val a = RoomArtCatalog.assign(p, seed)
            val kids = p.rooms.filter { it.kind == RoomKind.KIDS }
            assertEquals(kids.map { it.id }.toSet(), a.keys.filter { p.room(it).kind == RoomKind.KIDS }.toSet())
            assertEquals(kids.size, kids.map { a.getValue(it.id).id }.toSet().size, "seed $seed repeats a look")
            assertEquals(a.mapValues { it.value.id }, RoomArtCatalog.assign(p, seed).mapValues { it.value.id })
            a.values.forEach { seen += it.id }
        }
        assertEquals(RoomArtCatalog.all.filter { it.condition == RoomState.TIDY }.map { it.id }.toSet(), seen)
    }

    @Test fun ransackedRoomsGetRansackedLooks() {
        val seen = mutableSetOf<String>()
        for (seed in 0L until 300L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            val wrecked = p.rooms.filter { it.kind == RoomKind.KIDS }.map { it.id }.toSet()
            val a = RoomArtCatalog.assign(p, seed, wrecked)
            for (id in wrecked) { assertTrue(a.getValue(id).ransacked); seen += a.getValue(id).id }
            assertEquals(wrecked.size, wrecked.map { a.getValue(it).id }.toSet().size)
        }
        assertEquals(RoomArtCatalog.all.filter { it.ransacked }.map { it.id }.toSet(), seen)
    }

    @Test fun bloodyRoomsGetBloodyLooks() {
        val seen = mutableSetOf<String>()
        for (seed in 0L until 300L) {
            val p = HousePlanner.generate(Random(seed), 13f, 12f)
            val b = p.rooms.filter { it.kind == RoomKind.KIDS }.map { it.id }.toSet()
            val a = RoomArtCatalog.assign(p, seed, bloody = b)
            for (id in b) { assertTrue(a.getValue(id).bloody); seen += a.getValue(id).id }
            assertEquals(b.size, b.map { a.getValue(it).id }.toSet().size)
        }
        assertEquals(RoomArtCatalog.all.filter { it.bloody }.map { it.id }.toSet(), seen)
    }
}
