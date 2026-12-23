package com.worldgreen.app.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import kotlin.math.abs

class IdentificationTest {
    /* ---------------------------------------------------------------- seuils */

    @Test fun certaintyNeverOverstates() {
        assertEquals(Certainty.NONE, IdRules.certainty(null, null))
        assertEquals(Certainty.NONE, IdRules.certainty(.09f, .08f))
        assertEquals(Certainty.UNCERTAIN, IdRules.certainty(.30f, .28f))
        assertEquals(Certainty.POSSIBLE, IdRules.certainty(.60f, .20f))
        assertEquals(Certainty.POSSIBLE, IdRules.certainty(.97f, .01f))
        assertEquals(Certainty.LIKELY, IdRules.certainty(.985f, .01f))
        assertEquals(Certainty.LIKELY, IdRules.certainty(.99f, null))
        // Fruits et légumes, Pl@ntNet, premier résultat : jamais « probable ».
        assertEquals(Certainty.POSSIBLE, IdRules.certainty(.999f, null, likely = IdRules.NEVER_LIKELY))
    }

    @Test fun listGrowsWithDoubt() {
        assertEquals(1, IdRules.listLength(listOf(.99f, .005f, .001f)))
        assertEquals(3, IdRules.listLength(listOf(.60f, .32f, .03f, .001f)))
        assertEquals(IdRules.LONG_LIST, IdRules.listLength(List(40) { .02f }))
        // Au-delà de la masse voulue, seuls les cinq premiers candidats lisibles restent.
        assertEquals(4, IdRules.listLength(listOf(.92f, .03f, .025f, .02f, .004f)))
    }

    @Test fun softmaxIsAProbabilityAndTemperatureSoftens() {
        val z = floatArrayOf(2f, 1f, -500f, 1000f)
        val p = IdRules.softmax(z)
        assertEquals(1f, p.sum(), 1e-5f)
        assertEquals(1f, p[3], 1e-5f)
        val sharp = IdRules.softmax(floatArrayOf(2f, 0f)); val soft = IdRules.softmax(floatArrayOf(2f, 0f), 2f)
        assertTrue(soft[0] < sharp[0] && soft[0] > .5f)
    }

    @Test fun twoHeadsAreBlended() {
        val iris = floatArrayOf(.9f, .1f)
        // Tête réapprise sûre d'une espèce inconnue d'Iris : Iris ne pèse rien.
        assertArrayEquals(floatArrayOf(0f, 0f, 1f), IdRules.blend(iris, floatArrayOf(0f, 0f, 1f), .6f, .3f), 1e-5f)
        // Espèce connue d'Iris : il pèse sa part entière.
        val p = IdRules.blend(iris, floatArrayOf(.5f, .5f, 0f), .6f, .3f)
        assertArrayEquals(floatArrayOf(.74f, .26f, 0f), p, 1e-5f)
        assertEquals(1f, IdRules.blend(iris, floatArrayOf(.2f, .3f, .5f), .6f, .3f).sum(), 1e-5f)
    }

    @Test fun fragileSpeciesAreNeverLikely() {
        assertEquals(Certainty.POSSIBLE, IdRules.certainty(.99f, .01f, fragile = true))
        val c = ClassTables.plants(sequenceOf("Garcinia kola\t\t?", "Mangifera indica"))
        assertTrue(c[0].fragile && c[0].accepted == "Garcinia kola" && !c[1].fragile)
    }

    @Test fun severalPhotosAreAveraged() {
        assertArrayEquals(floatArrayOf(.5f, .5f), IdRules.average(listOf(floatArrayOf(.9f, .1f), floatArrayOf(.1f, .9f))), 1e-6f)
    }

    /* ---------------------------------------------------------------- classes */

    @Test fun synonymsOfOneSpeciesAddUp() {
        val classes = ClassTables.plants(sequenceOf("Mangifera indica", "Dacryodes edulis\tPachylobus edulis", "Pachylobus edulis", "Viola × williamsii\t-"))
        assertEquals("Mangifera indica", classes[0].accepted)
        assertEquals("Pachylobus edulis", classes[1].accepted)
        assertNull(classes[3].accepted)
        assertEquals("Viola × williamsii", classes[3].key)
        // Dernière sortie (« pas une plante ») : hors table, donc ignorée.
        val best = IdRules.best(floatArrayOf(.35f, .20f, .25f, .05f, .15f), 5) { classes.getOrNull(it)?.key }
        assertEquals("Pachylobus edulis", best[0].first)
        assertEquals(.45f, best[0].second, 1e-6f)
        assertEquals(3, best.size)
    }

    @Test fun produceRowsKeepMissingLinksNull() {
        val p = ClassTables.produce(sequenceOf("mangue\tMangue\tMango\tMangifera indica\tmangue", "champignon\tChampignon (non identifié)\tMushroom\t\t"))
        assertEquals("mangue", p[0].foodId)
        assertNull(p[1].accepted); assertNull(p[1].foodId)
    }

    /** Les tables embarquées correspondent aux têtes du modèle et aux fiches de l'appli. */
    @Test fun shippedTablesAreConsistent() {
        val dir = File("src/main/assets/identification").takeIf { it.isDirectory } ?: File("app/src/main/assets/identification")
        val plants = File(dir, "plantes.tsv").useLines { ClassTables.plants(it) }
        val produce = File(dir, "aliments.tsv").useLines { ClassTables.produce(it) }
        val b = java.nio.ByteBuffer.wrap(File(dir, "tetes.bin").readBytes()).order(java.nio.ByteOrder.LITTLE_ENDIAN)
        assertEquals("WG2", String(ByteArray(3) { b.get(it) }))
        assertTrue(b.getFloat(4) in 0f..1f)
        var pos = 12
        val sizes = List(3) { val n = b.getInt(pos); val d = b.getInt(pos + 4); assertEquals(960, d); pos += 8 + n * 8 + n * d; n }
        assertEquals(b.capacity(), pos)
        assertEquals(1569, sizes[0]) // sorties d'origine d'Iris
        assertEquals(plants.size + 1, sizes[1])
        assertEquals(produce.size + 1, sizes[2])
        assertEquals(produce.size, produce.map { it.key }.toSet().size)
        assertTrue(plants.count { it.accepted != null } > 1500)
        assertTrue(plants.any { it.accepted == "Mangifera indica" } && produce.any { it.key == "mangue" })
        assertTrue("un champignon n'est jamais relié à une fiche", produce.filter { it.key == "champignon" }.all { it.foodId == null && it.accepted == null })
    }

    /* ---------------------------------------------------------------- toxicité */

    @Test fun toxicCandidatesComeFirstWhateverTheirRank() {
        data class C(val name: String, val score: Float, val tox: ToxLevel)
        val list = listOf(
            C("Daucus carota", .70f, ToxLevel.NONE), C("Mangifera indica", .12f, ToxLevel.REPORTED),
            C("Conium maculatum", .04f, ToxLevel.SEVERE), C("Persea americana", .20f, ToxLevel.REPORTED),
        )
        assertEquals(listOf("Conium maculatum", "Persea americana", "Mangifera indica"), ToxRules.alerts(list, { it.tox }, { it.score }).map { it.name })
    }

    @Test fun toxicityLevels() {
        assertEquals(ToxLevel.NONE, ToxRules.level(emptyList()))
        assertEquals(ToxLevel.REPORTED, ToxRules.level(listOf("Poison", "Piscicide")))
        assertEquals(ToxLevel.SEVERE, ToxRules.level(listOf("Poison", "Fatality")))
        assertEquals(ToxLevel.SEVERE, ToxRules.level(listOf("Poison (arrow)")))
    }

    /* ---------------------------------------------------------------- cadre */

    @Test fun frameMapsToThePhotoWithOrWithoutCameraCrop() {
        // Vue 1000 × 2000, cadre centré de 700 px ; photo 3000 × 4000 non recadrée : échelle 0,5.
        val a = Framing.crop(1000f, 2000f, 500f, 1000f, 700f, 3000, 4000, margin = 1f)
        assertEquals(CropSquare(800, 1300, 1400), a)
        // Même scène déjà recadrée par CameraX au format de la vue (2000 × 4000).
        assertEquals(CropSquare(300, 1300, 1400), Framing.crop(1000f, 2000f, 500f, 1000f, 700f, 2000, 4000, margin = 1f))
        // Cadre décalé vers le haut.
        assertEquals(1100, Framing.crop(1000f, 2000f, 500f, 900f, 700f, 2000, 4000, margin = 1f).top)
        // Jamais hors de l'image.
        val c = Framing.crop(1000f, 1000f, 0f, 0f, 1500f, 800, 600)
        assertTrue(c.left >= 0 && c.top >= 0 && c.left + c.size <= 800 && c.top + c.size <= 600)
        // Vue pas encore mesurée : carré central.
        assertEquals(CropSquare(100, 0, 600), Framing.crop(0f, 0f, 0f, 0f, 0f, 800, 600))
    }

    /* ---------------------------------------------------------------- préparation de l'image (valeurs de Pillow) */

    private fun pattern(n: Int) = IntArray(n * n) { i ->
        val y = i / n; val x = i % n
        (255 shl 24) or ((x * 255 / (n - 1)) shl 16) or ((y * 255 / (n - 1)) shl 8) or ((x * 7 + y * 13) % 256)
    }

    @Test fun resamplingMatchesPillow() {
        val points = listOf(0 to 0, 10 to 200, 159 to 160, 319 to 319, 300 to 7, 42 to 99)
        val expected = mapOf(
            300 to (intArrayOf(16, 16, 119, 156, 23, 93, 127, 127, 171, 238, 238, 229, 21, 226, 29, 85, 45, 110) to doubleArrayOf(13005440.0, 13005440.0, 13060665.0)),
            500 to (intArrayOf(15, 15, 114, 155, 23, 168, 127, 127, 122, 239, 239, 138, 20, 225, 137, 84, 45, 15) to doubleArrayOf(13007360.0, 13007360.0, 13064440.0)),
            1000 to (intArrayOf(16, 16, 103, 155, 23, 83, 127, 127, 133, 238, 238, 96, 21, 225, 40, 85, 45, 54) to doubleArrayOf(13014400.0, 13014400.0, 13136349.0)),
        )
        for ((n, e) in expected) {
            val z = Resample.iris(pattern(n), n)
            points.forEachIndexed { k, (y, x) ->
                for (c in 0..2) assertTrue("n=$n point=$k canal=$c", abs(z[(y * 320 + x) * 3 + c] - e.first[k * 3 + c]) <= 1f)
            }
            for (c in 0..2) {
                var s = 0.0; var i = c
                while (i < z.size) { s += z[i]; i += 3 }
                assertEquals("moyenne n=$n canal=$c", e.second[c] / (320.0 * 320), s / (320.0 * 320), .02)
            }
        }
    }

    /* ---------------------------------------------------------------- Pl@ntNet */

    @Test fun plantNetErrors() {
        assertNull(PlantNetRules.errorOf(200))
        assertNull("404 = aucune espèce, pas une panne", PlantNetRules.errorOf(404))
        assertEquals(PlantNetError.QUOTA, PlantNetRules.errorOf(429))
        assertEquals(PlantNetError.KEY, PlantNetRules.errorOf(401))
        assertEquals(PlantNetError.KEY, PlantNetRules.errorOf(403))
        assertEquals(PlantNetError.TOO_LARGE, PlantNetRules.errorOf(413))
        assertEquals(PlantNetError.SERVER, PlantNetRules.errorOf(500))
    }
}
