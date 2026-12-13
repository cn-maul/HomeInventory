package com.home.inventory.ui

import android.os.Bundle
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.widget.Toolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.home.inventory.R
import com.home.inventory.data.InventoryRepository
import com.home.inventory.util.applyInsetsPadding
import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.Executors

class BackupActivity : AppCompatActivity() {
    private lateinit var repo: InventoryRepository
    private lateinit var status: TextView
    private val io = Executors.newSingleThreadExecutor()
    private val createDocument = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) io.execute {
            val result = runCatching {
                val json = repo.exportBackup()
                contentResolver.openOutputStream(uri)?.use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    ?: error("无法写入文件")
                getSharedPreferences("backup", MODE_PRIVATE).edit().putLong("last", System.currentTimeMillis()).apply()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess {
                    refreshStatus()
                    toast(getString(R.string.backup_saved))
                }.onFailure { toast(it.message ?: getString(R.string.error_save_failed)) }
            }
        }
    }
    private val openDocument = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) io.execute {
            val result = runCatching {
                val json = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                    ?: error("无法读取备份文件")
                val root = JSONObject(json)
                require(root.optString("format") == "home-inventory-backup" && root.optInt("version") == 1) { "不支持此备份格式" }
                Triple(json, root.getJSONArray("item").length(), root.getJSONArray("ledger").length())
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onFailure { toast(it.message ?: getString(R.string.restore_failed)) }
                result.onSuccess { (json, items, entries) ->
                    MaterialAlertDialogBuilder(this)
                        .setTitle(R.string.restore_confirm_title)
                        .setMessage(getString(R.string.restore_confirm_message, items, entries))
                        .setNegativeButton(R.string.action_cancel, null)
                        .setPositiveButton(R.string.restore_confirm) { _, _ ->
                            io.execute {
                                val restored = runCatching { repo.importBackup(json) }
                                runOnUiThread {
                                    if (isFinishing || isDestroyed) return@runOnUiThread
                                    restored.onSuccess { (restoredItems, restoredEntries) ->
                                        toast(getString(R.string.restore_done, restoredItems, restoredEntries))
                                        refreshStatus()
                                    }.onFailure { toast(it.message ?: getString(R.string.restore_failed)) }
                                }
                            }
                        }.show()
                }
            }
        }
    }

    override fun onDestroy() {
        io.shutdownNow()
        super.onDestroy()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        repo = InventoryRepository.get(this)
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(24, 24, 24, 16)
        }
        content.addView(Toolbar(this).apply {
            id = R.id.backupToolbar
            title = getString(R.string.backup_title)
            setNavigationIcon(R.drawable.ic_arrow_back)
            setNavigationContentDescription(R.string.action_back)
            setNavigationOnClickListener { finish() }
        }, LinearLayout.LayoutParams(-1, -2))
        status = TextView(this).apply {
            textSize = 16f
            content.addView(this)
        }
        content.addView(MaterialButton(this).apply {
            setText(R.string.backup_create)
            setOnClickListener { createDocument.launch("家庭仓储备份.json") }
        })
        content.addView(MaterialButton(this).apply {
            setText(R.string.backup_restore)
            setOnClickListener { openDocument.launch(arrayOf("application/json", "text/json", "text/plain")) }
        })
        setContentView(content)
        content.applyInsetsPadding(top = true, bottom = true, horizontal = true)
        supportActionBar?.hide()
        refreshStatus()
    }

    private fun refreshStatus() {
        val last = getSharedPreferences("backup", MODE_PRIVATE).getLong("last", 0L)
        status.setText(if (last == 0L) R.string.backup_never else R.string.backup_last)
        if (last != 0L) status.text = getString(R.string.backup_last, Instant.ofEpochMilli(last)
            .atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")))
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}
