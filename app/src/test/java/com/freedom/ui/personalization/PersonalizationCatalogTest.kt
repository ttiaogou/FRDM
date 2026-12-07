package com.freedom.ui.personalization

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PersonalizationCatalogTest {
    @Test
    fun catalogContainsSixGroupsAndTwentyNineOrderedChoices() {
        assertEquals(6, PersonalizationCatalog.groups.size)
        assertEquals(29, PersonalizationCatalog.groups.sumOf { it.choices.size })
        assertEquals("性格风格", PersonalizationCatalog.groups.first().label)
        assertEquals("主动互动程度", PersonalizationCatalog.groups.last().label)
    }

    @Test
    fun defaultsMatchTheFrozenDisplayContract() {
        val defaults = PersonalizationCatalog.groups.map { it.choices[it.defaultIndex] }
        assertEquals(listOf("暧昧试探", "日常口语", "极简", "自然舒适", "偶尔幽默", "适当互动"), defaults)
        assertTrue(PersonalizationCatalog.groups.all { it.defaultIndex in it.choices.indices })
    }
}
