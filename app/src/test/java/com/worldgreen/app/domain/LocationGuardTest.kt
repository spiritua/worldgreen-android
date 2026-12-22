package com.worldgreen.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** Garde-fous de localisation : plantes interdites, espèces sensibles, licences, guidage. */
class LocationGuardTest {
    private fun raw(
        species: String = "Moringa oleifera", names: List<String?> = listOf(species), family: String? = "Moringaceae",
        lat: Double? = 3.8667, lon: Double? = 11.5167, unc: Double? = 10.0, withheld: String? = null, generalized: String? = null,
        iucn: String? = "LC", license: String? = "http://creativecommons.org/licenses/by/4.0/legalcode",
        basis: String? = "HUMAN_OBSERVATION", issues: List<String> = emptyList(), key: Long = 42, year: Int? = 2025, status: String? = "PRESENT",
    ) = RawOccurrence(key, names, species, family, lat, lon, unc, withheld, generalized, issues, iucn, license, basis, status,
        "2025-05-04T10:00:00", year, "Observateur", "ds-1", "Jeu de données")

    /* ---- plantes interdites ---- */

    @Test fun forbiddenPlantsUnderEveryName() {
        listOf(
            "Cannabis sativa", "Cannabis sativa L.", "CANNABIS indica Lam.", "Cannabis", "Papaver somniferum L.", "Papaver somniferum subsp. setigerum",
            "Erythroxylum coca var. ipadu", "Erythroxylum novogranatense", "Catha edulis", "Lophophora williamsii", "Tabernanthe iboga",
            "Tabernanthe manii", "Banisteriopsis caapi", "Diplopterys cabrerana", "Psychotria viridis", "Mimosa hostilis", "Mimosa tenuiflora",
            "Peganum harmala", "Salvia divinorum", "Mitragyna speciosa", "Trichocereus pachanoi", "Echinopsis pachanoi", "× Cannabis sativa",
        ).forEach {
            assertTrue(it, LocationGuard.isForbidden(listOf(it)))
            assertEquals(it, LocationPolicy.FORBIDDEN, LocationGuard.policy(listOf(it), null, listOf("LC")))
        }
    }

    @Test fun relativesAreNotForbidden() = listOf("Papaver rhoeas", "Salvia officinalis", "Mimosa pudica", "Psychotria elata", "Catharanthus roseus", "")
        .forEach { assertFalse(it, LocationGuard.isForbidden(listOf(it))) }

    @Test fun oneForbiddenSynonymIsEnough() {
        assertTrue(LocationGuard.isForbidden(listOf("Nom accepté", null, "Mimosa hostilis")))
        assertNull(ObservationGuard.sanitize(raw(species = "Autre plante", names = listOf("Autre plante", "Cannabis sativa L.")), LocationPolicy.EXACT))
    }

    @Test fun plantBannedByItsSheetIsForbidden() {
        val ctx = GuardContext(forbidden = setOf(LocationGuard.binomial("Plantago exempla L.")))
        assertEquals(LocationPolicy.FORBIDDEN, LocationGuard.policy(listOf("Plantago exempla"), null, listOf("LC"), ctx))
        assertNull(ObservationGuard.sanitize(raw(species = "Plantago exempla"), null, ctx))
    }

    @Test fun forbiddenHasNoDensityNoPointNoGuide() {
        assertNull(densityPlan(LocationPolicy.FORBIDDEN))
        assertNull(ObservationGuard.sanitize(raw(species = "Cannabis sativa"), null))
        assertNull(ObservationGuard.sanitize(raw(), LocationPolicy.FORBIDDEN))
        val o = ObservationGuard.sanitize(raw(), LocationPolicy.EXACT)!!.copy(species = "Tabernanthe iboga")
        assertEquals(GuideDecision.Refused(GuideRefusal.FORBIDDEN), guideDecision(o, 100.0, 2026))
    }

    /* ---- espèces sensibles et statut inconnu ---- */

    @Test fun blurredOnlyForAKnownReason() {
        fun p(vararg c: String?) = LocationGuard.policy(listOf("Moringa oleifera"), "Moringaceae", c.toList())
        assertEquals(LocationPolicy.EXACT, p("LC"))
        assertEquals(LocationPolicy.EXACT, p("LEAST_CONCERN", null))
        listOf("DD", "DATA_DEFICIENT", "NE", null).forEach { assertEquals("$it", LocationPolicy.EXACT, p(it)) }
        assertEquals(LocationPolicy.EXACT, p())
        listOf("NT", "VU", "EN", "CR", "EW", "EX", LocationGuard.UNREAD).forEach { assertEquals(it, LocationPolicy.BLURRED, p(it)) }
        assertEquals(LocationPolicy.BLURRED, p("DD", "EN"))
        assertEquals("la plus stricte l'emporte", LocationPolicy.BLURRED, p("LC", "VU"))
    }

    @Test fun citesTaxaStayBlurredEvenIfLeastConcern() {
        assertEquals(LocationPolicy.BLURRED, LocationGuard.policy(listOf("Ophrys apifera"), "Orchidaceae", listOf("LC")))
        assertEquals(LocationPolicy.BLURRED, LocationGuard.policy(listOf("Prunus africana"), "Rosaceae", listOf("LC")))
        assertEquals(LocationPolicy.BLURRED, LocationGuard.policy(listOf("Galanthus nivalis"), "Amaryllidaceae", listOf("LC")))
    }

    @Test fun blurredObservationHidesEverythingThatLeadsToThePoint() {
        val o = ObservationGuard.sanitize(raw(iucn = "VU"), null)!!
        assertEquals(Precision.BLURRED, o.precision)
        assertTrue(o.lat != 3.8667 && o.lon != 11.5167)
        assertTrue(o.radiusM >= 5_000)
        assertNull(o.gbifUrl); assertNull(o.observer); assertNull(o.date)
        assertFalse(o.toString().contains("42"))
        assertFalse(o.toString().contains("3.8667"))
    }

    @Test fun everyPointOfACellGivesTheSameZone() {
        val a = ObservationGuard.sanitize(raw(lat = 48.801, lon = 2.401, iucn = "EN"), null)!!
        val b = ObservationGuard.sanitize(raw(lat = 48.899, lon = 2.599, iucn = "EN", key = 43), null)!!
        assertEquals(a.id, b.id); assertEquals(a.lat, b.lat, 0.0); assertEquals(a.lon, b.lon, 0.0)
        val m = ObservationGuard.mergeZones(listOf(a, b))
        assertEquals(1, m.size); assertEquals(2, m[0].count)
    }

    @Test fun zoneAlwaysContainsTheRealPointAndIsWide() {
        var lat = -79.95
        while (lat < 80) {
            var lon = -179.9
            while (lon < 180) {
                val c = BlurGrid.cellOf(lat, lon)
                assertTrue("$lat,$lon", distanceM(lat, lon, c.centerLat, c.centerLon) <= c.radiusM)
                assertTrue("$lat,$lon", c.radiusM > 5_000)
                lon += 7.37
            }
            lat += 1.37
        }
    }

    @Test fun maskedByTheSourceIsBlurredEvenForCommonSpecies() {
        assertEquals(Precision.BLURRED, ObservationGuard.sanitize(raw(withheld = "Coordinate uncertainty increased"), LocationPolicy.EXACT)!!.precision)
        assertEquals(Precision.BLURRED, ObservationGuard.sanitize(raw(generalized = "Rounded to 0.1 degree"), LocationPolicy.EXACT)!!.precision)
    }

    @Test fun speciesRuleWinsOverRecord() {
        assertEquals(Precision.BLURRED, ObservationGuard.sanitize(raw(iucn = "LC"), LocationPolicy.BLURRED)!!.precision)
        assertEquals(Precision.BLURRED, ObservationGuard.sanitize(raw(iucn = "EN"), LocationPolicy.EXACT)!!.precision)
        assertEquals(Precision.EXACT, ObservationGuard.sanitize(raw(iucn = null), null)!!.precision)
        assertEquals(Precision.EXACT, ObservationGuard.sanitize(raw(iucn = null), LocationPolicy.EXACT)!!.precision)
    }

    @Test fun uncertaintyIsRespected() {
        assertEquals(Precision.EXACT, ObservationGuard.sanitize(raw(unc = 250.0), LocationPolicy.EXACT)!!.precision)
        val far = ObservationGuard.sanitize(raw(unc = 3_000.0), LocationPolicy.EXACT)!!
        assertEquals(Precision.APPROXIMATE, far.precision); assertEquals(3_000.0, far.radiusM, 0.0)
        val unknown = ObservationGuard.sanitize(raw(unc = null), LocationPolicy.EXACT)!!
        assertEquals(Precision.APPROXIMATE, unknown.precision); assertEquals(1_000.0, unknown.radiusM, 0.0)
        assertNull(ObservationGuard.sanitize(raw(unc = 200_000.0), LocationPolicy.EXACT))
    }

    @Test fun sensitiveDensityNeverGetsFinerThanSeveralKilometres() {
        val p = densityPlan(LocationPolicy.BLURRED)!!
        listOf(0.0, 30.0, 45.0, 60.0, 70.0).forEach { assertTrue("$it", p.finestHexKm(it) >= 5.0) }
    }

    @Test fun sensitiveQueriesAreAlignedOnCells() {
        val tight = GeoBox(48.8567, 2.3511, 48.8570, 2.3520)
        val a = BlurGrid.align(tight)
        val c = BlurGrid.cellOf(48.8568, 2.3515)
        assertTrue(a.south <= c.south + 1e-6 && a.north >= c.south + BlurGrid.LAT_STEP - 1e-6)
        assertTrue(a.west <= c.west + 1e-6 && a.east >= c.west + c.lonStep - 1e-6)
        assertEquals("même requête où que soit le cadrage dans la maille", a, BlurGrid.align(GeoBox(48.81, 2.41, 48.82, 2.42).copy(west = 2.21, east = 2.22)))
    }

    /* ---- licences et données invalides ---- */

    @Test fun unknownLicenceIsRejected() {
        listOf(null, "", "UNSPECIFIED", "UNSUPPORTED", "All rights reserved", "http://creativecommons.org/licenses/by-nd/4.0/")
            .forEach { assertNull(it, ObservationGuard.sanitize(raw(license = it), LocationPolicy.EXACT)) }
        assertEquals("CC0 1.0", gbifLicense("http://creativecommons.org/publicdomain/zero/1.0/legalcode"))
        assertEquals("CC BY-NC 4.0", gbifLicense("http://creativecommons.org/licenses/by-nc/4.0/legalcode"))
        assertEquals("CC BY 4.0", gbifLicense("CC_BY_4_0"))
    }

    @Test fun invalidRecordsAreRejected() {
        assertNull(ObservationGuard.sanitize(raw(lat = null), LocationPolicy.EXACT))
        assertNull(ObservationGuard.sanitize(raw(lat = 0.0, lon = 0.0), LocationPolicy.EXACT))
        assertNull(ObservationGuard.sanitize(raw(lat = 95.0), LocationPolicy.EXACT))
        assertNull(ObservationGuard.sanitize(raw(status = "ABSENT"), LocationPolicy.EXACT))
        assertNull(ObservationGuard.sanitize(raw(status = "NOT_DETECTED"), LocationPolicy.EXACT))
        assertTrue(ObservationGuard.sanitize(raw(status = "DETECTED"), LocationPolicy.EXACT) != null)
        assertNull(ObservationGuard.sanitize(raw(basis = "FOSSIL_SPECIMEN"), LocationPolicy.EXACT))
        assertNull(ObservationGuard.sanitize(raw(issues = listOf("COUNTRY_COORDINATE_MISMATCH")), LocationPolicy.EXACT))
        assertNull(ObservationGuard.sanitize(raw(species = ""), LocationPolicy.EXACT))
    }

    /* ---- guidage ---- */

    @Test fun guideStopsAtTheZoneForSensitiveSpecies() {
        val d = guideDecision(ObservationGuard.sanitize(raw(iucn = "VU"), null)!!, 500.0, 2026) as GuideDecision.Allowed
        assertTrue(d.zone && d.sensitive); assertTrue(d.radiusM >= 5_000)
        val e = guideDecision(ObservationGuard.sanitize(raw(), LocationPolicy.EXACT)!!, 500.0, 2026) as GuideDecision.Allowed
        assertFalse(e.zone); assertEquals(0.0, e.radiusM, 0.0)
    }

    @Test fun guideRefusals() {
        fun why(o: SafeObservation, d: Double?) = (guideDecision(o, d, 2026) as GuideDecision.Refused).reason
        val ok = ObservationGuard.sanitize(raw(), LocationPolicy.EXACT)!!
        assertEquals(GuideRefusal.NOT_A_SIGHTING, why(ok.copy(basis = "PRESERVED_SPECIMEN"), 10.0))
        assertEquals(GuideRefusal.OLD, why(ok.copy(year = 1987), 10.0))
        assertEquals(GuideRefusal.OLD, why(ok.copy(year = null), 10.0))
        assertEquals(GuideRefusal.TOO_FAR, why(ok, 5_000_000.0))
    }

    /* ---- noms et géométrie ---- */

    @Test fun speciesNames() {
        assertEquals("Dacryodes edulis", LocationGuard.speciesNameOrNull("Dacryodes edulis (syn. Pachylobus edulis)"))
        assertEquals("Citrus × limon", LocationGuard.speciesNameOrNull("Citrus × limon"))
        listOf("Dioscorea spp.", "Taraxacum sect. Taraxacum", "Musa", "", null).forEach { assertNull(it, LocationGuard.speciesNameOrNull(it)) }
        assertEquals("citrus limon", LocationGuard.binomial("Citrus × limon (L.) Osbeck"))
    }

    @Test fun mercatorAndTiles() {
        assertEquals(.5, mercY(0.0), 1e-9)
        assertTrue(abs(latOfMercY(mercY(48.85)) - 48.85) < 1e-6)
        assertEquals(listOf(TileId(0, 0, 0)), tilesFor(GeoBox(-85.0, -180.0, 85.0, 180.0), 0))
        assertEquals(4, tilesFor(GeoBox(-80.0, -180.0, 80.0, 180.0), 1).size)
        assertEquals(111_319.5, distanceM(0.0, 0.0, 0.0, 1.0), 5.0)
    }

    @Test fun clustersKeepEveryObservation() {
        val o = assertNotNullAnd(ObservationGuard.sanitize(raw(), LocationPolicy.EXACT))
        val pts = (0 until 50).map { o.copy(id = "$it", lat = 3.8 + it * .001, lon = 11.5) } + o.copy(id = "loin", lat = 48.0, lon = 2.0)
        val c = clusterPoints(pts, 4096.0, 120.0)
        assertEquals(51, c.sumOf { it.count }); assertEquals(2, c.size)
        assertEquals(51, clusterPoints(pts, 1e9, 120.0).size)
    }

    private fun <T : Any> assertNotNullAnd(v: T?): T { assertNotNull(v); return v!! }
}
