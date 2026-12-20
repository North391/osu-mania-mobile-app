package com.example.mania4k

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView

class Mania4KChartAdapter(
    private var items: List<Mania4KChart> = emptyList(),
    private val onChartSelected: (Mania4KChart) -> Unit,
    private val onDeleteClick: (Mania4KChart) -> Unit
) : RecyclerView.Adapter<Mania4KChartAdapter.ChartViewHolder>() {

    class ChartViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        val tvTitle: TextView = itemView.findViewById(R.id.tvTitle)
        val tvArtist: TextView = itemView.findViewById(R.id.tvArtist)
        val tvDifficulty: TextView = itemView.findViewById(R.id.tvDifficulty)
        val btnDelete: ImageButton = itemView.findViewById(R.id.btnDeleteChart)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ChartViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_mania_4k_chart, parent, false)
        return ChartViewHolder(view)
    }

    override fun onBindViewHolder(holder: ChartViewHolder, position: Int) {
        val chart = items[position]
        holder.tvTitle.text = chart.title
        holder.tvArtist.text = chart.artist
        holder.tvDifficulty.text = "[4K] ${chart.version}"

        holder.itemView.setOnClickListener {
            onChartSelected(chart)
        }
        holder.btnDelete.setOnClickListener {
            onDeleteClick(chart)
        }
    }

    override fun getItemCount(): Int = items.size

    fun submitList(newItems: List<Mania4KChart>) {
        items = newItems
        notifyDataSetChanged()
    }
}
