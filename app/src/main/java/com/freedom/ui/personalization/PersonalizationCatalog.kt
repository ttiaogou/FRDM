package com.freedom.ui.personalization

import com.freedom.ai.api.AiCatalog

internal data class ChoiceGroup(
    val label: String,
    val choices: List<String>,
    val defaultIndex: Int,
    val ids: List<String>
)

internal object PersonalizationCatalog {
    val groups = AiCatalog.dimensions.map { group ->
        val ids = group.styles.map { it.id }
        ChoiceGroup(group.label, group.styles.map { it.label }, ids.indexOf(group.defaultId), ids)
    }
}
