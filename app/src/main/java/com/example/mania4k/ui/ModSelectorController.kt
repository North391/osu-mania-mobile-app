package com.example.mania4k.ui

import android.graphics.Color
import android.view.View
import android.widget.ImageView
import android.widget.TextView
import com.example.mania4k.Mania4KChart
import com.example.mania4k.R
import com.example.mania4k.data.mod.ManiaMod
import com.example.mania4k.data.mod.ManiaModManager
import com.example.mania4k.data.mod.ModCategory
import com.example.mania4k.ui.widget.ShearedPillView
import java.util.Locale

class ModSelectorController(
    private val overlayRoot: View,
    private val onModsChanged: (Set<ManiaMod>) -> Unit
) {
    private val tvModMultiplier: TextView = overlayRoot.findViewById(R.id.tvModMultiplier)
    private val tvModBpm: TextView = overlayRoot.findViewById(R.id.tvModBpm)
    private val tvModStarRating: TextView = overlayRoot.findViewById(R.id.tvModStarRating)

    private val modPillsMap = mutableMapOf<ManiaMod, Triple<ShearedPillView, TextView, ImageView?>>()
    private val activeMods = mutableSetOf<ManiaMod>()

    private var currentChart: Mania4KChart? = null
    private var baseBpm: Double = 0.0

    init {
        bindPill(ManiaMod.EASY, R.id.modPillEZ, R.id.tvModPillEZ, R.id.ivModPillEZ)
        bindPill(ManiaMod.NO_FAIL, R.id.modPillNF, R.id.tvModPillNF, R.id.ivModPillNF)
        bindPill(ManiaMod.HALF_TIME, R.id.modPillHT, R.id.tvModPillHT, R.id.ivModPillHT)

        bindPill(ManiaMod.SUDDEN_DEATH, R.id.modPillSD, R.id.tvModPillSD, R.id.ivModPillSD)
        bindPill(ManiaMod.DOUBLE_TIME, R.id.modPillDT, R.id.tvModPillDT, R.id.ivModPillDT)
        bindPill(ManiaMod.FADE_IN, R.id.modPillFI, R.id.tvModPillFI, R.id.ivModPillFI)

        bindPill(ManiaMod.CO_OP, R.id.modPill2P, R.id.tvModPill2P, R.id.ivModPill2P)
        bindPill(ManiaMod.MIRROR, R.id.modPillMR, R.id.tvModPillMR, R.id.ivModPillMR)
        bindPill(ManiaMod.AUTO, R.id.modPillAT, R.id.tvModPillAT, R.id.ivModPillAT)

        overlayRoot.findViewById<View>(R.id.btnResetMods).setOnClickListener {
            activeMods.clear()
            saveAndRefresh()
        }

        overlayRoot.findViewById<View>(R.id.btnCloseMods).setOnClickListener {
            close()
        }

        overlayRoot.setOnClickListener {
            close()
        }

        val card = overlayRoot.findViewById<View>(R.id.cardModSelector)
        card?.setOnClickListener {
            // Prevent clicks inside card from closing overlay
        }

        // Initial load
        activeMods.addAll(ManiaModManager.loadActiveMods(overlayRoot.context))
        updatePillUI()
    }

    private fun bindPill(mod: ManiaMod, pillId: Int, textViewId: Int, iconViewId: Int) {
        val pill = overlayRoot.findViewById<ShearedPillView>(pillId) ?: return
        val tv = overlayRoot.findViewById<TextView>(textViewId) ?: return
        val iv = overlayRoot.findViewById<ImageView>(iconViewId)
        modPillsMap[mod] = Triple(pill, tv, iv)

        pill.setOnClickListener {
            val updated = ManiaMod.toggleMod(activeMods, mod)
            activeMods.clear()
            activeMods.addAll(updated)
            saveAndRefresh()
        }
    }

    fun setChart(chart: Mania4KChart?, primaryBpm: Double) {
        currentChart = chart
        baseBpm = primaryBpm
        updateLiveStats()
    }

    fun open() {
        activeMods.clear()
        activeMods.addAll(ManiaModManager.loadActiveMods(overlayRoot.context))
        updatePillUI()
        updateLiveStats()
        overlayRoot.visibility = View.VISIBLE
    }

    fun close() {
        overlayRoot.visibility = View.GONE
    }

    fun isOpen(): Boolean = overlayRoot.visibility == View.VISIBLE

    fun getActiveMods(): Set<ManiaMod> = activeMods.toSet()

    private fun saveAndRefresh() {
        ManiaModManager.saveActiveMods(overlayRoot.context, activeMods)
        updatePillUI()
        updateLiveStats()
        onModsChanged(activeMods)
    }

    private fun updatePillUI() {
        for ((mod, triple) in modPillsMap) {
            val (pill, tv, iv) = triple
            val isActive = activeMods.contains(mod)
            val accentColor = when (mod.category) {
                ModCategory.REDUCTION -> Color.parseColor("#4ADE80")
                ModCategory.INCREASE -> Color.parseColor("#F43F5E")
                ModCategory.SPECIAL -> Color.parseColor("#C084FC")
            }

            if (isActive) {
                pill.fillColor = accentColor
                pill.strokeColor = Color.WHITE
                pill.strokeWidthPx = 2.5f
                tv.setTextColor(Color.parseColor("#070A12"))
                iv?.setColorFilter(Color.parseColor("#070A12"))
            } else {
                pill.fillColor = Color.parseColor("#121726")
                pill.strokeColor = Color.parseColor("#212C44")
                pill.strokeWidthPx = 1.2f
                tv.setTextColor(Color.parseColor("#CBD5E1"))
                iv?.setColorFilter(accentColor)
            }
        }
    }

    private fun updateLiveStats() {
        val mult = ManiaMod.calculateMultiplier(activeMods)
        tvModMultiplier.text = if (activeMods.contains(ManiaMod.AUTO)) {
            "Score: 0.00x (UNRANKED)"
        } else {
            String.format(Locale.US, "Score: %.2fx", mult)
        }

        val speed = ManiaMod.getSpeedMultiplier(activeMods)
        val adjBpm = if (baseBpm > 0.0) baseBpm * speed else 0.0
        tvModBpm.text = if (adjBpm > 0.0) String.format(Locale.US, "BPM: %.0f", adjBpm) else "BPM: --"

        val chart = currentChart
        if (chart != null) {
            val baseSr = chart.starRating
            val adjSr = baseSr * (0.85f + 0.15f * speed)
            tvModStarRating.text = String.format(Locale.US, "Rating: %.2f★", adjSr)
        } else {
            tvModStarRating.text = "Rating: --"
        }
    }
}
