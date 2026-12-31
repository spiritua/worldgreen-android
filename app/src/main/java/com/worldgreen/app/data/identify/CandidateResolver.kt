package com.worldgreen.app.data.identify

import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.PlantItem
import com.worldgreen.app.data.PlantRepository
import com.worldgreen.app.data.catalogue.CatalogueHit
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.foods.FoodCatalogueRepository
import com.worldgreen.app.data.medecine.MedecineRepository
import com.worldgreen.app.data.model.StatutLegal
import com.worldgreen.app.data.noms.LocalNamesRepository
import com.worldgreen.app.data.securite.FoodSafetyRepository
import com.worldgreen.app.domain.ClassTables
import com.worldgreen.app.domain.FoodSafety
import com.worldgreen.app.domain.LawClass
import com.worldgreen.app.domain.LocationGuard
import com.worldgreen.app.domain.PartRule
import com.worldgreen.app.domain.ProduceClass
import com.worldgreen.app.domain.ToxLevel
import com.worldgreen.app.domain.ToxRules
import com.worldgreen.app.domain.lawClass
import com.worldgreen.app.domain.sameSpecies
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** Candidat relié aux fiches de l'appli. */
data class ResolvedCandidate(
    val score: Float,
    val title: String,
    /** Nom scientifique (accepté si l'espèce est au catalogue). */
    val scientific: String?,
    val hit: CatalogueHit?,
    val plant: PlantItem?,
    val food: FoodItem?,
    val tox: ToxLevel,
    /** Libellés des signaux de toxicité, dans la langue de l'appli. */
    val toxLabels: List<String>,
    /** Plante alimentaire : partie en cause et sources, ou alerte générale si elle n'est pas connue. */
    val part: PartRule?,
    /** Premier pays où l'espèce est interdite (fiches complètes seulement). */
    val ban: StatutLegal?,
    /** Interdite ou contrôlée (fiche de l'appli ou liste de LocationGuard) : jamais de position, signalement proposé. */
    val controlled: Boolean,
    val saved: SavedCandidate,
    /** Pas une réponse : plante dangereuse que la photo évoque aussi. */
    val lookalike: Boolean = false,
    /** Hors de la zone où l'espèce est connue, d'après le lieu indiqué ; [cultivated] : souvent cultivée hors de sa zone. */
    val outside: Boolean = false,
    val cultivated: Boolean = false,
) {
    /** Espèce apprise par le modèle sur peu de photos : réponse à prendre avec plus de prudence. */
    val fragile: Boolean get() = saved.fragile
}

class CandidateResolver(
    private val plantsRepo: PlantRepository,
    private val catalogue: CatalogueRepository,
    private val foods: FoodCatalogueRepository,
    private val names: LocalNamesRepository,
    private val medecine: MedecineRepository,
    private val safety: FoodSafetyRepository,
    private val produceTable: () -> List<ProduceClass>,
) {
    suspend fun toxicityAvailable(): Boolean = medecine.available()

    /** Espèces : (nom scientifique, score). [common] : nom courant de secours rendu par Pl@ntNet. */
    suspend fun plants(list: List<Pair<String, Float>>, lang: String, common: Map<String, String?> = emptyMap(), fragile: Set<String> = emptySet()): List<ResolvedCandidate> {
        if (list.isEmpty()) return emptyList()
        // Premier lancement : le catalogue peut encore se décompresser (tâche démarrée avec l'appli).
        withTimeoutOrNull(6_000) { catalogue.prepare() }
        val enriched = plantsRepo.observePlants().first()
        return list.map { (n, score) -> species(n, score, null, null, enriched, lang, common[n], SavedCandidate(n, score, common[n], fragile = n in fragile)) }
    }

    /** Fruits et légumes. */
    suspend fun produce(list: List<Pair<ProduceClass, Float>>, lang: String): List<ResolvedCandidate> {
        if (list.isEmpty()) return emptyList()
        withTimeoutOrNull(6_000) { catalogue.prepare() }
        val enriched = plantsRepo.observePlants().first()
        val all = plantsRepo.observeFoods().first() + foods.load(lang)
        return list.map { (c, score) ->
            val food = c.foodId?.let { id -> all.firstOrNull { it.id == id } }
            species(c.accepted, score, if (lang == "en") c.en else c.fr, food, enriched, lang, null, SavedCandidate(c.key, score, produce = true))
        }
    }

    suspend fun saved(list: List<SavedCandidate>, lang: String): List<ResolvedCandidate> {
        val (fruits, species) = list.partition { it.produce }
        val table = if (fruits.isEmpty()) emptyMap() else produceTable().associateBy { it.key }
        return produce(fruits.mapNotNull { s -> table[s.name]?.let { it to s.score } }, lang) +
            plants(species.map { it.name to it.score }, lang, species.associate { it.name to it.common }, species.filter { it.fragile }.map { it.name }.toSet())
    }

    private suspend fun species(
        name: String?, score: Float, title: String?, food: FoodItem?, enriched: List<PlantItem>, lang: String, fallback: String?, saved: SavedCandidate,
    ): ResolvedCandidate {
        val hit = name?.let { find(it) }
        val sci = hit?.name ?: name
        val synonyms = hit?.let { catalogue.species(it.id)?.synonyms }.orEmpty()
        val plant = sci?.let { s -> enriched.firstOrNull { p -> sameSpecies(p.plante.nomScientifique, s) || p.plante.synonymes.any { sameSpecies(it, s) } } }
        val fr = lang != "en"
        val guards = sci?.let { medecine.fiche(it) }?.guards.orEmpty().filter { it.kind == TOXICITY }
        val ban = plant?.plante?.statutLegal?.firstOrNull { lawClass(it.statut) == LawClass.BAN }
        val shown = title ?: plant?.name ?: sci?.let { names.vernacular(it, fr) } ?: fallback?.replaceFirstChar { it.uppercase() } ?: sci.orEmpty()
        val level = maxOf(ToxRules.level(guards.map { it.text }), if (plant?.flags?.toxique == true) ToxLevel.REPORTED else ToxLevel.NONE)
        val part = safety.rule(sci)
        return ResolvedCandidate(
            score = score, title = shown,
            scientific = sci, hit = hit, plant = plant, food = food,
            // Fruits et légumes courants : le signal reste affiché en tête, sans le ton d'alerte réservé aux plantes dangereuses.
            // La partie en cause, quand elle est connue et sourcée, précise le signal (FoodSafety).
            tox = FoodSafety.level(part, if (saved.produce) minOf(level, ToxLevel.REPORTED) else level),
            part = part,
            toxLabels = guards.map { if (fr) it.textFr ?: it.text else it.text }.distinct(),
            ban = ban,
            controlled = ban != null || LocationGuard.isForbidden(synonyms + sci + name),
            saved = if (saved.produce) saved else saved.copy(common = shown),
        )
    }

    /** Nom accepté, sinon synonyme EXACT connu du catalogue (jamais une simple ressemblance). */
    private suspend fun find(name: String): CatalogueHit? {
        catalogue.hitsForNames(listOf(name)).firstOrNull()?.let { return it }
        val n = CatalogueRepository.normalize(name)
        return catalogue.search(name, 20).firstOrNull { h ->
            CatalogueRepository.normalize(h.name) == n || catalogue.species(h.id)?.synonyms.orEmpty().any { CatalogueRepository.normalize(it) == n }
        }
    }

    companion object {
        /** Type de garde-fou « signal de toxicité » de la base médecine. */
        private const val TOXICITY = 1

        fun produceTable(context: android.content.Context): List<ProduceClass> =
            listOf("identification/aliments.tsv", "precision/produits.tsv")  // le second : produits que seul le mode précision reconnaît
                .flatMap { f -> runCatching { context.assets.open(f).bufferedReader().useLines { ClassTables.produce(it) } }.getOrDefault(emptyList()) }.distinctBy { it.key }
    }
}
