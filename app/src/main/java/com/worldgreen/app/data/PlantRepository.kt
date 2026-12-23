package com.worldgreen.app.data

import android.content.Context
import android.util.Log
import com.worldgreen.app.data.local.FoodEntity
import com.worldgreen.app.data.local.PlantDao
import com.worldgreen.app.data.local.PlantEntity
import com.worldgreen.app.data.local.UserPlantEntity
import com.worldgreen.app.data.model.Aliment
import com.worldgreen.app.data.model.PhotoCredit
import com.worldgreen.app.data.model.Plante
import com.worldgreen.app.domain.PlantFlags
import com.worldgreen.app.domain.FoodCat
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.flagsOf
import com.worldgreen.app.domain.foodCatOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json

/** Plante prête à afficher : fiche + indicateurs + crédit photo + état utilisateur. */
data class PlantItem(
    val plante: Plante,
    val flags: PlantFlags,
    val credit: PhotoCredit?,
    val favorite: Boolean,
    val seenAt: Long?,
) {
    val id: String get() = plante.id
    val name: String get() = plante.displayName
}

/** Origine d'une fiche aliment. */
enum class FoodOrigin { ENRICHED, USDA_SR, USDA_FOUNDATION, CIQUAL }

/** Aliment prêt à afficher : fiche + catégorie normalisée + crédit photo (null = pas de photo). */
data class FoodItem(
    val aliment: Aliment,
    val cat: FoodCat,
    val hasPhoto: Boolean,
    val credit: PhotoCredit?,
    val origin: FoodOrigin = FoodOrigin.ENRICHED,
    val state: FoodState = FoodState.ofText(aliment.etat),
    /** Titre Wikipédia (anglais) pour la vignette en ligne des fiches du catalogue. */
    val photoQuery: String? = null,
    /** Photo précalculée (catalogue des aliments) : chargée directement, sans appel d'API. */
    val photo: com.worldgreen.app.data.images.WebPhoto? = null,
    /** Texte normalisé (noms FR + EN, sans accents) pour la recherche ; null = règles des fiches enrichies. */
    val searchText: String? = null,
    /** Fiches du même aliment dans le même état, de la préférée à la moins préférée (celle-ci comprise) ; vide = seule. */
    val variants: List<String> = emptyList(),
    /** Libellé d'origine de la table quand [name] est une traduction de WorldGreen. */
    val originalName: String? = null,
    /** Fiche vérifiée dont la photo embarquée montre le même aliment (assets/photos_aliments). */
    val photoAsset: String? = null,
) {
    val isCatalogue: Boolean get() = origin != FoodOrigin.ENRICHED
    val id: String get() = aliment.id
    val name: String get() = aliment.displayName
    /** Id de la fiche plante liée (lien plante <-> aliment), ou null. */
    val plantId: String? get() = aliment.plante?.idFichePlante?.trim()?.takeIf { it.isNotEmpty() }
}

class PlantRepository(
    private val context: Context,
    private val dao: PlantDao,
    private val settings: SettingsRepository,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        isLenient = true
        explicitNulls = false
    }
    private val importLock = Mutex()

    /** Passe à true quand l'import initial est terminé (évite d'afficher « aucune fiche » au 1er lancement). */
    private val _ready = MutableStateFlow(false)
    val ready: StateFlow<Boolean> = _ready.asStateFlow()

    /**
     * Import des fiches embarquées (assets/plantes + assets/photos/credits.json, assets/aliments +
     * assets/photos_aliments/credits.json) dans Room.
     * Exécuté au premier lancement et à chaque hausse de [DATA_VERSION] ; les favoris/collection sont conservés.
     */
    suspend fun importIfNeeded(): Unit = importLock.withLock {
        try { withContext(Dispatchers.IO) {
            if (settings.importedDataVersion >= DATA_VERSION && dao.count() > 0) return@withContext
            val credits: Map<String, PhotoCredit> = runCatching {
                context.assets.open("photos/credits.json").bufferedReader().use {
                    json.decodeFromString<Map<String, PhotoCredit>>(it.readText())
                }
            }.onFailure { Log.w(TAG, "crédits photo ignorés", it) }.getOrDefault(emptyMap())

            val seen = HashSet<String>()
            val entities = context.assets.list("plantes").orEmpty().filter { it.endsWith(".json") }.sorted().mapNotNull { file ->
                runCatching {
                    val text = context.assets.open("plantes/$file").bufferedReader().use { it.readText() }
                    val p = json.decodeFromString<Plante>(text)
                    require(p.id.isNotBlank() && seen.add(p.id)) { "id vide ou en double" }
                    val c = credits[p.id]
                    PlantEntity(
                        id = p.id,
                        nomCourant = p.displayName,
                        nomScientifique = p.nomScientifique.orEmpty(),
                        famille = p.famille,
                        json = text,
                        creditPhotographe = c?.photographe,
                        creditLicence = c?.licence,
                        creditUrl = c?.urlPhoto,
                    )
                }.onFailure { Log.w(TAG, "fiche ignorée : $file", it) }.getOrNull()
            }
            dao.replaceAll(entities)
            dao.replaceAllFoods(readFoods())
            settings.importedDataVersion = DATA_VERSION
        } } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            Log.e(TAG, "import des fiches impossible", e)
        } finally {
            _ready.value = true
        }
    }

    /** Fiches aliments embarquées (assets/aliments + assets/photos_aliments). */
    private fun readFoods(): List<FoodEntity> {
        val credits: Map<String, PhotoCredit> = runCatching {
            context.assets.open("photos_aliments/credits.json").bufferedReader().use {
                json.decodeFromString<Map<String, PhotoCredit>>(it.readText())
            }
        }.onFailure { Log.w(TAG, "crédits photo aliments ignorés", it) }.getOrDefault(emptyMap())
        val photos = context.assets.list("photos_aliments").orEmpty().toSet()
        val seen = HashSet<String>()
        return context.assets.list("aliments").orEmpty().filter { it.endsWith(".json") }.sorted().mapNotNull { file ->
            runCatching {
                val text = context.assets.open("aliments/$file").bufferedReader().use { it.readText() }
                val a = json.decodeFromString<Aliment>(text)
                require(a.id.isNotBlank() && seen.add(a.id)) { "id vide ou en double" }
                val c = credits[a.id]
                FoodEntity(
                    id = a.id,
                    nom = a.displayName,
                    categorie = a.categorie,
                    json = text,
                    hasPhoto = "${a.id}.jpg" in photos,
                    creditPhotographe = c?.photographe,
                    creditLicence = c?.licence,
                    creditUrl = c?.urlPhoto,
                    creditFichier = c?.fichier,
                )
            }.onFailure { Log.w(TAG, "aliment ignoré : $file", it) }.getOrNull()
        }
    }

    fun observeFoods(): Flow<List<FoodItem>> =
        dao.observeFoods().map { list -> list.mapNotNull { it.toItem() } }.flowOn(Dispatchers.Default)

    fun observeFood(id: String): Flow<FoodItem?> =
        dao.observeFood(id).map { it?.toItem() }.flowOn(Dispatchers.Default)

    private fun FoodEntity.toItem(): FoodItem? = runCatching {
        val a = this@PlantRepository.json.decodeFromString<Aliment>(this.json)
        val credit = if (!hasPhoto || creditPhotographe.isNullOrBlank()) null
        else PhotoCredit(creditPhotographe, creditLicence, creditUrl, creditFichier)
        FoodItem(a, foodCatOf(a.categorie), hasPhoto, credit)
    }.getOrNull()

    fun observePlants(): Flow<List<PlantItem>> =
        combine(dao.observePlants(), dao.observeUser()) { plants, users ->
            val byId = users.associateBy { it.plantId }
            plants.mapNotNull { it.toItem(byId[it.id]) }
        }.flowOn(Dispatchers.Default)

    fun observePlant(id: String): Flow<PlantItem?> =
        combine(dao.observePlant(id), dao.observeUser()) { e, users ->
            e?.toItem(users.firstOrNull { it.plantId == id })
        }.flowOn(Dispatchers.Default)

    /** Ajoute à la collection. Renvoie true si c'est une première consultation (+10 XP). */
    suspend fun markSeen(id: String): Boolean = withContext(Dispatchers.IO) {
        val u = dao.getUser(id)
        if (u?.seenAt != null) return@withContext false
        dao.upsertUser((u ?: UserPlantEntity(id)).copy(seenAt = System.currentTimeMillis()))
        true
    }

    suspend fun toggleFavorite(id: String) = withContext(Dispatchers.IO) {
        val u = dao.getUser(id) ?: UserPlantEntity(id)
        dao.upsertUser(u.copy(favorite = !u.favorite))
    }

    private fun PlantEntity.toItem(u: UserPlantEntity?): PlantItem? = runCatching {
        val p = this@PlantRepository.json.decodeFromString<Plante>(this.json)
        val credit = if (creditPhotographe.isNullOrBlank()) null else PhotoCredit(creditPhotographe, creditLicence, creditUrl)
        PlantItem(p, flagsOf(p), credit, u?.favorite == true, u?.seenAt)
    }.getOrNull()

    companion object {
        private const val TAG = "PlantRepository"
        /** À incrémenter quand les fiches embarquées changent (force le ré-import). */
        const val DATA_VERSION = 2 // 2 : ajout des fiches aliments
    }
}
