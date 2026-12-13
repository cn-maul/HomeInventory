package com.home.inventory.util

import android.content.res.Resources
import android.view.View
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding

val Int.dp: Int
    get() = (this * Resources.getSystem().displayMetrics.density + 0.5f).toInt()

/**
 * Android 15 边到边布局：按参数分别补顶部、底部、水平方向和输入法边距。
 *
 * 只补请求的方向——未请求底部时不会加系统栏高度，避免父容器与列表重复留白。
 * includeIme=true 时底部取「系统栏与软键盘的较大值」，保证键盘弹出后内容仍可见。
 * horizontal=true 用于直接铺到窗口边缘的顶层容器；嵌套在已留白的容器里的视图不要再开。
 */
fun View.applyInsetsPadding(
    top: Boolean = false,
    bottom: Boolean = false,
    includeIme: Boolean = false,
    extraBottom: Int = 0,
    horizontal: Boolean = false
) {
    val baseLeft = paddingLeft
    val baseRight = paddingRight
    val baseTop = paddingTop
    val baseBottom = paddingBottom
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val ime = if (includeIme) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
        view.updatePadding(
            left = baseLeft + if (horizontal) bars.left else 0,
            right = baseRight + if (horizontal) bars.right else 0,
            top = baseTop + if (top) bars.top else 0,
            bottom = baseBottom + if (bottom) maxOf(bars.bottom, ime) + extraBottom else 0
        )
        insets
    }
    ViewCompat.requestApplyInsets(this)
}

/** 悬浮按钮等需要用外边距避让系统栏与软键盘的视图 */
fun View.applyInsetsMarginBottom(includeIme: Boolean = true) {
    val baseMargin = (layoutParams as? ViewGroup.MarginLayoutParams)?.bottomMargin ?: 0
    ViewCompat.setOnApplyWindowInsetsListener(this) { view, insets ->
        val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
        val ime = if (includeIme) insets.getInsets(WindowInsetsCompat.Type.ime()).bottom else 0
        view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
            bottomMargin = baseMargin + maxOf(bars.bottom, ime)
        }
        insets
    }
    ViewCompat.requestApplyInsets(this)
}
