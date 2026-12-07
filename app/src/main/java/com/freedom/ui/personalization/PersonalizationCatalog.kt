package com.freedom.ui.personalization

internal data class ChoiceGroup(val label: String, val choices: List<String>, val defaultIndex: Int)

internal object PersonalizationCatalog {
    val groups = listOf(
        ChoiceGroup("性格风格", listOf("暧昧试探", "亲切友好", "温柔治愈", "活泼可爱", "幽默风趣", "细腻敏感"), 0),
        ChoiceGroup("语言风格", listOf("日常口语", "正式得体", "简洁直接", "知性优雅", "网络流行语"), 0),
        ChoiceGroup("回复长度", listOf("极简", "简短", "适中", "详细"), 0),
        ChoiceGroup("情绪表达程度", listOf("克制冷静", "自然舒适", "情绪丰富", "热情积极", "高度共情"), 1),
        ChoiceGroup("幽默程度", listOf("严肃认真", "偶尔幽默", "适当玩梗", "幽默风趣", "经常调侃"), 1),
        ChoiceGroup("主动互动程度", listOf("只回答，不主动延伸", "适当互动", "主动提出问题", "主动延伸话题、提供建议"), 1)
    )
}
