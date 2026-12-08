package com.logie.brink.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals

class LookTest {
    @Test fun `a rolled look uses every skin tone and garment colour`() {
        val rng = Random(7); val skins = listOf("white", "brown", "black"); val tops = listOf("navy", "white"); val bottoms = listOf("denim", "khaki")
        val looks = List(500) { Look.roll(rng, skins, tops, bottoms) }
        assertEquals(skins.toSet(), looks.map { it.skin }.toSet()); assertEquals(tops.toSet(), looks.map { it.top }.toSet()); assertEquals(bottoms.toSet(), looks.map { it.bottom }.toSet())
    }
}
