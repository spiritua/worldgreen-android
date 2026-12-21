package com.worldgreen.app.ui.reverse

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.ui.unit.dp
import com.worldgreen.app.data.catalogue.Region
import com.worldgreen.app.data.noms.LocalNamesRepository

/** Recherche inverse détectée dans la saisie : nutriment et/ou zone géographique. */
data class ReverseSuggestion(
    val nutrient: String?,
    /** Région WGSRPD niveau 3 (si une seule correspond) ou première région du pays. */
    val region: String?,
    val regionLabel: String?,
)

/** Analyse de la saisie (FR + EN, sans accents) : « plantes riches en fer », « vitamin C », « Cameroun »… */
object ReverseSearch {
    /** Mots ou expressions -> clé de nutriment (FOOD_NUTRIENTS). Les expressions longues d'abord. */
    private val WORDS: List<Pair<String, String>> = listOf(
        "vitamine c" to "vitamine_c_mg", "vitamin c" to "vitamine_c_mg", "vit c" to "vitamine_c_mg", "acide ascorbique" to "vitamine_c_mg",
        "vitamine a" to "vitamine_a_ug_er", "vitamin a" to "vitamine_a_ug_er", "vit a" to "vitamine_a_ug_er",
        "vitamine b1" to "vitamine_b1_mg", "vitamin b1" to "vitamine_b1_mg", "thiamine" to "vitamine_b1_mg",
        "vitamine b2" to "vitamine_b2_mg", "vitamin b2" to "vitamine_b2_mg", "riboflavine" to "vitamine_b2_mg", "riboflavin" to "vitamine_b2_mg",
        "vitamine b3" to "vitamine_b3_mg", "vitamin b3" to "vitamine_b3_mg", "niacine" to "vitamine_b3_mg", "niacin" to "vitamine_b3_mg",
        "vitamine b6" to "vitamine_b6_mg", "vitamin b6" to "vitamine_b6_mg",
        "vitamine b9" to "vitamine_b9_ug", "vitamin b9" to "vitamine_b9_ug", "acide folique" to "vitamine_b9_ug", "folic acid" to "vitamine_b9_ug",
        "folates" to "vitamine_b9_ug", "folate" to "vitamine_b9_ug",
        "vitamine e" to "vitamine_e_mg", "vitamin e" to "vitamine_e_mg", "vitamine k" to "vitamine_k_ug", "vitamin k" to "vitamine_k_ug",
        "fer" to "fer_mg", "iron" to "fer_mg", "calcium" to "calcium_mg", "magnesium" to "magnesium_mg",
        "potassium" to "potassium_mg", "zinc" to "zinc_mg", "phosphore" to "phosphore_mg", "phosphorus" to "phosphore_mg",
        "proteines" to "proteines_g", "proteine" to "proteines_g", "protein" to "proteines_g", "proteins" to "proteines_g",
        "fibres" to "fibres_g", "fibre" to "fibres_g", "fiber" to "fibres_g", "fibers" to "fibres_g",
        "glucides" to "glucides_g", "carbohydrates" to "glucides_g", "lipides" to "lipides_g",
        "calories" to "energie_kcal", "energie" to "energie_kcal", "energy" to "energie_kcal",
    )

    private fun hasPhrase(q: String, phrase: String) = " $q ".contains(" $phrase ")

    fun nutrient(query: String): String? {
        val q = LocalNamesRepository.fold(query)
        return WORDS.firstOrNull { hasPhrase(q, it.first) }?.second
    }

    /**
     * Zone : nom de région WGSRPD (FR/EN) ou de pays (CLDR) écrit en entier dans la saisie (au moins 4 lettres).
     * Renvoie (code de région, libellé).
     */
    fun region(query: String, regions: List<Region>, countries: List<Triple<String, String, Set<String>>>, fr: Boolean): Pair<String, String>? {
        val q = LocalNamesRepository.fold(query)
        var best: Pair<String, String>? = null
        var bestLen = 0
        for (r in regions) for (n in listOf(r.nameFr, r.nameEn)) {
            val f = LocalNamesRepository.fold(n)
            if (f.length >= 4 && f.length > bestLen && hasPhrase(q, f)) { best = r.code to (if (fr) r.nameFr else r.nameEn); bestLen = f.length }
        }
        for ((nfr, nen, codes) in countries) for (n in listOf(nfr, nen)) {
            val f = LocalNamesRepository.fold(n)
            if (f.length >= 4 && f.length > bestLen && hasPhrase(q, f)) {
                best = codes.sorted().first() + (if (codes.size > 1) "+" + codes.sorted().drop(1).joinToString("+") else "") to (if (fr) nfr else nen)
                bestLen = f.length
            }
        }
        return best
    }
}

/** Carte proposée dans les résultats quand la saisie évoque un nutriment ou une zone. */
@androidx.compose.runtime.Composable
fun ReverseSuggestionCard(rev: ReverseSuggestion, onOpen: (String?, String?, String?) -> Unit) {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.material3.Surface(
        onClick = { onOpen(rev.nutrient, rev.region, rev.regionLabel) },
        shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
        color = cs.tertiaryContainer,
        modifier = androidx.compose.ui.Modifier.fillMaxWidth(),
    ) {
        androidx.compose.foundation.layout.Row(
            androidx.compose.ui.Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        ) {
            androidx.compose.material3.Icon(
                if (rev.nutrient != null) com.worldgreen.app.ui.icons.WgIcons.Rank else com.worldgreen.app.ui.icons.WgIcons.Map, null,
                androidx.compose.ui.Modifier.size(20.dp), tint = cs.onTertiaryContainer,
            )
            androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.width(10.dp))
            val title = when {
                rev.nutrient != null && rev.regionLabel != null -> androidx.compose.ui.res.stringResource(
                    com.worldgreen.app.R.string.rev_card_both, com.worldgreen.app.ui.food.nutLabel(rev.nutrient).lowercase(), rev.regionLabel)
                rev.nutrient != null -> androidx.compose.ui.res.stringResource(
                    com.worldgreen.app.R.string.rev_rich_in, com.worldgreen.app.ui.food.nutLabel(rev.nutrient).lowercase())
                else -> androidx.compose.ui.res.stringResource(com.worldgreen.app.R.string.rev_card_region, rev.regionLabel.orEmpty())
            }
            androidx.compose.material3.Text(title, color = cs.onTertiaryContainer,
                style = androidx.compose.material3.MaterialTheme.typography.titleSmall, modifier = androidx.compose.ui.Modifier.weight(1f))
            androidx.compose.material3.Icon(com.worldgreen.app.ui.icons.WgIcons.Open, null, androidx.compose.ui.Modifier.size(18.dp), tint = cs.onTertiaryContainer)
        }
    }
}
