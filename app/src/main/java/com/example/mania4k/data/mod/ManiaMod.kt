package com.example.mania4k.data.mod

import java.io.Serializable

enum class ModCategory {
    REDUCTION,
    INCREASE,
    SPECIAL
}

enum class ManiaMod(
    val code: String,
    val displayName: String,
    val category: ModCategory,
    val scoreMultiplier: Double,
    val description: String
) : Serializable {
    // Difficulty Reduction
    EASY("EZ", "Easy", ModCategory.REDUCTION, 0.50, "1.4x timing windows, 0.5x HP drain, extra recovery"),
    NO_FAIL("NF", "No Fail", ModCategory.REDUCTION, 0.50, "Cannot fail when HP reaches 0%"),
    HALF_TIME("HT", "Half Time", ModCategory.REDUCTION, 0.50, "0.75x song speed"),

    // Difficulty Increase
    SUDDEN_DEATH("SD", "Sudden Death", ModCategory.INCREASE, 1.00, "Fail immediately on first miss"),
    DOUBLE_TIME("DT", "Double Time", ModCategory.INCREASE, 1.00, "1.20x song speed"),
    FADE_IN("FI", "Fade In", ModCategory.INCREASE, 1.00, "Notes fade in from top of playfield"),

    // Special
    CO_OP("2P", "Co-Op 2P", ModCategory.SPECIAL, 1.00, "Split playfield for 2 players"),
    MIRROR("MR", "Mirror", ModCategory.SPECIAL, 1.00, "Horizontally flip lane notes"),
    AUTO("AT", "Auto", ModCategory.SPECIAL, 0.00, "Autoplay (Unranked)");

    companion object {
        fun calculateMultiplier(mods: Set<ManiaMod>): Double {
            if (mods.contains(AUTO)) return 0.00
            var mult = 1.00
            for (mod in mods) {
                mult *= mod.scoreMultiplier
            }
            return mult
        }

        fun getSpeedMultiplier(mods: Set<ManiaMod>): Float {
            return when {
                mods.contains(DOUBLE_TIME) -> 1.20f
                mods.contains(HALF_TIME) -> 0.75f
                else -> 1.00f
            }
        }

        /**
         * Resolves mutual exclusivity rules automatically when `toggledMod` is selected.
         */
        fun toggleMod(currentMods: Set<ManiaMod>, toggledMod: ManiaMod): Set<ManiaMod> {
            val result = currentMods.toMutableSet()
            if (result.contains(toggledMod)) {
                result.remove(toggledMod)
            } else {
                result.add(toggledMod)

                when (toggledMod) {
                    HALF_TIME -> result.remove(DOUBLE_TIME)
                    DOUBLE_TIME -> result.remove(HALF_TIME)
                    NO_FAIL -> {
                        result.remove(SUDDEN_DEATH)
                        result.remove(AUTO)
                    }
                    SUDDEN_DEATH -> {
                        result.remove(NO_FAIL)
                        result.remove(AUTO)
                    }
                    AUTO -> {
                        result.remove(NO_FAIL)
                        result.remove(SUDDEN_DEATH)
                    }
                    else -> {}
                }
            }
            return result
        }
    }
}
