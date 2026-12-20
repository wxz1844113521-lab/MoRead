package com.mozhi.reader.feature.reader

/**
 * 伴读悬浮球状态流转辅助（修 E5-2 / 真机 P2-1）：
 * 统一处理「贴边收起 → 轻点展开 → 二次轻点打开阅读助手」、拖拽结束吸附收起与自动收回，
 * 确保展开态下的第二次点击稳定触发 [TapResult.OPEN_ASSISTANT]。
 */
internal enum class CompanionOrbTapResult {
    EXPAND,
    OPEN_ASSISTANT
}

internal class CompanionOrbInteractionState(
    initialExpanded: Boolean = false
) {
    var expanded: Boolean = initialExpanded
        private set
    var dragging: Boolean = false
        private set
    var expandToken: Int = 0
        private set

    fun onTap(): CompanionOrbTapResult {
        if (expanded) {
            return CompanionOrbTapResult.OPEN_ASSISTANT
        }
        expanded = true
        expandToken++
        return CompanionOrbTapResult.EXPAND
    }

    fun onDragStart() {
        dragging = true
    }

    fun onDragEnd() {
        dragging = false
        expanded = false
    }

    fun onDragCancel() {
        dragging = false
        expanded = false
    }

    fun collapse() {
        expanded = false
    }
}
