package com.logie.brink.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class HouseTest {
    private val house = House()
    private fun doors(id: String) = house.room(id).doors.map { it.id }.toSet()

    @Test fun doorwaysMatchTheFloorPlan() {
        assertEquals(setOf("office", "workshop", "kitchen", "game", "bedroom", "bathroom", "laundry"), doors("living"))
        assertEquals(setOf("living", "workshop", "bathroom"), doors("office"))
        assertEquals(setOf("living", "office", "bathroom"), doors("workshop"))
        assertEquals(setOf("living"), doors("kitchen"))
        assertEquals(setOf("living"), doors("game"))
        assertEquals(setOf("living", "master_bath", "laundry", "closet"), doors("bedroom"))
        assertEquals(setOf("living", "office", "workshop"), doors("bathroom"))
        assertEquals(setOf("bedroom"), doors("master_bath"))
        assertEquals(setOf("living", "bedroom"), doors("laundry"))
        assertEquals(setOf("bedroom"), doors("closet"))
    }

    @Test fun everyDoorwayIsTwoWayAndEveryRoomReachable() {
        for (r in house.rooms) for (d in r.doors) assertTrue(r in d.doors, "${r.id} <-> ${d.id}")
        val seen = HashSet<Room>(); val todo = ArrayDeque(listOf(house.start))
        while (todo.isNotEmpty()) { val r = todo.removeFirst(); if (seen.add(r)) todo.addAll(r.doors) }
        assertEquals(house.rooms.toSet(), seen)
    }

    @Test fun backRetracesTheTrail() {
        val w = Walkthrough(house)
        assertFalse(w.canGoBack)
        assertFalse(w.enter(house.room("closet")))            // no doorway from the living room
        assertTrue(w.enter(house.room("bedroom"))); assertTrue(w.enter(house.room("closet")))
        assertTrue(w.back()); assertEquals("bedroom", w.room.id)
        assertTrue(w.back()); assertEquals("living", w.room.id)
        assertFalse(w.back())
    }

    @Test fun arrowsPointWhereTheDoorwaysAre() {
        fun at(id: String, side: Side) = house.room(id).exits(side).map { it.to.id }
        assertEquals(listOf("living"), at("game", Side.RIGHT))
        assertEquals(listOf("kitchen"), at("living", Side.UP))
        assertEquals(listOf("living"), at("kitchen", Side.DOWN))
        assertEquals(listOf("bedroom", "laundry"), at("living", Side.RIGHT))
        assertEquals(listOf("workshop", "bathroom", "office"), at("living", Side.LEFT))
        assertEquals(listOf("game"), at("living", Side.DOWN))
        assertEquals(listOf("living"), at("laundry", Side.DOWN))
        assertEquals(listOf("bedroom"), at("laundry", Side.LEFT))
        assertEquals(listOf("master_bath", "closet"), at("bedroom", Side.UP))
        assertEquals(setOf("living", "laundry"), at("bedroom", Side.DOWN).toSet())
        assertEquals(emptyList(), at("bedroom", Side.LEFT))
        assertEquals("bathroom", at("workshop", Side.DOWN).first())
        assertEquals(listOf("workshop", "living"), at("office", Side.DOWN))
        assertEquals(listOf("bathroom"), at("office", Side.LEFT))
    }

    @Test fun usableThingsSitInsideTheirRoomsPicture() {
        val all = house.rooms.flatMap { r -> r.fixtures.map { r to it } }
        assertEquals(20, all.size)
        for ((r, f) in all) {
            assertTrue(f.x in 0.05f..0.95f && f.y in 0.05f..0.95f, "${r.id}/${f.id}")
            assertTrue(f.actions.isNotEmpty(), "${r.id}/${f.id}")
            assertEquals(1, r.fixtures.count { it.id == f.id })
        }
        assertEquals(listOf("sink", "range", "cans"), house.room("kitchen").fixtures.map { it.id })
    }
}
