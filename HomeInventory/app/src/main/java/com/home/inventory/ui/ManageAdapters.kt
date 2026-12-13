package com.home.inventory.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.home.inventory.R
import com.home.inventory.data.Category
import com.home.inventory.data.Item
import com.home.inventory.data.Rules
import com.home.inventory.databinding.ManageCategoryHeaderBinding
import com.home.inventory.databinding.ManageCategoryRowBinding
import com.home.inventory.databinding.ManageItemRowBinding

/** 管理页「物品资料」列表：只改资料，库存调整走批量页 */
class ManageItemAdapter(
    private val onEdit: (Item) -> Unit,
    private val onDelete: (Item) -> Unit
) : ListAdapter<Item, ManageItemAdapter.Holder>(ItemDiff) {

    class Holder(val binding: ManageItemRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val binding = ManageItemRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return Holder(binding)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        holder.binding.tvName.text = item.name
        holder.binding.tvSub.text = item.subText
        holder.binding.tvStock.text = item.stockText
        holder.binding.root.setOnClickListener { onEdit(item) }
        holder.binding.btnEdit.setOnClickListener { onEdit(item) }
        holder.binding.btnDelete.setOnClickListener { onDelete(item) }
    }
}

/** 管理页「分类」列表：一级固定为食蔬、日用品，分组内是二级分类 */
class ManageCategoryAdapter(
    private val onAdd: (String) -> Unit,
    private val onEdit: (Category) -> Unit,
    private val onDelete: (Category) -> Unit
) : ListAdapter<ManageCategoryAdapter.Row, RecyclerView.ViewHolder>(object : DiffUtil.ItemCallback<ManageCategoryAdapter.Row>() {
    override fun areItemsTheSame(oldItem: Row, newItem: Row) = oldItem.key == newItem.key
    override fun areContentsTheSame(oldItem: Row, newItem: Row) = oldItem == newItem
}) {

    sealed class Row {
        data class Header(val parent: String) : Row()
        data class Cat(val category: Category) : Row()

        val key: String
            get() = when (this) {
                is Header -> "H:$parent"
                is Cat -> "C:${category.id}"
            }
    }

    fun submit(categories: List<Category>) {
        val list = mutableListOf<Row>()
        Rules.LEVELS.forEach { parent ->
            list.add(Row.Header(parent))
            categories.filter { it.parent == parent }.forEach { list.add(Row.Cat(it)) }
        }
        submitList(list)
    }

    class HeaderHolder(val binding: ManageCategoryHeaderBinding) :
        RecyclerView.ViewHolder(binding.root)

    class CatHolder(val binding: ManageCategoryRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int =
        if (getItem(position) is Row.Header) TYPE_HEADER else TYPE_CAT

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(ManageCategoryHeaderBinding.inflate(inflater, parent, false))
        } else {
            CatHolder(ManageCategoryRowBinding.inflate(inflater, parent, false))
        }
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        when (val row = getItem(position)) {
            is Row.Header -> {
                val binding = (holder as HeaderHolder).binding
                binding.tvParent.text = row.parent
                binding.btnAdd.setOnClickListener { onAdd(row.parent) }
            }

            is Row.Cat -> {
                val binding = (holder as CatHolder).binding
                binding.tvName.text = row.category.name
                binding.tvCount.text = binding.root.context.getString(
                    R.string.category_item_count,
                    row.category.itemCount
                )
                binding.root.setOnClickListener { onEdit(row.category) }
                binding.btnEdit.setOnClickListener { onEdit(row.category) }
                binding.btnDelete.setOnClickListener { onDelete(row.category) }
            }
        }
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_CAT = 1
    }
}
