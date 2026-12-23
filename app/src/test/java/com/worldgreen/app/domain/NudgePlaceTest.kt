package com.worldgreen.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NudgePlaceTest {
    private val w = 720f
    private val h = 1280f
    private fun find(side: Int, vararg b: Block) = NudgePlace.find(w, h, side, 62f, 92f, 28f, 48f, 16f, b.toList())

    @Test fun `rien autour - place demandee`() {
        assertEquals(NudgeSpot(true, h * .42f), find(1))
        assertEquals(NudgeSpot(true, h * .42f), find(-1))
    }

    @Test fun `un bouton a la place demandee - le bouton se decale sans le toucher`() {
        val croix = Block(640f, 520f, 700f, 580f)
        val s = find(1, croix)!!
        assertTrue(s.full)
        assertFalse(Block(w - 92f - 62f, s.y - 62f, w - 92f + 62f, s.y + 62f).hits(croix))
        assertEquals("l'autre côté est libre", h * .42f, find(-1, croix)!!.y)
    }

    @Test fun `liste de cartes - il se range dans la marge`() {
        val cartes = (0..12).map { Block(32f, it * 100f, w - 32f, it * 100f + 90f) }.toTypedArray()
        val s = find(1, *cartes)!!
        assertFalse(s.full)
        assertEquals(h * .42f, s.y)
    }

    @Test fun `rangee qui touche le bord - la languette l evite`() {
        val cartes = (0..12).map { Block(32f, it * 100f, w - 32f, it * 100f + 90f) }
        val rangee = Block(0f, 500f, w, 580f)
        val s = find(1, *(cartes + rangee).toTypedArray())!!
        assertFalse(s.full)
        assertFalse(Block(w - 28f, s.y - 48f, w, s.y + 48f).hits(rangee))
    }

    @Test fun `aucune place - il disparait`() = assertNull(find(1, Block(0f, 0f, w, h)))
}
