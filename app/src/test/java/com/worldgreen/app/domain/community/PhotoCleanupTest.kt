package com.worldgreen.app.domain.community

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoCleanupTest {
    /** [refusals] : nombre d'effacements que le serveur annonce réussis sans rien faire. */
    private class Fake(var stored: Set<String>, var used: Set<String> = emptySet(), var online: Boolean = true, var refusals: Int = 0) : PhotoServer {
        val asked = mutableListOf<List<String>>()
        override suspend fun stored() = stored.takeIf { online }
        override suspend fun used() = used.takeIf { online }
        override suspend fun delete(names: List<String>) {
            asked += names
            if (refusals > 0) refusals-- else stored = stored - names.toSet()
        }
    }
    private fun clean(w: Set<String>, s: PhotoServer) = runBlocking { cleanPhotos(w, s) }

    @Test fun `un premier effacement raté est repris, puis plus rien ne reste`() {
        val s = Fake(setOf("a.jpg", "b.jpg"), used = setOf("b.jpg"), refusals = 1)
        val left = clean(setOf("a.jpg"), s)
        assertEquals(setOf("a.jpg"), left)
        assertEquals(emptySet<String>(), clean(left, s))
        assertEquals(setOf("b.jpg"), s.stored)
    }

    @Test fun `sans réseau, l'attente est gardée et rien n'est demandé`() {
        val s = Fake(setOf("a.jpg"), online = false)
        assertEquals(setOf("a.jpg"), clean(setOf("a.jpg"), s))
        assertEquals(0, s.asked.size)
        s.online = true
        assertEquals(emptySet<String>(), clean(setOf("a.jpg"), s))
        assertEquals(emptySet<String>(), s.stored)
    }

    @Test fun `la photo d'une observation toujours présente n'est jamais effacée`() {
        val s = Fake(setOf("ancienne.jpg", "nouvelle.jpg"), used = setOf("nouvelle.jpg"))
        assertEquals(emptySet<String>(), clean(setOf("ancienne.jpg", "nouvelle.jpg"), s))
        assertEquals(listOf(listOf("ancienne.jpg")), s.asked)
        assertEquals(setOf("nouvelle.jpg"), s.stored)
    }

    @Test fun `déjà effacée : rien à refaire`() {
        val s = Fake(emptySet())
        assertEquals(emptySet<String>(), clean(setOf("a.jpg"), s))
        assertEquals(0, s.asked.size)
    }
}
