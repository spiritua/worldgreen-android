package com.worldgreen.app.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AdsRulesTest {
    private val google = "0".repeat(754) + "1"

    @Test fun `en Europe, seul un accord explicite autorise une annonce`() {
        assertTrue(AdsRules.mayLoad(true, true, true, "1111000000", google))
        assertFalse("refus : Google dit pourtant « obtenu »", AdsRules.mayLoad(true, true, true, "0000000000", "0".repeat(800)))
        assertFalse("Google refusé seul", AdsRules.mayLoad(true, true, true, "1111000000", "1".repeat(754) + "0"))
        assertFalse("aucun message publié : « non requis »", AdsRules.mayLoad(true, false, true, null, null))
        assertFalse("réponse absente ou coupée", AdsRules.mayLoad(true, true, true, "1", "1"))
        assertFalse("panne", AdsRules.mayLoad(false, false, true, "1111000000", google))
    }

    @Test fun `hors d'Europe, la réponse de Google suffit`() {
        assertTrue(AdsRules.mayLoad(true, false, false, null, null))
        assertFalse(AdsRules.mayLoad(false, false, false, null, null))
    }

    @Test fun `un seul indice européen, ou aucun indice, exige l'accord`() {
        assertTrue(AdsRules.consentZone(listOf("fr", null, "CM"), "Africa/Douala"))
        assertTrue(AdsRules.consentZone(listOf("cm", "cm", "FR"), "Africa/Douala"))
        assertTrue(AdsRules.consentZone(listOf("", null, "US"), "Europe/Paris"))
        assertTrue(AdsRules.consentZone(listOf("re", "", ""), "Indian/Reunion"))
        assertTrue(AdsRules.consentZone(listOf(null, "", ""), "Africa/Douala"))
        assertFalse(AdsRules.consentZone(listOf("cm", "cm", "CM"), "Africa/Douala"))
    }
}
