package com.freedom.ui.inspector

/** Fixed UI vocabulary for the visual-only node inspection mock. */
object InspectorUiContract {
    val filters = listOf(
        "可点击", "可长按", "可滚动", "可编辑", "可勾选", "已勾选", "已选中", "已启用", "有焦点",
        "可聚焦", "可见", "可上下文点击", "可关闭", "无障碍焦点", "有资源 ID", "有文本", "有内容描述", "有可用操作"
    )
    val contextActions = listOf(
        "显示节点信息", "查看布局层级", "选择父节点", "隐藏节点", "隐藏相同边界节点", "保存布局到文件", "退出"
    )
}
