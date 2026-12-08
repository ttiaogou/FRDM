package com.freedom.ui.personalization

import com.freedom.ai.api.AiCatalog
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizationCatalogTest {
    @Test
    fun catalogContainsSixGroupsAndTwentyNineOrderedChoices() {
        val groups = PersonalizationCatalog.groups
        val catalog = AiCatalog.dimensions
        assertEquals(6, groups.size)
        assertEquals(29, groups.sumOf { it.choices.size })
        // AI owns the labels; UI must display the current catalog, not freeze its wording.
        assertEquals(catalog.map { it.label }, groups.map { it.label })
        assertEquals(catalog.map { group -> group.styles.map { it.label } }, groups.map { it.choices })
        assertEquals(catalog.map { group -> group.styles.map { it.id } }, groups.map { it.ids })
    }

    @Test
    fun defaultsMatchConfiguredIdsAndLabels() {
        val groups = PersonalizationCatalog.groups
        assertTrue(groups.all { it.defaultIndex in it.choices.indices && it.defaultIndex in it.ids.indices })
        assertEquals(AiCatalog.dimensions.map { it.defaultId }, groups.map { it.ids[it.defaultIndex] })
        assertEquals(AiCatalog.dimensions.map { group -> group.styles.single { it.id == group.defaultId }.label },
            groups.map { it.choices[it.defaultIndex] })
    }
}
