package com.worldgreen.app.data.geo

import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.foods.FoodCatalogueRepository
import com.worldgreen.app.data.noms.LocalNamesRepository
import com.worldgreen.app.data.nutrition.PlantNutritionRepository
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.GuardContext
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.foodCatOf
import com.worldgreen.app.domain.isProtected
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Filtres de la carte. « Plantes » : espèces sans aliment relié ; « Autres » : céréales, légumineuses, noix, épices, tubercules… */
enum class MapFilter { ALL, PLANTS, FRUITS, VEGETABLES, OTHER }

/** Résultat de recherche de la carte. */
data class MapHit(val hit: CatalogueHit, val foods: Set<FoodCat>, val forbidden: Boolean)

data class MapSearchResult(val hits: List<MapHit>, /** Aliments trouvés mais sans espèce reliée : aucune localisation connue. */ val unlinked: List<String>)

/** Lien aliment -> espèce. */
data class FoodPlant(val scientific: String, val verified: Boolean)

private class FoodSpecies(val scientific: String, val cats: Set<FoodCat>, val text: String)

/** Rapproche plantes, aliments et règles de localisation (tout hors ligne). */
class MapIndex(
    private val plants: PlantRepository,
    private val catalogue: CatalogueRepository,
    private val names: LocalNamesRepository,
    private val nutrition: PlantNutritionRepository,
    private val foods: FoodCatalogueRepository,
) {
    private val lock = Mutex()
    private var index: List<FoodSpecies>? = null
    private var linked: Set<String> = emptySet()
    private var cats: Map<String, Set<FoodCat>> = emptyMap()

    private suspend fun enriched(): List<PlantItem> {
        plants.importIfNeeded()
        return plants.observePlants().first()
    }

    /** Règles des fiches de l'appli : interdite dans au moins un pays, rare ou protégée (noms et synonymes). */
    suspend fun guard(): GuardContext {
        fun keys(p: PlantItem) = (p.plante.synonymes + p.plante.nomScientifique).map { LocationGuard.binomial(it) }.filter { ' ' in it }
        val list = enriched()
        return GuardContext(
            forbidden = list.filter { it.flags.interdit }.flatMap(::keys).toSet(),
            sensitive = list.filter { it.flags.rare || isProtected(it.plante) }.flatMap(::keys).toSet(),
        )
    }

    /** Fiche complète de la même espèce, si elle existe. */
    suspend fun sheetOf(names: List<String>): PlantItem? {
        val keys = names.map { LocationGuard.binomial(it) }.toSet()
        return enriched().firstOrNull { LocationGuard.binomial(it.plante.nomScientifique) in keys }
    }

    private suspend fun load(): List<FoodSpecies> = lock.withLock {
        index ?: withContext(Dispatchers.IO) {
            val rows = nutrition.allLinks()
            linked = rows.map { it[1] }.toSet()
            val out = rows.groupBy { it[0] }.map { (sp, l) ->
                val vern = listOf(true, false).mapNotNull { names.vernacular(sp, it) }
                FoodSpecies(sp, l.map { foodCatOf(it[2]) }.toSet(),
                    " " + CatalogueRepository.normalize((listOf(sp) + vern + l.flatMap { it.subList(3, 5) }).joinToString(" ")))
            }
            cats = out.associate { it.scientific.lowercase() to it.cats }
            out
        }.also { index = it }
    }

    suspend fun categories(scientific: String): Set<FoodCat> { load(); return cats[scientific.lowercase()].orEmpty() }

    fun matches(filter: MapFilter, c: Set<FoodCat>): Boolean = when (filter) {
        MapFilter.ALL -> true
        MapFilter.PLANTS -> c.isEmpty()
        MapFilter.FRUITS -> FoodCat.FRUIT in c
        MapFilter.VEGETABLES -> FoodCat.LEGUME in c
        MapFilter.OTHER -> c.any { it != FoodCat.FRUIT && it != FoodCat.LEGUME }
    }

    /** Recherche par nom courant, local, scientifique ou nom d'aliment. Saisie vide + filtre d'aliment : toute la catégorie. */
    suspend fun search(query: String, filter: MapFilter, lang: String, ctx: GuardContext): MapSearchResult {
        val idx = load()
        val toks = CatalogueRepository.normalize(query).split(' ').filter { it.isNotEmpty() }
        val foodOnly = filter != MapFilter.ALL && filter != MapFilter.PLANTS
        if (toks.joinToString("").length < 2 && !foodOnly) return MapSearchResult(emptyList(), emptyList())
        catalogue.prepare()
        val fromFoods = idx.filter { f -> matches(filter, f.cats) && toks.all { " $it" in f.text } }
        val hits = LinkedHashMap<Long, CatalogueHit>()
        if (filter != MapFilter.PLANTS) catalogue.hitsForNames(fromFoods.map { it.scientific }).forEach { hits[it.id] = it }
        if (!foodOnly) {
            val local = names.search(query, 40)
            val byName = local.associateBy { it.scientific.lowercase() }
            catalogue.hitsForNames(local.map { it.scientific }).forEach { h ->
                if (h.id !in hits) hits[h.id] = h.copy(viaLocal = byName[h.name.lowercase()]?.matched)
            }
            catalogue.search(query, 60).forEach { if (it.id !in hits) hits[it.id] = it }
        }
        val list = hits.values.map { h -> MapHit(h, cats[h.name.lowercase()].orEmpty(), LocationGuard.isForbidden(listOf(h.name), ctx)) }
            .filter { matches(filter, it.foods) }
        val limit = if (toks.isEmpty()) 200 else 80
        val unlinked = if (toks.joinToString("").length < 3 || filter == MapFilter.PLANTS) emptyList() else
            foods.load(lang).asSequence()
                .filter { f -> f.id !in linked && matches(filter, setOf(f.cat)) && f.searchText?.let { t -> toks.all { " $it" in " $t" } } == true }
                .map { it.name }.distinct().take(3).toList()
        return MapSearchResult(list.take(limit), unlinked)
    }

    /** Plante d'un aliment : nom donné par la fiche, sinon lien de nutrition.db ; null = aucune localisation connue. */
    suspend fun plantOf(food: FoodItem): FoodPlant? {
        val link = food.aliment.plante?.nomScientifique?.let { LocationGuard.speciesNameOrNull(it) }?.let { FoodPlant(it, true) }
            ?: nutrition.speciesOfFood(food.id)?.let { FoodPlant(it.first, it.second) } ?: return null
        catalogue.prepare()
        val id = catalogue.idOfName(link.scientific) ?: catalogue.hitsForNames(listOf(link.scientific)).firstOrNull()?.id ?: return null
        val accepted = catalogue.species(id)?.name ?: return null
        return link.copy(scientific = accepted)
    }

    /** Espèces du catalogue pour des noms GBIF (nom accepté, sinon synonyme). */
    suspend fun hitsForGbif(gbif: List<String>): Map<String, CatalogueHit> {
        catalogue.prepare()
        val direct = catalogue.hitsForNames(gbif).associateBy { it.name.lowercase() }
        val out = HashMap<String, CatalogueHit>()
        gbif.forEach { n -> direct[n.lowercase()]?.let { out[n] = it } }
        gbif.filter { it !in out }.take(60).forEach { n ->
            val id = catalogue.idOfName(n) ?: return@forEach
            val name = catalogue.species(id)?.name ?: return@forEach
            catalogue.hitsForNames(listOf(name)).firstOrNull()?.let { out[n] = it }
        }
        return out
    }
}
