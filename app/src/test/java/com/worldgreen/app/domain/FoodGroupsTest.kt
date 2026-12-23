package com.worldgreen.app.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class FoodGroupsTest {
    private class F(val id: String, val variants: List<String> = emptyList(), val iron: Double? = null)

    private val brocoli = listOf("ciqual", "usda")
    private val list = listOf(F("usda", brocoli, 0.7), F("riz"), F("ciqual", brocoli))
    private fun once(l: List<F>, usable: (F) -> Boolean = { true }) = onePerFood(l, { it.id }, { it.variants }, usable).map { it.id }

    @Test fun oneEntryPerFoodInListOrder() = assertEquals(listOf("riz", "ciqual"), once(list))

    @Test fun nextSourceWhenThePreferredOneHasNoData() = assertEquals(listOf("usda", "riz"), once(list) { it.iron != null })

    @Test fun aFoodNeverDisappears() {
        assertEquals(listOf("riz", "ciqual"), once(list) { false })
        assertEquals(listOf("usda", "riz"), once(list.dropLast(1)))
    }

    @Test fun listWithoutGroupsIsUntouched() = assertEquals(listOf("a", "b"), once(listOf(F("a"), F("b"))))
}
