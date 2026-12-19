package com.worldgreen.app.domain

import com.worldgreen.app.data.model.Aliment
import com.worldgreen.app.data.model.Conservation
import com.worldgreen.app.data.model.Plante
import com.worldgreen.app.data.model.StatutLegal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Règles des aliments et du signalement d'atteinte : mêmes résultats que le prototype. */
class FoodRulesTest {
    private val mangue = Aliment(
        id = "mangue", nom = "Mangue", categorie = "fruit",
        pour100g = mapOf("energie_kcal" to 64.0, "vitamine_c_mg" to 36.3, "fibres_g" to 2.1, "vitamine_a_ug_er" to 168.0, "fer_mg" to null),
    )

    @Test fun categories() {
        assertEquals(FoodCat.LEGUMINEUSE, foodCatOf("légumineuse"))
        assertEquals(FoodCat.LEGUME, foodCatOf("légume"))
        assertEquals(FoodCat.NOIX, foodCatOf("noix et graines"))
        assertEquals(FoodCat.EPICE, foodCatOf("épice"))
        assertEquals(FoodCat.AUTRE, foodCatOf(null))
    }

    @Test fun highlightsOrderedByShareOfReferenceIntake() {
        assertEquals(listOf("vitamine_c_mg", "vitamine_a_ug_er", "fibres_g"), mangue.highlights().map { it.first.key })
    }

    @Test fun searchIgnoresAccentsAndCase() {
        assertTrue(matchFood(mangue, "Fruit", "MANG"))
        assertTrue(matchFood(mangue, "Fruit", "fruit"))
        assertFalse(matchFood(mangue, "Fruit", "manioc"))
    }

    @Test fun portionDisabledWhenNull() {
        assertNull(mangue.portionGrams())
        assertTrue(mangue.hasComposition())
        assertFalse(Aliment(id = "safou").hasComposition())
    }

    @Test fun glycaemicIndexLevels() {
        assertEquals(GiLevel.LOW, giLevel(55.0))
        assertEquals(GiLevel.MEDIUM, giLevel(66.0))
        assertEquals(GiLevel.HIGH, giLevel(70.0))
    }

    @Test fun protectedSpecies() {
        assertTrue(isProtected(Plante(id = "a", conservation = Conservation(statutUicn = "VU"))))
        assertTrue(isProtected(Plante(id = "b", conservation = Conservation(planteRare = true))))
        assertTrue(isProtected(Plante(id = "c", statutLegal = listOf(StatutLegal(pays = "Monde", detail = "Annexe II de la CITES")))))
        assertFalse(isProtected(Plante(id = "d", conservation = Conservation(statutUicn = "LC"))))
        assertEquals(HarmCountry.FR, defaultHarmCountry(Plante(id = "e", statutLegal = listOf(StatutLegal(pays = "France")))))
        assertEquals(HarmCountry.CM, defaultHarmCountry(Plante(id = "f")))
    }

    @Test fun scientificNameWithoutParenthesis() {
        assertEquals("Dacryodes edulis", shortScientific("Dacryodes edulis (syn. Pachylobus edulis)"))
    }
}
