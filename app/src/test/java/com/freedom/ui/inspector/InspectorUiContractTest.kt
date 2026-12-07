package com.freedom.ui.inspector

import org.junit.Assert.assertEquals
import org.junit.Test

class InspectorUiContractTest {
    @Test fun inspectorRetainsTheSpecifiedEighteenFiltersInOrder() {
        assertEquals(18, InspectorUiContract.filters.size)
        assertEquals(listOf("可点击", "可长按", "可滚动", "可编辑", "可勾选", "已勾选", "已选中", "已启用", "有焦点",
            "可聚焦", "可见", "可上下文点击", "可关闭", "无障碍焦点", "有资源 ID", "有文本", "有内容描述", "有可用操作"),
            InspectorUiContract.filters)
    }

    @Test fun nodeMenuRetainsOnlyTheSevenSpecifiedItemsInOrder() {
        assertEquals(7, InspectorUiContract.contextActions.size)
        assertEquals(listOf("显示节点信息", "查看布局层级", "选择父节点", "隐藏节点", "隐藏相同边界节点", "保存布局到文件", "退出"),
            InspectorUiContract.contextActions)
    }
}
