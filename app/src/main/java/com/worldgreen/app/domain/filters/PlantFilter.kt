package com.worldgreen.app.domain.filters

import kotlinx.serialization.Serializable
import java.util.BitSet

/*
 * Filtres des 365 813 espèces : Kotlin pur. Chaque espèce porte des indicateurs (PlantFlag) et l'identifiant de sa famille ;
 * régions et molécules arrivent en ensembles d'identifiants (BitSet). Un filtre = une intersection, sans requête SQL.
 */

/** Indicateurs d'une espèce, un bit chacun. */
object PlantFlag {
    const val PHOTO = 1
    const val LOCAL_NAME = 1 shl 1
    const val FOOD = 1 shl 2
    /** Usage traditionnel rapporté / reconnu (EMA) / bien établi (EMA, essais cliniques). */
    const val USE = 1 shl 3
    const val USE_RECOGNISED = 1 shl 4
    const val USE_ESTABLISHED = 1 shl 5
    /** Des essais chez l'humain ont été publiés sur la plante (PubMed, tous usages confondus). */
    const val HUMAN_TRIALS = 1 shl 6
    /** Un signal de toxicité figure dans nos sources. Son absence ne veut rien dire. */
    const val TOXICITY = 1 shl 7
}

/** Niveau de preuve demandé pour les usages traditionnels (minimum). */
enum class UseLevel(val flag: Int) {
    REPORTED(PlantFlag.USE), RECOGNISED(PlantFlag.USE_RECOGNISED), ESTABLISHED(PlantFlag.USE_ESTABLISHED)
}

enum class PlantSort { NAME, PHOTO_FIRST, FAMILY }

@Serializable
data class IdName(val id: Long, val name: String)

/** Zone : un ou plusieurs codes WGSRPD de niveau 3 (« CMN », ou toute l'Afrique centrale). */
@Serializable
data class Zone(val codes: List<String>, val name: String)

@Serializable
data class PlantQuery(
    /** Nom scientifique, synonyme ou nom local. */
    val text: String = "",
    val families: List<IdName> = emptyList(),
    val zones: List<Zone> = emptyList(),
    /** Compter aussi les zones où la plante a été introduite. */
    val introduced: Boolean = false,
    val photo: Boolean = false,
    val localName: Boolean = false,
    val food: Boolean = false,
    val use: UseLevel? = null,
    val humanTrials: Boolean = false,
    val toxicity: Boolean = false,
    val molecules: List<IdName> = emptyList(),
    val sort: PlantSort = PlantSort.NAME,
) {
    val flags: Int get() = (if (photo) PlantFlag.PHOTO else 0) or (if (localName) PlantFlag.LOCAL_NAME else 0) or
        (if (food) PlantFlag.FOOD else 0) or (use?.flag ?: 0) or (if (humanTrials) PlantFlag.HUMAN_TRIALS else 0) or
        (if (toxicity) PlantFlag.TOXICITY else 0)
}

/** Index en mémoire : [flags] et [family] indexés par identifiant d'espèce (0 inutilisé ; famille < 0 = pas d'espèce). */
class PlantIndex(val flags: ByteArray, val family: ShortArray) {
    init { require(flags.size == family.size) }
    val size: Int get() = flags.size
}

/**
 * Identifiants des espèces retenues, dans l'ordre demandé. Familles et zones : au moins une de chaque liste.
 * [zones] = union des zones choisies (null si aucune) ; [must] = ensembles tous obligatoires (texte, molécules).
 * L'ordre des identifiants est celui des noms scientifiques.
 */
fun applyPlantQuery(index: PlantIndex, q: PlantQuery, zones: BitSet?, must: List<BitSet>): IntArray {
    val need = q.flags
    val fams = q.families.map { it.id.toShort() }.toHashSet()
    val out = IntArray(index.size)
    var n = 0
    for (id in 1 until index.size) {
        val fam = index.family[id]
        if (fam < 0 || (index.flags[id].toInt() and need) != need) continue
        if (fams.isNotEmpty() && fam !in fams) continue
        if (zones != null && !zones.get(id)) continue
        if (must.any { !it.get(id) }) continue
        out[n++] = id
    }
    val ids = out.copyOf(n)
    return when (q.sort) {
        PlantSort.NAME -> ids
        PlantSort.PHOTO_FIRST -> {
            val (with, without) = ids.partition { index.flags[it].toInt() and PlantFlag.PHOTO != 0 }
            (with + without).toIntArray()
        }
        // Les familles sont numérotées par ordre alphabétique ; le tri est stable, donc les noms restent en ordre.
        PlantSort.FAMILY -> ids.sortedBy { index.family[it] }.toIntArray()
    }
}

sealed interface PlantPart {
    data object Text : PlantPart
    data class Family(val f: IdName) : PlantPart
    data class InZone(val z: Zone) : PlantPart
    data class Molecule(val m: IdName) : PlantPart
    data class Use(val level: UseLevel) : PlantPart
    data object Introduced : PlantPart
    data object Photo : PlantPart
    data object LocalName : PlantPart
    data object Food : PlantPart
    data object HumanTrials : PlantPart
    data object Toxicity : PlantPart
}

fun PlantQuery.parts(): List<PlantPart> = buildList {
    if (text.isNotBlank()) add(PlantPart.Text)
    zones.forEach { add(PlantPart.InZone(it)) }
    if (introduced && zones.isNotEmpty()) add(PlantPart.Introduced)
    families.forEach { add(PlantPart.Family(it)) }
    molecules.forEach { add(PlantPart.Molecule(it)) }
    use?.let { add(PlantPart.Use(it)) }
    if (humanTrials) add(PlantPart.HumanTrials)
    if (food) add(PlantPart.Food)
    if (toxicity) add(PlantPart.Toxicity)
    if (photo) add(PlantPart.Photo)
    if (localName) add(PlantPart.LocalName)
}

fun PlantQuery.without(p: PlantPart): PlantQuery = when (p) {
    PlantPart.Text -> copy(text = "")
    is PlantPart.Family -> copy(families = families - p.f)
    is PlantPart.InZone -> copy(zones = zones - p.z)
    is PlantPart.Molecule -> copy(molecules = molecules - p.m)
    is PlantPart.Use -> copy(use = null)
    PlantPart.Introduced -> copy(introduced = false)
    PlantPart.Photo -> copy(photo = false)
    PlantPart.LocalName -> copy(localName = false)
    PlantPart.Food -> copy(food = false)
    PlantPart.HumanTrials -> copy(humanTrials = false)
    PlantPart.Toxicity -> copy(toxicity = false)
}
