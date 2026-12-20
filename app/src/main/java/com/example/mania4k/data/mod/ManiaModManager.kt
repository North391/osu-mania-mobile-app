package com.example.mania4k.data.mod

import android.content.Context

object ManiaModManager {

    private const val PREF_NAME = "mania_4k_mods"
    private const val KEY_ACTIVE_MODS = "active_mods_set"

    fun loadActiveMods(context: Context): Set<ManiaMod> {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val stringSet = prefs.getStringSet(KEY_ACTIVE_MODS, emptySet()) ?: emptySet()
        return stringSet.mapNotNull { name ->
            runCatching { ManiaMod.valueOf(name) }.getOrNull()
        }.toSet()
    }

    fun saveActiveMods(context: Context, mods: Set<ManiaMod>) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val stringSet = mods.map { it.name }.toSet()
        prefs.edit().putStringSet(KEY_ACTIVE_MODS, stringSet).apply()
    }

    fun clearAllMods(context: Context) {
        val prefs = context.applicationContext.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        prefs.edit().remove(KEY_ACTIVE_MODS).apply()
    }
}
