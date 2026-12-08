package com.logie.brink.engine

import kotlin.random.Random

/** How a figure is dressed and coloured: names from its set's skin, top and bottom tables; null keeps what was baked. */
data class Look(val skin: String? = null, val top: String? = null, val bottom: String? = null) {
    val plain get() = skin == null && top == null && bottom == null
    val key get() = "$skin.$top.$bottom"

    companion object {
        /** The look of a figure met in the world: a random skin tone and clothes. */
        fun roll(rng: Random, skins: List<String>, tops: List<String>, bottoms: List<String>) =
            Look(skins.randomOrNull(rng), tops.randomOrNull(rng), bottoms.randomOrNull(rng))
    }
}
