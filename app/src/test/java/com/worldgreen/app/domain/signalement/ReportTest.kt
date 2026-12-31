package com.worldgreen.app.domain.signalement

import com.worldgreen.app.domain.community.CommunityParsing
import kotlinx.serialization.builtins.ListSerializer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.time.LocalDate

/** Contrôles du formulaire, accord avec le serveur, lecture des réponses, textes qui ne trompent pas. */
class ReportTest {
    private val sql = listOf(File("../supabase"), File("supabase")).first { it.isDirectory }.let { File(it, "migrations/20261231120000_signalements.sql").readText() }
    private val today = LocalDate.of(2026, 12, 31)
    private val ok = ReportDraft("a", "espece_protegee", "Prunus africana", 5.43217, 10.12346, 8, "", "2026-12-30", "Trois arbres abattus près de la piste")

    @Test fun completeDraftHasNoGap() {
        assertEquals(emptyList<ReportGap>(), ok.gaps(today))
        assertEquals("plante facultative", emptyList<ReportGap>(), ok.copy(species = "").gaps(today))
        assertEquals("lieu décrit avec des mots", emptyList<ReportGap>(), ok.copy(lat = null, lon = null, place = "Forêt au nord du village").gaps(today))
    }

    @Test fun gapsAreFound() {
        assertEquals(listOf(ReportGap.KIND), ok.copy(kindCode = null).gaps(today))
        assertEquals(listOf(ReportGap.PLACE), ok.copy(lat = null, lon = null).gaps(today))
        assertEquals(listOf(ReportGap.PLACE), ok.copy(lat = 0.0, lon = 0.0).gaps(today))
        assertEquals(listOf(ReportGap.PLACE), ok.copy(place = "chez x@y.fr").gaps(today))
        assertEquals(listOf(ReportGap.DATE), ok.copy(day = "2027-01-01").gaps(today))
        assertEquals(listOf(ReportGap.DATE), ok.copy(day = "hier").gaps(today))
        assertEquals(listOf(ReportGap.DESCRIPTION), ok.copy(description = "trop court").gaps(today))
        assertEquals(listOf(ReportGap.DESCRIPTION), ok.copy(description = "Appelez le 06 12 34 56 78 pour en savoir plus").gaps(today))
    }

    @Test fun datesAndNumbersAreNotPersonalData() {
        listOf("Vu le 12/12/2026 à 14 h 30", "environ 1 500 plants sur 2,5 hectares", "PK 125, route N3").forEach { assertFalse(it, hasPersonalData(it)) }
        listOf("a@b.fr", "https://exemple.fr", "www.exemple.fr", "+237 6 12 34 56 78", "0612345678").forEach { assertTrue(it, hasPersonalData(it)) }
    }

    @Test fun nothingIsKeptForAnEmptyForm() {
        assertFalse(ReportDraft("a", "plante_interdite", "Cannabis sativa", day = "2026-12-30").worthKeeping)
        assertTrue(ok.worthKeeping)
    }

    @Test fun codesAndLimitsAgreeWithTheServer() {
        fun list(before: String) = Regex(Regex.escape(before) + " in \\(([^)]*)\\)").find(sql)!!.groupValues[1].split(",").map { it.trim().trim('\'') }.toSet()
        assertEquals(ReportKind.entries.map { it.code }.toSet(), list("check (type"))
        assertEquals(RejectReason.entries.map { it.code }.toSet(), list("check (motif"))
        assertEquals(AccessReason.entries.map { it.code }.toSet(), list("p_raison not"))
        assertTrue(sql.contains("wg.sig_texte(p_description, $DESCRIPTION_MIN, $DESCRIPTION_MAX,"))
        assertTrue(sql.contains("wg.sig_texte(p_lieu, $PLACE_MIN, $PLACE_MAX,"))
        assertTrue(sql.contains("wg.sig_texte(p_espece, 2, $SPECIES_MAX,"))
        assertTrue(sql.contains("between 100 and $REPORT_PHOTO_BYTES"))
    }

    @Test fun serverAnswersAreRead() {
        val j = CommunityParsing.json
        val r = j.decodeFromString(ListSerializer(SentReport.serializer()), """[{"id":"x","type":"plante_interdite","espece":null,"lat":null,"lon":null,"precision_m":null,"lieu":"Marché","jour":"2026-05-17",
            "description":"d","photo":false,"etat":"rejete","motif":"insuffisant","note":"","cree_le":"2026-12-31T09:15:02.123456+00:00","decide_le":"2026-12-31T10:00:00+00:00","suppression_demandee_le":null,"effacement_le":"2027-03-31T10:00:00+00:00","futur":1}]""").single()
        assertEquals(ReportState.REJECTED, r.state); assertEquals(RejectReason.INCOMPLETE, RejectReason.of(r.reason)); assertEquals(ReportKind.FORBIDDEN, r.kind)
        assertEquals("2026-12-31T09:15:02.123456Z", parseInstant(r.sentAt).toString())
        assertEquals("une suppression demandée passe avant l'état", ReportState.WITHDRAWN, r.copy(withdrawnAt = "2026-12-31T10:00:00+00:00").state)
        assertEquals("état inconnu : en attente", ReportState.RECEIVED, r.copy(stateCode = "nouveau").state)
        assertFalse("sans réponse claire, le service est fermé", j.decodeFromString(ReportService.serializer(), "{}").open)
        assertNull(parseInstant("hier"))
    }

    /** L'appli ne promet jamais qu'une autorité est prévenue et ne donne aucun numéro d'urgence. */
    @Test fun textsNeverPretendAnAuthorityIsNotified() {
        val res = listOf(File("src/main/res"), File("app/src/main/res")).first { it.isDirectory }
        res.listFiles { f -> f.name in setOf("values", "values-en") }!!.flatMap { it.listFiles()!!.toList() }.filter { it.name.startsWith("strings") }.forEach { f ->
            assertFalse(f.path, Regex("signaler aux autorités|report to the authorities|transmis aux autorités", RegexOption.IGNORE_CASE).containsMatchIn(f.readText()))
        }
        listOf("values" to "Aucune autorité n’est prévenue", "values-en" to "No authority is notified").forEach { (d, t) ->
            val s = File(res, "$d/strings_signalements.xml").readText()
            assertTrue(s.contains(t))
            assertFalse("aucun numéro inventé", Regex(">[^<]*\\b(15|17|18|112|911|117|118|119)\\b[^<]*<").containsMatchIn(s))
        }
    }
}
