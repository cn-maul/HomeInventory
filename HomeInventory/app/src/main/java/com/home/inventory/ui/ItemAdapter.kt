package com.home.inventory.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.home.inventory.R
import com.home.inventory.data.Item
import com.home.inventory.databinding.ItemRowBinding

internal object ItemDiff : DiffUtil.ItemCallback<Item>() {
    override fun areItemsTheSame(oldItem: Item, newItem: Item) = oldItem.id == newItem.id
    override fun areContentsTheSame(oldItem: Item, newItem: Item) = oldItem == newItem
}

/** 首页和批量页由 ListAdapter 共用后台差异计算线程。 */
class ItemAdapter(
    private val onCart: ((Item) -> Unit)? = null,
    private val onClick: (Item) -> Unit
) : ListAdapter<Item, ItemAdapter.Holder>(ItemDiff) {

    class Holder(val binding: ItemRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        holder.binding.tvName.text = item.name
        val category = item.categoryName ?: item.categoryText
        holder.binding.tvSub.text = listOf(category, item.location).filter { it.isNotBlank() }.joinToString(" · ")
        holder.binding.btnCart.apply {
            visibility = if (onCart != null && (item.isZero || item.shopping)) View.VISIBLE else View.GONE
            setImageResource(if (item.shopping) R.drawable.ic_remove else R.drawable.ic_cart)
            contentDescription = context.getString(if (item.shopping) R.string.shopping_remove else R.string.shopping_add)
            setOnClickListener { onCart?.invoke(item) }
        }
        holder.binding.tvStock.text = item.stockText

        val errorColor = MaterialColors.getColor(
            holder.binding.root,
            com.google.android.material.R.attr.colorError
        )
        val normalColor = MaterialColors.getColor(
            holder.binding.root,
            com.google.android.material.R.attr.colorOnSurface
        )
        holder.binding.tvStock.setTextColor(if (item.isZero) errorColor else normalColor)
        holder.binding.root.setOnClickListener { onClick(item) }
    }
}
