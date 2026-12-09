package com.logie.brink.engine

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/**
 * Where a lost hand or foot ends on one frame of a baked human sprite. Every point is in frame pixels measured from
 * the frame's foot anchor (x to the right, y down). ([jx], [jy]) is the wrist or ankle, where the limb now stops;
 * ([ux], [uy]) is a little way back up the limb, so the dressing has a direction; the hand or foot that is gone lay
 * between ([ax], [ay]) and ([bx], [by]) and was about [r] wide either side of that line.
 */
class Stump(val jx: Float, val jy: Float, val ux: Float, val uy: Float, val ax: Float, val ay: Float, val bx: Float, val by: Float,
            val r: Float, val state: State) {
    /** How the missing part lies against the rest of the figure in this frame. */
    enum class State {
        /** Clear of the body: it can be cut out of the picture, and the dressing drawn on the end of the limb. */
        FREE,
        /** In front of the body: cutting it out would cut the body behind it, so the dressing is drawn over it. */
        OVER,
        /** Behind the body: nothing of it shows, and nothing is drawn. */
        HIDDEN
    }
}

/**
 * Works out a [Stump] for any frame of the human atlases without looking at the pictures. The atlases are baked from a
 * rig with no skeleton (tools/bake_humans.py): each limb swings about a hip, knee, shoulder and elbow by a fixed rule
 * for the walk, or sits at fixed angles for a pose, and the figure is then drawn straight on (no perspective) from one
 * of eight sides at a known tilt. The same rule is followed here for one point at the wrist and one at the ankle, so
 * the answer moves with the limb in every frame. Lengths are fractions of the figure's height. The limb lost is always
 * the left one ([Limb.label]), which is on the right of the picture when the figure faces the lens.
 */
object Stumps {
    private class P(val x: Float, val y: Float, val z: Float)
    /** A pose's joint angles: the plain ones for the rig's first side, the `B` ones for its second. */
    private class Spec(val thigh: Float, val knee: Float, val upper: Float, val fore: Float, val thighB: Float = thigh, val kneeB: Float = knee,
                       val upperB: Float = upper, val foreB: Float = fore, val lean: Float = 0f, val drop: Float = 0f, val lift: Float = 0f,
                       val lie: Boolean = false, val stand: Boolean = false)
    /** How one model differs from the rest: which side of the rig its left leg is, how far out its hands hang, and where. */
    private class Build(val legFirst: Boolean = true, val armX: Float = 0.16f, val wrist: Float = 0.49f, val hand: Float = 0.445f, val handZ: Float = 0f)

    private const val HIP = 0.55f
    private const val KNEE = 0.32f
    private const val SHOULDER = 0.80f
    private const val ELBOW = 0.645f
    private const val LEG_X = 0.065f
    /** Model units of the rig the fractions come from, pixels to a metre in a frame, and the height figures are baked at. */
    private const val RIG = 60.3f
    private const val PX_PER_M = 80f
    private const val BODY_M = 1.75f
    private const val UNIT = PX_PER_M * BODY_M
    private const val HAND_R = 4.8f
    private const val FOOT_R = 7f

    private val specs = mapOf(
        "sit" to Spec(1.5f, 1.5f, -0.3f, -1.15f),
        "couch" to Spec(1.4f, 1.25f, -0.15f, -0.8f, lean = -0.3f, drop = 2f / RIG),
        "desk" to Spec(1.5f, 1.5f, -0.55f, -1.35f, lean = 0.12f),
        "lie" to Spec(0f, 0.12f, -0.12f, -0.1f, lie = true, lift = 14f / RIG),
        "attack" to Spec(0.45f, 0.3f, -1.45f, -0.2f, thighB = -0.35f, kneeB = 0.15f, upperB = -0.35f, foreB = -1.5f, lean = 0.22f, stand = true),
        "defend" to Spec(0.3f, 0.5f, -0.95f, -1.75f, thighB = -0.15f, kneeB = 0.35f, lean = -0.08f, stand = true),
    )
    private val builds = mapOf("leon" to Build(legFirst = false, wrist = 0.50f, hand = 0.455f, handZ = 0.035f), "briefcase_woman" to Build(armX = 0.095f))
    private val plain = Build()

    /** The frame in column [col] of a walk atlas (0..7 walking, 8 standing), row [heading], for a set whose standing
     *  body is [bodyPx] pixels tall ([bodyPx] tells the tilt the set was baked at). */
    fun walk(limb: Limb, model: String, heading: Int, col: Int, bodyPx: Float): Stump = at(limb, model, heading, col, null, bodyPx)

    /** The frame of [pose] in a pose atlas, row [heading]; null for a pose this does not know. */
    fun pose(limb: Limb, model: String, heading: Int, pose: String, bodyPx: Float): Stump? = specs[pose]?.let { at(limb, model, heading, 8, it, bodyPx) }

    private fun rx(p: P, a: Float, cy: Float, cz: Float): P {
        val y = p.y - cy; val z = p.z - cz; val c = cos(a); val s = sin(a)
        return P(p.x, cy + c * y - s * z, cz + s * y + c * z)
    }
    private fun ry(p: P, a: Float, cx: Float, cz: Float): P {
        val x = p.x - cx; val z = p.z - cz; val c = cos(a); val s = sin(a)
        return P(cx + c * x + s * z, p.y, cz - s * x + c * z)
    }

    /** A point of a leg hanging at [p], carried to where the leg is: the knee bends, then the thigh swings. */
    private fun leg(p: P, first: Boolean, ph: Float, walking: Boolean, spec: Spec?): P {
        if (spec != null) return rx(rx(p, if (first) spec.knee else spec.kneeB, KNEE, 0f), -(if (first) spec.thigh else spec.thighB), HIP, 0f)
        val a = 2f * PI.toFloat() * ph; val sgn = if (first) 1f else -1f
        val swing = (if (walking) 0.36f else 0f) * sin(a) * sgn
        val knee = max(0f, sin(a * sgn + PI.toFloat() * (if (first) 0.35f else 1.35f))) * (if (walking) 0.6f else 0f)
        return rx(rx(p, knee, KNEE, 0f), -swing, HIP, 0f)
    }

    /** The same for a point of the left arm, which is on the rig's second side in every model: the elbow, then the
     *  shoulder, then whatever the trunk does. */
    private fun arm(p: P, ph: Float, walking: Boolean, spec: Spec?): P {
        if (spec != null) {
            val q = rx(rx(p, spec.foreB, ELBOW, 0f), spec.upperB, SHOULDER, 0f)
            return if (spec.lean != 0f) rx(q, spec.lean, HIP, 0f) else q
        }
        val a = 2f * PI.toFloat() * ph
        val swing = -(if (walking) 0.36f else 0f) * sin(a)
        val bend = if (walking) 0.30f + 0.15f * max(0f, sin(a)) else 0.12f
        val q = rx(rx(p, -bend, ELBOW, 0f), swing * 0.75f, SHOULDER, 0f)
        return if (walking) ry(q, 0.07f * sin(a), 0f, 0f) else q
    }

    private fun at(limb: Limb, model: String, heading: Int, col: Int, spec: Spec?, bodyPx: Float): Stump {
        val b = builds[model] ?: plain
        val walking = spec == null && col in 0..7; val ph = if (walking) col / 8f else 0f
        fun l(x: Float, y: Float, z: Float, left: Boolean) = leg(P(if (left) x else -x, y, z), left == b.legFirst, ph, walking, spec)
        fun trunk(y: Float) = P(0f, y, 0f).let { if (spec != null && spec.lean != 0f) rx(it, spec.lean, HIP, 0f) else it }
        // the whole figure's own shift: the bob of the walk, the drop to a seat, feet kept on the floor, or lying down
        val bob = if (walking) 0.55f / RIG * cos(4f * PI.toFloat() * ph) else 0f
        val low = if (spec != null && spec.stand) min(min(l(LEG_X, 0f, -0.03f, true).y, l(LEG_X, 0f, 0.08f, true).y), min(l(LEG_X, 0f, -0.03f, false).y, l(LEG_X, 0f, 0.08f, false).y)) else 0f
        fun placed(p: P): P = when {
            spec == null -> P(p.x, p.y + bob, p.z)
            spec.stand -> P(p.x, p.y - low, p.z)
            !spec.lie -> P(p.x, p.y - (HIP - KNEE + spec.drop), p.z)
            else -> rx(p, -PI.toFloat() / 2f, 0f, 0f).let { P(it.x, it.y + 0.07f + spec.lift, it.z + 0.56f) }
        }
        // straight-on drawing from one of eight sides, tilted down: x across the frame, y down it, z away from the lens
        val tilt = acos((bodyPx / UNIT).coerceIn(0f, 1f)); val ct = cos(tilt); val st = sin(tilt)
        val yaw = (PI + heading * PI / 4).toFloat(); val cy = cos(yaw); val sy = sin(yaw)
        fun seen(p0: P): P { val p = placed(p0)
            val x = -p.x * cy - p.z * sy; val d = -p.x * sy + p.z * cy
            return P(x * UNIT, -(st * d + ct * p.y) * UNIT, (ct * d - st * p.y) * UNIT) }

        val pts: List<P>; val r: Float
        // what of the body the missing part might lie against: a line through each, and how thick it is
        val body = ArrayList<Triple<P, P, Float>>()
        if (limb == Limb.HAND) {
            val x = b.armX; val z = b.handZ; r = HAND_R
            pts = listOf(P(x, b.wrist, z), P(x, b.hand - 0.01f, z), P(x, b.wrist + 0.045f, z * 0.7f), P(x, b.hand + 0.01f, z), P(x, b.hand - 0.035f, z)).map { seen(arm(it, ph, walking, spec)) }
            body.add(Triple(seen(trunk(0.50f)), seen(trunk(0.78f)), 0.075f))
            for (left in listOf(true, false)) {
                body.add(Triple(seen(l(LEG_X, HIP, 0f, left)), seen(l(LEG_X, KNEE, 0f, left)), 0.05f))
                body.add(Triple(seen(l(LEG_X, KNEE, 0f, left)), seen(l(LEG_X, 0.08f, 0f, left)), 0.04f))
            }
        } else {
            r = FOOT_R
            pts = listOf(P(LEG_X, 0.07f, 0f), P(LEG_X, 0.025f, 0.045f), P(LEG_X, 0.12f, 0f), P(LEG_X, 0.012f, -0.03f), P(LEG_X, 0.012f, 0.10f)).map { seen(l(it.x, it.y, it.z, true)) }
            body.add(Triple(seen(l(LEG_X, KNEE, 0f, false)), seen(l(LEG_X, 0.05f, 0f, false)), 0.04f))
            body.add(Triple(seen(l(LEG_X, 0.05f, 0f, false)), seen(l(LEG_X, 0.02f, 0.07f, false)), 0.035f))
        }
        val joint = pts[0]; val mid = pts[1]; val up = pts[2]; val a = pts[3]; val z = pts[4]
        var state = Stump.State.FREE
        for ((p, q, thick) in body) {
            val dx = q.x - p.x; val dy = q.y - p.y; val l2 = dx * dx + dy * dy
            val t = if (l2 < 1e-9f) 0f else (((mid.x - p.x) * dx + (mid.y - p.y) * dy) / l2).coerceIn(0f, 1f)
            if (hypot(mid.x - (p.x + t * dx), mid.y - (p.y + t * dy)) >= thick * UNIT + r * 0.4f) continue
            if (mid.z > p.z + t * (q.z - p.z) + 3f) { state = Stump.State.HIDDEN; break }
            state = Stump.State.OVER
        }
        return Stump(joint.x, joint.y, up.x, up.y, a.x, a.y, z.x, z.y, r, state)
    }
}
