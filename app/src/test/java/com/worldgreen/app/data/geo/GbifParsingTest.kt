package com.worldgreen.app.data.geo

import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.ObservationGuard
import com.worldgreen.app.domain.Precision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Lecture des réponses GBIF. Les textes JSON sont des exemples fabriqués pour le test, au format de l'API v1. */
class GbifParsingTest {
    private fun match(type: String = "EXACT", kingdom: String = "Plantae") =
        """{"usageKey":1,"matchType":"$type","kingdom":"$kingdom","family":"Moringaceae","species":"Moringa oleifera","speciesKey":77,"rank":"SPECIES"}"""

    @Test fun onlyExactPlantMatches() {
        assertEquals(77L, GbifParsing.match(match(), "Moringa oleifera")?.key)
        assertNull(GbifParsing.match(match(type = "FUZZY"), "x"))
        assertNull(GbifParsing.match(match(type = "HIGHERRANK"), "x"))
        assertNull(GbifParsing.match(match(kingdom = "Animalia"), "x"))
        assertNull(GbifParsing.match("""{"matchType":"NONE"}""", "x"))
        assertNull(GbifParsing.match("<html>", "x"))
    }

    @Test fun iucnCodeOrLabel() {
        assertEquals("VU", GbifParsing.iucn("""{"category":"VULNERABLE","code":"VU"}"""))
        assertEquals("LC", GbifParsing.iucn("""{"category":"LEAST_CONCERN"}"""))
        assertNull(GbifParsing.iucn("{}"))
    }

    @Test fun occurrencePageThroughTheGuard() {
        val text = """{"offset":0,"limit":300,"count":1234,"results":[
          {"key":1,"species":"Moringa oleifera","scientificName":"Moringa oleifera Lam.","family":"Moringaceae","decimalLatitude":3.86,"decimalLongitude":11.51,
           "coordinateUncertaintyInMeters":12.0,"license":"http://creativecommons.org/licenses/by-nc/4.0/legalcode","basisOfRecord":"HUMAN_OBSERVATION",
           "occurrenceStatus":"PRESENT","eventDate":"2024-05-01T09:12","year":2024,"recordedBy":"Exemple","iucnRedListCategory":"LC","datasetKey":"d","issues":[]},
          {"key":2,"species":"Moringa oleifera","decimalLatitude":3.87,"decimalLongitude":11.52,"coordinateUncertaintyInMeters":28000,"year":2023,
           "license":"http://creativecommons.org/licenses/by/4.0/legalcode","basisOfRecord":"HUMAN_OBSERVATION","iucnRedListCategory":"LC",
           "informationWithheld":"Coordinate uncertainty increased to 28000m"},
          {"key":3,"species":"Cannabis sativa","decimalLatitude":3.87,"decimalLongitude":11.52,"license":"http://creativecommons.org/publicdomain/zero/1.0/legalcode","iucnRedListCategory":"LC"},
          {"key":4,"species":"Moringa oleifera","decimalLatitude":3.87,"decimalLongitude":11.52,"license":"unspecified"},
          {"species":"sans clé"}]}"""
        val page = GbifParsing.page(text)!!
        assertEquals(1234, page.total); assertEquals(4, page.records.size)
        val safe = page.records.mapNotNull { ObservationGuard.sanitize(it, null) }
        assertEquals(listOf(Precision.EXACT, Precision.BLURRED), safe.map { it.precision })
        assertEquals("2024-05-01", safe[0].date); assertEquals("CC BY-NC 4.0", safe[0].licenses.single())
        assertNull(GbifParsing.page("""{"message":"erreur"}"""))
    }

    @Test fun forbiddenSpeciesCannotEvenBeQueried() {
        fun of(name: String, gbif: String, iucn: String?) =
            LocatableSpecies.of(GbifTaxon(5, gbif, name, null), listOf(name), null, iucn, null, GuardContext())
        assertNull(of("Cannabis sativa", "Cannabis sativa", "LC"))
        assertNull(of("Nom inconnu", "Papaver somniferum", "LC"))
        assertNull(of("Tabernanthe iboga", "Tabernanthe iboga", "LC"))
        assertEquals(LocationPolicy.EXACT, of("Moringa oleifera", "Moringa oleifera", "LC")!!.policy)
        assertEquals(LocationPolicy.EXACT, of("Moringa oleifera", "Moringa oleifera", null)!!.policy)
        assertEquals(LocationPolicy.BLURRED, of("Moringa oleifera", "Moringa oleifera", LocationGuard.UNREAD)!!.policy)
        assertNotNull(of("Moringa oleifera", "Moringa oleifera", null)!!.plan)
    }
}
