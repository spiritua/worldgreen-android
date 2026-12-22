package com.worldgreen.app.data.geo

import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.RawOccurrence
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.longOrNull

/** Taxon du GBIF Backbone correspondant à une espèce du catalogue. */
data class GbifTaxon(val key: Long, val species: String, val matchedName: String, val family: String?)

class OccurrencePage(val total: Int, val records: List<RawOccurrence>)

/** Lecture des réponses de l'API GBIF v1 (sans dépendance Android : testé par GbifParsingTest). */
object GbifParsing {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private fun obj(text: String): JsonObject? = runCatching { json.parseToJsonElement(text) as? JsonObject }.getOrNull()
    private fun JsonObject.prim(k: String) = this[k] as? JsonPrimitive
    private fun JsonObject.str(k: String) = prim(k)?.contentOrNull?.takeIf { it.isNotBlank() }
    /** Champ texte ou liste de textes (GBIF renvoie l'un ou l'autre selon le champ et la version). */
    private fun JsonObject.text(k: String): String? = when (val e: JsonElement? = this[k]) {
        is JsonArray -> e.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ").takeIf { it.isNotBlank() }
        is JsonPrimitive -> e.contentOrNull?.takeIf { it.isNotBlank() }
        else -> null
    }

    /** species/match : seule une correspondance EXACTE d'une espèce du règne végétal est acceptée. */
    fun match(text: String, asked: String): GbifTaxon? {
        val o = obj(text) ?: return null
        if (o.str("matchType") != "EXACT" || o.str("kingdom") != "Plantae") return null
        val key = o.prim("speciesKey")?.longOrNull ?: return null
        val species = o.str("species") ?: return null
        return GbifTaxon(key, species, asked, o.str("family"))
    }

    /** species/{key}/iucnRedListCategory. */
    fun iucn(text: String): String? = obj(text)?.let { LocationGuard.iucnCode(it.str("code")) ?: LocationGuard.iucnCode(it.str("category")) }

    fun datasetTitle(text: String): String? = obj(text)?.str("title")

    fun page(text: String): OccurrencePage? {
        val o = obj(text) ?: return null
        val list = o["results"] as? JsonArray ?: return null
        return OccurrencePage(o.prim("count")?.intOrNull ?: list.size, list.mapNotNull { (it as? JsonObject)?.let(::record) })
    }

    private fun record(o: JsonObject): RawOccurrence? {
        val key = o.prim("key")?.longOrNull ?: return null
        return RawOccurrence(
            key = key,
            names = listOf(o.str("species"), o.str("acceptedScientificName"), o.str("scientificName"), o.str("verbatimScientificName")),
            species = o.str("species"), family = o.str("family"),
            lat = o.prim("decimalLatitude")?.doubleOrNull, lon = o.prim("decimalLongitude")?.doubleOrNull,
            uncertaintyM = o.prim("coordinateUncertaintyInMeters")?.doubleOrNull,
            informationWithheld = o.text("informationWithheld"), dataGeneralizations = o.text("dataGeneralizations"),
            issues = (o["issues"] as? JsonArray)?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            iucn = o.str("iucnRedListCategory"), license = o.str("license"), basis = o.str("basisOfRecord"),
            status = o.str("occurrenceStatus"), date = o.str("eventDate"), year = o.prim("year")?.intOrNull,
            observer = o.text("recordedBy"), datasetKey = o.str("datasetKey"), datasetName = o.text("datasetName"),
        )
    }
}
