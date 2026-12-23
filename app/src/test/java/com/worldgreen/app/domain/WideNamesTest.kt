package com.worldgreen.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WideNamesTest {
    /** Quatre noms, deux axes sur trois dimensions ; « Rosa a » est la classe 0 de la tête. Partage : [bias] seul (50 % à 0). */
    private fun file(bias: Float = 0f): ByteBuffer {
        val names = listOf("Rosa a", "Rosa b", "Musa c", "Musa d"); val zones = listOf(listOf(0), listOf(0), listOf(1), listOf(2))
        val b = ByteBuffer.allocate(4096).order(ByteOrder.LITTLE_ENDIAN)
        b.put("WGN1".toByteArray()).putInt(4).putInt(2).putInt(3).putInt(3).putInt(WideNames.FEATURES).putFloat(10f).putFloat(.05f).putFloat(.01f)
        b.put("FRAGERCMN".toByteArray()).put(byteArrayOf(12, 12, 23))
        repeat(3) { b.putFloat(0f) }; floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f).forEach { b.putFloat(it) }
        repeat(WideNames.FEATURES) { b.putFloat(0f) }; repeat(WideNames.FEATURES) { b.putFloat(1f) }; repeat(2 * WideNames.FEATURES) { b.putFloat(0f) }; b.putFloat(bias)
        repeat(4) { b.putFloat(.01f) }
        shortArrayOf(0, -1, -1, -1).forEach { b.putShort(it) }
        zones.runningFold(0) { a, z -> a + z.size }.forEach { b.putInt(it) }; zones.flatten().forEach { b.putShort(it.toShort()) }
        names.runningFold(0) { a, n -> a + n.length }.forEach { b.putInt(it) }; names.forEach { b.put(it.toByteArray()) }
        b.put(byteArrayOf(100, 0, 50, 50, 0, 90, 0, 100))
        return ByteBuffer.wrap(b.array().copyOf(b.position()))
    }
    private val head = floatArrayOf(.9f, .1f, 0f)

    @Test fun sharesTheAnswerWithOtherSpecies() {
        val a = WideNames(file()).answer(floatArrayOf(0f, 1f, 0f), head, head, emptySet())
        assertEquals(1f, a.known.sum() + a.others.map { it.score }.sum(), 1e-4f)
        assertEquals(.45f, a.known[0], 1e-4f)
        assertEquals(listOf("Musa d", "Musa c", "Rosa b"), a.others.map { it.name })
        assertTrue(a.others.none { it.name == "Rosa a" }); assertNull(a.others[0].fit)
        assertEquals(.9f, WideNames(file(9f)).answer(floatArrayOf(0f, 1f, 0f), head, head, emptySet()).known[0], 1e-3f)
    }

    @Test fun placeMovesNamesWithoutExcludingThem() {
        val a = WideNames(file()).answer(floatArrayOf(0f, 1f, 0f), head, head, setOf("FRA"))
        assertEquals("Musa c", a.others.maxBy { if (it.fit == ZoneFit.NEARBY) it.score else 0f }.name)
        assertEquals(ZoneFit.INSIDE, a.others.first { it.name == "Rosa b" }.fit)
        assertEquals(ZoneFit.OUTSIDE, a.others.first { it.name == "Musa d" }.fit)
        assertEquals(3, a.others.size); assertTrue(a.others.all { it.score > 0 })
    }

    @Test fun damagedFileIsRefused() {
        val f = file(); val cut = ByteBuffer.wrap(f.array().copyOf(f.capacity() - 1))
        assertThrows(IllegalStateException::class.java) { WideNames(cut) }
    }
}
