package com.home.inventory

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.google.android.material.color.DynamicColors

class InventoryApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AppCompatDelegate.setDefaultNightMode(themeMode)
        // 跟随系统动态取色
        DynamicColors.applyToActivitiesIfAvailable(this)
    }

    var themeMode: Int
        get() = getSharedPreferences("display", MODE_PRIVATE)
            .getInt("theme", AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
        set(value) {
            getSharedPreferences("display", MODE_PRIVATE).edit().putInt("theme", value).apply()
            AppCompatDelegate.setDefaultNightMode(value)
        }
}
