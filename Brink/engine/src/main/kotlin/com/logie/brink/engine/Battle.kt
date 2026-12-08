package com.logie.brink.engine

import kotlin.random.Random

/** One opponent in a fight: a zombie, or a survivor ([human], drawn from the npcs set in the look of [lookSeed]). */
class Enemy(val modelId: String, val name: String, val maxHp: Int, val atk: Int, val speed: Int, val defense: Int,
            val human: Boolean = false, val lookSeed: Int = 0, val verb: String = "claws",
            /** Experience for putting it down. */
            val xp: Int = 0) {
    constructor(kind: ZombieKind, modelId: String, name: String) : this(modelId, name, kind.hp, kind.atk, kind.speed, kind.defense, xp = kind.xp)
    var hp = maxHp
    val alive get() = hp > 0
}

/** One thing that happened in a fight, with everyone's health right after it, so a screen can replay it step by step. */
class BattleEvent(
    val type: Type,
    /** Who acted: -1 for the player, otherwise the enemy's index. */
    val actor: Int,
    /** Who it happened to: -1 for the player, otherwise the enemy's index; -2 for nobody. */
    val target: Int,
    val amount: Int,
    val text: String,
    val playerHp: Int,
    val enemyHp: List<Int>,
    /** The companion's health, when there is one ([Battle.ALLY] as actor or target). */
    val allyHp: Int = 0,
) {
    enum class Type { INTRO, HIT, CRIT, MISS, HEAL, GUARD, RUN_FAILED, RAN, DOWN, WON, LOST, FOUND }
}

enum class BattleState { COMMAND, WON, LOST, FLED }

/**
 * A turn-based fight between the player and a group of zombies. Everybody acts once a round, quickest first. The
 * player picks a command when their turn comes; the zombies ahead of them in the order have already acted by then,
 * and the ones behind them act as soon as the command is made. Each call returns what happened, in order.
 */
class Battle(private val player: Player, private val inventory: Inventory, val enemies: List<Enemy>, private val rnd: Random = Random.Default,
             /** What the beaten side was carrying; when given, it is the whole of the winnings. */
             private val spoils: List<ItemType>? = null,
             /** Somebody fighting beside the player: acts on their own each round, and draws some of the blows. */
             val ally: Player? = null) {
    private val allyUp get() = ally != null && ally.health > 0
    private val people = enemies.isNotEmpty() && enemies.all { it.human }
    var state = BattleState.COMMAND
        private set
    var round = 0
        private set
    /** True after Defend, until the player's next action: damage is halved. */
    var guarding = false
        private set
    /** What the victory dropped. */
    val loot = ArrayList<ItemType>()

    private var order = emptyList<Int>()
    private var at = 0
    private val log = ArrayList<BattleEvent>()

    val living get() = enemies.indices.filter { enemies[it].alive }
    val playerSpeed get() = PLAYER_SPEED + player.speedBonus
    /** Experience the victory paid. */
    var xp = 0
        private set
    /** Heal items in the bag, by slot. */
    val usableItems get() = inventory.slots.indices.filter { inventory.slots[it]?.kind == ItemKind.HEAL }
    val weaponPower get() = inventory.equipped?.takeIf { it.kind == ItemKind.WEAPON }?.power ?: FISTS

    private fun event(type: BattleEvent.Type, actor: Int, target: Int, amount: Int, text: String) {
        log.add(BattleEvent(type, actor, target, amount, text, player.health, enemies.map { it.hp }, ally?.health ?: 0))
    }

    /** Starts the fight: the zombies quicker than the player get their go first. */
    fun start(): List<BattleEvent> {
        log.clear()
        event(BattleEvent.Type.INTRO, -2, -2, 0, when {
            people -> if (enemies.size == 1) "The survivor squares up to you!" else "${enemies.size} survivors square up to you!"
            enemies.size == 1 -> "A ${enemies[0].name} shambles into view!"
            else -> "${enemies.size} zombies close in!"
        })
        newRound()
        advance()
        return take()
    }

    private fun take(): List<BattleEvent> = ArrayList(log).also { log.clear() }

    private fun newRound() {
        round++
        // quickest first, ties broken at random; the player is -1
        order = (listOf(-1) + (if (allyUp) listOf(ALLY) else emptyList()) + living).sortedWith(compareByDescending<Int> { speedOf(it) }.thenBy { rnd.nextInt() })
        at = 0
    }

    private fun speedOf(who: Int) = if (who == ALLY) PLAYER_SPEED + ally!!.speedBonus else if (who < 0) playerSpeed else enemies[who].speed

    /** Runs the turns until it is the player's go again, or the fight is over. */
    private fun advance() {
        while (state == BattleState.COMMAND) {
            if (at >= order.size) newRound()
            val who = order[at]
            if (who == -1) return                                   // the player's turn: wait for a command
            at++
            if (who == ALLY) { if (allyUp) allyAct(ally!!); continue }
            val e = enemies[who]
            if (!e.alive) continue
            enemyAct(who, e)
            if (player.health <= 0) { state = BattleState.LOST; event(BattleEvent.Type.LOST, -2, -1, 0, "You collapse."); return }
        }
    }

    /** The companion picks the weakest one standing and hits it. */
    private fun allyAct(a: Player) {
        val target = living.minByOrNull { enemies[it].hp } ?: return
        val e = enemies[target]
        if (rnd.nextFloat() < 0.12f) { event(BattleEvent.Type.MISS, ALLY, target, 0, "${a.name} swings and misses the ${e.name}."); return }
        val dmg = (ALLY_POWER + a.damageBonus + rnd.nextInt(0, 4) - e.defense).coerceAtLeast(1)
        e.hp = (e.hp - dmg).coerceAtLeast(0)
        event(BattleEvent.Type.HIT, ALLY, target, dmg, "${a.name} hits the ${e.name} for $dmg.")
        if (!e.alive) event(BattleEvent.Type.DOWN, ALLY, target, 0, "The ${e.name} goes down.")
        if (living.isEmpty()) win()
    }

    private fun enemyAct(who: Int, e: Enemy) {
        val a = ally
        if (a != null && a.health > 0 && rnd.nextFloat() < ALLY_DRAW) {
            if (rnd.nextFloat() < a.dodge) { event(BattleEvent.Type.MISS, who, ALLY, 0, "The ${e.name} lunges at ${a.name} and misses."); return }
            val dmg = (e.atk + rnd.nextInt(-1, 3) - a.armour).coerceAtLeast(1)
            a.health -= dmg
            event(BattleEvent.Type.HIT, who, ALLY, dmg, "The ${e.name} ${e.verb} ${a.name} for $dmg.")
            if (a.health <= 0) event(BattleEvent.Type.DOWN, who, ALLY, 0, "${a.name} goes down.")
            return
        }
        if (rnd.nextFloat() < player.dodge) { event(BattleEvent.Type.MISS, who, -1, 0, "The ${e.name} lunges and misses."); return }
        var dmg = e.atk + rnd.nextInt(-1, 3)
        dmg -= player.armour
        if (guarding) dmg /= 2
        dmg = dmg.coerceAtLeast(1)
        player.health -= dmg
        event(BattleEvent.Type.HIT, who, -1, dmg, "The ${e.name} ${e.verb} you for $dmg.")
    }

    private fun playerActed(): List<BattleEvent> {
        at++
        if (state == BattleState.COMMAND) advance()
        return take()
    }

    private fun ready() = state == BattleState.COMMAND && order.getOrNull(at) == -1

    /** Strikes enemy [target]. */
    fun attack(target: Int): List<BattleEvent> {
        if (!ready() || target !in enemies.indices || !enemies[target].alive) return emptyList()
        val e = enemies[target]; guarding = false
        if (rnd.nextFloat() < 0.08f) event(BattleEvent.Type.MISS, -1, target, 0, "You swing and miss the ${e.name}.")
        else {
            val crit = rnd.nextFloat() < player.critChance
            var dmg = weaponPower + player.damageBonus + rnd.nextInt(0, weaponPower / 2 + 1) - e.defense
            if (crit) dmg *= 2
            dmg = dmg.coerceAtLeast(1)
            e.hp = (e.hp - dmg).coerceAtLeast(0)
            event(if (crit) BattleEvent.Type.CRIT else BattleEvent.Type.HIT, -1, target, dmg,
                (if (crit) "A clean blow! " else "") + "You hit the ${e.name} for $dmg.")
            if (!e.alive) event(BattleEvent.Type.DOWN, -1, target, 0, "The ${e.name} goes down.")
        }
        if (living.isEmpty()) win()
        return playerActed()
    }

    /** Braces: damage is halved until the next turn. */
    fun defend(): List<BattleEvent> {
        if (!ready()) return emptyList()
        event(BattleEvent.Type.GUARD, -1, -2, 0, "You brace yourself.")
        guarding = true
        return playerActed()
    }

    /** Uses the healing item in bag slot [slot]. */
    fun useItem(slot: Int): List<BattleEvent> {
        val item = inventory.slots.getOrNull(slot)
        if (!ready() || item == null || item.kind != ItemKind.HEAL) return emptyList()
        guarding = false
        val before = player.health
        player.health += player.heals(item); inventory.remove(slot)
        event(BattleEvent.Type.HEAL, -1, -1, player.health - before, "You use the ${item.name}: ${player.health - before} health back.")
        return playerActed()
    }

    /** Tries to get away: easier the fewer there are and the slower they are. */
    fun run(): List<BattleEvent> {
        if (!ready()) return emptyList()
        guarding = false
        val chance = (0.65f - 0.1f * living.count { enemies[it].speed > playerSpeed } - 0.05f * (living.size - 1)).coerceIn(0.15f, 0.8f)
        if (rnd.nextFloat() < chance) { state = BattleState.FLED; event(BattleEvent.Type.RAN, -1, -2, 0, "You break away.") ; return take() }
        event(BattleEvent.Type.RUN_FAILED, -1, -2, 0, "You can't get away!")
        return playerActed()
    }

    private fun win() {
        state = BattleState.WON
        event(BattleEvent.Type.WON, -2, -2, 0, if (people) "They have had enough." else "The street is quiet again.")
        // Experience: everything put down, and a sixth more for each opponent past the first, since a crowd is harder.
        xp = (enemies.sumOf { it.xp } * (1f + CROWD * (enemies.size - 1)) * player.learning).toInt()
        if (xp > 0) {
            val ups = player.gain(xp)
            event(BattleEvent.Type.FOUND, -2, -2, 0, "Gained $xp EXP.")
            if (ups > 0) event(BattleEvent.Type.FOUND, -2, -2, 0, "Level ${player.level}! ${Growth.POINTS * ups} points to spend.")
        }
        if (xp > 0 && allyUp) { val share = xp / 2; val ups = ally!!.gain(share)
            event(BattleEvent.Type.FOUND, -2, -2, 0, "${ally.name} gained $share EXP." + if (ups > 0) " Level ${ally.level}!" else "") }
        if (spoils != null) loot.addAll(spoils)
        else for (e in enemies) if (rnd.nextFloat() < DROP_CHANCE) DROPS[rnd.nextInt(DROPS.size)].let { loot.add(it) }
        for (item in loot) {
            val kept = inventory.add(item)
            event(BattleEvent.Type.FOUND, -2, -2, 0, if (kept) "Found a ${item.name}." else "Found a ${item.name}, but your bag is full.")
        }
    }

    companion object {
        const val PLAYER_SPEED = 8
        /** The companion, as an event's actor or target. */
        const val ALLY = -3
        const val ALLY_POWER = 6
        /** The share of the blows that go the companion's way. */
        const val ALLY_DRAW = 0.35f
        const val FISTS = 3
        const val CROWD = 1f / 6f
        const val DROP_CHANCE = 0.3f
        val DROPS = listOf(Items.herb, Items.painkillers)
    }
}

/** A stretch of the walk to a house. */
class Leg(val metres: Float, val enemies: List<Enemy>, val label: String)

/** A trip broken into stretches, each with whatever zombies are met at the end of it. */
class Journey(val trip: Trip, val legs: List<Leg>) {
    var index = 0
        private set
    val done get() = index >= legs.size
    val current get() = legs.getOrNull(index)
    fun next() { index++ }
    val metresLeft get() = legs.drop(index).sumOf { it.metres.toDouble() }.toFloat()
    val totalMetres get() = legs.sumOf { it.metres.toDouble() }.toFloat()

    companion object {
        const val LEG_METRES = 60f

        /** Rolls the encounters of a walk. [roster] are the zombie models about right now, [hour] the time of day
         *  (0..24) and [inside] how many zombies are in the house itself. */
        fun plan(trip: Trip, rnd: Random, roster: List<ActorModel>, hour: Float, inside: Int): Journey {
            val total = trip.metres
            val count = Math.max(1, Math.round(total / LEG_METRES))
            val per = total / count
            val chance = ZombieTide.encounterChance(hour)
            fun group(n: Int): List<Enemy> {
                val picks = (0 until n).map { roster[rnd.nextInt(roster.size)] }
                return picks.map { m -> val k = Zombies.kindOf(m); Enemy(k, m.id, k.label) }
            }
            val legs = (0 until count).map { i ->
                val last = i == count - 1
                val meet = !last && rnd.nextFloat() < chance
                val n = if (meet) 1 + (if (rnd.nextFloat() < 0.35f + 0.3f * ZombieTide.night(hour)) 1 else 0) + (if (rnd.nextFloat() < 0.1f) 1 else 0) else 0
                Leg(per, if (n > 0) group(n) else emptyList(), "Street")
            }.toMutableList()
            if (inside > 0) legs.add(Leg(0f, group(inside), "At the door"))
            else legs.add(Leg(0f, emptyList(), "At the door"))
            return Journey(trip, legs)
        }
    }
}
