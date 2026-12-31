package com.worldgreen.app.domain.community

import com.worldgreen.app.domain.BlurGrid
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.GuideDecision
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.LocationPolicy
import com.worldgreen.app.domain.Precision
import com.worldgreen.app.domain.guideDecision
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Brouillons, aperçu public, floutage identique au serveur, lecture des réponses. */
class CommunityTest {
    private val server = listOf(File("../supabase"), File("supabase")).first { it.isDirectory }
    private val draft = Draft("11111111-1111-1111-1111-111111111111", "Moringa oleifera", "Moringaceae", 3.86671, 11.51672, 8, false, "2026-05-17", "sauvage")
    private val publicJson = """{"id":"a","nom":"Moringa oleifera","famille":"Moringaceae","lat":3.86671,"lon":11.51672,"rayon_m":8,"precision":"exacte","motif":"LC",
        "mois":"2026-05","genre":"sauvage","note":"","photo":null,"pseudonyme":"Ana B","statut":"non_confirmee","confirmations":1,"a_moi":false,"confirmee_par_moi":true,"futur":1}"""
    private val shared = CommunityParsing.shared(publicJson)!!

    /* ---- mêmes règles que le serveur ---- */

    @Test fun sameGridAsTheServer() {
        val rows = File(server, "tests/mailles.csv").readLines().drop(1).map { l -> l.split(',').map { it.toDouble() } }
        assertTrue(rows.size > 800)
        rows.forEach { (lat, lon, scale, cLat, cLon) ->
            val (a, o) = cellCenter(lat, lon, scale.toInt())
            assertEquals("$lat,$lon", cLat, a, 2e-6); assertEquals("$lat,$lon", cLon, o, 2e-6)
        }
        rows.filter { it[2] == 1.0 }.forEach { r ->
            val c = BlurGrid.cellOf(r[0], r[1])
            assertEquals(r[3], c.centerLat, 2e-6); assertEquals(r[4], c.centerLon, 2e-6); assertEquals(r[5], c.radiusM, .2)
        }
    }

    @Test fun generatedServerListsAgreeWithLocationGuard() {
        val sql = File(server, "migrations").listFiles()!!.filter { it.name.endsWith("_regles.sql") }.maxBy { it.name }.readText()
        fun rows(table: String) = Regex("\\('(\\w+)', '([^']+)', '([^']+)'\\)").findAll(sql.substringAfter("insert into wg.$table").substringBefore(";")).map { it.destructured.toList() }.toList()
        val forbidden = rows("taxons_interdits").filter { it[2] == "garde" }
        val sensitive = rows("taxons_sensibles").filter { it[2] == "garde" }
        assertTrue(forbidden.size > 30 && sensitive.size > 100)
        forbidden.forEach { (rank, key, _) -> assertTrue(key, LocationGuard.isForbidden(listOf(if (rank == "genre") "$key exempla" else key))) }
        sensitive.forEach { (rank, key, _) ->
            assertTrue(key, if (rank == "famille") LocationGuard.isSensitive(listOf("Exempla exempla"), key) else LocationGuard.isSensitive(listOf(if (rank == "genre") "$key exempla" else key), null))
        }
    }

    /* ---- aperçu de ce qui sera public ---- */

    @Test fun previewNeverShowsTheExactPointOfABlurredSpecies() {
        val p = publicPlace(LocationPolicy.BLURRED, PlaceReason.THREATENED, false, 3.86671, 11.51672, 8)
        assertEquals(Precision.BLURRED, p.precision); assertTrue(p.radiusM > 5_000)
        assertNotEquals(3.86671, p.lat, 1e-4)
        assertEquals("choisir « approximative » ne rétrécit pas la zone", p, publicPlace(LocationPolicy.BLURRED, PlaceReason.THREATENED, true, 3.86671, 11.51672, 8))
    }

    @Test fun approximatePlaceLeavesThePhoneAlreadyRounded() {
        val (la, lo) = placeToSend(true, 3.86671, 11.51672)
        assertEquals(3.865, la, 1e-9); assertEquals(11.515, lo, 1e-9)
        assertEquals("un point déjà arrondi ne bouge plus", la to lo, placeToSend(true, la, lo))
        val p = publicPlace(LocationPolicy.EXACT, PlaceReason.EXACT, true, 3.86671, 11.51672, 8)
        assertEquals(Precision.APPROXIMATE, p.precision); assertEquals(1_000.0, p.radiusM, 0.0); assertEquals(la, p.lat, 0.0)
        assertEquals(3.86671 to 11.51672, placeToSend(false, 3.86671, 11.51672))
    }

    @Test fun exactPreview() {
        assertEquals(PublicPlace(3.8, 11.5, 8.0, Precision.EXACT, PlaceReason.EXACT), publicPlace(LocationPolicy.EXACT, PlaceReason.EXACT, false, 3.8, 11.5, 8))
        assertEquals(Precision.APPROXIMATE, publicPlace(LocationPolicy.EXACT, PlaceReason.EXACT, false, 3.8, 11.5, 900).precision)
    }

    @Test fun places() {
        assertTrue(isValidPlace(48.0, 2.0)); assertTrue(isValidPlace(0.0, 11.0))
        listOf(0.0 to 0.0, 90.0 to 1.0, 1.0 to 180.0, Double.NaN to 1.0, 1.0 to Double.POSITIVE_INFINITY).forEach { assertFalse("$it", isValidPlace(it.first, it.second)) }
    }

    /* ---- brouillons ---- */

    @Test fun draftDisappearsOnlyWhenTheServerHasIt() {
        assertNull(draft.after(SendOutcome.Sent(shared)))
        assertEquals(draft, draft.after(SendOutcome.Later))
        listOf("WG_LIMITE", "WG_PSEUDONYME", "over_request_rate_limit", "inconnu").forEach { assertEquals(it, draft, draft.after(SendOutcome.Refused(it))) }
        val r = draft.after(SendOutcome.Refused("WG_NOTE"))!!
        assertEquals(DraftState.REFUSED, r.state); assertEquals("WG_NOTE", r.refusal)
    }

    @Test fun sameIdentifierUntilSent() {
        val fixed = draft.after(SendOutcome.Refused("WG_NOTE"))!!.copy(note = "").corrected()
        assertEquals(draft.id, fixed.id); assertEquals(DraftState.WAITING, fixed.state); assertNull(fixed.refusal)
        val back = CommunityParsing.json.decodeFromString(Draft.serializer(), CommunityParsing.json.encodeToString(Draft.serializer(), fixed))
        assertEquals(fixed, back)
    }

    /* ---- réponses ---- */

    @Test fun readsAPublicObservation() {
        assertEquals(Precision.EXACT, shared.precision); assertEquals(2026, shared.year); assertTrue(shared.confirmedByMe); assertNull(shared.photo)
        assertEquals(Precision.BLURRED, shared.copy(precisionCode = "nouveau").precision)
        assertNull(CommunityParsing.shared("<html>")); assertNull(CommunityParsing.page("[]")); assertNull(CommunityParsing.shared("""{"id":"a"}"""))
        assertEquals(1, CommunityParsing.page("""{"observations":[$publicJson],"tronque":true}""")!!.observations.size)
    }

    @Test fun readsTroubles() {
        fun t(http: Int, body: String) = CommunityParsing.trouble(http, body)
        assertEquals(Trouble.Refused("WG_INTERDITE"), t(400, """{"code":"P0001","details":null,"hint":null,"message":"WG_INTERDITE"}"""))
        assertEquals(Trouble.SignedOut, t(400, """{"code":"P0001","message":"WG_CONNEXION"}"""))
        assertEquals(Trouble.SignedOut, t(401, """{"code":"PGRST303","message":"JWT expired"}"""))
        assertEquals(Trouble.Paused, t(540, "")); assertEquals(Trouble.Unavailable, t(503, "<html>")); assertEquals(Trouble.Unavailable, t(400, """{"message":"WG_INDISPONIBLE"}"""))
        assertEquals("base pas encore installée", Trouble.NotInstalled, t(404, """{"code":"PGRST202","message":"Could not find the function"}"""))
        assertEquals(Trouble.Refused("email_address_not_authorized"), t(400, """{"code":400,"error_code":"email_address_not_authorized","msg":"Email address not authorized"}"""))
        assertEquals(Trouble.Refused("over_email_send_rate_limit"), t(429, """{"code":429,"error_code":"over_email_send_rate_limit","msg":"x"}"""))
        assertEquals(Trouble.Refused("duplicate"), t(400, """{"statusCode":"409","error":"Duplicate","message":"The resource already exists"}"""))
        assertEquals(Trouble.Refused("over_request_rate_limit"), t(429, ""))
    }

    @Test fun phoneRulesStillApplyToServerData() {
        assertTrue(guardShared(listOf(shared.copy(species = "Cannabis sativa")), GuardContext()).isEmpty())
        val o = guardShared(listOf(shared.copy(species = "Ophrys apifera", family = "Orchidaceae", note = "près du puits")), GuardContext()).single()
        assertEquals(Precision.BLURRED, o.precision); assertNotEquals(3.86671, o.lat, 1e-4); assertEquals("", o.note)
        assertEquals(listOf(shared), guardShared(listOf(shared), GuardContext()))
    }

    @Test fun guideStopsAtTheZone() {
        val e = guideDecision(shared.toSafe(), 500.0, 2026) as GuideDecision.Allowed
        assertFalse(e.zone)
        val z = guideDecision(shared.copy(precisionCode = "floue", radiusM = 8000).toSafe(), 500.0, 2026) as GuideDecision.Allowed
        assertTrue(z.zone && z.sensitive); assertEquals(8000.0, z.radiusM, 0.0)
    }

    /* ---- textes et photo ---- */

    @Test fun textsThatGiveThePlaceAreRefused() {
        listOf("48.8566, 2.3522", "48,8566", "N 48° 51", "https://x.fr", "www.x.fr", "moi@x.fr", "06 12 34 56 78", "8FW4V75V+8Q").forEach { assertFalse(it, isSafeText(it)) }
        listOf("", "Au bord du chemin, 3 pieds.", "Haute de 1,5 m en mai 2026", "Fleurs blanches (12) & odeur d'ail").forEach { assertTrue(it, isSafeText(it)) }
        listOf("Ana B", "Élodie_93", "abc").forEach { assertTrue(it, isValidPseudonym(it)) }
        listOf("ab", "", "x@gmail.com", "Modérateur", "WorldGreen", "a<b>c", "0612345678", "-abc", "a".repeat(25)).forEach { assertFalse(it, isValidPseudonym(it)) }
    }

    @Test fun photoWithMetadataIsStopped() {
        fun seg(m: Int, vararg d: Int) = listOf(0xFF, m, 0, d.size + 2) + d.toList()
        fun jpg(vararg s: List<Int>) = (listOf(0xFF, 0xD8) + s.flatMap { it } + listOf(0xFF, 0xDA, 0, 2, 1, 2, 0xFF, 0xD9)).map { it.toByte() }.toByteArray()
        assertFalse(jpegHasMetadata(jpg(seg(0xE0, 0x4A, 0x46), seg(0xDB, 1, 2, 3))))
        assertTrue(jpegHasMetadata(jpg(seg(0xE0, 1), seg(0xE1, 0x45, 0x78))))
        assertTrue(jpegHasMetadata(jpg(seg(0xED, 1)))); assertTrue(jpegHasMetadata(jpg(seg(0xFE, 1))))
        assertTrue(jpegHasMetadata(ByteArray(0))); assertTrue(jpegHasMetadata("PNG…".toByteArray()))
    }
}
