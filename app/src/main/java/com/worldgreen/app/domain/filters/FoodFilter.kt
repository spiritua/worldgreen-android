package com.worldgreen.app.domain.filters

import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.GiLevel
import com.worldgreen.app.domain.giLevel
import com.worldgreen.app.domain.onePerFood
import kotlinx.serialization.Serializable

/*
 * Filtres et classement des aliments : Kotlin pur, sans Android (testé dans FoodFilterTest).
 *
 * Méthode : 1. on garde les aliments qui passent les filtres ; un aliment présent dans plusieurs tables ne compte qu'une fois,
 * avec les valeurs d'une seule table (la préférée parmi celles qui donnent tous les nutriments demandés) ; 2. un aliment sans donnée pour un nutriment demandé est
 * écarté et compté ; 3. pour chaque critère, l'aliment reçoit un rang de 0 à 100 = part des aliments restants qu'il
 * devance (les ex æquo se partagent le rang) ; 4. la note est la moyenne simple de ces rangs.
 */

enum class Direction { MOST, LEAST }

/** Base de comparaison des teneurs. */
enum class Basis { PER_100G, PER_100KCAL, PER_PORTION }

/** Source d'une fiche. */
enum class FoodSource { ENRICHED, USDA_SR, USDA_FOUNDATION, CIQUAL }

/**
 * Forme de l'aliment, pour que séchés, poudres et épices (concentrés par le retrait d'eau) ne masquent pas le reste.
 * ALL : tout ; NOT_CONCENTRATED : sans séchés, poudres, farines, épices ni produits préparés à moins de 15 % d'eau ;
 * FRESH : cru, au moins la moitié d'eau, hors épices.
 */
enum class FoodForm { ALL, NOT_CONCENTRATED, FRESH }

@Serializable
data class Criterion(val key: String, val dir: Direction)

@Serializable
data class Bound(val key: String, val min: Double? = null, val max: Double? = null)

const val SORT_SCORE = "score"
const val SORT_NAME = "name"

@Serializable
data class FoodFilter(
    val query: String = "",
    val criteria: List<Criterion> = emptyList(),
    val bounds: List<Bound> = emptyList(),
    val cats: Set<FoodCat> = emptySet(),
    val states: Set<FoodState> = emptySet(),
    val sources: Set<FoodSource> = emptySet(),
    val form: FoodForm = FoodForm.ALL,
    val allergens: Set<String> = emptySet(),
    val gi: Set<GiLevel> = emptySet(),
    val basis: Basis = Basis.PER_100G,
    /** [SORT_SCORE], [SORT_NAME] ou la clé d'un critère. */
    val sort: String = SORT_SCORE,
) {
    /** Nutriments dont la donnée est exigée. */
    val keys: List<String> get() = (criteria.map { it.key } + bounds.map { it.key }).distinct()
}

/** Ce que le filtre a besoin de savoir d'un aliment. [amounts] : teneurs pour 100 g ; clé absente = sans donnée. */
class FoodFacts(
    val id: String,
    val name: String,
    val cat: FoodCat,
    val state: FoodState,
    val source: FoodSource,
    val amounts: Map<String, Amount>,
    val searchText: String = "",
    val portionG: Double? = null,
    /** Allergènes signalés sur la fiche ; vide = aucune mention, ce qui ne prouve pas leur absence. */
    val allergens: Set<String> = emptySet(),
    val gi: Double? = null,
    /** Teneurs publiées sur matière sèche (« 0% moisture ») : pas comparables à un aliment tel quel. */
    val dryMatter: Boolean = false,
    /** Fiches du même aliment dans le même état, de la préférée à la moins préférée (celle-ci comprise). */
    val variants: List<String> = emptyList(),
)

class FoodRow(val food: FoodFacts, val score: Double?, val amounts: Map<String, Amount>)

class FoodResult(
    val rows: List<FoodRow>,
    /** Nutriment -> nombre d'aliments écartés faute de donnée (parmi ceux qui passent les autres filtres). */
    val missing: Map<String, Int>,
    /** Écartés car non comparables dans la base choisie (énergie quasi nulle, matière sèche, pas de portion). */
    val notComparable: Int,
)

/** Sous ce seuil (kcal pour 100 g), rapporter à 100 kcal n'a pas de sens (sel, eau de cuisson…). */
const val MIN_KCAL = 5.0
private const val ENERGY = "energie_kcal"
private const val WATER = "eau_g"

/** Coefficient de la base choisie, ou null si l'aliment n'y est pas comparable. */
fun FoodFacts.basisFactor(basis: Basis): Double? = when {
    dryMatter -> null
    basis == Basis.PER_100G -> 1.0
    basis == Basis.PER_100KCAL -> (amounts[ENERGY] as? Amount.Exact)?.v?.takeIf { it >= MIN_KCAL }?.let { 100.0 / it }
    else -> portionG?.takeIf { it > 0 }?.let { it / 100.0 }
}

private fun FoodFacts.water(): Double? = (amounts[WATER] as? Amount.Exact)?.v

fun FoodFacts.matches(form: FoodForm): Boolean = when (form) {
    FoodForm.ALL -> true
    FoodForm.NOT_CONCENTRATED -> {
        val w = water()
        !dryMatter && cat != FoodCat.EPICE && state != FoodState.SECHE && state != FoodState.FARINE &&
            // Produit préparé presque sans eau (isolat, tofu lyophilisé, farine grillée…). Noix et grains crus en ont toujours peu.
            !(state != FoodState.CRU && cat != FoodCat.NOIX && w != null && w < 15.0)
    }
    FoodForm.FRESH -> !dryMatter && cat != FoodCat.EPICE && state == FoodState.CRU && (water() ?: 0.0) >= 50.0
}

private fun FoodFacts.passes(f: FoodFilter): Boolean =
    (f.cats.isEmpty() || cat in f.cats) &&
        (f.states.isEmpty() || state in f.states) &&
        (f.sources.isEmpty() || source in f.sources) &&
        (f.allergens.isEmpty() || allergens.any { it in f.allergens }) &&
        (f.gi.isEmpty() || (gi != null && giLevel(gi) in f.gi)) &&
        (f.query.isBlank() || f.query.split(' ').all { it.isEmpty() || searchText.contains(it) }) &&
        matches(f.form)

/** Applique [f] à [foods], déjà triés par nom (cet ordre départage les ex æquo). [FoodFilter.query] est déjà normalisée. */
fun applyFoodFilter(foods: List<FoodFacts>, f: FoodFilter): FoodResult {
    val keys = f.keys
    val missing = LinkedHashMap<String, Int>()
    keys.forEach { missing[it] = 0 }
    var notComparable = 0
    val kept = ArrayList<FoodRow>()
    val once = onePerFood(foods.filter { it.passes(f) }, { it.id }, { it.variants }) { food ->
        keys.all { it in food.amounts } && (keys.isEmpty() || food.basisFactor(f.basis) != null)
    }
    for (food in once) {
        if (keys.isEmpty()) { kept += FoodRow(food, null, emptyMap()); continue }
        val absent = keys.filter { it !in food.amounts }
        if (absent.isNotEmpty()) { absent.forEach { missing[it] = missing.getValue(it) + 1 }; continue }
        val factor = food.basisFactor(f.basis)
        if (factor == null) { notComparable++; continue }
        val shown = keys.associateWith { food.amounts.getValue(it).times(factor) }
        if (f.bounds.all { b -> shown.getValue(b.key).within(b.min, b.max) }) kept += FoodRow(food, null, shown)
    }
    if (f.criteria.isEmpty()) return FoodResult(kept, missing, notComparable)

    val ranks = f.criteria.map { c -> percentiles(kept.map { it.amounts.getValue(c.key).rankValue(c.dir) }, c.dir) }
    val scored = kept.mapIndexed { i, r -> FoodRow(r.food, ranks.sumOf { it[i] } / ranks.size, r.amounts) }
    val byKey = f.criteria.firstOrNull { it.key == f.sort }
    val sorted = when {
        f.sort == SORT_NAME -> scored
        byKey != null -> {
            val v = compareBy<FoodRow> { it.amounts.getValue(byKey.key).rankValue(byKey.dir) }
            scored.sortedWith(if (byKey.dir == Direction.MOST) v.reversed() else v)
        }
        else -> scored.sortedByDescending { it.score }
    }
    return FoodResult(sorted, missing, notComparable)
}

/** Rang centile de chaque valeur : part (0 à 100) des autres qu'elle devance, les ex æquo comptant pour moitié. */
fun percentiles(values: List<Double>, dir: Direction): DoubleArray {
    val n = values.size
    if (n <= 1) return DoubleArray(n) { 100.0 }
    val order = values.indices.sortedBy { values[it] }
    val out = DoubleArray(n)
    var i = 0
    while (i < n) {
        var j = i
        while (j + 1 < n && values[order[j + 1]] == values[order[i]]) j++
        val p = 100.0 * ((i + j) / 2.0) / (n - 1)
        for (k in i..j) out[order[k]] = if (dir == Direction.MOST) p else 100.0 - p
        i = j + 1
    }
    return out
}

/* ------------------------------------------------------------ filtres actifs */

/** Un filtre actif, affichable en puce et retirable seul. */
sealed interface FoodPart {
    data object Query : FoodPart
    data class Crit(val c: Criterion) : FoodPart
    data class Range(val b: Bound) : FoodPart
    data class Cat(val c: FoodCat) : FoodPart
    data class State(val s: FoodState) : FoodPart
    data class Source(val s: FoodSource) : FoodPart
    data class Form(val f: FoodForm) : FoodPart
    data class Allergen(val a: String) : FoodPart
    data class Gi(val g: GiLevel) : FoodPart
    data class PerBasis(val b: Basis) : FoodPart
}

fun FoodFilter.parts(): List<FoodPart> = buildList {
    if (query.isNotBlank()) add(FoodPart.Query)
    criteria.forEach { add(FoodPart.Crit(it)) }
    bounds.forEach { add(FoodPart.Range(it)) }
    if (form != FoodForm.ALL) add(FoodPart.Form(form))
    cats.forEach { add(FoodPart.Cat(it)) }
    states.forEach { add(FoodPart.State(it)) }
    sources.forEach { add(FoodPart.Source(it)) }
    allergens.forEach { add(FoodPart.Allergen(it)) }
    gi.forEach { add(FoodPart.Gi(it)) }
    if (basis != Basis.PER_100G) add(FoodPart.PerBasis(basis))
}

fun FoodFilter.without(p: FoodPart): FoodFilter = when (p) {
    FoodPart.Query -> copy(query = "")
    is FoodPart.Crit -> copy(criteria = criteria - p.c, sort = if (sort == p.c.key) SORT_SCORE else sort)
    is FoodPart.Range -> copy(bounds = bounds - p.b)
    is FoodPart.Cat -> copy(cats = cats - p.c)
    is FoodPart.State -> copy(states = states - p.s)
    is FoodPart.Source -> copy(sources = sources - p.s)
    is FoodPart.Form -> copy(form = FoodForm.ALL)
    is FoodPart.Allergen -> copy(allergens = allergens - p.a)
    is FoodPart.Gi -> copy(gi = gi - p.g)
    is FoodPart.PerBasis -> copy(basis = Basis.PER_100G)
}

/** Un critère par nutriment : redemander le même le remplace ; même sens = retrait. */
fun FoodFilter.toggle(c: Criterion): FoodFilter =
    if (c in criteria) without(FoodPart.Crit(c))
    else if (criteria.any { it.key == c.key }) copy(criteria = criteria.map { if (it.key == c.key) c else it })
    else copy(criteria = criteria + c)

fun FoodFilter.withBound(key: String, min: Double?, max: Double?): FoodFilter {
    val b = if (min == null && max == null) null else Bound(key, min, max)
    val at = bounds.indexOfFirst { it.key == key }
    return copy(bounds = when {
        b == null -> bounds.filter { it.key != key }
        at >= 0 -> bounds.mapIndexed { i, old -> if (i == at) b else old }
        else -> bounds + b
    })
}

/** Pour 100 kcal, l'énergie vaut toujours 100 : on retire ce critère et cette borne. */
fun FoodFilter.withBasis(b: Basis): FoodFilter =
    if (b != Basis.PER_100KCAL) copy(basis = b)
    else copy(
        basis = b, criteria = criteria.filter { it.key != ENERGY }, bounds = bounds.filter { it.key != ENERGY },
        sort = if (sort == ENERGY) SORT_SCORE else sort,
    )

/** État vide : filtres dont le retrait seul redonne des résultats, le plus utile d'abord. */
fun foodRelaxations(foods: List<FoodFacts>, f: FoodFilter): List<Pair<FoodPart, Int>> =
    f.parts().map { it to applyFoodFilter(foods, f.without(it)).rows.size }.filter { it.second > 0 }.sortedByDescending { it.second }
