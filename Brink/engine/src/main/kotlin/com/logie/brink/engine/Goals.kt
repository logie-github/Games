package com.logie.brink.engine

import kotlin.random.Random

/** Something to do in a house besides searching it. Which house has which comes from the neighbourhood's seed. */
enum class Quest(val label: String, val brief: String) {
    CLEAR("Clear the house", "Put down every one of the dead inside."),
    HEIRLOOM("Find the keepsake", "Something was left behind in there. Search for it."),
    RESCUE("Bring them in", "People are holed up inside. Get them to come to the base."),
}

/** What has been done since the game began. */
class Record {
    var kills = 0
    var perfect = 0
    var recruited = 0
    var locks = 0
    var objectives = 0
    var searched = 0
    var days = 1
    /** Ids of the curios found. */
    val curios = LinkedHashSet<String>()
    val feats = LinkedHashSet<Feat>()
    fun reset() { kills = 0; perfect = 0; recruited = 0; locks = 0; objectives = 0; searched = 0; days = 1; curios.clear(); feats.clear() }
}

/** Marks earned along the way; each is announced once. */
enum class Feat(val label: String, val what: String, val test: (Record) -> Boolean) {
    FIRST_BLOOD("First blood", "put one down", { it.kills >= 1 }),
    CULLER("Culler", "put down 25", { it.kills >= 25 }),
    EXTERMINATOR("Exterminator", "put down 100", { it.kills >= 100 }),
    STEADY("Steady hand", "5 perfect stops or swings", { it.perfect >= 5 }),
    SURGEON("Surgeon", "25 perfect stops or swings", { it.perfect >= 25 }),
    LOCKSMITH("Locksmith", "picked 5 locks", { it.locks >= 5 }),
    RUMMAGER("Rummager", "searched 50 things", { it.searched >= 50 }),
    NEIGHBOUR("Good neighbour", "brought in 3 households", { it.recruited >= 3 }),
    ERRANDS("Odd jobs", "3 objectives done", { it.objectives >= 3 }),
    FIXER("Fixer", "10 objectives done", { it.objectives >= 10 }),
    WEEK("A week of it", "reached day 7", { it.days >= 7 }),
    MONTH("A month of it", "reached day 30", { it.days >= 30 }),
    COLLECTOR("Collector", "every curio found", { it.curios.size >= Curios.all.size }),
}

/** Odd things found while searching, kept in the journal and not in the bag. A full set is worth something. */
object Curios {
    class Set(val name: String, val items: List<ItemType>, val reward: ItemType)
    val sets = listOf(
        Set("The map", (1..6).map { ItemCatalog.get("map_piece_$it")!! }, Items.pumpgun),
        Set("The medals", listOf("unicorn_medal", "wolf_medal", "eagle_medal").map { ItemCatalog.get(it)!! }, Items.pistol),
        Set("The photographs", listOf("picture", "picture_2").map { ItemCatalog.get(it)!! }, Items.firstAid),
    )
    val all = sets.flatMap { it.items }
    const val CHANCE = 0.05f

    /** A newly opened thing may hold a curio not yet found; what there is to say about it, if so. */
    fun find(rnd: Random, game: Game, chance: Float = CHANCE): String? {
        if (rnd.nextFloat() >= chance) return null
        val missing = all.filter { it.id !in game.record.curios }; if (missing.isEmpty()) return null
        val c = missing[rnd.nextInt(missing.size)]; game.record.curios += c.id
        val set = sets.first { c in it.items }
        if (set.items.all { it.id in game.record.curios }) {
            game.stash.add(set.reward)
            game.notices += "${set.name}: the set is complete. A ${set.reward.name} is in the stash for it."
        }
        return "Curio: ${c.name} (${game.record.curios.size}/${all.size})."
    }
}

/** Things that happen on the road, told in a line: about one walk in four. */
object Road {
    const val CHANCE = 0.25f
    fun event(rnd: Random, game: Game, chance: Float = CHANCE): String? {
        if (rnd.nextFloat() >= chance * game.outlook.road) return null
        val p = game.player; val bands = game.neighborhood.bands
        return when (rnd.nextInt(6)) {
            0 -> { val item = Loot.bonus(rnd); if (game.inventory.add(item)) "On the road: a dropped bag in the gutter. Inside, ${item.name}." else "On the road: a dropped bag in the gutter, and no room to carry what is in it." }
            1 -> { p.health -= 5; "On the road: a bad step off a kerb. ${p.name} loses 5 health." }
            2 -> { bands.reputation = (bands.reputation + 1).coerceAtMost(100); "On the road: somebody waves from an upstairs window. Word of you is getting round." }
            3 -> { p.health += 5; "On the road: a quiet stretch and a moment to breathe. ${p.name} gets 5 health back." }
            4 -> { val ups = p.gain(10); "On the road: tracks in the mud, read and remembered. 10 EXP." + if (ups > 0) " Level ${p.level}!" else "" }
            else -> "On the road: smoke over the rooftops to the east. Nobody goes to look."
        }
    }
}
