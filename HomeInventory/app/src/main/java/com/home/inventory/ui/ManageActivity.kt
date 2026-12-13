package com.home.inventory.ui

import android.os.Bundle
import android.view.View
import android.widget.ArrayAdapter
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.tabs.TabLayout
import com.home.inventory.R
import com.home.inventory.data.Category
import com.home.inventory.data.InventoryRepository
import com.home.inventory.data.Item
import com.home.inventory.databinding.ActivityManageBinding
import com.home.inventory.databinding.DialogEditItemBinding
import com.home.inventory.util.applyInsetsPadding

/**
 * 物品与分类管理：更正名称、分类、单位、存放位置等资料；
 * 库存调整统一走批量页。分类可增删改，删除在用分类前先转移物品。
 */
class ManageActivity : AppCompatActivity() {

    private lateinit var binding: ActivityManageBinding
    private lateinit var repo: InventoryRepository
    private lateinit var itemAdapter: ManageItemAdapter
    private lateinit var categoryAdapter: ManageCategoryAdapter

    private var currentTab = TAB_ITEMS
    private var loadToken = 0
    private var newItemId: Long? = null
    private val addItem = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            newItemId = result.data?.getLongExtra(AddItemActivity.EXTRA_NEW_ID, 0L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityManageBinding.inflate(layoutInflater)
        setContentView(binding.root)
        repo = InventoryRepository.get(this)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.applyInsetsPadding(top = true, horizontal = true)
        binding.tabLayout.applyInsetsPadding(horizontal = true)
        binding.btnAddItem.setOnClickListener {
            addItem.launch(AddItemActivity.intent(this, ""))
        }
        binding.rvItems.applyInsetsPadding(bottom = true, includeIme = true, horizontal = true)
        binding.rvCategories.applyInsetsPadding(bottom = true, includeIme = true, horizontal = true)

        itemAdapter = ManageItemAdapter(
            onEdit = { item -> showEditItemDialog(item) },
            onDelete = { item -> confirmDeleteItem(item) }
        )
        categoryAdapter = ManageCategoryAdapter(
            onAdd = { parent -> promptAddCategory(parent) },
            onEdit = { category -> promptRenameCategory(category) },
            onDelete = { category -> confirmDeleteCategory(category) }
        )
        binding.rvItems.layoutManager = LinearLayoutManager(this)
        binding.rvItems.adapter = itemAdapter
        binding.rvCategories.layoutManager = LinearLayoutManager(this)
        binding.rvCategories.adapter = categoryAdapter

        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_items))
        binding.tabLayout.addTab(binding.tabLayout.newTab().setText(R.string.tab_categories))
        binding.tabLayout.addOnTabSelectedListener(object : TabLayout.OnTabSelectedListener {
            override fun onTabSelected(tab: TabLayout.Tab) {
                currentTab = tab.position
                applyTab()
            }

            override fun onTabUnselected(tab: TabLayout.Tab) = Unit

            override fun onTabReselected(tab: TabLayout.Tab) = Unit
        })

        applyTab()
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun applyTab() {
        binding.rvItems.visibility = if (currentTab == TAB_ITEMS) View.VISIBLE else View.GONE
        binding.btnAddItem.visibility = binding.rvItems.visibility
        binding.rvCategories.visibility =
            if (currentTab == TAB_CATEGORIES) View.VISIBLE else View.GONE
    }

    private fun load() {
        val token = ++loadToken
        repo.queryAsync(
            task = { repo.queryItems() to repo.categories() },
            onResult = { (items, categories) ->
                if (token != loadToken || isDestroyed) return@queryAsync
                binding.btnAddItem.isEnabled = true
                itemAdapter.submitList(items) {
                    if (token != loadToken || isDestroyed) return@submitList
                    val id = newItemId ?: return@submitList
                    newItemId = null
                    val position = items.indexOfFirst { it.id == id }
                    if (position >= 0) binding.rvItems.scrollToPosition(position)
                }
                categoryAdapter.submit(categories)
            },
            onError = {
                if (token == loadToken && !isDestroyed) toast(getString(R.string.error_read_failed))
            }
        )
    }

    private fun toast(message: String) {
        Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG).show()
    }

    // ------------------------------------------------------------ 物品资料

    private fun showEditItemDialog(item: Item) {
        val dialogBinding = DialogEditItemBinding.inflate(layoutInflater)
        repo.suggestions().let { (units, locations) ->
            dialogBinding.etUnit.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, units))
            dialogBinding.etLocation.setAdapter(ArrayAdapter(this, android.R.layout.simple_list_item_1, locations))
        }
        dialogBinding.etName.setText(item.name)
        dialogBinding.etUnit.setText(item.unit)
        dialogBinding.etLocation.setText(item.location)

        val picker = CategoryPicker(
            activity = this,
            repo = repo,
            toggle = dialogBinding.toggleLevel1,
            chipScroll = dialogBinding.hsLevel2,
            chipGroup = dialogBinding.cgLevel2,
            newButton = dialogBinding.btnNewCategory,
            initialLevel1 = item.categoryParent,
            initialCategoryId = item.categoryId
        )

        val dialog = MaterialAlertDialogBuilder(this)
            .setTitle(R.string.edit_item_title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = dialogBinding.etName.text?.toString()?.trim().orEmpty()
                val unit = dialogBinding.etUnit.text?.toString()?.trim().orEmpty()
                val location = dialogBinding.etLocation.text?.toString()?.trim().orEmpty()

                dialogBinding.tilName.error = null
                dialogBinding.tilUnit.error = null
                dialogBinding.tvError.visibility = View.GONE

                if (name.isEmpty()) {
                    dialogBinding.tilName.error = getString(R.string.error_required)
                    return@setOnClickListener
                }
                if (!picker.requireSelection()) {
                    showDialogError(dialogBinding, getString(R.string.error_need_category))
                    return@setOnClickListener
                }
                if (unit.isEmpty()) {
                    dialogBinding.tilUnit.error = getString(R.string.error_required)
                    return@setOnClickListener
                }

                val outcome = repo.updateItemInfo(
                    id = item.id,
                    name = name,
                    categoryId = picker.categoryId,
                    unit = unit,
                    location = location
                )
                if (!outcome.success) {
                    showDialogError(dialogBinding, outcome.message)
                    return@setOnClickListener
                }
                load()
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    private fun showDialogError(dialogBinding: DialogEditItemBinding, message: String) {
        dialogBinding.tvError.text = message
        dialogBinding.tvError.visibility = View.VISIBLE
    }

    private fun confirmDeleteItem(item: Item) {
        MaterialAlertDialogBuilder(this)
            .setTitle(R.string.delete_item_title)
            .setMessage(getString(R.string.delete_item_message, item.name))
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                val outcome = repo.deleteItem(item.id)
                load()
                toast(outcome.message)
            }
            .show()
    }

    // ------------------------------------------------------------ 分类

    private fun promptAddCategory(parent: String) {
        CategoryDialogs.showNameDialog(
            activity = this,
            repo = repo,
            title = getString(R.string.new_category_title, parent),
            parent = parent
        ) {
            load()
        }
    }

    private fun promptRenameCategory(category: Category) {
        CategoryDialogs.showNameDialog(
            activity = this,
            repo = repo,
            title = getString(R.string.rename_category_title),
            parent = category.parent,
            initialName = category.name,
            editId = category.id
        ) {
            load()
        }
    }

    private fun confirmDeleteCategory(category: Category) {
        if (category.itemCount == 0) {
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.delete_category_title, category.name))
                .setMessage(getString(R.string.delete_category_empty, category.name))
                .setNegativeButton(R.string.action_cancel, null)
                .setPositiveButton(R.string.action_delete) { _, _ ->
                    val outcome = repo.deleteCategory(category.id, null)
                    load()
                    toast(outcome.message)
                }
                .show()
            return
        }

        // 在用分类必须先转移物品。没有可转移的分类时直接提示，不允许把物品丢进「未分类」。
        val targets = repo.categories().filter { it.id != category.id }
        if (targets.isEmpty()) {
            MaterialAlertDialogBuilder(this)
                .setTitle(getString(R.string.delete_category_title, category.name))
                .setMessage(getString(R.string.delete_category_no_target))
                .setPositiveButton(R.string.action_confirm, null)
                .show()
            return
        }

        val labelList = mutableListOf<CharSequence>()
        targets.forEach { labelList.add("${it.parent} · ${it.name}") }
        val labels = labelList.toTypedArray()

        // 提示并入标题，正文留给目标列表——setMessage 与 setItems 同时设置时列表不会显示
        MaterialAlertDialogBuilder(this)
            .setTitle(getString(R.string.delete_category_transfer_title, category.name, category.itemCount))
            .setItems(labels) { _, which ->
                val outcome = repo.deleteCategory(category.id, targets[which].id)
                load()
                toast(outcome.message)
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    companion object {
        private const val TAB_ITEMS = 0
        private const val TAB_CATEGORIES = 1
    }
}
