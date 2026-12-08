package com.logie.brink.engine

import kotlin.random.Random

/**
 * How a figure is dressed and coloured: names from its set's skin, top and bottom tables; null keeps what was baked.
 * [undress] 0 dressed, 1 top off (a woman keeps a chest band), 2 down to underwear, 3 bare (a plain body, nothing modelled).
 */
data class Look(val skin: String? = null, val top: String? = null, val bottom: String? = null, val undress: Int = 0) {
    val plain get() = skin == null && top == null && bottom == null && undress == 0
    val key get() = "$skin.$top.$bottom.$undress"

    companion object {
        /** One encounter in this many meets an adult undressed. */
        const val UNDRESS_ODDS = 25

        /**
         * The look of a figure met in the world: a random skin tone and clothes, and for an [adult] model that has
         * undressed versions a 1 in [UNDRESS_ODDS] chance of one of them.
         */
        fun roll(rng: Random, skins: List<String>, tops: List<String>, bottoms: List<String>, adult: Boolean): Look {
            val undress = if (adult && rng.nextInt(UNDRESS_ODDS) == 0) 1 + rng.nextInt(3) else 0
            return Look(skins.randomOrNull(rng), tops.randomOrNull(rng), bottoms.randomOrNull(rng), undress)
        }
    }
}
