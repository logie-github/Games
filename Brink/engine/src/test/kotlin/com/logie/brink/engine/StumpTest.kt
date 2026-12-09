package com.logie.brink.engine

import kotlin.math.abs
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The numbers here were read off the baked atlases: each is where the wrist or ankle is in that frame, from the foot anchor. */
class StumpTest {
    private val low = 139.23f; private val lowmid = 133.88f; private val mid = 123.61f

    private fun near(want: Float, got: Float) = assertTrue(abs(want - got) < 0.6f, "wanted $want, got $got")
    private fun check(s: Stump, state: Stump.State, jx: Float, jy: Float, ax: Float, ay: Float, bx: Float, by: Float) {
        assertEquals(state, s.state); near(jx, s.jx); near(jy, s.jy); near(ax, s.ax); near(ay, s.ay); near(bx, s.bx); near(by, s.by)
    }

    @Test fun `standing and facing the lens the left hand and foot are on the right of the frame`() {
        val hand = Stumps.walk(Limb.HAND, "leon", 0, 8, mid); val foot = Stumps.walk(Limb.FOOT, "leon", 0, 8, mid)
        check(hand, Stump.State.FREE, 22.4f, -59.03f, 22.4f, -54.46f, 22.4f, -48.58f)
        check(foot, Stump.State.FREE, 9.1f, -8.65f, 9.1f, -3.46f, 9.1f, 5.09f)
        near(-65.43f, hand.uy); near(-14.83f, foot.uy)
        assertTrue(hand.r < foot.r)
    }

    @Test fun `the point follows the limb through the walk from every side and tilt`() {
        check(Stumps.walk(Limb.HAND, "jill", 4, 3, low), Stump.State.FREE, -23.18f, -73.94f, -23.32f, -70.19f, -23.49f, -65.38f)
        check(Stumps.walk(Limb.FOOT, "brad", 2, 5, lowmid), Stump.State.FREE, -16.92f, -14.1f, -23.03f, -7.6f, -5.42f, -3.22f)
        check(Stumps.walk(Limb.FOOT, "claire", 6, 1, mid), Stump.State.FREE, 2.77f, -6.83f, 9.29f, -1.17f, -8.01f, 3.83f)
    }

    @Test fun `a hand behind the body is hidden and one in front of it is covered rather than cut`() {
        check(Stumps.walk(Limb.HAND, "leon", 2, 8, mid), Stump.State.HIDDEN, 7.29f, -72.97f, 7.88f, -68.67f, 8.64f, -63.15f)
        check(Stumps.walk(Limb.HAND, "briefcase_woman", 0, 8, mid), Stump.State.OVER, 13.3f, -59.49f, 13.3f, -54.92f, 13.3f, -49.04f)
    }

    @Test fun `the poses are followed too`() {
        check(assertNotNull(Stumps.pose(Limb.HAND, "ben", 6, "attack", mid)), Stump.State.FREE, -32.11f, -67.94f, -37.0f, -68.2f, -43.29f, -68.52f)
        check(assertNotNull(Stumps.pose(Limb.FOOT, "leon", 2, "defend", mid)), Stump.State.FREE, -21.59f, -16.93f, -29.17f, -12.42f, -13.2f, -4.72f)
        check(assertNotNull(Stumps.pose(Limb.HAND, "jill", 1, "couch", lowmid)), Stump.State.HIDDEN, 29.76f, -45.71f, 33.05f, -43.27f, 37.28f, -40.13f)
        check(assertNotNull(Stumps.pose(Limb.FOOT, "brad", 3, "lie", mid)), Stump.State.FREE, 41.89f, -59.36f, 47.24f, -57.33f, 48.78f, -74.01f)
        check(assertNotNull(Stumps.pose(Limb.FOOT, "leon", 0, "sit", low)), Stump.State.FREE, 9.1f, -4.12f, 9.1f, 3.51f, 9.1f, 5.42f)
        assertNull(Stumps.pose(Limb.HAND, "leon", 0, "handstand", mid))
    }
}
