package com.logie.brink.engine

import kotlin.random.Random
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LookTest {
    private val skins = listOf("white", "brown", "black"); private val tops = listOf("navy", "white"); private val bottoms = listOf("denim")

    @Test fun `about one adult in twenty five is met undressed`() {
        val rng = Random(7); val n = 50_000
        val looks = List(n) { Look.roll(rng, skins, tops, bottoms, adult = true) }
        val rate = looks.count { it.undress > 0 } / n.toDouble()
        assertTrue(rate in 0.034..0.046, "rate $rate")
        assertEquals(setOf(0, 1, 2, 3), looks.map { it.undress }.toSet())
    }

    @Test fun `anyone who is not an adult is always dressed`() {
        val rng = Random(7)
        assertTrue(List(20_000) { Look.roll(rng, skins, tops, bottoms, adult = false) }.all { it.undress == 0 })
    }
}
