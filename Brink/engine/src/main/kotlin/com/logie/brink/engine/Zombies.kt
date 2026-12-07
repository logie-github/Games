package com.logie.brink.engine

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** What a zombie is like in a fight. */
enum class ZombieKind(val label: String, val hp: Int, val atk: Int, val speed: Int, val defense: Int) {
    WALKER("Walker", 26, 5, 5, 0),
    RUNNER("Runner", 18, 6, 13, 0),
    BRUTE("Brute", 52, 10, 3, 2),
}

object Zombies {
    /** The kind a baked zombie model stands for: the quick walkers are runners, one in six of the rest are brutes. */
    fun kindOf(model: ActorModel): ZombieKind = when {
        model.walkSeconds < 1.3f -> ZombieKind.RUNNER
        Math.floorMod(model.id.hashCode(), 6) == 0 -> ZombieKind.BRUTE
        else -> ZombieKind.WALKER
    }
}

/**
 * Which zombies are about right now. The models rotate: out of the whole set only [size] are active, and every
 * [epochSeconds] [swap] of them leave and [swap] others come in, following a fixed shuffled cycle. Both the cameras
 * and the encounters draw from the active ones, so the faces on the cameras are the ones you can run into, and
 * they change as the hours go by.
 */
class ZombieRoster(ids: List<String>, seed: Long = 7L, private val size: Int = 10, private val swap: Int = 3,
                   val epochSeconds: Float = 120f) {
    private val cycle = ids.shuffled(Random(seed))
    fun epochAt(millis: Long): Long = (millis / 1000f / epochSeconds).toLong()
    fun active(epoch: Long): Set<String> {
        val n = cycle.size; val k = minOf(size, n)
        return (0 until k).map { cycle[Math.floorMod(epoch * swap + it, n.toLong()).toInt()] }.toSet()
    }
    fun activeAt(millis: Long) = active(epochAt(millis))
}

/** How busy the streets are: more zombies after dark, and a slow swell and ebb on top. */
object ZombieTide {
    /** 0 in daylight, 1 deep in the night, ramping over the evening and the early morning. */
    fun night(hour: Float): Float = when {
        hour >= 22f || hour < 4f -> 1f
        hour >= 18f -> (hour - 18f) / 4f
        hour < 7f -> (7f - hour) / 3f
        else -> 0f
    }
    /** How many zombies should be about at [hour] (0..24) [seconds] into the session. */
    fun target(hour: Float, seconds: Float): Int =
        (3f + 3f * night(hour) + 1.5f * sin(seconds / 75f * 2f * PI.toFloat())).roundToInt().coerceIn(2, 8)
    /** Chance of meeting something on one stretch of road. */
    fun encounterChance(hour: Float): Float = 0.12f + 0.2f * night(hour)
}
