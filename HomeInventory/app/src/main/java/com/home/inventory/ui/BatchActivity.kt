package com.home.inventory.ui

import android.app.DatePickerDialog
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.View
import android.view.inputmethod.InputMethodManager
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.shape.MaterialShapeDrawable
import com.google.android.material.shape.ShapeAppearanceModel
import com.google.android.material.snackbar.Snackbar
import com.home.inventory.R
import com.home.inventory.data.InventoryRepository
import com.home.inventory.data.Item
import com.home.inventory.data.OpOutcome
import com.home.inventory.data.Rules
import com.home.inventory.data.StockAction
import com.home.inventory.data.StockRules
import com.home.inventory.databinding.ActivityBatchBinding
import com.home.inventory.util.Formats
import com.home.inventory.util.applyInsetsPadding
import com.home.inventory.util.dp
import java.time.LocalDate

/**
 * 三个批量操作页共用：购入 / 消耗 / 盘点。
 * 每次进入从完整列表开始；每件物品独立保存，确认后停留在本页继续处理下一件。
 */
class BatchActivity : AppCompatActivity() {

    private lateinit var binding: ActivityBatchBinding
    private lateinit var repo: InventoryRepository
    private lateinit var adapter: ItemAdapter

    private var action: StockAction = StockAction.PURCHASE
    private var keyword: String = ""
    private var snackbar: Snackbar? = null

    private var panelItem: Item? = null
    private var input: String = ""
    private var purchaseDate: String = Formats.today()
    private var submitting = false
    private var queryToken = 0
    private var shoppingMode = false
    private var recentFirst = false

    private val addItemLauncher =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
            if (result.resultCode == RESULT_OK) {
                reload()
                val newId = result.data?.getLongExtra(AddItemActivity.EXTRA_NEW_ID, 0L) ?: 0L
                val newLedgerId = result.data?.getLongExtra(AddItemActivity.EXTRA_NEW_LEDGER_ID, 0L) ?: 0L
                val created = if (newId > 0) repo.getItem(newId) else null
                if (created != null) {
                    // 新增成功后同样提供一步撤销：撤销的是刚写入的那条「新增」流水
                    showSnackbar(
                        getString(R.string.added_snackbar, created.name, created.stock, created.unit),
                        undoItemId = newId,
                        undoLedgerId = newLedgerId
                    )
                }
            }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityBatchBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repo = InventoryRepository.get(this)
        action = parseAction()
        shoppingMode = intent.getBooleanExtra(EXTRA_SHOPPING, false)
        if (shoppingMode) action = StockAction.PURCHASE

        binding.toolbar.title = if (shoppingMode) getString(R.string.shopping_title) else action.label
        binding.toolbar.setNavigationOnClickListener { handleBack() }
        binding.content.applyInsetsPadding(top = true, horizontal = true)
        binding.rvItems.applyInsetsPadding(
            bottom = true,
            includeIme = true,
            extraBottom = resources.getDimensionPixelSize(R.dimen.list_bottom_space_small)
        )
        binding.panel.applyInsetsPadding(bottom = true, horizontal = true)
        stylePanel()

        // 新增物品入口只在购入页和盘点页提供
        binding.btnAddItem.visibility =
            if (action == StockAction.CONSUME || shoppingMode) View.GONE else View.VISIBLE
        binding.btnAddItem.isEnabled = false

        adapter = ItemAdapter(
            onCart = if (shoppingMode) { item ->
                if (repo.setShopping(item.id, false)) reload()
            } else null
        ) { item -> openPanel(item.id) }
        binding.rvItems.layoutManager = LinearLayoutManager(this)
        binding.rvItems.adapter = adapter
        binding.rvItems.setHasFixedSize(true)

        val restoredKeyword = savedInstanceState?.getString(KEY_KEYWORD)
        if (restoredKeyword != null) {
            keyword = restoredKeyword
            binding.etSearch.setText(keyword)
            binding.etSearch.setSelection(keyword.length)
        }
        binding.etSearch.doAfterTextChanged { text ->
            keyword = text?.toString() ?: ""
            reload()
        }

        binding.btnAddItem.setOnClickListener {
            val preset = binding.etSearch.text?.toString()?.trim().orEmpty()
            addItemLauncher.launch(AddItemActivity.intent(this, preset))
        }

        setupKeypad()
        binding.btnCancel.setOnClickListener { closePanel() }
        binding.btnConfirm.setOnClickListener { confirm() }
        binding.btnSort.setOnClickListener {
            recentFirst = !recentFirst
            reload()
        }
        binding.btnPanelUndo.setOnClickListener {
            panelItem?.let { confirmUndo(it.id, it.undoLedgerId ?: 0L) }
        }
        binding.btnDateChange.setOnClickListener { pickDate() }
        binding.scrim.setOnClickListener { closePanel() }

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        reload()

        // 页面重建后恢复正在处理的物品与已输入的数量
        val restoredItemId = savedInstanceState?.getLong(KEY_PANEL_ITEM, -1L) ?: -1L
        if (restoredItemId > 0 && repo.getItem(restoredItemId) != null) {
            openPanel(restoredItemId)
            input = savedInstanceState?.getString(KEY_INPUT).orEmpty()
            purchaseDate = savedInstanceState?.getString(KEY_PURCHASE_DATE) ?: Formats.today()
            renderPanel()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_KEYWORD, keyword)
        outState.putLong(KEY_PANEL_ITEM, panelItem?.id ?: -1L)
        outState.putString(KEY_INPUT, input)
        outState.putString(KEY_PURCHASE_DATE, purchaseDate)
    }

    private fun parseAction(): StockAction {
        val name = intent.getStringExtra(EXTRA_ACTION)
        return try {
            if (name != null) StockAction.valueOf(name) else StockAction.PURCHASE
        } catch (e: Exception) {
            StockAction.PURCHASE
        }
    }

    private fun stylePanel() {
        val corner = resources.getDimension(R.dimen.panel_corner)
        val shape = MaterialShapeDrawable(
            ShapeAppearanceModel.builder()
                .setTopLeftCornerSize(corner)
                .setTopRightCornerSize(corner)
                .build()
        )
        shape.fillColor = ColorStateList.valueOf(
            MaterialColors.getColor(binding.panel, com.google.android.material.R.attr.colorSurface)
        )
        shape.elevation = 12.dp.toFloat()
        binding.panel.background = shape
        // 小屏、横屏、分屏和大字体下，面板超过上限时内部滚动，确认按钮仍可达
        binding.panel.maxHeightPx = minOf(
            resources.getDimensionPixelSize(R.dimen.panel_max_height),
            (resources.displayMetrics.heightPixels * 0.88f).toInt()
        )
    }

    // ------------------------------------------------------------ 列表

    private fun reload() {
        val token = ++queryToken
        val kw = keyword
        repo.queryAsync(
            task = { repo.queryItems(kw, recent = recentFirst || shoppingMode, shoppingOnly = shoppingMode) },
            onResult = { list -> if (token == queryToken && !isDestroyed) applyList(list) },
            onError = {
                if (token != queryToken || isDestroyed) return@queryAsync
                binding.rvItems.visibility = View.GONE
                binding.tvHint.text = ""
                binding.tvEmpty.setText(R.string.error_read_failed)
                binding.tvEmpty.visibility = View.VISIBLE
                binding.btnAddItem.isEnabled = false
            }
        )
    }

    private fun applyList(list: List<Item>) {
        adapter.submitList(list)
        binding.btnAddItem.isEnabled = true
        binding.tvHint.text = if (shoppingMode) getString(R.string.shopping_hint, list.size) else getString(R.string.batch_hint_count, list.size)

        val empty = list.isEmpty()
        binding.tvEmpty.visibility = if (empty) View.VISIBLE else View.GONE
        binding.rvItems.visibility = if (empty) View.GONE else View.VISIBLE
        if (empty) {
            binding.tvEmpty.text = when {
                shoppingMode -> getString(R.string.shopping_empty)
                keyword.isNotBlank() -> getString(R.string.batch_empty_search, keyword.trim())
                action == StockAction.CONSUME -> getString(R.string.batch_empty_all_consume)
                else -> getString(R.string.batch_empty_all)
            }
        }
        binding.btnSort.visibility = if (shoppingMode) View.GONE else View.VISIBLE
        binding.btnSort.text = getString(if (recentFirst) R.string.sort_name else R.string.sort_recent)
    }

    // ------------------------------------------------------------ 输入面板

    private fun openPanel(itemId: Long) {
        val item = repo.getItem(itemId) ?: return
        snackbar?.dismiss()
        binding.panel.scrollTo(0, 0)
        panelItem = item
        input = ""
        submitting = false
        purchaseDate = Formats.today()

        binding.tvInputLabel.setText(
            when (action) {
                StockAction.PURCHASE -> R.string.panel_input_purchase
                StockAction.CONSUME -> R.string.panel_input_consume
                else -> R.string.panel_input_count
            }
        )
        binding.dateRow.visibility = if (action == StockAction.PURCHASE) View.VISIBLE else View.GONE
        // 每件物品只有一步撤销资格
        binding.btnPanelUndo.visibility = if (item.canUndo) View.VISIBLE else View.GONE

        hideKeyboard()
        binding.scrim.visibility = View.VISIBLE
        binding.panel.visibility = View.VISIBLE
        renderPanel()
    }

    private fun closePanel() {
        panelItem = null
        input = ""
        submitting = false
        binding.scrim.visibility = View.GONE
        binding.panel.visibility = View.GONE
    }

    private fun renderPanel() {
        val item = panelItem ?: return
        binding.tvPanelName.text = item.name
        binding.tvPanelStock.text = getString(R.string.panel_current_stock, item.stock, item.unit)
        binding.tvInputUnit.text = item.unit
        listOf(binding.btnPlus1, binding.btnPlus5, binding.btnPlus10).forEach {
            it.visibility = if (action == StockAction.COUNT) View.GONE else View.VISIBLE
        }
        binding.btnPlus1.setOnClickListener { addQuickAmount(1) }
        binding.btnPlus5.setOnClickListener { addQuickAmount(5) }
        binding.btnPlus10.setOnClickListener { addQuickAmount(10) }
        binding.tvDate.text = getString(R.string.panel_date, Formats.displayDate(purchaseDate))

        val hintColor = MaterialColors.getColor(
            binding.root,
            com.google.android.material.R.attr.colorOnSurfaceVariant
        )
        val errorColor = MaterialColors.getColor(
            binding.root,
            com.google.android.material.R.attr.colorError
        )
        val normalColor = MaterialColors.getColor(
            binding.root,
            com.google.android.material.R.attr.colorOnSurface
        )

        if (input.isEmpty()) {
            binding.tvInputValue.text = getString(R.string.panel_input_hint)
            binding.tvInputValue.setTextColor(hintColor)
        } else {
            binding.tvInputValue.text = input
            binding.tvInputValue.setTextColor(normalColor)
        }

        val amount = StockRules.parse(input)
        val problem = when {
            input.isEmpty() -> null
            amount == null -> StockRules.Problem.INVALID_INPUT
            action == StockAction.PURCHASE -> StockRules.checkPurchase(item.stock, amount)
            action == StockAction.CONSUME -> StockRules.checkConsume(item.stock, amount)
            else -> StockRules.checkCount(item.stock, amount)
        }

        var color = hintColor
        val text: String = when {
            input.isEmpty() -> when (action) {
                StockAction.PURCHASE -> getString(R.string.preview_purchase_empty)
                StockAction.CONSUME -> getString(R.string.preview_consume_empty)
                else -> getString(R.string.preview_count_empty)
            }

            problem == StockRules.Problem.NO_CHANGE -> getString(R.string.preview_count_same)

            problem != null -> {
                color = errorColor
                problemText(problem, item)
            }

            action == StockAction.PURCHASE -> getString(
                R.string.preview_purchase,
                item.stock,
                item.unit,
                item.stock + amount!!,
                item.unit
            )

            action == StockAction.CONSUME -> getString(
                R.string.preview_consume,
                item.stock,
                item.unit,
                item.stock - amount!!,
                item.unit
            )

            else -> getString(
                R.string.preview_count,
                item.stock,
                item.unit,
                amount!!,
                item.unit,
                Formats.signed(amount - item.stock)
            )
        }

        binding.tvPreview.text = text
        binding.tvPreview.setTextColor(color)
    }

    private fun problemText(problem: StockRules.Problem, item: Item): String = when (problem) {
        StockRules.Problem.INVALID_INPUT -> getString(R.string.error_quantity)
        StockRules.Problem.NOT_POSITIVE -> getString(R.string.error_positive)
        StockRules.Problem.OVERFLOW -> getString(R.string.error_overflow)
        StockRules.Problem.OVER_STOCK -> getString(R.string.error_over_consume, item.stock, item.unit)
        StockRules.Problem.NO_CHANGE -> getString(R.string.preview_count_same)
    }

    private fun setupKeypad() {
        val digits = listOf(
            binding.key1 to "1",
            binding.key2 to "2",
            binding.key3 to "3",
            binding.key4 to "4",
            binding.key5 to "5",
            binding.key6 to "6",
            binding.key7 to "7",
            binding.key8 to "8",
            binding.key9 to "9",
            binding.key0 to "0"
        )
        digits.forEach { (button, value) ->
            button.setOnClickListener { appendDigit(value) }
        }
        binding.keyClear.setOnClickListener {
            input = ""
            renderPanel()
        }
        binding.keyBack.setOnClickListener {
            input = input.dropLast(1)
            renderPanel()
        }
    }

    private fun appendDigit(digit: String) {
        // 让超限的第一个数字进入校验，避免按前九位提交错误的数量。
        if (input.length > Rules.MAX_DIGITS) return
        input = if (input == "0") digit else input + digit
        renderPanel()
    }

    private fun addQuickAmount(amount: Int) {
        val current = input.toLongOrNull() ?: 0L
        val updated = current + amount
        if (updated <= Rules.MAX_QTY) {
            input = updated.toString()
            renderPanel()
        }
    }

    private fun pickDate() {
        val current = try {
            LocalDate.parse(purchaseDate)
        } catch (e: Exception) {
            LocalDate.now()
        }
        DatePickerDialog(
            this,
            { _, year, month, dayOfMonth ->
                purchaseDate = Formats.dateOf(year, month + 1, dayOfMonth)
                renderPanel()
            },
            current.year,
            current.monthValue - 1,
            current.dayOfMonth
        ).show()
    }

    private fun showPanelError(message: String) {
        binding.tvPreview.text = message
        binding.tvPreview.setTextColor(
            MaterialColors.getColor(binding.root, com.google.android.material.R.attr.colorError)
        )
    }

    // ------------------------------------------------------------ 确认与撤销

    private fun confirm() {
        if (submitting) return
        val item = panelItem ?: return

        if (input.isEmpty()) {
            showPanelError(getString(R.string.error_enter_quantity))
            return
        }
        val amount = StockRules.parse(input)
        if (amount == null) {
            showPanelError(getString(R.string.error_quantity))
            return
        }

        // 先按业务规则校验，再写库；输入有误时保留输入与面板
        val problem = when (action) {
            StockAction.PURCHASE -> StockRules.checkPurchase(item.stock, amount)
            StockAction.CONSUME -> StockRules.checkConsume(item.stock, amount)
            else -> StockRules.checkCount(item.stock, amount)
        }
        if (problem != null && problem != StockRules.Problem.NO_CHANGE) {
            showPanelError(problemText(problem, item))
            return
        }

        submitting = true
        binding.btnConfirm.isEnabled = false
        val outcome: OpOutcome = try {
            when (action) {
                StockAction.PURCHASE -> repo.purchase(item.id, amount, purchaseDate)
                StockAction.CONSUME -> repo.consume(item.id, amount, Formats.today())
                StockAction.COUNT -> repo.count(item.id, amount, Formats.today())
                StockAction.ADD -> OpOutcome(false, getString(R.string.error_save_failed))
            }
        } catch (e: Exception) {
            OpOutcome(false, getString(R.string.error_save_failed))
        }
        submitting = false
        binding.btnConfirm.isEnabled = true

        if (outcome.success || outcome.skipped) {
            closePanel()
            keyword = ""
            binding.etSearch.setText("")
            binding.etSearch.requestFocus()
            binding.etSearch.post {
                getSystemService(InputMethodManager::class.java)?.showSoftInput(binding.etSearch, InputMethodManager.SHOW_IMPLICIT)
            }
            reload()
            // 撤销按钮锁定刚写入的那一条流水，后续操作不会顶掉它
            showSnackbar(
                outcome.message,
                undoItemId = if (outcome.success) item.id else null,
                undoLedgerId = outcome.ledgerId
            )
        } else {
            // 写入失败：保留输入供重试
            showPanelError(outcome.message)
        }
    }

    private fun confirmUndo(itemId: Long, ledgerId: Long) {
        if (ledgerId <= 0) {
            showSnackbar(getString(R.string.undo_none))
            return
        }
        val preview = repo.undoPreview(itemId)
        if (!preview.available || preview.ledgerId != ledgerId) {
            showSnackbar(getString(R.string.undo_none))
            return
        }
        MaterialAlertDialogBuilder(this)
            .setTitle(preview.title)
            .setMessage(preview.detail)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_undo) { _, _ -> performUndo(itemId, ledgerId) }
            .show()
    }

    private fun performUndo(itemId: Long, ledgerId: Long) {
        val outcome = repo.undo(itemId, ledgerId)
        if (outcome.success && panelItem?.id == itemId) closePanel()
        reload()
        showSnackbar(outcome.message)
    }

    private fun showSnackbar(message: String, undoItemId: Long? = null, undoLedgerId: Long = 0L) {
        val bar = Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
        if (undoItemId != null && undoLedgerId > 0) {
            bar.setAction(R.string.action_undo) { confirmUndo(undoItemId, undoLedgerId) }
        }
        snackbar = bar
        bar.show()
    }

    private fun handleBack() {
        if (panelItem != null) {
            closePanel()
        } else {
            finish()
        }
    }

    private fun hideKeyboard() {
        val manager = getSystemService(InputMethodManager::class.java)
        manager?.hideSoftInputFromWindow(binding.etSearch.windowToken, 0)
        binding.etSearch.clearFocus()
    }

    companion object {
        private const val EXTRA_ACTION = "action"
        private const val KEY_KEYWORD = "keyword"
        private const val KEY_PANEL_ITEM = "panel_item"
        private const val KEY_INPUT = "input"
        private const val KEY_PURCHASE_DATE = "purchase_date"
        private const val EXTRA_SHOPPING = "shopping_mode"

        fun intent(context: Context, action: StockAction): Intent =
            Intent(context, BatchActivity::class.java).putExtra(EXTRA_ACTION, action.name)

        fun shoppingIntent(context: Context): Intent =
            Intent(context, BatchActivity::class.java).putExtra(EXTRA_SHOPPING, true)
    }
}
