package com.nexa.demo.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.TextView
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.RecyclerView
import com.nexa.demo.R
import com.nexa.demo.vault.VaultUiHelper

/**
 * RecyclerView adapter rendering real Health Vault markdown/text records
 * in the Clinical Obsidian timeline card style.
 */
class VaultRecordAdapter(
    private val onItemClick: (VaultUiHelper.VaultRecordItem) -> Unit,
    private val onDeleteClick: (VaultUiHelper.VaultRecordItem) -> Unit
) : RecyclerView.Adapter<VaultRecordAdapter.VaultViewHolder>() {

    private var items: List<VaultUiHelper.VaultRecordItem> = emptyList()

    fun submitList(newItems: List<VaultUiHelper.VaultRecordItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VaultViewHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_vault_record, parent, false)
        return VaultViewHolder(view)
    }

    override fun onBindViewHolder(holder: VaultViewHolder, position: Int) {
        holder.bind(items[position], onItemClick, onDeleteClick)
    }

    override fun getItemCount(): Int = items.size

    class VaultViewHolder(itemView: View) : RecyclerView.ViewHolder(itemView) {
        private val tvTitle: TextView = itemView.findViewById(R.id.tv_vault_title)
        private val tvBadge: TextView = itemView.findViewById(R.id.tv_vault_badge)
        private val tvMeta: TextView = itemView.findViewById(R.id.tv_vault_meta)
        private val tvSummary: TextView = itemView.findViewById(R.id.tv_vault_summary)
        private val ivIcon: ImageView = itemView.findViewById(R.id.iv_vault_icon)
        private val btnDelete: ImageButton = itemView.findViewById(R.id.btn_vault_delete)

        fun bind(
            item: VaultUiHelper.VaultRecordItem,
            onItemClick: (VaultUiHelper.VaultRecordItem) -> Unit,
            onDeleteClick: (VaultUiHelper.VaultRecordItem) -> Unit
        ) {
            tvTitle.text = item.title
            tvMeta.text = "${item.modifiedLabel} · ${item.relativePath}"
            tvSummary.text = item.summary

            if (item.isInboxOrNew) {
                tvBadge.visibility = View.VISIBLE
                tvBadge.text = "New"
            } else {
                tvBadge.visibility = View.GONE
            }

            val (iconRes, tintRes) = when (item.category) {
                VaultUiHelper.VaultCategory.LABS -> R.drawable.ic_sym_biotech to R.color.obsidian_secondary
                VaultUiHelper.VaultCategory.RX -> R.drawable.ic_sym_description to R.color.obsidian_primary
                VaultUiHelper.VaultCategory.NOTES -> R.drawable.ic_sym_record_voice to R.color.obsidian_primary
                VaultUiHelper.VaultCategory.ALL -> R.drawable.ic_sym_folder_open to R.color.obsidian_on_surface_variant
            }
            ivIcon.setImageResource(iconRes)
            ivIcon.imageTintList = android.content.res.ColorStateList.valueOf(
                ContextCompat.getColor(itemView.context, tintRes)
            )

            itemView.setOnClickListener { onItemClick(item) }
            btnDelete.setOnClickListener { onDeleteClick(item) }
        }
    }
}
