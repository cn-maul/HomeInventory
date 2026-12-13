package com.home.inventory.ui

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.Parcelable
import android.view.View
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.widget.doAfterTextChanged
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.SimpleItemAnimator
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.home.inventory.InventoryApp
import com.home.inventory.R
import com.home.inventory.data.Category
import com.home.inventory.data.InventoryRepository
import com.home.inventory.data.Item
import com.home.inventory.data.Rules
import com.home.inventory.data.StockAction
import com.home.inventory.databinding.ActivityMainBinding
import com.home.inventory.util.applyInsetsMarginBottom
import com.home.inventory.util.applyInsetsPadding

/** 首页：搜索 + 分类筛选 + 库存列表；右下角 ＋ 展开购入 / 消耗 / 盘点 */
class MainActivity : AppCompatActivity() {

    private lateinit var binding: ActivityMainBinding
    private lateinit var repo: InventoryRepository
    private lateinit var adapter: ItemAdapter
    private lateinit var layoutManager: LinearLayoutManager

    private var query: String = ""
    private var level1: String? = null
    private var categoryId: Long? = null
    private var level1Chips: List<Chip> = emptyList()

    private var pendingScrollState: Parcelable? = null
    private val collapseFab = object : OnBackPressedCallback(false) {
        override fun handleOnBackPressed() = setFabExpanded(false)
    }
    private var queryToken = 0
    private var refreshPending = false
    private var zeroOnly = false

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT != Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            Toast.makeText(this, R.string.unsupported_android, Toast.LENGTH_LONG).show()
            finish()
            return
        }
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repo = InventoryRepository.get(this)

        if (savedInstanceState != null) {
            query = savedInstanceState.getString(KEY_QUERY) ?: ""
            zeroOnly = savedInstanceState.getBoolean(KEY_ZERO)
            level1 = savedInstanceState.getString(KEY_LEVEL1)
            val savedCategory = savedInstanceState.getLong(KEY_CATEGORY_ID, -1L)
            categoryId = if (savedCategory > 0) savedCategory else null
            pendingScrollState = savedInstanceState.getParcelable(KEY_SCROLL, Parcelable::class.java)
        }

        layoutManager = LinearLayoutManager(this)
        adapter = ItemAdapter(onCart = { item ->
            if (toggleShopping(repo, item)) reload()
        }) { item -> startActivity(DetailActivity.intent(this, item.id)) }
        binding.rvItems.layoutManager = layoutManager
        binding.rvItems.adapter = adapter
        binding.rvItems.setHasFixedSize(true)
        (binding.rvItems.itemAnimator as? SimpleItemAnimator)?.supportsChangeAnimations = false

        binding.header.applyInsetsPadding(top = true, horizontal = true)
        binding.rvItems.applyInsetsPadding(
            bottom = true,
            includeIme = true,
            extraBottom = resources.getDimensionPixelSize(R.dimen.list_bottom_space),
            horizontal = true
        )
        binding.fabContainer.applyInsetsMarginBottom()

        binding.toolbar.setOnMenuItemClickListener { menuItem ->
            when (menuItem.itemId) {
                R.id.menu_manage -> startActivity(Intent(this, ManageActivity::class.java))
                R.id.menu_shopping -> startActivity(BatchActivity.shoppingIntent(this))
                R.id.menu_theme -> chooseTheme()
                R.id.menu_backup -> startActivity(Intent(this, BackupActivity::class.java))
                else -> return@setOnMenuItemClickListener false
            }
            true
        }
        binding.btnZero.setOnClickListener {
            zeroOnly = !zeroOnly
            reload()
        }

        binding.etSearch.setText(query)
        binding.etSearch.setSelection(query.length)
        binding.etSearch.doAfterTextChanged { text ->
            query = text?.toString() ?: ""
            reload()
        }

        buildLevel1Chips()
        setupFab()
    }

    override fun onResume() {
        super.onResume()
        // 管理页或批量页可能增删改过二级分类：先校验筛选，再查物品
        reload(refreshCategories = true)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_QUERY, query)
        outState.putBoolean(KEY_ZERO, zeroOnly)
        outState.putString(KEY_LEVEL1, level1)
        outState.putLong(KEY_CATEGORY_ID, categoryId ?: -1L)
        outState.putParcelable(KEY_SCROLL, layoutManager.onSaveInstanceState())
    }

    private fun chooseTheme() {
        val app = application as InventoryApp
        val modes = listOf(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM, AppCompatDelegate.MODE_NIGHT_NO,
            AppCompatDelegate.MODE_NIGHT_YES)
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.theme_title)
            .setSingleChoiceItems(R.array.theme_choices, modes.indexOf(app.themeMode)) { dialog, index ->
                dialog.dismiss()
                app.themeMode = modes[index]
            }.show()
    }

    // ------------------------------------------------------------ 筛选

    private fun buildLevel1Chips() {
        val group = binding.cgLevel1
        group.isSingleSelection = true
        group.isSelectionRequired = true

        val entries = listOf(null, Rules.LEVEL_FOOD, Rules.LEVEL_DAILY)
        level1Chips = entries.map { value ->
            val chip = layoutInflater.inflate(R.layout.chip_filter, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = value ?: getString(R.string.filter_all)
            chip.tag = value
            group.addView(chip)
            chip
        }

        val target = level1Chips.firstOrNull { it.tag == level1 } ?: level1Chips.first()
        target.isChecked = true
        level1 = target.tag as? String

        group.setOnCheckedStateChangeListener { _, checkedIds ->
            val chip = checkedIds.firstOrNull()?.let { group.findViewById<Chip>(it) }
            val newLevel = chip?.tag as? String
            if (newLevel == level1) return@setOnCheckedStateChangeListener
            level1 = newLevel
            categoryId = null
            binding.hsLevel2.visibility = View.GONE
            reload(refreshCategories = true)
        }
    }

    private fun rebuildLevel2Chips(categories: List<Category>) {
        val group = binding.cgLevel2
        group.setOnCheckedStateChangeListener(null)
        group.removeAllViews()

        val parent = level1
        if (parent == null) {
            binding.hsLevel2.visibility = View.GONE
            categoryId = null
            return
        }

        binding.hsLevel2.visibility = View.VISIBLE
        group.isSingleSelection = true
        group.isSelectionRequired = true

        val chips = mutableListOf<Chip>()
        val allChip = layoutInflater.inflate(R.layout.chip_filter, group, false) as Chip
        allChip.id = View.generateViewId()
        allChip.text = getString(R.string.filter_all)
        allChip.tag = null
        group.addView(allChip)
        chips.add(allChip)

        categories.forEach { category ->
            val chip = layoutInflater.inflate(R.layout.chip_filter, group, false) as Chip
            chip.id = View.generateViewId()
            chip.text = category.name
            chip.tag = category.id
            group.addView(chip)
            chips.add(chip)
        }

        val target = chips.firstOrNull { it.tag == categoryId } ?: chips.first()
        target.isChecked = true
        categoryId = target.tag as? Long

        group.setOnCheckedStateChangeListener { _, checkedIds ->
            val chip = checkedIds.firstOrNull()?.let { group.findViewById<Chip>(it) }
            categoryId = chip?.tag as? Long
            reload()
        }
    }

    // ------------------------------------------------------------ 列表

    /** 查询、排序和差异计算都在后台线程；令牌保证旧结果不会覆盖新结果 */
    private fun reload(refreshCategories: Boolean = false) {
        if (refreshCategories) refreshPending = true
        val token = ++queryToken
        val keyword = query
        val level = level1
        val category = categoryId
        val refresh = refreshPending
        repo.queryAsync(
            task = {
                val categories = if (refresh && level != null) repo.categories(level) else emptyList()
                val selected = category?.takeIf { !refresh || categories.any { it.id == category } }
                repo.queryItems(keyword, level, selected) to categories
            },
            onResult = { (list, categories) ->
                if (token != queryToken || isDestroyed) return@queryAsync
                if (refresh) {
                    refreshPending = false
                    rebuildLevel2Chips(categories)
                }
                applyList(list)
            },
            onError = {
                if (token != queryToken || isDestroyed) return@queryAsync
                binding.tvCount.text = ""
                binding.btnZero.visibility = View.GONE
                binding.rvItems.visibility = View.GONE
                binding.tvEmpty.setText(R.string.error_read_failed)
                binding.tvEmpty.visibility = View.VISIBLE
            }
        )
    }

    private fun applyList(all: List<Item>) {
        val list = if (zeroOnly) all.filter { it.isZero } else all
        adapter.submitList(list) { restoreScrollIfPending() }
        val zeroCount = all.count { it.isZero }
        binding.tvCount.text = getString(R.string.count_plain, all.size)
        binding.btnZero.visibility = if (zeroOnly || zeroCount > 0) View.VISIBLE else View.GONE
        binding.btnZero.text = getString(if (zeroOnly) R.string.zero_active else R.string.zero_count, zeroCount)
        binding.tvEmpty.setText(if (!zeroOnly && query.isBlank() && level1 == null) R.string.empty_home else R.string.empty_filtered)
        binding.tvEmpty.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        binding.rvItems.visibility = if (list.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun restoreScrollIfPending() {
        val state = pendingScrollState ?: return
        pendingScrollState = null
        binding.rvItems.post { layoutManager.onRestoreInstanceState(state) }
    }

    // ------------------------------------------------------------ ＋ 菜单

    private fun setupFab() {
        binding.fabMain.setOnClickListener { setFabExpanded(!collapseFab.isEnabled) }
        binding.fabScrim.setOnClickListener { setFabExpanded(false) }
        binding.fabPurchase.setOnClickListener { openBatch(StockAction.PURCHASE) }
        binding.fabConsume.setOnClickListener { openBatch(StockAction.CONSUME) }
        binding.fabCount.setOnClickListener { openBatch(StockAction.COUNT) }

        onBackPressedDispatcher.addCallback(this, collapseFab)
    }

    private fun setFabExpanded(expanded: Boolean) {
        collapseFab.isEnabled = expanded
        binding.fabScrim.visibility = if (expanded) View.VISIBLE else View.GONE
        val buttons = listOf(binding.fabPurchase, binding.fabConsume, binding.fabCount)
        if (expanded) {
            buttons.forEachIndexed { index, button ->
                button.visibility = View.VISIBLE
                button.alpha = 0f
                button.translationY = 24f
                button.animate()
                    .alpha(1f)
                    .translationY(0f)
                    .setStartDelay(index * 30L)
                    .setDuration(160L)
                    .start()
            }
        } else {
            buttons.forEach { button ->
                button.animate().cancel()
                button.visibility = View.GONE
            }
        }
        binding.fabMain.animate().rotation(if (expanded) 45f else 0f).setDuration(160L).start()
    }

    private fun openBatch(action: StockAction) {
        setFabExpanded(false)
        startActivity(BatchActivity.intent(this, action))
    }

    companion object {
        private const val KEY_QUERY = "query"
        private const val KEY_ZERO = "zero_only"
        private const val KEY_LEVEL1 = "level1"
        private const val KEY_CATEGORY_ID = "category_id"
        private const val KEY_SCROLL = "scroll"
    }
}
