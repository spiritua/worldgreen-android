package com.worldgreen.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class AnswerLevelsTest {
    private val t = AnswerLevels.EMBEDDED
    private fun level(s: Float, g: Float, r: Float?, same: Boolean = true) = AnswerLevels.of(s, g, r, fragile = false, sameGenus = same, t)

    @Test fun threeLevels() {
        assertEquals(AnswerLevel.SPECIES, level(.99f, .99f, .1f))
        // Beaucoup d'espèces voisines absentes de l'appli, ou risque inconnu : le genre seulement.
        assertEquals(AnswerLevel.GENUS, level(.99f, .99f, .9f))
        assertEquals(AnswerLevel.GENUS, level(.99f, .99f, null))
        assertEquals(AnswerLevel.GENUS, level(.60f, .96f, .1f))
        assertEquals(AnswerLevel.UNSURE, level(.60f, .90f, .1f))
        assertEquals(AnswerLevel.UNSURE, level(.10f, .96f, .1f, same = false))
    }

    @Test fun genusScoresAreSummed() {
        val n = listOf("Cola nitida", "Cola acuminata", "Mangifera indica", null)
        val g = AnswerLevels.topGenus(floatArrayOf(.35f, .3f, .3f, .05f)) { n[it] }!!
        assertEquals("Cola", g.first); assertEquals(.65f, g.second, 1e-6f)
    }

    @Test fun shippedRisksCoverTheModel() {
        val dir = File("src/main/assets/identification").takeIf { it.isDirectory } ?: File("app/src/main/assets/identification")
        val risk = File(dir, "risques.tsv").useLines { r -> File(dir, "regions.tsv").useLines { z -> GenusRisk.parse(r, z) } }
        val plants = File(dir, "plantes.tsv").useLines { ClassTables.plants(it) }.mapNotNull { it.accepted }.toSet()
        assertTrue(plants.all { risk.of(it, emptySet()) in 0f..1f })
        assertTrue(risk.of("Cola nitida", setOf("CMN"))!! > .9f)
        assertEquals(0f, risk.of("Mangifera indica", setOf("CMN"))!!, 0f)
        assertNull(risk.of("Inconnue", emptySet()))
    }

    private operator fun ClosedFloatingPointRange<Float>.contains(v: Float?) = v != null && v >= start && v <= endInclusive

    @Test fun unreadablePhotosAreRefused() {
        fun image(n: Int, f: (Int, Int) -> Float) = FloatArray(n * n * 3) { i -> f(i / 3 / n, i / 3 % n) }
        assertEquals(PhotoFlaw.DARK, PhotoQuality.flaw(image(64) { y, x -> ((x + y) % 2) * 10f }, 64))
        assertEquals(PhotoFlaw.OVEREXPOSED, PhotoQuality.flaw(image(64) { _, x -> 245f + x % 2 * 10 }, 64))
        assertEquals(PhotoFlaw.BLURRED, PhotoQuality.flaw(image(64) { _, x -> 60f + x }, 64)) // dégradé lisse
        assertNull(PhotoQuality.flaw(image(64) { y, x -> if ((x / 4 + y / 4) % 2 == 0) 40f else 200f }, 64))
    }
}
