package com.logie.brink.engine

import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/** What a zombie is like in a fight. */
enum class ZombieKind(val label: String, val hp: Int, val atk: Int, val speed: Int, val defense: Int, val xp: Int) {
    // Health is set for a fight of three or four knife blows (10 to 15 each, less the defence).
    WALKER("Walker", 40, 5, 5, 0, 10),
    RUNNER("Runner", 34, 6, 13, 0, 14),
    BRUTE("Brute", 38, 10, 3, 2, 20),
}

/**
 * The zombies standing about in a room of another house. Every one is its own roll: an untouched room has two
 * chances of 10%, a turned-over one four of 25%, and a bloodstained room always holds three with two more at 50%
 * each. A room's zombies are different models, but for one that may appear twice.
 */
object HouseZombies {
    fun count(rnd: Random, state: RoomState): Int = when (state) {
        RoomState.TIDY -> (0 until 2).count { rnd.nextFloat() < 0.10f }
        RoomState.RANSACKED -> (0 until 4).count { rnd.nextFloat() < 0.25f }
        RoomState.BLOODY -> 3 + (0 until 2).count { rnd.nextFloat() < 0.50f }
    }

    /** The models of the zombies in a room in [state], drawn from [ids]. */
    fun roll(rnd: Random, state: RoomState, ids: List<String>): List<String> {
        val n = count(rnd, state)
        if (ids.isEmpty() || n == 0) return emptyList()
        val picks = ids.shuffled(rnd).take(n).toMutableList()
        while (picks.size < n) picks.add(ids[rnd.nextInt(ids.size)])
        // now and then one of a bigger group is the double of another
        if (n >= 3 && rnd.nextFloat() < 0.25f) picks[n - 1] = picks[0]
        return picks
    }

    /** The chance, on each later visit, that a room cleared of zombies has been found by others. */
    const val RETURN = 0.25f
    /** Who wandered into a cleared room: the usual roll for its state, and one at least. */
    fun newcomers(rnd: Random, state: RoomState, ids: List<String>): List<String> =
        roll(rnd, state, ids).ifEmpty { if (ids.isEmpty()) emptyList() else listOf(ids[rnd.nextInt(ids.size)]) }
}

object Zombies {
    /**
     * A zombie of [kind] as an opponent. [wave] is how many times its room has been cleared and found again: each wave
     * is a quarter tougher, hits one harder, and is worth half as much experience again.
     */
    fun enemy(kind: ZombieKind, modelId: String, wave: Int = 0): Enemy {
        val w = wave.coerceIn(0, MAX_WAVE)
        return Enemy(modelId, if (w == 0) kind.label else "Feral ${kind.label}", (kind.hp * (1f + 0.25f * w)).toInt(), kind.atk + w, kind.speed, kind.defense,
            xp = (kind.xp * (1f + 0.5f * w)).toInt())
    }
    const val MAX_WAVE = 6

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
    fun encounterChance(hour: Float): Float = 0.08f + 0.12f * night(hour)
}
