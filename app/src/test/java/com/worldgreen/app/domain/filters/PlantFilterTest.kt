package com.worldgreen.app.domain.filters

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.BitSet

class PlantFilterTest {
    private fun bits(vararg i: Int) = BitSet().apply { i.forEach { set(it) } }

    /** 5 espèces ; la 4 n'existe pas (trou d'identifiant). */
    private val index = PlantIndex(
        byteArrayOf(
            0, PlantFlag.PHOTO.toByte(), (PlantFlag.PHOTO or PlantFlag.TOXICITY).toByte(), PlantFlag.USE.toByte(), 0,
            (PlantFlag.USE or PlantFlag.USE_RECOGNISED or PlantFlag.LOCAL_NAME).toByte(),
        ),
        shortArrayOf(-1, 2, 1, 2, -1, 1),
    )

    private fun run(q: PlantQuery, zones: BitSet? = null, mol: List<BitSet> = emptyList()) = applyPlantQuery(index, q, zones, mol)

    @Test fun noFilterReturnsEverySpecies() = assertArrayEquals(intArrayOf(1, 2, 3, 5), run(PlantQuery()))

    @Test fun flagsAreIntersected() {
        assertArrayEquals(intArrayOf(2), run(PlantQuery(photo = true, toxicity = true)))
        assertArrayEquals(intArrayOf(3, 5), run(PlantQuery(use = UseLevel.REPORTED)))
        assertArrayEquals(intArrayOf(5), run(PlantQuery(use = UseLevel.RECOGNISED)))
        assertArrayEquals(intArrayOf(), run(PlantQuery(use = UseLevel.ESTABLISHED)))
    }

    @Test fun familiesZonesAndMolecules() {
        assertArrayEquals(intArrayOf(2, 5), run(PlantQuery(families = listOf(IdName(1, "A")))))
        assertArrayEquals(intArrayOf(2, 3), run(PlantQuery(), zones = bits(2, 3, 4)))
        assertArrayEquals(intArrayOf(3), run(PlantQuery(), mol = listOf(bits(1, 3), bits(3, 5))))
    }

    @Test fun sorts() {
        assertArrayEquals(intArrayOf(1, 2, 3, 5), run(PlantQuery(sort = PlantSort.PHOTO_FIRST)))
        assertArrayEquals(intArrayOf(2, 5, 1, 3), run(PlantQuery(sort = PlantSort.FAMILY)))
    }

    @Test fun partsAreRemovableOneByOne() {
        val q = PlantQuery(
            "vernonia", listOf(IdName(1, "A")), listOf(Zone(listOf("CMN"), "Cameroun")), introduced = true, photo = true, localName = true, food = true,
            use = UseLevel.REPORTED, humanTrials = true, toxicity = true, molecules = listOf(IdName(2, "Quercetin")),
        )
        assertEquals(11, q.parts().size)
        assertEquals(PlantQuery(), q.parts().fold(q) { acc, p -> acc.without(p) })
    }
}
