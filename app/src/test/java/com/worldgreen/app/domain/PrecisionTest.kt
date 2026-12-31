package com.worldgreen.app.domain

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

class PrecisionTest {
    private val sha = "a".repeat(64)

    @Test fun manifestIsStrict() {
        val m = PackManifest.parse(sequenceOf("# commentaire", "version\t1", "tour.tflite\t100\t$sha\thttps://exemple.org/tour", "tete.bin\t5\t$sha\thttps://exemple.org/tete"))
        assertEquals("1", m.version); assertEquals(105L, m.bytes); assertEquals("tete.bin", m.files[1].name)
        for (bad in listOf("tour\t100\t$sha\thttp://exemple.org/x", "tour\t100\tabc\thttps://exemple.org/x", "../tour\t100\t$sha\thttps://exemple.org/x", "tour\t0\t$sha\thttps://exemple.org/x"))
            assertThrows(IllegalArgumentException::class.java) { PackManifest.parse(sequenceOf("version\t1", bad)) }
    }

    private fun asset(name: String) = listOf(File("src/main/assets/precision/$name"), File("app/src/main/assets/precision/$name")).first { it.exists() }.useLines { PackManifest.parse(it) }

    @Test fun embeddedManifestsShareTheBigFiles() {
        val old = asset("pack-1.tsv"); val now = asset("pack.tsv")
        assertEquals(listOf("tour.tflite", "noms.bin", "tete.bin"), old.files.map { it.name })
        for (m in listOf(old, now)) {
            assertTrue(m.files.all { it.url.startsWith("https://github.com/spiritua/worldgreen-android/releases/download/") })
            for (role in listOf("tour", "noms", "tete")) assertTrue(m.file(role).bytes > 0)
        }
        // Un fichier changé porte un nouveau nom : l'ancien reste en service jusqu'à la bascule.
        val same = now.files.filter { it.name in old.files.map { o -> o.name } }
        assertTrue(same.all { it in old.files })
        val sizes = old.files.associate { it.name to it.bytes }
        assertEquals(listOf(now.file("tete")), now.missing { sizes[it] ?: 0 })
        assertTrue(now.missing { sizes[it] ?: 0 }.sumOf { it.bytes } < 5_000_000)
    }

    @Test fun oldPackServesUntilTheNewOneIsVerified() {
        fun pack(v: String, head: String, sha: Char) = PackManifest(v, listOf(PackFile("tour.tflite", "https://a", 100, "a".repeat(64)), PackFile(head, "https://b", 5, "$sha".repeat(64))))
        val v1 = pack("1", "tete.bin", 'b'); val v2 = pack("2", "tete-2.bin", 'c'); val known = listOf(v2, v1)
        val disk = hashMapOf("tour.tflite" to 100L, "tete.bin" to 5L)
        assertEquals(v1, PackManifest.installed(known, v1.stamp) { disk[it] ?: 0 })
        disk["tete-2.bin"] = 5   // reçu, mais bascule pas encore écrite
        assertEquals(v1, PackManifest.installed(known, v1.stamp) { disk[it] ?: 0 })
        disk.remove("tete.bin")
        assertEquals(v2, PackManifest.installed(known, v2.stamp) { disk[it] ?: 0 })
        assertNull(PackManifest.installed(known, null) { disk[it] ?: 0 }); disk["tour.tflite"] = 99
        assertNull(PackManifest.installed(known, v2.stamp) { disk[it] ?: 0 })
    }

    @Test fun weakPhonesAreRefused() {
        val gib = 1L shl 30
        assertEquals(PrecisionLimit.ABI, PrecisionRules.limit(false, 8 * gib))
        assertEquals(PrecisionLimit.MEMORY, PrecisionRules.limit(true, 3 * gib))
        assertNull(PrecisionRules.limit(true, 3_600L * 1024 * 1024))
        assertTrue(PrecisionRules.memoryOk(gib, 200L shl 20)); assertTrue(!PrecisionRules.memoryOk(800L shl 20, 200L shl 20))
    }

    @Test fun spaceKeepsAMargin() {
        val big = 380_000_000L
        assertEquals(0, PrecisionRules.missingSpace(big, 0, big + PrecisionRules.SPACE_MARGIN))
        assertEquals(1, PrecisionRules.missingSpace(big, 0, big - 1 + PrecisionRules.SPACE_MARGIN))
        assertEquals(0, PrecisionRules.missingSpace(big, big, PrecisionRules.SPACE_MARGIN))
        // Une mise à jour de 2 Mo n'exige pas 200 Mo libres.
        assertEquals(0, PrecisionRules.missingSpace(2_000_000, 0, 2_000_000 + PrecisionRules.SMALL_MARGIN))
    }

    @Test fun resumeOnlyAtTheRightPlace() {
        assertEquals(500L, PrecisionRules.resumeAt(206, "bytes 500-999/1000", 500, 1000))
        assertNull(PrecisionRules.resumeAt(206, "bytes 400-999/1000", 500, 1000))
        assertNull(PrecisionRules.resumeAt(206, "bytes 500-1999/2000", 500, 1000))
        assertNull(PrecisionRules.resumeAt(206, null, 500, 1000))
        // Le serveur renvoie tout le fichier : on repart du début.
        assertEquals(0L, PrecisionRules.resumeAt(200, null, 500, 1000))
        assertNull(PrecisionRules.resumeAt(404, null, 0, 1000))
    }

    private fun head(share: Float = 0f, t: Float = 1f): PrecisionHead {
        val b = ByteBuffer.allocate(4 + 8 + 20 + 3 * 8 + 3 * 2 + 9 * 4).order(ByteOrder.LITTLE_ENDIAN)
        b.put("WGP2".toByteArray()).putInt(3).putInt(2).putFloat(share).putFloat(t).putFloat(.97f).putFloat(.9f).putFloat(1f)
        repeat(3) { b.putFloat(.1f) }; b.putFloat(0f).putFloat(0f).putFloat(-1000f)
        b.put(byteArrayOf(10, 0, 0, 10, 0, 0))
        floatArrayOf(5f, 0f, 0f, 0f, 5f, 0f, 0f, 0f, 0f).forEach { b.putFloat(it) }
        return PrecisionHead.parse(b.array())
    }

    @Test fun headReadsVectorAndQuickAnswer() {
        val q = floatArrayOf(.1f, .8f, .1f)
        val p = head().probabilities(floatArrayOf(1f, 0f), q)
        assertEquals(1f, p.sum(), 1e-5f); assertTrue(p[0] > p[1] && p[2] < 1e-6f)
        assertEquals(.7311f, p[0], 1e-3f)
        // Le modèle embarqué pèse selon sa part ; la température adoucit.
        assertTrue(head(share = 1f).probabilities(floatArrayOf(1f, 0f), q)[1] > p[1])
        assertTrue(head(t = 3f).probabilities(floatArrayOf(1f, 0f), q)[0] < p[0])
        assertEquals(LevelThresholds(.97f, .9925f, 1f), head().levels); assertTrue(head().kinds(floatArrayOf(1f, 0f)).let { it[0] > .9f })
    }

    @Test fun secondFormatAddsMarketProduce() {
        assertNull(head().produce)
        val keys = "manioc\nsafou".toByteArray()
        val b = ByteBuffer.allocate(12 + keys.size + 3 * 8 + 3 * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.putInt(3).putFloat(1f).putInt(keys.size).put(keys)
        repeat(3) { b.putFloat(.1f) }; repeat(3) { b.putFloat(0f) }; b.put(byteArrayOf(0, 50, 50, 0, 0, 0)); b.rewind()
        val p = ProduceHead.read(b, 2)
        assertEquals(listOf("manioc", "safou"), p.keys); assertTrue(!b.hasRemaining())
        val x = p.probabilities(floatArrayOf(1f, 0f)); assertEquals(3, x.size); assertTrue(x[1] > .9f)
        assertThrows(IllegalStateException::class.java) { ProduceHead.read(ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN), 2) }
    }

    @Test fun headRefusesDamagedFiles() {
        assertThrows(IllegalStateException::class.java) { PrecisionHead.parse(ByteArray(40)) }
    }

    /** Valeurs obtenues avec Pillow (BICUBIC, 7 -> 3 et 3 -> 5). */
    @Test fun bicubicMatchesPillow() {
        fun grey(vararg v: Int) = IntArray(v.size) { v[it] shl 16 or (v[it] shl 8) or v[it] or (255 shl 24) }
        val a = grey(*IntArray(49) { it * 37 % 256 })
        assertArrayEquals(PILLOW_7_3, Resample.square(a, 7, 3, Resample.Filter.BICUBIC).map { it and 255 }.toIntArray())
        val b = grey(0, 255, 0, 255, 0, 255, 10, 20, 30)
        assertArrayEquals(PILLOW_3_5, Resample.square(b, 3, 5, Resample.Filter.BICUBIC).map { it and 255 }.toIntArray())
    }

    @Test fun inputIsPlanarAndNormalised() {
        val n = 224; val x = PrecisionInput.of(IntArray(n * n) { 0xFF0000 }, n)
        assertEquals(3 * n * n, x.size); assertEquals((1f - .48145466f) / .26862954f, x[0], 1e-5f); assertEquals(-.4578275f / .26130258f, x[n * n], 1e-5f)
    }

    private companion object {
        val PILLOW_7_3 = intArrayOf(29, 113, 197, 36, 120, 204, 43, 127, 211)
        val PILLOW_3_5 = intArrayOf(0, 97, 255, 97, 0, 100, 126, 165, 125, 99, 255, 154, 0, 154, 255, 107, 65, 2, 74, 121, 0, 2, 22, 17, 14)
    }
}
