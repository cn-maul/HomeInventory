package com.home.inventory.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import com.home.inventory.R
import com.home.inventory.data.Item
import com.home.inventory.data.LedgerRow
import com.home.inventory.databinding.ItemDetailHeaderBinding
import com.home.inventory.databinding.ItemLedgerBinding
import com.home.inventory.util.Formats

/**
 * 详情页：第 0 项是资料与表头，其后按需渲染历史行。
 * 历史很长时只创建可见行，避免一次性 inflate 全部记录。
 */
class DetailAdapter(private val item: Item, private val rows: List<LedgerRow>) :
    RecyclerView.Adapter<RecyclerView.ViewHolder>() {

    class HeaderHolder(val binding: ItemDetailHeaderBinding) : RecyclerView.ViewHolder(binding.root)

    class RowHolder(val binding: ItemLedgerBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int): Int = if (position == 0) TYPE_HEADER else TYPE_ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == TYPE_HEADER) {
            HeaderHolder(ItemDetailHeaderBinding.inflate(inflater, parent, false))
        } else {
            RowHolder(ItemLedgerBinding.inflate(inflater, parent, false))
        }
    }

    override fun getItemCount(): Int = rows.size + 1

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        if (position == 0) {
            bindHeader((holder as HeaderHolder).binding)
        } else {
            bindRow((holder as RowHolder).binding, rows[position - 1])
        }
    }

    private fun bindHeader(binding: ItemDetailHeaderBinding) {
        val context = binding.root.context
        binding.tvName.text = item.name
        binding.tvStock.text = context.getString(R.string.number_plain, item.stock)
        binding.tvStockUnit.text = item.unit
        binding.tvStock.setTextColor(
            MaterialColors.getColor(
                binding.tvStock,
                if (item.isZero) {
                    com.google.android.material.R.attr.colorError
                } else {
                    com.google.android.material.R.attr.colorOnSurface
                }
            )
        )
        binding.tvCategory.text = item.categoryText
        binding.tvUnit.text = item.unit
        binding.tvLocation.text = item.location.ifBlank { context.getString(R.string.value_unfilled) }
        binding.tvPurchaseDate.text = Formats.displayDate(item.purchaseDate)

        val hasRows = rows.isNotEmpty()
        binding.llHistoryHeader.visibility = if (hasRows) View.VISIBLE else View.GONE
        binding.tvNoHistory.visibility = if (hasRows) View.GONE else View.VISIBLE
    }

    private fun bindRow(binding: ItemLedgerBinding, row: LedgerRow) {
        val context = binding.root.context
        binding.tvDate.text = Formats.displayDate(row.bizDate)
        binding.tvAction.text = row.action.label
        binding.tvDelta.text = Formats.signed(row.delta)
        binding.tvRemain.text = context.getString(R.string.number_plain, row.remain)
    }

    companion object {
        private const val TYPE_HEADER = 0
        private const val TYPE_ROW = 1
    }
}
