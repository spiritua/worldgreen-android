package com.worldgreen.app.domain.filters

import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.GiLevel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private const val PROT = "proteines_g"
private const val IRON = "fer_mg"
private const val SUGAR = "sucres_g"
private const val KCAL = "energie_kcal"
private const val WATER = "eau_g"

class FoodFilterTest {
    private fun food(
        id: String, vararg v: Pair<String, Amount>, cat: FoodCat = FoodCat.LEGUME, state: FoodState = FoodState.CRU,
        portion: Double? = null, gi: Double? = null, allergens: Set<String> = emptySet(), dry: Boolean = false,
        source: FoodSource = FoodSource.CIQUAL, variants: List<String> = emptyList(),
    ) = FoodFacts(id, id, cat, state, source, mapOf(*v), id, portion, allergens, gi, dry, variants)

    private fun x(v: Double) = Amount.Exact(v)
    private fun ids(r: FoodResult) = r.rows.map { it.food.id }
    private val most = Direction.MOST
    private val least = Direction.LEAST

    @Test fun parse() {
        assertEquals(Amount.Exact(1.2), Amount.parse("1,2"))
        assertEquals(Amount.Exact(0.0), Amount.parse("0"))
        assertEquals(Amount.Below(0.5), Amount.parse("< 0,5"))
        assertEquals(Amount.Trace, Amount.parse("traces"))
        listOf(null, "", "-", "n.d.", "< ?", "-3", "NaN").forEach { assertNull(it, Amount.parse(it)) }
    }

    @Test fun missingIsNeverZero() {
        val foods = listOf(food("sans", PROT to x(9.0)), food("zero", SUGAR to x(0.0)), food("sucre", SUGAR to x(50.0)))
        val r = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(SUGAR, least))))
        assertEquals(listOf("zero", "sucre"), ids(r))
        assertEquals(1, r.missing[SUGAR])
        assertEquals(listOf("zero"), ids(applyFoodFilter(foods, FoodFilter(bounds = listOf(Bound(SUGAR, max = 5.0))))))
    }

    @Test fun missingCountIgnoresFoodsRemovedByOtherFilters() {
        val foods = listOf(food("fruit", cat = FoodCat.FRUIT), food("legume"), food("ok", SUGAR to x(1.0)))
        val r = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(SUGAR, least)), cats = setOf(FoodCat.LEGUME)))
        assertEquals(1, r.missing[SUGAR])
    }

    @Test fun tracesAndThresholds() {
        val foods = listOf(food("a", SUGAR to Amount.Below(0.5)), food("b", SUGAR to Amount.Trace), food("c", SUGAR to x(0.2)), food("d", SUGAR to x(0.0)))
        assertEquals(listOf("d", "b", "c", "a"), ids(applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(SUGAR, least))))))
        assertEquals("c", ids(applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(SUGAR, most))))).first())
        assertTrue(Amount.Below(0.5).within(null, 0.5))
        assertFalse(Amount.Below(0.5).within(null, 0.4))
        assertFalse(Amount.Below(0.5).within(0.1, null))
        assertTrue(Amount.Trace.within(null, 0.1))
        assertFalse(Amount.Trace.within(null, 0.0))
        assertFalse(Amount.Trace.within(0.1, null))
    }

    @Test fun boundsAreInclusive() {
        assertTrue(x(5.0).within(5.0, 5.0))
        assertFalse(x(5.1).within(null, 5.0))
        assertFalse(x(4.9).within(5.0, null))
    }

    @Test fun percentilesShareTies() {
        assertEquals(listOf(0.0, 50.0, 50.0, 100.0), percentiles(listOf(1.0, 2.0, 2.0, 3.0), most).toList())
        assertEquals(listOf(100.0, 50.0, 50.0, 0.0), percentiles(listOf(1.0, 2.0, 2.0, 3.0), least).toList())
        assertEquals(listOf(50.0, 50.0), percentiles(listOf(0.0, 0.0), least).toList())
        assertEquals(listOf(100.0), percentiles(listOf(7.0), least).toList())
    }

    @Test fun combinedCriteriaUseTheMeanRank() {
        val foods = listOf(
            food("equilibre", PROT to x(20.0), SUGAR to x(1.0)),
            food("sucre", PROT to x(30.0), SUGAR to x(40.0)),
            food("leger", PROT to x(1.0), SUGAR to x(0.5)),
        )
        val r = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(PROT, most), Criterion(SUGAR, least))))
        // equilibre : (50 + 50) / 2 ; sucre : (100 + 0) / 2 ; leger : (0 + 100) / 2 -> ex æquo, ordre d'entrée.
        assertEquals(listOf(50.0, 50.0, 50.0), r.rows.map { it.score })
        assertEquals(listOf("equilibre", "sucre", "leger"), ids(r))
        val byProt = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(PROT, most), Criterion(SUGAR, least)), sort = PROT))
        assertEquals(listOf("sucre", "equilibre", "leger"), ids(byProt))
        assertEquals(x(40.0), byProt.rows.first().amounts[SUGAR])
    }

    @Test fun per100kcal() {
        val foods = listOf(
            food("salade", KCAL to x(20.0), PROT to x(2.0)),
            food("noix", KCAL to x(600.0), PROT to x(15.0)),
            food("sel", KCAL to x(0.0), PROT to x(0.0)),
            food("sansEnergie", PROT to x(9.0)),
        )
        val r = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(PROT, most)), basis = Basis.PER_100KCAL))
        assertEquals(listOf("salade", "noix"), ids(r))
        assertEquals(10.0, (r.rows[0].amounts[PROT] as Amount.Exact).v, 1e-9)
        assertEquals(2.5, (r.rows[1].amounts[PROT] as Amount.Exact).v, 1e-9)
        assertEquals(2, r.notComparable)
        assertEquals(Amount.Below(2.5), Amount.Below(0.5).times(5.0))
        // La borne s'applique à la valeur affichée (pour 100 kcal).
        val b = FoodFilter(bounds = listOf(Bound(PROT, min = 5.0)), basis = Basis.PER_100KCAL)
        assertEquals(listOf("salade"), ids(applyFoodFilter(foods, b)))
    }

    @Test fun energyCriterionIsDroppedPer100kcal() {
        val f = FoodFilter(criteria = listOf(Criterion(KCAL, least), Criterion(PROT, most)), bounds = listOf(Bound(KCAL, max = 90.0)), sort = KCAL)
        val g = f.withBasis(Basis.PER_100KCAL)
        assertEquals(listOf(PROT), g.keys)
        assertEquals(SORT_SCORE, g.sort)
    }

    @Test fun perPortionNeedsAPortion() {
        val foods = listOf(food("a", PROT to x(10.0), portion = 30.0), food("b", PROT to x(10.0)))
        val r = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(PROT, most)), basis = Basis.PER_PORTION))
        assertEquals(listOf("a"), ids(r))
        assertEquals(3.0, (r.rows[0].amounts[PROT] as Amount.Exact).v, 1e-9)
        assertEquals(1, r.notComparable)
    }

    @Test fun dryMatterIsNotComparable() {
        val foods = listOf(food("mat", PROT to x(28.0), dry = true), food("cuit", PROT to x(9.0)))
        val r = applyFoodFilter(foods, FoodFilter(criteria = listOf(Criterion(PROT, most))))
        assertEquals(listOf("cuit"), ids(r))
        assertEquals(1, r.notComparable)
    }

    @Test fun forms() {
        val epinard = food("epinard", WATER to x(91.0))
        val riz = food("riz", WATER to x(12.0), cat = FoodCat.CEREALE)
        val thym = food("thym", WATER to x(65.0), cat = FoodCat.EPICE)
        val persil = food("persil", WATER to x(5.0), state = FoodState.SECHE)
        val isolat = food("isolat", WATER to x(5.0), state = FoodState.AUTRE, cat = FoodCat.LEGUMINEUSE)
        val noix = food("noix", WATER to x(4.0), state = FoodState.AUTRE, cat = FoodCat.NOIX)
        val all = listOf(epinard, riz, thym, persil, isolat, noix)
        assertEquals(listOf("epinard"), all.filter { it.matches(FoodForm.FRESH) }.map { it.id })
        assertEquals(listOf("epinard", "riz", "noix"), all.filter { it.matches(FoodForm.NOT_CONCENTRATED) }.map { it.id })
    }

    @Test fun glycemicIndexAndAllergensOnlyWhereKnown() {
        val foods = listOf(food("a", gi = 51.0, allergens = setOf("arachide")), food("b"))
        assertEquals(listOf("a"), ids(applyFoodFilter(foods, FoodFilter(gi = setOf(GiLevel.LOW)))))
        assertEquals(listOf("a"), ids(applyFoodFilter(foods, FoodFilter(allergens = setOf("arachide")))))
    }

    /** Brocoli cru dans deux tables : Ciqual (préférée, sans fer) et USDA. */
    private fun brocoli() = listOf("ciqual", "usda").let { v ->
        listOf(
            food("usda", PROT to x(2.8), IRON to x(0.7), source = FoodSource.USDA_SR, variants = v),
            food("ciqual", PROT to x(4.0), variants = v),
            food("chou", PROT to x(3.0), IRON to x(0.5)),
        )
    }

    @Test fun aFoodInSeveralTablesIsListedAndRankedOnce() {
        assertEquals(listOf("ciqual", "chou"), ids(applyFoodFilter(brocoli(), FoodFilter())))
        val r = applyFoodFilter(brocoli(), FoodFilter(criteria = listOf(Criterion(PROT, most))))
        assertEquals(listOf("ciqual", "chou"), ids(r))
        assertEquals(listOf(100.0, 0.0), r.rows.map { it.score })
    }

    @Test fun rankingUsesOneSourceThatHasTheData() {
        val f = FoodFilter(criteria = listOf(Criterion(IRON, most), Criterion(PROT, most)))
        val r = applyFoodFilter(brocoli(), f)
        // Fer absent de Ciqual : toutes les valeurs viennent de l'USDA, sans mélange avec les protéines de Ciqual.
        val usda = r.rows.first { it.food.id == "usda" }
        assertEquals(FoodSource.USDA_SR, usda.food.source)
        assertEquals(x(2.8), usda.amounts[PROT])
        assertFalse("ciqual" in ids(r))
        assertEquals(0, r.missing[IRON])
    }

    @Test fun sourceFilterPicksThatSource() {
        assertEquals(listOf("usda"), ids(applyFoodFilter(brocoli(), FoodFilter(sources = setOf(FoodSource.USDA_SR)))))
        assertEquals(listOf("ciqual", "chou"), ids(applyFoodFilter(brocoli(), FoodFilter(sources = setOf(FoodSource.CIQUAL)))))
    }

    @Test fun missingDataIsCountedOncePerFood() {
        val r = applyFoodFilter(brocoli(), FoodFilter(criteria = listOf(Criterion(SUGAR, least))))
        assertEquals(2, r.missing[SUGAR])
    }

    @Test fun partsAreRemovableOneByOne() {
        val f = FoodFilter(
            query = "chou", criteria = listOf(Criterion(PROT, most)), bounds = listOf(Bound(SUGAR, max = 5.0)), cats = setOf(FoodCat.LEGUME),
            states = setOf(FoodState.CRU), sources = setOf(FoodSource.CIQUAL), form = FoodForm.FRESH, allergens = setOf("x"),
            gi = setOf(GiLevel.LOW), basis = Basis.PER_100KCAL, sort = PROT,
        )
        assertEquals(10, f.parts().size)
        assertEquals(FoodFilter(), f.parts().fold(f) { acc, p -> acc.without(p) })
    }

    @Test fun toggleKeepsOneDirectionPerNutrient() {
        val f = FoodFilter().toggle(Criterion(PROT, most))
        assertEquals(listOf(Criterion(PROT, least)), f.toggle(Criterion(PROT, least)).criteria)
        assertEquals(emptyList<Criterion>(), f.toggle(Criterion(PROT, most)).criteria)
        assertEquals(emptyList<Bound>(), f.withBound(PROT, 1.0, null).withBound(PROT, null, null).bounds)
    }

    @Test fun relaxationsNameTheBlockingFilter() {
        val foods = listOf(food("a", SUGAR to x(20.0)), food("b", SUGAR to x(30.0)))
        val f = FoodFilter(bounds = listOf(Bound(SUGAR, max = 5.0)), cats = setOf(FoodCat.LEGUME))
        assertEquals(emptyList<String>(), ids(applyFoodFilter(foods, f)))
        assertEquals(listOf<Pair<FoodPart, Int>>(FoodPart.Range(Bound(SUGAR, max = 5.0)) to 2), foodRelaxations(foods, f))
    }
}
