package com.example.mania4k.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import com.example.mania4k.R
import com.example.mania4k.skin.Mania4KSkinRepository
import com.example.mania4k.skin.SkinMetadata
import com.example.mania4k.ui.widget.ShearedPillView

class SkinLibraryAdapter(
    private val onSkinSelected: (SkinMetadata) -> Unit,
    private val onCustomizeBuiltinClicked: () -> Unit,
    private val onDeleteSkinClicked: (SkinMetadata) -> Unit
) : RecyclerView.Adapter<SkinLibraryAdapter.SkinViewHolder>() {

    private val items = mutableListOf<SkinMetadata>()
    private var activeSkinId: String = Mania4KSkinRepository.DEFAULT_SKIN_BAR

    fun submitSkins(newSkins: List<SkinMetadata>, activeId: String) {
        items.clear()
        items.addAll(newSkins)
        activeSkinId = activeId
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): SkinViewHolder {
        val v = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_skin_library_card, parent, false)
        return SkinViewHolder(v)
    }

    override fun onBindViewHolder(holder: SkinViewHolder, position: Int) {
        val meta = items[position]
        val isSelected = isSkinSelected(meta.id, activeSkinId)
        val isBuiltin = meta.id == Mania4KSkinRepository.DEFAULT_SKIN_BAR ||
            meta.id == Mania4KSkinRepository.DEFAULT_SKIN_CIRCLE ||
            meta.id == Mania4KSkinRepository.DEFAULT_SKIN_ARROW ||
            meta.id.lowercase() == "builtin"

        holder.card.shearXFactor = 0f
        holder.card.strokeColor = if (isSelected) Color.parseColor("#2CE6FF") else Color.parseColor("#334155")
        holder.card.strokeWidthPx = if (isSelected) 2.5f else 1.2f
        holder.card.fillColor = if (isSelected) Color.parseColor("#E6121726") else Color.parseColor("#CC121726")

        holder.tvName.text = meta.name
        holder.tvAuthor.text = if (isBuiltin) "Built-in skin" else "by ${meta.author}"
        holder.tvAuthor.setTextColor(if (isBuiltin) Color.parseColor("#2CE6FF") else Color.parseColor("#FF4D94"))

        holder.tvBadge.text = if (isBuiltin) "BUILT-IN" else "4K"
        holder.tvBadge.setTextColor(Color.parseColor("#2CE6FF"))

        if (isBuiltin) {
            holder.btnCustomize.visibility = View.VISIBLE
            holder.btnDelete.visibility = View.GONE
            holder.btnCustomize.setOnClickListener {
                onCustomizeBuiltinClicked()
            }
        } else {
            holder.btnCustomize.visibility = View.GONE
            holder.btnDelete.visibility = View.VISIBLE
            holder.btnDelete.setOnClickListener {
                onDeleteSkinClicked(meta)
            }
        }

        holder.card.setOnClickListener {
            activeSkinId = meta.id
            notifyDataSetChanged()
            onSkinSelected(meta)
        }
    }

    private fun isSkinSelected(skinId: String, activeId: String): Boolean {
        if (skinId == activeId) return true
        val isBuiltinActive = activeId == Mania4KSkinRepository.DEFAULT_SKIN_BAR ||
            activeId == Mania4KSkinRepository.DEFAULT_SKIN_CIRCLE ||
            activeId == Mania4KSkinRepository.DEFAULT_SKIN_ARROW
        val isBuiltinItem = skinId == Mania4KSkinRepository.DEFAULT_SKIN_BAR ||
            skinId == Mania4KSkinRepository.DEFAULT_SKIN_CIRCLE ||
            skinId == Mania4KSkinRepository.DEFAULT_SKIN_ARROW
        return isBuiltinActive && isBuiltinItem
    }

    override fun getItemCount(): Int = items.size

    class SkinViewHolder(v: View) : RecyclerView.ViewHolder(v) {
        val card: ShearedPillView = v.findViewById(R.id.cardSkinItem)
        val tvName: TextView = v.findViewById(R.id.tvSkinName)
        val tvBadge: TextView = v.findViewById(R.id.tvSkinBadge)
        val tvAuthor: TextView = v.findViewById(R.id.tvSkinAuthor)
        val btnCustomize: ShearedPillView = v.findViewById(R.id.btnCustomizeBuiltin)
        val btnDelete: ImageView = v.findViewById(R.id.btnDeleteSkin)
    }
}
