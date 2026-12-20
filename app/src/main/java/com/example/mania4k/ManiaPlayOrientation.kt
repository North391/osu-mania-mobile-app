package com.example.mania4k

enum class ManiaPlayOrientation(val id: String, val displayName: String) {
    PORTRAIT("portrait", "Portrait"),
    LANDSCAPE("landscape", "Landscape");

    companion object {
        fun fromId(id: String?): ManiaPlayOrientation {
            return entries.firstOrNull { it.id == id } ?: LANDSCAPE
        }
    }
}
