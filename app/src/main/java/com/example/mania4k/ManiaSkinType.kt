package com.example.mania4k

enum class ManiaSkinType(val id: String, val displayName: String) {
    BAR("bar", "Bar (Default)"),
    CIRCLE("circle", "Circle Mania"),
    ARROW("arrow", "Arrow Skin");

    companion object {
        fun fromId(id: String?): ManiaSkinType {
            return entries.firstOrNull { it.id == id } ?: BAR
        }
    }
}
