package com.home.inventory.ui

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.home.inventory.R
import com.home.inventory.data.InventoryRepository
import com.home.inventory.databinding.DialogCategoryNameBinding

/** 新建 / 重命名二级分类的输入对话框 */
object CategoryDialogs {

    fun showNameDialog(
        activity: AppCompatActivity,
        repo: InventoryRepository,
        title: String,
        parent: String?,
        initialName: String = "",
        editId: Long? = null,
        onSaved: (Long) -> Unit
    ) {
        val dialogBinding = DialogCategoryNameBinding.inflate(activity.layoutInflater)
        dialogBinding.etCategoryName.setText(initialName)
        dialogBinding.etCategoryName.setSelection(initialName.length)

        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(title)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.action_cancel, null)
            .setPositiveButton(R.string.action_save, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val name = dialogBinding.etCategoryName.text?.toString()?.trim().orEmpty()
                if (name.isEmpty()) {
                    dialogBinding.tilCategoryName.error = activity.getString(R.string.error_required)
                    return@setOnClickListener
                }
                val outcome = if (editId == null) {
                    val target = parent
                    if (target == null) {
                        dialogBinding.tilCategoryName.error = activity.getString(R.string.error_required)
                        return@setOnClickListener
                    }
                    repo.addCategory(name, target)
                } else {
                    repo.renameCategory(editId, name)
                }
                if (!outcome.success) {
                    dialogBinding.tilCategoryName.error = outcome.message
                    return@setOnClickListener
                }
                dialogBinding.tilCategoryName.error = null
                onSaved(outcome.itemId)
                dialog.dismiss()
            }
        }
        dialog.show()
    }
}
