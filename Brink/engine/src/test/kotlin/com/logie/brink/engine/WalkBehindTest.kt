package com.logie.brink.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WalkBehindTest {
    @Test fun `behind names the room back returns to`() {
        val house = House(); val w = Walkthrough(house)
        assertNull(w.behind)
        w.enter(house.room("bedroom")); w.enter(house.room("closet"))
        assertEquals("bedroom", w.behind?.id)
        w.back(); assertEquals("living", w.behind?.id)
        w.back(); assertNull(w.behind)
    }
}
