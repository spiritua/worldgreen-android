package com.worldgreen.app.domain

import com.worldgreen.app.data.model.Conservation
import com.worldgreen.app.data.model.NomLocal
import com.worldgreen.app.data.model.Nutrition
import com.worldgreen.app.data.model.Plante
import com.worldgreen.app.data.model.Securite
import com.worldgreen.app.data.model.StatutLegal
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Règles métier : mêmes résultats que le prototype HTML (vérifié sur les 10 fiches réelles). */
class PlantRulesTest {
    private val iboga = Plante(
        id = "iboga", nomCourant = "Iboga", nomScientifique = "Tabernanthe iboga",
        securite = Securite(toxicite = "Hautement toxique à forte dose : troubles cardiaques."),
        statutLegal = listOf(StatutLegal("France", "interdit (stupéfiant)")),
        nomsLocaux = listOf(NomLocal("Bois sacré", "fang", "Gabon")),
        synonymes = listOf("Tabernanthe pubescens"),
    )

    @Test fun normRemovesAccents() = assertEquals("ndole ete", norm("  Ndolé ÉTÉ "))

    @Test fun lawClasses() {
        assertEquals(LawClass.BAN, lawClass("interdit (stupéfiant)"))
        assertEquals(LawClass.REG, lawClass("Réglementé"))
        assertEquals(LawClass.FREE, lawClass("libre"))
        assertEquals(LawClass.FREE, lawClass("autorisé"))
        assertEquals(LawClass.UNK, lawClass(null))
    }

    @Test fun flags() {
        val f = flagsOf(iboga)
        assertTrue(f.toxique); assertTrue(f.interdit); assertTrue(f.reglementee)
        assertFalse(flagsOf(Plante("x", securite = Securite("Non toxique aux doses alimentaires."))).toxique)
        assertTrue(flagsOf(Plante("x", securite = Securite("Plante vénéneuse"))).toxique)
        assertTrue(flagsOf(Plante("x", conservation = Conservation("VU", false))).rare)
        assertTrue(flagsOf(Plante("x", nutrition = Nutrition(pour100g = mapOf("fer_mg" to 2.0)))).comestible)
        assertFalse(flagsOf(Plante("x", nutrition = Nutrition(pour100g = mapOf("fer_mg" to null)))).comestible)
    }

    @Test fun search() {
        assertTrue(matchPlant(iboga, "") is MatchResult.Match)
        assertTrue((matchPlant(iboga, "bois sacre") as MatchResult.Match).via is MatchVia.Local)
        assertTrue((matchPlant(iboga, "pubesc") as MatchResult.Match).via is MatchVia.Synonym)
        assertEquals(MatchResult.NoMatch, matchPlant(iboga, "moringa"))
    }

    @Test fun progress() {
        val p = progressOf(seen = 5, favorites = 1, visitedMap = true, readMed = true)
        assertEquals(65, p.xp); assertEquals(3, p.level)
    }

    @Test fun species() = assertTrue(sameSpecies("Vernonia amygdalina Delile", "vernonia amygdalina"))
}
