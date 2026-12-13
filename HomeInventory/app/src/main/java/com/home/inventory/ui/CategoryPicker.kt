package com.home.inventory.ui

import android.view.View
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.home.inventory.R
import com.home.inventory.data.InventoryRepository
import com.home.inventory.data.Rules

/**
 * 一级分类（食蔬 / 日用品）+ 二级分类选择器。
 * 新增物品页与编辑物品对话框共用。
 *
 * 一级分类只有两个固定值，不再提供「未分类」。旧数据里没有分类的物品进入编辑时
 * 初始不选中任何一级，用户补选后 [requireSelection] 才通过。
 */
class CategoryPicker(
    private val activity: AppCompatActivity,
    private val repo: InventoryRepository,
    private val toggle: MaterialButtonToggleGroup,
    private val chipScroll: View,
    private val chipGroup: ChipGroup,
    private val newButton: View,
    initialLevel1: String?,
    initialCategoryId: Long?
) {

    var level1: String? = initialLevel1
        private set

    var categoryId: Long? = initialCategoryId
        private set

    /** 保存前必须通过：一级和二级都选好了 */
    fun requireSelection(): Boolean = level1 != null && categoryId != null

    init {
        toggle.isSingleSelection = true
        // 旧物品允许初始为空，选定后不能再次点击取消并留下过期的二级分类。
        toggle.isSelectionRequired = true
        toggle.addOnButtonCheckedListener { _, checkedId, isChecked ->
            if (!isChecked) return@addOnButtonCheckedListener
            val newLevel = when (checkedId) {
                R.id.btnFood -> Rules.LEVEL_FOOD
                R.id.btnDaily -> Rules.LEVEL_DAILY
                else -> null
            }
            if (newLevel == level1) return@addOnButtonCheckedListener
            level1 = newLevel
            categoryId = null
            rebuildChips()
        }
        newButton.setOnClickListener { promptNewCategory() }

        when (initialLevel1) {
            Rules.LEVEL_FOOD -> toggle.check(R.id.btnFood)
            Rules.LEVEL_DAILY -> toggle.check(R.id.btnDaily)
            else -> toggle.clearChecked()
        }
        rebuildChips()
    }

    private fun rebuildChips() {
        chipGroup.setOnCheckedStateChangeListener(null)
        chipGroup.removeAllViews()

        val parent = level1
        if (parent == null) {
            chipScroll.visibility = View.GONE
            newButton.visibility = View.GONE
            categoryId = null
            return
        }

        chipScroll.visibility = View.VISIBLE
        newButton.visibility = View.VISIBLE
        chipGroup.isSingleSelection = true
        chipGroup.isSelectionRequired = true

        val chips = mutableListOf<Chip>()
        repo.categories(parent).forEach { category ->
            val chip = activity.layoutInflater.inflate(R.layout.chip_filter, chipGroup, false) as Chip
            chip.id = View.generateViewId()
            chip.text = category.name
            chip.tag = category.id
            chipGroup.addView(chip)
            chips.add(chip)
        }

        val target = chips.firstOrNull { it.tag == categoryId } ?: chips.firstOrNull()
        if (target != null) {
            target.isChecked = true
            categoryId = target.tag as Long
        } else {
            categoryId = null
        }

        chipGroup.setOnCheckedStateChangeListener { _, checkedIds ->
            val chip = checkedIds.firstOrNull()?.let { chipGroup.findViewById<Chip>(it) }
            categoryId = chip?.tag as? Long
        }
    }

    private fun promptNewCategory() {
        val parent = level1 ?: return
        CategoryDialogs.showNameDialog(
            activity = activity,
            repo = repo,
            title = activity.getString(R.string.new_category_title, parent),
            parent = parent
        ) { newId ->
            categoryId = newId
            rebuildChips()
        }
    }
}
