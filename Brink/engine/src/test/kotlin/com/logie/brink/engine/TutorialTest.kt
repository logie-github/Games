package com.logie.brink.engine

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class TutorialTest {
    @Test fun `every card has a title, a few sentences and a key of its own`() {
        for (t in Topic.values()) {
            assertTrue(t.title.isNotBlank(), "${t.name} has no title")
            assertTrue(t.body.length > 40 && t.body.trimEnd().endsWith("."), "${t.name} has no body")
            assertTrue(t.body.split(". ").size in 2..5, "${t.name} is not 2 to 5 sentences")
        }
        assertEquals(Topic.values().size, Topic.values().map { it.key }.toSet().size)
        assertEquals(listOf(Topic.LEON, Topic.DAY, Topic.CAMERAS, Topic.SECRECY, Topic.DEATH), Topic.openers)
    }

    @Test fun `a fresh run alone calls for no card, and company, wounds, bites, the fence and night do`() {
        val g = Game()
        assertEquals(emptyList(), Topic.due(g))
        val full = Game(true)
        assertEquals(listOf(Topic.COMPANION), Topic.due(full))
        full.player.wound(Wound.SPRAIN); full.party[1].bitten = Limb.HAND to Morals.BITE_DAYS; full.camp.pile = 2
        assertEquals(listOf(Topic.COMPANION, Topic.BITE, Topic.WOUND, Topic.FENCE), Topic.due(full))
        full.outlook = Outlook(Rain.RAIN, Dead.FEW, false, fog = true, cold = true)
        assertTrue(Topic.due(full).containsAll(listOf(Topic.FOG, Topic.RAIN, Topic.COLD)))
        while (g.camp.hour != Hour.NIGHT) g.spend()
        assertTrue(Topic.SLEEP in Topic.due(g))
    }

    @Test fun `alignment and approval read as words, with the thresholds where the rules put them`() {
        assertEquals("Upright", Standing.word(70)); assertEquals("Decent", Standing.word(30)); assertEquals("Neutral", Standing.word(0))
        assertEquals("Self-serving", Standing.word(-30)); assertEquals("Ruthless", Standing.word(-70))
        assertEquals("Steady", Standing.mood(Morals.APPROVAL)); assertEquals("Unhappy", Standing.mood(Morals.SOUR))
        assertEquals("About to leave", Standing.mood(Morals.LEAVES)); assertEquals("Loyal", Standing.mood(90))
    }
}
