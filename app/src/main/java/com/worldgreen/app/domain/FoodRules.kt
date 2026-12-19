package com.worldgreen.app.domain

import com.worldgreen.app.data.model.Aliment

/** Règles des fiches aliments, reprises du prototype (src/template.html › FN, FG, FCATS, fHighlights…). */

/** Catégories d'aliments : couleur d'accent (ARGB) du prototype. */
enum class FoodCat(val color: Long) {
    FRUIT(0xFFE07B39), LEGUME(0xFF4E9A4C), TUBERCULE(0xFFA9794A), CEREALE(0xFFC99A2E),
    LEGUMINEUSE(0xFF6E9B3A), NOIX(0xFF9A6B45), EPICE(0xFFC8463A), CHAMPIGNON(0xFF8A7560), AUTRE(0xFF5E8C61),
}

/** État de l'aliment (cru, cuit, séché…), déduit du libellé officiel de la table source. */
enum class FoodState(val code: String) {
    CRU("cru"), CUIT("cuit"), SECHE("seche"), CONSERVE("conserve"), SURGELE("surgele"),
    JUS("jus"), FARINE("farine"), AUTRE("autre");

    companion object {
        fun of(code: String?): FoodState = entries.firstOrNull { it.code == code } ?: AUTRE

        /** État des fiches enrichies (texte libre « cru, pulpe… »). */
        fun ofText(etat: String?): FoodState {
            val e = norm(etat)
            return when {
                e.startsWith("cru") -> CRU
                e.contains("cuit") || e.contains("bouilli") -> CUIT
                e.contains("sec") || e.contains("seche") -> SECHE
                else -> AUTRE
            }
        }
    }
}

/** Catégories proposées en filtres, dans l'ordre du prototype (+ champignons et autres : algues…). */
val FOOD_FILTER_CATS = listOf(
    FoodCat.FRUIT, FoodCat.LEGUME, FoodCat.TUBERCULE, FoodCat.CEREALE,
    FoodCat.LEGUMINEUSE, FoodCat.NOIX, FoodCat.EPICE, FoodCat.CHAMPIGNON, FoodCat.AUTRE,
)

fun foodCatOf(categorie: String?): FoodCat {
    val c = norm(categorie)
    return when {
        c.startsWith("fruit") -> FoodCat.FRUIT
        c.startsWith("legumin") -> FoodCat.LEGUMINEUSE
        c.startsWith("legume") -> FoodCat.LEGUME
        c.startsWith("tubercul") -> FoodCat.TUBERCULE
        c.startsWith("cereal") -> FoodCat.CEREALE
        c.contains("noix") || c.contains("graine") -> FoodCat.NOIX
        c.startsWith("epice") -> FoodCat.EPICE
        c.startsWith("champignon") -> FoodCat.CHAMPIGNON
        else -> FoodCat.AUTRE
    }
}

enum class NutGroup { MACRO, FATTY_ACIDS, MINERALS, VITAMINS }

/**
 * Nutriment du tableau : clé JSON, unité, apport de référence UE (règlement 1169/2011, annexe XIII ;
 * null = pas d'AR), groupe, [sub] = sous-ligne (« dont sucres »).
 */
data class FoodNutrient(val key: String, val unit: String, val ri: Double?, val group: NutGroup, val sub: Boolean = false)

val FOOD_NUTRIENTS: List<FoodNutrient> = listOf(
    FoodNutrient("energie_kcal", "kcal", 2000.0, NutGroup.MACRO),
    FoodNutrient("eau_g", "g", null, NutGroup.MACRO),
    FoodNutrient("proteines_g", "g", 50.0, NutGroup.MACRO),
    FoodNutrient("glucides_g", "g", 260.0, NutGroup.MACRO),
    FoodNutrient("sucres_g", "g", 90.0, NutGroup.MACRO, sub = true),
    FoodNutrient("fibres_g", "g", null, NutGroup.MACRO),
    FoodNutrient("lipides_g", "g", 70.0, NutGroup.MACRO),
    FoodNutrient("ag_satures_g", "g", 20.0, NutGroup.FATTY_ACIDS),
    FoodNutrient("ag_mono_g", "g", null, NutGroup.FATTY_ACIDS),
    FoodNutrient("ag_poly_g", "g", null, NutGroup.FATTY_ACIDS),
    FoodNutrient("calcium_mg", "mg", 800.0, NutGroup.MINERALS),
    FoodNutrient("fer_mg", "mg", 14.0, NutGroup.MINERALS),
    FoodNutrient("magnesium_mg", "mg", 375.0, NutGroup.MINERALS),
    FoodNutrient("phosphore_mg", "mg", 700.0, NutGroup.MINERALS),
    FoodNutrient("potassium_mg", "mg", 2000.0, NutGroup.MINERALS),
    FoodNutrient("sodium_mg", "mg", 2400.0, NutGroup.MINERALS),
    FoodNutrient("zinc_mg", "mg", 10.0, NutGroup.MINERALS),
    FoodNutrient("vitamine_c_mg", "mg", 80.0, NutGroup.VITAMINS),
    FoodNutrient("vitamine_a_ug_er", "µg", 800.0, NutGroup.VITAMINS),
    FoodNutrient("vitamine_b1_mg", "mg", 1.1, NutGroup.VITAMINS),
    FoodNutrient("vitamine_b2_mg", "mg", 1.4, NutGroup.VITAMINS),
    FoodNutrient("vitamine_b3_mg", "mg", 16.0, NutGroup.VITAMINS),
    FoodNutrient("vitamine_b6_mg", "mg", 1.4, NutGroup.VITAMINS),
    FoodNutrient("vitamine_b9_ug", "µg", 200.0, NutGroup.VITAMINS),
    FoodNutrient("vitamine_e_mg", "mg", 12.0, NutGroup.VITAMINS),
    FoodNutrient("vitamine_k_ug", "µg", 75.0, NutGroup.VITAMINS),
)

fun foodNutrient(key: String): FoodNutrient? = FOOD_NUTRIENTS.firstOrNull { it.key == key }

/** Nutriments du classement « Les plus riches en… ». */
val RANK_NUTRIENTS = listOf("fer_mg", "calcium_mg", "vitamine_c_mg", "fibres_g", "proteines_g", "potassium_mg")

/** Valeur pour 100 g (null si inconnue ou non finie). */
fun Aliment.value(key: String): Double? = pour100g[key]?.takeIf { it.isFinite() }

fun Aliment.hasComposition(): Boolean = FOOD_NUTRIENTS.any { value(it.key) != null }

/** Portion courante exploitable (g > 0), sinon null : le choix « Portion » est alors désactivé. */
fun Aliment.portionGrams(): Double? = portionCourante?.g?.takeIf { it.isFinite() && it > 0 }

private val NOT_HIGHLIGHTED = Regex("^(energie_kcal|eau_g|glucides_g|sucres_g|lipides_g|ag_|sodium_mg)")

/** 2-3 nutriments marquants : meilleure part de l'AR (fibres : 25 g, uniquement pour classer). */
fun Aliment.highlights(): List<Pair<FoodNutrient, Double>> =
    FOOD_NUTRIENTS.mapNotNull { n ->
        if (NOT_HIGHLIGHTED.containsMatchIn(n.key)) return@mapNotNull null
        val v = value(n.key) ?: return@mapNotNull null
        if (v <= 0) return@mapNotNull null
        val ri = n.ri ?: if (n.key == "fibres_g") 25.0 else return@mapNotNull null
        Triple(n, v, v / ri)
    }.sortedByDescending { it.third }.filter { it.third >= .05 }.take(3).map { it.first to it.second }

/** Recherche (insensible aux accents) : nom, nom scientifique, catégorie, état, libellé de catégorie affiché. */
fun matchFood(a: Aliment, catLabel: String, query: String): Boolean {
    val q = norm(query)
    if (q.isEmpty()) return true
    return listOf(a.nom, a.plante?.nomScientifique, a.categorie, a.etat, catLabel).any { norm(it).contains(q) }
}

/** Macronutriments : facteurs énergétiques UE (4 kcal/g protéines et glucides, 9 kcal/g lipides). */
val MACROS = listOf("proteines_g" to 4.0, "glucides_g" to 4.0, "lipides_g" to 9.0)

enum class GiLevel { LOW, MEDIUM, HIGH }

fun giLevel(v: Double): GiLevel = when {
    v <= 55 -> GiLevel.LOW
    v < 70 -> GiLevel.MEDIUM
    else -> GiLevel.HIGH
}

/** Nombre de décimales d'affichage (prototype fnum) : 3 en mode pro, sinon 0/1/2 selon l'ordre de grandeur. */
fun foodDecimals(v: Double, pro: Boolean): Int = when {
    pro -> 3
    kotlin.math.abs(v) >= 100 -> 0
    kotlin.math.abs(v) >= 10 -> 1
    else -> 2
}

/** Le nom scientifique sans la parenthèse finale (« Dacryodes edulis (syn. …) » -> « Dacryodes edulis »). */
fun shortScientific(s: String?): String = s.orEmpty().replace(Regex("\\s*\\(.*\\)$"), "").trim()
