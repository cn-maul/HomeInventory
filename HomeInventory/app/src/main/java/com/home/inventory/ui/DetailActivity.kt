package com.home.inventory.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.MenuItem
import android.view.HapticFeedbackConstants
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import com.home.inventory.R
import com.home.inventory.data.InventoryRepository
import com.home.inventory.data.Item
import com.home.inventory.databinding.ActivityDetailBinding
import com.home.inventory.util.applyInsetsPadding

/** 只读详情：资料 + 四列历史记录，最近操作在最前 */
class DetailActivity : AppCompatActivity() {

    private lateinit var binding: ActivityDetailBinding

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        binding = ActivityDetailBinding.inflate(layoutInflater)
        setContentView(binding.root)
        val repo = InventoryRepository.get(this)

        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.toolbar.applyInsetsPadding(top = true, horizontal = true)
        binding.rvDetail.applyInsetsPadding(bottom = true, horizontal = true)

        binding.rvDetail.layoutManager = LinearLayoutManager(this)

        val itemId = intent.getLongExtra(EXTRA_ITEM_ID, -1L)
        repo.queryAsync(
            task = { repo.getItem(itemId)?.let { it to repo.ledgerOf(itemId) } },
            onResult = { detail ->
                if (isDestroyed || isFinishing) return@queryAsync
                if (detail == null) {
                    finish()
                    return@queryAsync
                }
                var item = detail.first
                binding.rvDetail.adapter = DetailAdapter(item, detail.second)
                val cart = binding.toolbar.menu.add(if (item.shopping) R.string.shopping_remove else R.string.shopping_add)
                cart.setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM)
                cart.setOnMenuItemClickListener {
                    if (toggleShopping(repo, item)) {
                        item = item.copy(shopping = !item.shopping)
                        cart.setTitle(if (item.shopping) R.string.shopping_remove else R.string.shopping_add)
                    }
                    true
                }
            },
            onError = {
                if (isDestroyed || isFinishing) return@queryAsync
                Toast.makeText(this, R.string.error_read_failed, Toast.LENGTH_LONG).show()
                finish()
            }
        )
    }

    companion object {
        private const val EXTRA_ITEM_ID = "item_id"

        fun intent(context: Context, itemId: Long): Intent =
            Intent(context, DetailActivity::class.java).putExtra(EXTRA_ITEM_ID, itemId)
    }
}

internal fun AppCompatActivity.toggleShopping(repo: InventoryRepository, item: Item): Boolean {
    val success = repo.setShopping(item.id, !item.shopping)
    val message = when {
        !success -> R.string.error_save_failed
        item.shopping -> R.string.shopping_removed
        else -> R.string.shopping_added
    }
    if (success) window.decorView.performHapticFeedback(HapticFeedbackConstants.CONFIRM)
    Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    return success
}
