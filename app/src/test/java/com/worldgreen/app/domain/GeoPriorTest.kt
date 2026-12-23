package com.worldgreen.app.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class GeoPriorTest {
    private val dir = File("src/main/assets/identification").takeIf { it.isDirectory } ?: File("app/src/main/assets/identification")
    private val prior = GeoPrior.parse(
        sequenceOf("Milicia excelsa\t\tCMN GAB", "Mangifera indica\tc\tIND", "Quercus robur\t\tFRA"),
        sequenceOf("CMN\t23", "GAB\t23", "CON\t23", "IND\t40", "FRA\t12", "SPA\t12"),
    )

    @Test fun placeLowersButNeverExcludes() {
        val names = listOf("Milicia excelsa", "Mangifera indica", "Quercus robur", "Inconnue", null)
        val p = floatArrayOf(.2f, .2f, .4f, .1f, .1f)
        val q = prior.apply(p, setOf("CMN")) { names[it] }
        assertEquals(1f, q.sum(), 1e-5f)
        assertTrue(q.all { it > 0f })
        val s = .2f + .2f * .3f + .4f * .1f + .1f + .1f
        assertArrayEquals(floatArrayOf(.2f / s, .06f / s, .04f / s, .1f / s, .1f / s), q, 1e-5f)
        // Lieu inconnu : rien ne change.
        assertArrayEquals(p, prior.apply(p, emptySet()) { names[it] }, 1e-6f)
    }

    @Test fun fitLevels() {
        assertEquals(ZoneFit.INSIDE, prior.fit("Milicia excelsa", setOf("CMN")))
        assertEquals(ZoneFit.NEARBY, prior.fit("Milicia excelsa", setOf("CON")))
        assertEquals(ZoneFit.OUTSIDE, prior.fit("Milicia excelsa", setOf("SPA")))
        assertNull(prior.fit("Inconnue", setOf("SPA")))
        // Près d'une frontière, une seule zone suffit.
        assertEquals(ZoneFit.INSIDE, prior.fit("Quercus robur", setOf("SPA", "FRA")))
    }

    @Test fun shippedZonesMatchTheModel() {
        val real = File(dir, "zones.tsv").useLines { z -> File(dir, "regions.tsv").useLines { r -> GeoPrior.parse(z, r) } }
        val plants = File(dir, "plantes.tsv").useLines { ClassTables.plants(it) }.mapNotNull { it.accepted }.toSet()
        val countries = File(dir, "pays.tsv").useLines { GeoPrior.countries(it) }
        assertTrue(plants.count { real.fit(it, setOf("CMN")) != null } > plants.size * .95)
        assertEquals(setOf("CMN"), countries["CM"])
        assertEquals(ZoneFit.INSIDE, real.fit("Milicia excelsa", countries.getValue("CM")))
        assertEquals(ZoneFit.OUTSIDE, real.fit("Milicia excelsa", countries.getValue("FR")))
        assertTrue(real.cultivated("Mangifera indica"))
        listOf("FR", "CM", "CD", "SN", "US", "CI", "RS", "SS", "GB").forEach { assertTrue(it, countries[it].orEmpty().isNotEmpty()) }
    }

    @Test fun shippedGridKnowsTheWorld() {
        val g = ZoneGrid.parse(File(dir, "grille.bin").readBytes())
        assertEquals(setOf("CMN"), g.zonesAt(4.05, 9.9))          // Douala
        assertEquals(setOf("FRA"), g.zonesAt(48.85, 2.35))        // Paris
        assertTrue(g.zonesAt(-4.32, 15.31).containsAll(listOf("ZAI", "CON"))) // Kinshasa, face à Brazzaville
        assertTrue(g.zonesAt(0.0, -30.0).isEmpty())               // Atlantique
        assertTrue(g.zonesAt(Double.NaN, 0.0).isEmpty() && g.zonesAt(91.0, 0.0).isEmpty())
        g.zonesAt(90.0, 180.0); g.zonesAt(-90.0, -180.0)          // bords du monde : pas d'erreur
    }

    @Test fun photoViews() {
        // Photo carrée (cadre de visée) : le bord serait identique au centre.
        assertEquals(listOf(PhotoView.CENTRE, PhotoView.ZOOM_76, PhotoView.ZOOM_50, PhotoView.MIRROR), PhotoViews.of(1000, 1000, IdMode.PLANT))
        assertEquals(PhotoView.EDGE, PhotoViews.of(1500, 1000, IdMode.PLANT).last())
        assertEquals(2, PhotoViews.of(1500, 1000, IdMode.PRODUCE).size)
        assertEquals(CropSquare(250, 0, 1000), PhotoViews.square(PhotoView.CENTRE, 1500, 1000))
        assertEquals(CropSquare(370, 120, 760), PhotoViews.square(PhotoView.ZOOM_76, 1500, 1000))
        assertEquals(CropSquare(500, 250, 500), PhotoViews.square(PhotoView.ZOOM_50, 1500, 1000))
        assertEquals(CropSquare(0, 0, 1000), PhotoViews.square(PhotoView.EDGE, 1000, 1500))
        val px = intArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9)
        PhotoViews.mirror(px, 3)
        assertArrayEquals(intArrayOf(3, 2, 1, 6, 5, 4, 9, 8, 7), px)
    }
}
