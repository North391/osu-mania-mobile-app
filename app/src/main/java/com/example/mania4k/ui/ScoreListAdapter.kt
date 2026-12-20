package com.example.mania4k.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.mania4k.R
import com.example.mania4k.data.score.ManiaScoreHistoryEntity
import java.util.Locale

class ScoreListAdapter : RecyclerView.Adapter<ScoreListAdapter.ScoreViewHolder>() {

    private val entries = mutableListOf<ManiaScoreHistoryEntity>()
    var onItemClick: ((ManiaScoreHistoryEntity) -> Unit)? = null

    fun submitScores(list: List<ManiaScoreHistoryEntity>) {
        entries.clear()
        entries.addAll(list)
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ScoreViewHolder {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_score_list_row, parent, false)
        return ScoreViewHolder(v)
    }

    override fun onBindViewHolder(holder: ScoreViewHolder, position: Int) {
        val item = entries[position]
        holder.tvRank.text = item.rank
        holder.tvRank.setTextColor(
            when (item.rank) {
                "SS", "S" -> Color.parseColor("#FACC15")
                "A" -> Color.parseColor("#4ADE80")
                "B" -> Color.parseColor("#38BDF8")
                "C" -> Color.parseColor("#C084FC")
                else -> Color.parseColor("#F43F5E")
            }
        )
        holder.tvPoints.text = String.format(Locale.US, "%,d", item.scoreV2)
        holder.tvDetails.text = String.format(
            Locale.US,
            "%.2f%% ACC  •  %,dx",
            item.accuracyPercent,
            item.maxCombo
        )

        holder.itemView.setOnClickListener {
            onItemClick?.invoke(item)
        }
    }

    override fun getItemCount(): Int = entries.size

    class ScoreViewHolder(v: View) : RecyclerView.ViewHolder(v) {
        val tvRank: TextView = v.findViewById(R.id.tvScoreRank)
        val tvPoints: TextView = v.findViewById(R.id.tvScorePoints)
        val tvDetails: TextView = v.findViewById(R.id.tvScoreDetails)
    }
}