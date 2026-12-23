package com.worldgreen.app.ui.food

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.worldgreen.app.R
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.FoodOrigin
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.NutGroup
import com.worldgreen.app.domain.foodDecimals
import java.text.NumberFormat
import java.util.Locale

/** Libellés FR/EN des aliments (ressources values/ et values-en/). */

private val NUT_LONG = mapOf(
    "energie_kcal" to R.string.nutf_energie_kcal,
    "eau_g" to R.string.nutf_eau_g,
    "proteines_g" to R.string.nutf_proteines_g,
    "glucides_g" to R.string.nutf_glucides_g,
    "sucres_g" to R.string.nutf_sucres_g,
    "fibres_g" to R.string.nutf_fibres_g,
    "lipides_g" to R.string.nutf_lipides_g,
    "ag_satures_g" to R.string.nutf_ag_satures_g,
    "ag_mono_g" to R.string.nutf_ag_mono_g,
    "ag_poly_g" to R.string.nutf_ag_poly_g,
    "calcium_mg" to R.string.nutf_calcium_mg,
    "fer_mg" to R.string.nutf_fer_mg,
    "magnesium_mg" to R.string.nutf_magnesium_mg,
    "phosphore_mg" to R.string.nutf_phosphore_mg,
    "potassium_mg" to R.string.nutf_potassium_mg,
    "sodium_mg" to R.string.nutf_sodium_mg,
    "zinc_mg" to R.string.nutf_zinc_mg,
    "vitamine_c_mg" to R.string.nutf_vitamine_c_mg,
    "vitamine_a_ug_er" to R.string.nutf_vitamine_a_ug_er,
    "vitamine_b1_mg" to R.string.nutf_vitamine_b1_mg,
    "vitamine_b2_mg" to R.string.nutf_vitamine_b2_mg,
    "vitamine_b3_mg" to R.string.nutf_vitamine_b3_mg,
    "vitamine_b6_mg" to R.string.nutf_vitamine_b6_mg,
    "vitamine_b9_ug" to R.string.nutf_vitamine_b9_ug,
    "vitamine_e_mg" to R.string.nutf_vitamine_e_mg,
    "vitamine_k_ug" to R.string.nutf_vitamine_k_ug,
)

private val NUT_SHORT = mapOf(
    "energie_kcal" to R.string.nutfs_energie_kcal,
    "eau_g" to R.string.nutfs_eau_g,
    "proteines_g" to R.string.nutfs_proteines_g,
    "glucides_g" to R.string.nutfs_glucides_g,
    "sucres_g" to R.string.nutfs_sucres_g,
    "fibres_g" to R.string.nutfs_fibres_g,
    "lipides_g" to R.string.nutfs_lipides_g,
    "ag_satures_g" to R.string.nutfs_ag_satures_g,
    "ag_mono_g" to R.string.nutfs_ag_mono_g,
    "ag_poly_g" to R.string.nutfs_ag_poly_g,
    "calcium_mg" to R.string.nutfs_calcium_mg,
    "fer_mg" to R.string.nutfs_fer_mg,
    "magnesium_mg" to R.string.nutfs_magnesium_mg,
    "phosphore_mg" to R.string.nutfs_phosphore_mg,
    "potassium_mg" to R.string.nutfs_potassium_mg,
    "sodium_mg" to R.string.nutfs_sodium_mg,
    "zinc_mg" to R.string.nutfs_zinc_mg,
    "vitamine_c_mg" to R.string.nutfs_vitamine_c_mg,
    "vitamine_a_ug_er" to R.string.nutfs_vitamine_a_ug_er,
    "vitamine_b1_mg" to R.string.nutfs_vitamine_b1_mg,
    "vitamine_b2_mg" to R.string.nutfs_vitamine_b2_mg,
    "vitamine_b3_mg" to R.string.nutfs_vitamine_b3_mg,
    "vitamine_b6_mg" to R.string.nutfs_vitamine_b6_mg,
    "vitamine_b9_ug" to R.string.nutfs_vitamine_b9_ug,
    "vitamine_e_mg" to R.string.nutfs_vitamine_e_mg,
    "vitamine_k_ug" to R.string.nutfs_vitamine_k_ug,
)

@Composable
fun nutLabel(key: String): String = NUT_LONG[key]?.let { stringResource(it) } ?: key

@Composable
fun nutShort(key: String): String = NUT_SHORT[key]?.let { stringResource(it) } ?: key

@Composable
fun groupLabel(g: NutGroup): String = stringResource(
    when (g) {
        NutGroup.MACRO -> R.string.nutg_macro
        NutGroup.FATTY_ACIDS -> R.string.nutg_fatty
        NutGroup.MINERALS -> R.string.nutg_minerals
        NutGroup.VITAMINS -> R.string.nutg_vitamins
    },
)

/** Nom de catégorie au singulier (badge, fiche). */
@Composable
fun catLabel(c: FoodCat): String = stringResource(
    when (c) {
        FoodCat.FRUIT -> R.string.fcat1_fruit
        FoodCat.LEGUME -> R.string.fcat1_vegetable
        FoodCat.TUBERCULE -> R.string.fcat1_tuber
        FoodCat.CEREALE -> R.string.fcat1_cereal
        FoodCat.LEGUMINEUSE -> R.string.fcat1_pulse
        FoodCat.NOIX -> R.string.fcat1_nuts
        FoodCat.EPICE -> R.string.fcat1_spice
        FoodCat.CHAMPIGNON -> R.string.fcat1_mushroom
        FoodCat.AUTRE -> R.string.fcat1_other
    },
)

/** Libellé d'un état (filtres de la vue Aliments). */
@Composable
fun stateLabel(s: FoodState): String = stringResource(
    when (s) {
        FoodState.CRU -> R.string.fstate_raw
        FoodState.CUIT -> R.string.fstate_cooked
        FoodState.SECHE -> R.string.fstate_dried
        FoodState.CONSERVE -> R.string.fstate_canned
        FoodState.SURGELE -> R.string.fstate_frozen
        FoodState.JUS -> R.string.fstate_juice
        FoodState.FARINE -> R.string.fstate_flour
        FoodState.AUTRE -> R.string.fstate_other
    },
)

/** Table d'où viennent les valeurs affichées. */
@Composable
fun originLabel(o: FoodOrigin): String = stringResource(
    when (o) {
        FoodOrigin.ENRICHED -> R.string.food_src_checked
        FoodOrigin.USDA_SR -> R.string.flt_src_sr
        FoodOrigin.USDA_FOUNDATION -> R.string.flt_src_foundation
        FoodOrigin.CIQUAL -> R.string.flt_src_ciqual
    },
)

/** « (+2 sources) » quand le même aliment figure aussi dans d'autres tables. */
@Composable
fun moreSources(f: FoodItem): String {
    val n = f.variants.size - 1
    return if (n < 1) "" else " " + pluralStringResource(R.plurals.food_more_sources, n, n)
}

private fun isEnglish(): Boolean = Locale.getDefault().language == "en"

/** Nombre au format local (prototype fnum : 0/1/2 décimales selon l'ordre de grandeur, 3 en mode pro). */
fun formatFood(v: Double, pro: Boolean = false): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply {
        maximumFractionDigits = foodDecimals(v, pro)
    }.format(v)

private fun pctSuffix(): String = if (isEnglish()) "%" else "\u00a0%"

/** Part de l'apport de référence, arrondie (« <1 % » sous 1 %). */
fun formatRi(v: Double, ri: Double): String {
    val p = v / ri * 100
    if (p > 0 && p < 1) return "<1" + pctSuffix()
    return Math.round(p).toString() + pctSuffix()
}

/** Part de l'apport de référence à 0,1 près (mode pro). */
fun formatRiPro(v: Double, ri: Double): String =
    NumberFormat.getNumberInstance(Locale.getDefault()).apply { maximumFractionDigits = 1 }.format(v / ri * 100) + pctSuffix()

fun formatPercent(n: Int): String = n.toString() + pctSuffix()
