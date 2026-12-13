package com.home.inventory.ui

import android.content.Context
import android.util.AttributeSet
import android.widget.ScrollView

/**
 * 底部输入面板容器：高度超过上限时内部滚动。
 * 小屏、横屏、分屏和大字体下面板不会顶出屏幕，取消和确认仍然可达。
 */
class MaxHeightScrollView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : ScrollView(context, attrs, defStyleAttr) {

    /** 0 表示不限制 */
    var maxHeightPx: Int = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        var heightSpec = heightMeasureSpec
        if (maxHeightPx > 0) {
            val parentSize = MeasureSpec.getSize(heightMeasureSpec)
            val limit = if (parentSize > 0) minOf(maxHeightPx, parentSize) else maxHeightPx
            heightSpec = MeasureSpec.makeMeasureSpec(limit, MeasureSpec.AT_MOST)
        }
        super.onMeasure(widthMeasureSpec, heightSpec)
    }
}
