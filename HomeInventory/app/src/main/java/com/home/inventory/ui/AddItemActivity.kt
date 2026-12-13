package com.home.inventory.ui

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.View
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import com.home.inventory.R
import com.home.inventory.data.InventoryRepository
import com.home.inventory.data.Rules
import com.home.inventory.data.StockRules
import com.home.inventory.databinding.ActivityAddItemBinding
import com.home.inventory.util.Formats
import com.home.inventory.util.applyInsetsPadding
import java.time.LocalDate

/**
 * 首次录入物品：可直接填家中现有数量，历史只写一条「新增」。
 * 从购入页和盘点页的「新增物品」进入，搜索词自动带入名称。
 */
class AddItemActivity : AppCompatActivity() {

    private lateinit var binding: ActivityAddItemBinding
    private lateinit var repo: InventoryRepository
    private lateinit var picker: CategoryPicker

    private var purchaseDate: String? = null
    private var saving = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityAddItemBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repo = InventoryRepository.get(this)
        repo.suggestions().let { (units, locations) ->
            binding.etUnit.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, units))
            binding.etLocation.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, locations))
        }

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.applyInsetsPadding(top = true, horizontal = true)
        binding.scroll.applyInsetsPadding(bottom = true, includeIme = true, horizontal = true)
        // 只提示输入法显示数字键盘。保留粘贴的原文，避免把 1.5 或 -5 过滤成 15 或 5。
        binding.etQuantity.setRawInputType(InputType.TYPE_CLASS_NUMBER)

        // 页面重建后恢复已填内容：文本框由系统恢复，这里恢复分类与日期
        val restoredLevel1 = savedInstanceState?.getString(KEY_LEVEL1)
        val restoredCategoryId = savedInstanceState?.getLong(KEY_CATEGORY_ID, -1L) ?: -1L
        purchaseDate = savedInstanceState?.getString(KEY_PURCHASE_DATE)

        picker = CategoryPicker(
            activity = this,
            repo = repo,
            toggle = binding.toggleLevel1,
            chipScroll = binding.hsLevel2,
            chipGroup = binding.cgLevel2,
            newButton = binding.btnNewCategory,
            initialLevel1 = restoredLevel1 ?: Rules.LEVEL_FOOD,
            initialCategoryId = if (restoredCategoryId > 0) restoredCategoryId else null
        )

        if (savedInstanceState == null) {
            binding.etName.setText(intent.getStringExtra(EXTRA_NAME).orEmpty())
        } else {
            binding.etName.setText(savedInstanceState.getString(KEY_NAME).orEmpty())
            binding.etUnit.setText(savedInstanceState.getString(KEY_UNIT).orEmpty())
            binding.etLocation.setText(savedInstanceState.getString(KEY_LOCATION).orEmpty())
            binding.etQuantity.setText(savedInstanceState.getString(KEY_QUANTITY).orEmpty())
        }

        binding.btnDatePick.setOnClickListener { pickDate() }
        binding.btnDateClear.setOnClickListener {
            purchaseDate = null
            renderDate()
        }
        binding.btnSave.setOnClickListener { save() }
        renderDate()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_NAME, binding.etName.text?.toString().orEmpty())
        outState.putString(KEY_UNIT, binding.etUnit.text?.toString().orEmpty())
        outState.putString(KEY_LOCATION, binding.etLocation.text?.toString().orEmpty())
        outState.putString(KEY_QUANTITY, binding.etQuantity.text?.toString().orEmpty())
        outState.putString(KEY_LEVEL1, picker.level1)
        outState.putLong(KEY_CATEGORY_ID, picker.categoryId ?: -1L)
        outState.putString(KEY_PURCHASE_DATE, purchaseDate)
    }

    private fun renderDate() {
        binding.tvDate.text = getString(R.string.panel_date, Formats.displayDate(purchaseDate))
        binding.btnDateClear.visibility = if (purchaseDate == null) View.GONE else View.VISIBLE
    }

    private fun pickDate() {
        val current = try {
            purchaseDate?.let { LocalDate.parse(it) } ?: LocalDate.now()
        } catch (e: Exception) {
            LocalDate.now()
        }
        DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                purchaseDate = Formats.dateOf(year, month + 1, dayOfMonth)
                renderDate()
            },
            current.year,
            current.monthValue - 1,
            current.dayOfMonth
        ).show()
    }

    private fun save() {
        if (saving) return

        binding.tilName.error = null
        binding.tilUnit.error = null
        binding.tilQuantity.error = null
        binding.tvError.visibility = View.GONE

        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val unit = binding.etUnit.text?.toString()?.trim().orEmpty()
        val location = binding.etLocation.text?.toString()?.trim().orEmpty()
        val quantityText = binding.etQuantity.text?.toString()?.trim().orEmpty()

        if (name.isEmpty()) {
            binding.tilName.error = getString(R.string.error_required)
            return
        }
        if (!picker.requireSelection()) {
            showError(getString(R.string.error_need_category))
            return
        }
        if (unit.isEmpty()) {
            binding.tilUnit.error = getString(R.string.error_required)
            return
        }
        val quantity = StockRules.parse(quantityText)
        if (quantity == null || StockRules.checkInitial(quantity) != null) {
            binding.tilQuantity.error = getString(R.string.error_quantity)
            return
        }

        saving = true
        binding.btnSave.isEnabled = false
        val outcome = repo.addItem(
            name = name,
            categoryId = picker.categoryId,
            unit = unit,
            location = location,
            initial = quantity,
            purchaseDate = purchaseDate
        )
        saving = false
        binding.btnSave.isEnabled = true

        if (!outcome.success) {
            showError(outcome.message)
            return
        }
        setResult(
            RESULT_OK,
            Intent()
                .putExtra(EXTRA_NEW_ID, outcome.itemId)
                .putExtra(EXTRA_NEW_LEDGER_ID, outcome.ledgerId)
        )
        finish()
    }

    private fun showError(message: String) {
        binding.tvError.text = message
        binding.tvError.visibility = View.VISIBLE
    }

    companion object {
        const val EXTRA_NEW_ID = "new_item_id"
        const val EXTRA_NEW_LEDGER_ID = "new_ledger_id"
        private const val EXTRA_NAME = "initial_name"

        private const val KEY_NAME = "name"
        private const val KEY_UNIT = "unit"
        private const val KEY_LOCATION = "location"
        private const val KEY_QUANTITY = "quantity"
        private const val KEY_LEVEL1 = "level1"
        private const val KEY_CATEGORY_ID = "category_id"
        private const val KEY_PURCHASE_DATE = "purchase_date"

        fun intent(context: Context, name: String): Intent =
            Intent(context, AddItemActivity::class.java).putExtra(EXTRA_NAME, name)
    }
}
