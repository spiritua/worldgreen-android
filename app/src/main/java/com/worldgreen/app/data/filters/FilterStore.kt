package com.worldgreen.app.data.filters

import android.content.Context
import android.util.Log
import androidx.core.content.edit
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.FoodOrigin
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.filters.Amount
import com.worldgreen.app.domain.filters.FoodFacts
import com.worldgreen.app.domain.filters.FoodFilter
import com.worldgreen.app.domain.filters.FoodSource
import com.worldgreen.app.domain.filters.PlantQuery
import com.worldgreen.app.domain.portionGrams
import com.worldgreen.app.domain.value
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Derniers filtres utilisés (mémorisés d'une ouverture à l'autre) et teneurs Ciqual « traces » / « < x ». */
class FilterStore(private val context: Context) {
    private val prefs = context.getSharedPreferences("filtres", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; coerceInputValues = true }

    private val _foods = MutableStateFlow(read(K_FOODS, FoodFilter()) { json.decodeFromString(FoodFilter.serializer(), it) })
    val foods: StateFlow<FoodFilter> = _foods.asStateFlow()
    private val _plants = MutableStateFlow(read(K_PLANTS, PlantQuery()) { json.decodeFromString(PlantQuery.serializer(), it) })
    val plants: StateFlow<PlantQuery> = _plants.asStateFlow()

    fun setFoods(f: FoodFilter) { _foods.value = f; prefs.edit { putString(K_FOODS, json.encodeToString(FoodFilter.serializer(), f)) } }
    fun setPlants(q: PlantQuery) { _plants.value = q; prefs.edit { putString(K_PLANTS, json.encodeToString(PlantQuery.serializer(), q)) } }

    private fun <T> read(key: String, default: T, decode: (String) -> T): T =
        prefs.getString(key, null)?.let { s -> runCatching { decode(s) }.onFailure { Log.w(TAG, "filtres illisibles", it) }.getOrNull() } ?: default

    @Volatile private var thresholds: Map<String, Map<String, Amount>>? = null

    /** Code Ciqual -> champ -> « traces » ou « < x » (scripts/build_ciqual_seuils.py). */
    private suspend fun thresholds(): Map<String, Map<String, Amount>> = thresholds ?: withContext(Dispatchers.IO) {
        val m = HashMap<String, HashMap<String, Amount>>()
        runCatching {
            context.assets.open("filtres/ciqual_seuils.tsv").bufferedReader().useLines { lines ->
                lines.filter { !it.startsWith("#") }.forEach { l ->
                    val (code, key, v) = l.split('\t')
                    val a = if (v == "t") Amount.Trace else Amount.parse("< $v")
                    if (a != null) m.getOrPut(code) { HashMap() }[key] = a
                }
            }
        }.onFailure { Log.w(TAG, "seuils Ciqual indisponibles", it) }
        m
    }.also { thresholds = it }

    /** Fiches de l'appli -> données de filtrage. Aucune teneur absente n'est complétée. */
    suspend fun facts(items: List<FoodItem>, catLabel: (FoodItem) -> String): List<FoodFacts> {
        val th = thresholds()
        return withContext(Dispatchers.Default) {
            items.map { f ->
                val a = f.aliment
                val amounts = HashMap<String, Amount>()
                if (f.origin == FoodOrigin.CIQUAL) th[a.id.removePrefix("ciqual-")]?.let(amounts::putAll)
                FOOD_NUTRIENTS.forEach { n -> a.value(n.key)?.let { amounts[n.key] = Amount.Exact(it) } }
                val etat = CatalogueRepository.normalize(a.etat.orEmpty())
                FoodFacts(
                    id = f.id, name = f.name, cat = f.cat,
                    // Fiches vérifiées : « frais, cru » est cru ; « cru, décortiquée, séchée » est séché.
                    state = when {
                        f.isCatalogue -> f.state
                        "sec" in etat.split(' ') || "sech" in etat -> FoodState.SECHE
                        etat.startsWith("frais") -> FoodState.CRU
                        else -> f.state
                    },
                    source = when (f.origin) {
                        FoodOrigin.ENRICHED -> FoodSource.ENRICHED
                        FoodOrigin.USDA_SR -> FoodSource.USDA_SR
                        FoodOrigin.USDA_FOUNDATION -> FoodSource.USDA_FOUNDATION
                        FoodOrigin.CIQUAL -> FoodSource.CIQUAL
                    },
                    amounts = amounts,
                    searchText = f.searchText ?: CatalogueRepository.normalize(
                        listOfNotNull(f.name, a.plante?.nomScientifique, catLabel(f), a.etat).joinToString(" "),
                    ),
                    portionG = a.portionGrams(),
                    allergens = a.allergenes.toSet(),
                    gi = a.indexGlycemique?.valeur,
                    dryMatter = f.origin == FoodOrigin.USDA_FOUNDATION && (f.originalName ?: f.name).contains("0% moisture", ignoreCase = true),
                    variants = f.variants,
                )
            }
        }
    }

    private companion object {
        const val TAG = "Filtres"
        const val K_FOODS = "aliments"
        const val K_PLANTS = "plantes"
    }
}
