package com.example.mania4k.ui

import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.mania4k.GamePreloadCache
import com.example.mania4k.Mania4KChart
import com.example.mania4k.R
import com.example.mania4k.beatmap.BeatmapSetGroup
import com.example.mania4k.ui.OsuDifficultyColor
import com.example.mania4k.ui.widget.ShearedPillView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

sealed class SongSelectRowItem {
    data class Header(
        val group: BeatmapSetGroup,
        val isExpanded: Boolean,
        val setIndex: Int
    ) : SongSelectRowItem()

    data class Difficulty(
        val group: BeatmapSetGroup,
        val chart: Mania4KChart,
        val isSelected: Boolean
    ) : SongSelectRowItem()
}

class SongSetCascadeAdapter(
    private val onDifficultySelected: (BeatmapSetGroup, Mania4KChart) -> Unit,
    private val onDeleteDifficulty: (Mania4KChart) -> Unit,
    private val onDeleteEntireSet: (BeatmapSetGroup) -> Unit
) : RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    companion object {
        const val TYPE_HEADER = 0
        const val TYPE_DIFFICULTY = 1
    }

    private val groups = mutableListOf<BeatmapSetGroup>()
    private val rowItems = mutableListOf<SongSelectRowItem>()
    private var expandedSetPath: String? = null
    private var selectedChartId: String? = null

    var onHeaderExpandedListener: ((String) -> Unit)? = null

    fun getGroupPosition(setFolderPath: String): Int {
        return rowItems.indexOfFirst {
            it is SongSelectRowItem.Header && it.group.setFolderPath == setFolderPath
        }
    }

    fun submitGroups(
        newGroups: List<BeatmapSetGroup>,
        activeSetPath: String?,
        activeChartId: String?
    ) {
        groups.clear()
        groups.addAll(newGroups)
        expandedSetPath = activeSetPath
        selectedChartId = activeChartId
        rebuildRowItems()
        notifyDataSetChanged()
    }

    private fun rebuildRowItems() {
        rowItems.clear()
        groups.forEachIndexed { index, group ->
            val isExpanded = group.setFolderPath == expandedSetPath
            rowItems.add(SongSelectRowItem.Header(group, isExpanded, index + 1))
            if (isExpanded) {
                val sortedCharts = group.charts.sortedBy { it.starRating }
                sortedCharts.forEach { chart ->
                    rowItems.add(SongSelectRowItem.Difficulty(group, chart, chart.id == selectedChartId))
                }
            }
        }
    }

    override fun getItemViewType(position: Int): Int {
        return when (rowItems[position]) {
            is SongSelectRowItem.Header -> TYPE_HEADER
            is SongSelectRowItem.Difficulty -> TYPE_DIFFICULTY
        }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            val v = inflater.inflate(R.layout.item_song_header_card, parent, false)
            HeaderViewHolder(v)
        } else {
            val v = inflater.inflate(R.layout.item_song_difficulty_row, parent, false)
            DifficultyViewHolder(v)
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val density = holder.itemView.context.resources.displayMetrics.density

        when (val item = rowItems[position]) {
            is SongSelectRowItem.Header -> {
                val headerHolder = holder as HeaderViewHolder
                val group = item.group

                headerHolder.card.shearXFactor = 0f
                headerHolder.card.cornerRadiusPx = 16f * density

                headerHolder.tvTitle.text = group.title

                val sampleChart = group.charts.firstOrNull { it.backgroundFile != null && it.backgroundFile.exists() } ?: group.charts.firstOrNull()
                val bgFile = sampleChart?.backgroundFile
                if (bgFile != null && bgFile.exists()) {
                    val thumbKey = "thumb_" + bgFile.absolutePath
                    val cachedBmp = GamePreloadCache.thumbnailLruCache.get(thumbKey)
                    if (cachedBmp != null && !cachedBmp.isRecycled) {
                        headerHolder.ivCover?.setImageBitmap(cachedBmp)
                    } else {
                        headerHolder.ivCover?.setImageDrawable(null)
                        CoroutineScope(Dispatchers.IO).launch {
                            try {
                                val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                                BitmapFactory.decodeFile(bgFile.absolutePath, opts)
                                var sampleSize = 1
                                val reqW = 256
                                val reqH = 144
                                if (opts.outWidth > reqW || opts.outHeight > reqH) {
                                    val halfW = opts.outWidth / 2
                                    val halfH = opts.outHeight / 2
                                    while (halfW / sampleSize >= reqW && halfH / sampleSize >= reqH) {
                                        sampleSize *= 2
                                    }
                                }
                                val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
                                val bmp = BitmapFactory.decodeFile(bgFile.absolutePath, decodeOpts)
                                if (bmp != null) {
                                    GamePreloadCache.thumbnailLruCache.put(thumbKey, bmp)
                                    withContext(Dispatchers.Main) {
                                        headerHolder.ivCover?.setImageBitmap(bmp)
                                        Unit
                                    }
                                }
                            } catch (_: Exception) {}
                        }
                    }
                } else {
                    headerHolder.ivCover?.setImageResource(R.drawable.bg_song_select_card)
                }

                if (item.isExpanded) {
                    headerHolder.card.strokeColor = Color.parseColor("#2CE6FF")
                    headerHolder.card.strokeWidthPx = 2.5f
                    headerHolder.card.fillColor = Color.parseColor("#E6121726")
                } else {
                    headerHolder.card.strokeColor = Color.parseColor("#212C44")
                    headerHolder.card.strokeWidthPx = 1.2f
                    headerHolder.card.fillColor = Color.parseColor("#CC121726")
                }

                headerHolder.card.setOnClickListener {
                    toggleHeaderExpand(position, item)
                }

                headerHolder.card.setOnLongClickListener {
                    onDeleteEntireSet(group)
                    true
                }
            }

            is SongSelectRowItem.Difficulty -> {
                val diffHolder = holder as DifficultyViewHolder
                val chart = item.chart
                val isSelected = item.isSelected

                val badgeBgColor = OsuDifficultyColor.getColor(chart.starRating)
                val badgeTextColor = OsuDifficultyColor.getTextColor(chart.starRating)
                val formattedSr = String.format(Locale.US, "★ %.2f", chart.starRating)

                diffHolder.cardStar.shearXFactor = ShearedPillView.DEFAULT_SHEAR_X
                diffHolder.cardStar.cornerRadiusPx = 14f * density
                diffHolder.cardStar.fillColor = badgeBgColor
                diffHolder.cardStar.strokeColor = if (isSelected) Color.WHITE else Color.TRANSPARENT
                diffHolder.cardStar.strokeWidthPx = if (isSelected) 2f else 0f
                diffHolder.tvStarLabel.text = formattedSr
                diffHolder.tvStarLabel.setTextColor(badgeTextColor)
                diffHolder.tvStarLabel.setTypeface(null, Typeface.BOLD)

                diffHolder.cardName.shearXFactor = ShearedPillView.DEFAULT_SHEAR_X
                diffHolder.cardName.cornerRadiusPx = 14f * density
                diffHolder.cardName.fillColor = if (isSelected) Color.parseColor("#242CE6FF") else Color.parseColor("#141B2D")
                diffHolder.cardName.strokeColor = if (isSelected) Color.parseColor("#2CE6FF") else Color.parseColor("#334155")
                diffHolder.cardName.strokeWidthPx = if (isSelected) 2.5f else 1.2f
                diffHolder.tvNameLabel.text = chart.version
                diffHolder.tvNameLabel.setTextColor(if (isSelected) Color.parseColor("#FFFFFF") else Color.parseColor("#CBD5E1"))

                val selectAction = View.OnClickListener {
                    selectDifficultyRow(position, item)
                }

                val deleteAction = View.OnLongClickListener {
                    onDeleteDifficulty(chart)
                    true
                }

                diffHolder.cardStar.setOnClickListener(selectAction)
                diffHolder.cardStar.setOnLongClickListener(deleteAction)
                diffHolder.cardName.setOnClickListener(selectAction)
                diffHolder.cardName.setOnLongClickListener(deleteAction)
                diffHolder.rowContainer.setOnClickListener(selectAction)
                diffHolder.rowContainer.setOnLongClickListener(deleteAction)
            }
        }
    }

    private fun toggleHeaderExpand(position: Int, header: SongSelectRowItem.Header) {
        val group = header.group

        if (header.isExpanded) {
            val chart = group.charts.firstOrNull { it.id == selectedChartId } ?: group.charts.first()
            selectedChartId = chart.id
            onDifficultySelected(group, chart)
            return
        }

        // 1. Collapse currently expanded group (if any)
        val oldExpandedPath = expandedSetPath
        if (oldExpandedPath != null && oldExpandedPath != group.setFolderPath) {
            val oldHeaderIdx = rowItems.indexOfFirst {
                it is SongSelectRowItem.Header && it.group.setFolderPath == oldExpandedPath
            }
            if (oldHeaderIdx >= 0) {
                val oldHeader = rowItems[oldHeaderIdx] as SongSelectRowItem.Header
                var removeCount = 0
                while (oldHeaderIdx + 1 < rowItems.size && rowItems[oldHeaderIdx + 1] is SongSelectRowItem.Difficulty) {
                    rowItems.removeAt(oldHeaderIdx + 1)
                    removeCount++
                }
                rowItems[oldHeaderIdx] = oldHeader.copy(isExpanded = false)
                notifyItemChanged(oldHeaderIdx)
                if (removeCount > 0) {
                    notifyItemRangeRemoved(oldHeaderIdx + 1, removeCount)
                }
            }
        }

        // 2. Expand tapped header
        expandedSetPath = group.setFolderPath
        val targetChart = group.charts.firstOrNull { it.id == selectedChartId } ?: group.charts.first()
        selectedChartId = targetChart.id

        val newHeaderIdx = rowItems.indexOfFirst {
            it is SongSelectRowItem.Header && it.group.setFolderPath == group.setFolderPath
        }

        if (newHeaderIdx >= 0) {
            val newHeader = rowItems[newHeaderIdx] as SongSelectRowItem.Header
            val sortedCharts = group.charts.sortedBy { it.starRating }

            val diffItems = sortedCharts.map { chart ->
                SongSelectRowItem.Difficulty(group, chart, chart.id == selectedChartId)
            }

            rowItems[newHeaderIdx] = newHeader.copy(isExpanded = true)
            rowItems.addAll(newHeaderIdx + 1, diffItems)

            notifyItemChanged(newHeaderIdx)
            notifyItemRangeInserted(newHeaderIdx + 1, diffItems.size)
        }

        onDifficultySelected(group, targetChart)
        onHeaderExpandedListener?.invoke(group.setFolderPath)
    }

    private fun selectDifficultyRow(position: Int, diff: SongSelectRowItem.Difficulty) {
        if (selectedChartId == diff.chart.id) return

        val oldSelectedChartId = selectedChartId
        selectedChartId = diff.chart.id

        // Update old selected difficulty item
        val oldPos = rowItems.indexOfFirst {
            it is SongSelectRowItem.Difficulty && it.chart.id == oldSelectedChartId
        }
        if (oldPos >= 0) {
            val item = rowItems[oldPos] as SongSelectRowItem.Difficulty
            rowItems[oldPos] = item.copy(isSelected = false)
            notifyItemChanged(oldPos)
        }

        // Update new selected difficulty item
        val newPos = rowItems.indexOfFirst {
            it is SongSelectRowItem.Difficulty && it.chart.id == selectedChartId
        }
        if (newPos >= 0) {
            val item = rowItems[newPos] as SongSelectRowItem.Difficulty
            rowItems[newPos] = item.copy(isSelected = true)
            notifyItemChanged(newPos)
        }

        onDifficultySelected(diff.group, diff.chart)
    }

    override fun onViewRecycled(holder: RecyclerView.ViewHolder) {
        super.onViewRecycled(holder)
        holder.itemView.translationX = 0f
        holder.itemView.scaleX = 1f
        holder.itemView.scaleY = 1f
        holder.itemView.alpha = 1f
    }

    override fun getItemCount(): Int = rowItems.size

    class HeaderViewHolder(v: View) : RecyclerView.ViewHolder(v) {
        val card: ShearedPillView = v.findViewById(R.id.cardSongHeader)
        val ivCover: ImageView? = v.findViewById(R.id.ivHeaderCover)
        val tvTitle: TextView = v.findViewById(R.id.tvHeaderTitle)
    }

    class DifficultyViewHolder(v: View) : RecyclerView.ViewHolder(v) {
        val rowContainer: LinearLayout = v.findViewById(R.id.rowDiffContainer)
        val cardStar: ShearedPillView = v.findViewById(R.id.cardDiffStar)
        val tvStarLabel: TextView = v.findViewById(R.id.tvDiffStarLabel)
        val cardName: ShearedPillView = v.findViewById(R.id.cardDiffName)
        val tvNameLabel: TextView = v.findViewById(R.id.tvDiffNameLabel)
    }
}
