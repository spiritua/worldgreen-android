package com.worldgreen.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class FoodSafetyTest {
    private val rules = FoodSafety.parse(File("src/main/assets/securite/parties.json").readText())
    private fun level(sp: String, vararg signals: String) = FoodSafety.level(rules[sp], ToxRules.level(signals.toList()))

    @Test fun `avocat, mangue et poire nomment la partie`() {
        assertEquals(ToxLevel.PARTS, level("Persea americana", "Abortifacient", "Piscicide", "Poison", "Raticide"))
        assertEquals(ToxLevel.PARTS, level("Mangifera indica", "Poison", "Poison (veterinary)"))
        assertEquals(ToxLevel.PARTS, level("Pyrus communis", "Poison"))
        assertTrue(rules.getValue("Persea americana").risk!!.fr.startsWith("Noyau"))
        assertTrue(rules.getValue("Mangifera indica").risk!!.fr.contains("sève"))
        assertTrue(rules.getValue("Pyrus communis").risk!!.fr.startsWith("Pépins"))
        assertNotNull(rules.getValue("Mangifera indica").allergy)
        assertNotNull(rules.getValue("Persea americana").animals)
    }

    @Test fun `aliments toxiques crus ou mal prepares gardent une alerte forte`() {
        // Signal grave de la base : reste au plus haut ; sinon alerte forte propre aux aliments, même en mode fruit ou légume (signal plafonné).
        assertEquals(ToxLevel.SEVERE, level("Manihot esculenta", "Cyanogenetic", "Fatality"))
        assertEquals(ToxLevel.SEVERE, level("Blighia sapida", "Fatality"))
        assertEquals(ToxLevel.FOOD, level("Manihot esculenta", "Cyanogenetic"))
        for (sp in listOf("Colocasia esculenta", "Phaseolus vulgaris", "Phaseolus lunatus", "Anacardium occidentale", "Prunus amygdalus",
            "Dioscorea dumetorum", "Dioscorea bulbifera", "Dioscorea hispida", "Blighia sapida", "Lupinus albus", "Canavalia ensiformis"))
            assertEquals(sp, ToxLevel.FOOD, level(sp))
    }

    @Test fun `plante toxique non alimentaire inchangee`() {
        assertNull(rules["Conium maculatum"])
        assertEquals(ToxLevel.SEVERE, level("Conium maculatum", "Poison", "Fatality"))
        assertEquals(ToxLevel.REPORTED, level("Nerium oleander", "Poison"))
        assertNull(rules["Cannabis sativa"])
        assertNull(rules["Papaver somniferum"])
    }

    @Test fun `plante alimentaire sans partie connue garde l'alerte generale`() {
        assertFalse(rules.getValue("Cocos nucifera").known)
        assertEquals(ToxLevel.REPORTED, level("Cocos nucifera", "Intoxicant"))
        assertEquals(ToxLevel.SEVERE, level("Crocus sativus", "Fatality"))
    }

    @Test fun `aliment courant sans alerte en tete, sauf signal grave`() {
        assertEquals(ToxLevel.NONE, level("Vigna unguiculata", "Cyanogenetic"))
        assertEquals(ToxLevel.NONE, level("Zingiber officinale", "Poison"))
        assertNotNull(rules.getValue("Vigna unguiculata").eaten)
        assertNotNull(rules.getValue("Arachis hypogaea").allergy)
        assertEquals(ToxLevel.SEVERE, level("Musa × paradisiaca", "Intoxicant", "Poison (arrow)"))
        assertEquals(ToxLevel.SEVERE, level("Citrus × aurantium", "Fatality", "Narcotic"))
    }

    @Test fun `allergie connue pour les aliments concernes, sources traduites en anglais`() {
        for (sp in listOf("Arachis hypogaea", "Glycine max", "Triticum aestivum", "Sesamum indicum", "Anacardium occidentale", "Mangifera indica"))
            assertNotNull(sp, rules.getValue(sp).allergy)
        val french = Regex("États-Unis|Allemagne|Singapour|OMS|Santé Canada|Agence canadienne|[Rr]evue| : ")
        for ((sp, r) in rules) for (s in r.sources) assertFalse("$sp ${s.title(false)}", french.containsMatchIn(s.title(false)))
        assertEquals("FDA (United States)", rules.getValue("Sesamum indicum").sources.first().short(false))
    }

    @Test fun `allergenes majeurs mentionnes sans creer d'alerte de toxicite`() {
        for (sp in listOf("Juglans regia", "Corylus avellana", "Pistacia vera", "Carya illinoinensis", "Bertholletia excelsa", "Macadamia integrifolia",
            "Juglans nigra", "Juglans californica", "Juglans ailantifolia", "Corylus maxima", "Corylus americana", "Corylus colurna",
            "Pinus pinea", "Pinus koraiensis", "Pinus edulis", "Pinus gerardiana", "Pinus sibirica", "Castanea sativa", "Apium graveolens", "Lupinus angustifolius")) {
            assertNotNull(sp, rules.getValue(sp).allergy)
            assertEquals(sp, ToxLevel.NONE, level(sp))
        }
        for (sp in listOf("Prunus amygdalus", "Lupinus albus", "Sinapis alba", "Mutarda nigra", "Secale cereale", "Hordeum vulgare", "Avena sativa"))
            assertNotNull(sp, rules.getValue(sp).allergy)
        assertEquals(ToxLevel.REPORTED, level("Sinapis alba", "Vesicant"))
        assertEquals(ToxLevel.REPORTED, level("Pinus ponderosa", "Abortifacient", "Poison"))
        assertNull(rules["Pinus sylvestris"])
    }

    @Test fun `ignames sauvages, foie pour bulbifera, paralysie pour dumetorum et hispida`() {
        assertTrue(rules.getValue("Dioscorea bulbifera").risk!!.fr.let { it.contains("foie") && !it.contains("paralysie") })
        for (sp in listOf("Dioscorea dumetorum", "Dioscorea hispida")) assertTrue(sp, rules.getValue(sp).risk!!.fr.contains("dioscorine"))
    }

    @Test fun `un signal grave n'est jamais abaisse`() {
        for ((sp, r) in rules) assertTrue(sp, FoodSafety.level(r, ToxLevel.SEVERE) == ToxLevel.SEVERE)
    }

    @Test fun `une plante dangereuse passe devant les aliments`() {
        val l = listOf("poire" to ToxLevel.PARTS, "laitue" to ToxLevel.REPORTED, "manioc" to ToxLevel.FOOD, "ciguë" to ToxLevel.SEVERE)
        assertEquals(listOf("ciguë", "manioc", "laitue", "poire"), ToxRules.alerts(l, { it.second }, { .1f }).map { it.first })
    }

    @Test fun `chaque fait a une source, dans les deux langues`() {
        for ((sp, r) in rules) {
            val texts = listOfNotNull(r.eaten, r.risk, r.allergy, r.animals)
            if (texts.isNotEmpty()) assertTrue(sp, r.sources.isNotEmpty() && r.sources.all { it.url.startsWith("https://") })
            assertTrue(sp, r.level in setOf("fort", "partie", "courant", "general") && r.known == (r.level in setOf("fort", "partie")))
            for (t in texts) {
                assertTrue(sp, t.fr.isNotBlank() && t.en.isNotBlank())
                assertFalse(sp, t.fr.contains("sans danger", true) || t.en.contains("is safe", true))
            }
        }
    }
}
