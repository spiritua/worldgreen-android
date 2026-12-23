package com.worldgreen.app.data.foods

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.worldgreen.app.data.FoodItem
import com.worldgreen.app.data.FoodOrigin
import com.worldgreen.app.data.images.PhotoRepository
import com.worldgreen.app.data.images.WebPhoto
import com.worldgreen.app.data.model.Aliment
import com.worldgreen.app.data.model.Source
import com.worldgreen.app.data.model.SourceComposition
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import com.worldgreen.app.domain.FoodState
import com.worldgreen.app.domain.foodCatOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.Collator
import java.util.Locale
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Ligne brute de la base (indépendante de la langue). */
private class FoodRow(
    val src: String,
    val code: String,
    val ndb: String?,
    val nameFr: String?,
    val nameEn: String?,
    val cat: String,
    val etat: String,
    val wiki: String?,
    val norm: String,
    val values: Map<String, Double>,
    val photo: WebPhoto? = null,
    /** « fiche:id » (photo embarquée) ou fiche du même aliment d'où vient la photo ; null = photo propre. */
    val photoFrom: String? = null,
)

private class SourceInfo(val title: String, val url: String, val license: String, val licenseUrl: String, val version: String, val citation: String)

/**
 * Catalogue complet des aliments végétaux (USDA FoodData Central SR Legacy + Foundation Foods, ANSES-CIQUAL 2020),
 * construit par scripts/build_aliments.py (workflow aliments.yml) : base SQLite compressée dans
 * assets/aliments_catalogue, décompressée une fois par version, puis entièrement chargée en mémoire
 * (quelques milliers de fiches) pour la recherche, les filtres, le classement et le comparateur.
 *
 * Noms français des aliments USDA, regroupement du même aliment entre tables et photos réutilisées :
 * scripts/aliments_finition.py. Les valeurs restent celles de chaque table.
 */
class FoodCatalogueRepository(private val context: Context) {
    private val lock = Mutex()
    private var rows: List<FoodRow>? = null
    private var sources: Map<String, SourceInfo> = emptyMap()
    /** Fiche -> fiches du même aliment dans le même état, de la préférée à la moins préférée. */
    @Volatile private var groups: Map<String, List<String>> = emptyMap()
    /** Fiche -> titre Wikipédia de sa photo (note des photos réutilisées). */
    private var wikiOf: Map<String, String?> = emptyMap()
    private var cacheLang: String? = null
    private var cacheItems: List<FoodItem> = emptyList()

    private val _items = MutableStateFlow<List<FoodItem>?>(null)
    /** null = en préparation ; liste vide = pas de catalogue dans cet APK. */
    val items: StateFlow<List<FoodItem>?> = _items.asStateFlow()

    /** Prépare (si besoin) et publie les fiches dans la langue [lang] (« fr » ou « en »). */
    suspend fun load(lang: String): List<FoodItem> = lock.withLock {
        withContext(Dispatchers.IO) {
            val l = if (lang == "en") "en" else "fr"
            if (rows == null) rows = runCatching { readRows() }.onFailure { Log.e(TAG, "catalogue aliments indisponible", it) }
                .getOrDefault(emptyList())
            if (cacheLang != l) {
                cacheItems = rows.orEmpty().map { toItem(it, l) }.let { list ->
                    val col = Collator.getInstance(if (l == "en") Locale.ENGLISH else Locale.FRENCH).apply { strength = Collator.PRIMARY }
                    list.sortedWith(compareBy(col) { it.name })
                }
                cacheLang = l
            }
            _items.value = cacheItems
            cacheItems
        }
    }

    fun variantsOf(id: String): List<String> = groups[id].orEmpty()

    /** Fiches vérifiées [enriched] en tête, puis catalogue [cat], reliées entre elles (même aliment, photo embarquée et son crédit). */
    fun withCatalogue(enriched: List<FoodItem>, cat: List<FoodItem>): List<FoodItem> {
        val byId = enriched.associateBy { it.id }
        return enriched.map { it.copy(variants = variantsOf(it.id)) } +
            cat.map { f -> f.photoAsset?.let { f.copy(credit = byId[it]?.credit) } ?: f }
    }

    private fun readRows(): List<FoodRow> {
        val props = Properties()
        val ok = runCatching { context.assets.open("$ASSET_DIR/aliments.properties").use { props.load(it) } }.isSuccess
        if (!ok) return emptyList()
        val version = props.getProperty("version").orEmpty()
        val dir = File(context.filesDir, "aliments_catalogue").apply { mkdirs() }
        val file = File(dir, "aliments.db")
        val prefs = context.getSharedPreferences("aliments_catalogue", Context.MODE_PRIVATE)
        if (prefs.getString("version", null) != version || !file.exists()) {
            val tmp = File(dir, "aliments.db.tmp")
            val gzName = props.getProperty("file", "aliments.db.gz")
            // L'outil de compilation Android (aapt) retire le suffixe « .gz » des assets et les décompresse :
            // dans l'APK, le fichier s'appelle donc « aliments.db » (compressé par le zip de l'APK).
            // On accepte les deux formes.
            val input = runCatching { GZIPInputStream(context.assets.open("$ASSET_DIR/$gzName").buffered()) }
                .getOrElse { context.assets.open("$ASSET_DIR/${gzName.removeSuffix(".gz")}").buffered() }
            input.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
            if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
            prefs.edit().putString("version", version).apply()
        }
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        db.use { d ->
            val src = HashMap<String, SourceInfo>()
            d.rawQuery("SELECT src, title, url, license, license_url, version, citation FROM source", null).use { c ->
                while (c.moveToNext()) {
                    src[c.getString(0)] = SourceInfo(
                        c.getString(1).orEmpty(), c.getString(2).orEmpty(), c.getString(3).orEmpty(),
                        c.getString(4).orEmpty(), c.getString(5).orEmpty(), c.getString(6).orEmpty(),
                    )
                }
            }
            sources = src
            val keys = FOOD_NUTRIENTS.map { it.key }
            val out = ArrayList<FoodRow>(6000)
            // Vignette précalculée (Wikipédia / Commons, scripts/build_aliments.py --thumbs), si la base l'a.
            val cols = d.rawQuery("PRAGMA table_info(food)", null).use { c -> buildSet { while (c.moveToNext()) add(c.getString(1)) } }
            val hasPhoto = "photo_thumb" in cols
            val fromCol = if ("photo_from" in cols) "photo_from" else "NULL"
            runCatching {
                val g = HashMap<Int, MutableList<String>>()
                d.rawQuery("SELECT grp, item FROM food_group ORDER BY grp, rang", null).use { c ->
                    while (c.moveToNext()) g.getOrPut(c.getInt(0)) { ArrayList(4) }.add(c.getString(1))
                }
                groups = HashMap<String, List<String>>().apply { g.values.forEach { ids -> ids.forEach { put(it, ids) } } }
            }.onFailure { Log.w(TAG, "regroupements indisponibles", it) }
            val photoCols = if (hasPhoto) "photo_thumb, photo_url, photo_author, photo_license, photo_page"
                else "NULL, NULL, NULL, NULL, NULL"
            d.rawQuery("SELECT src, code, ndb, name_fr, name_en, cat, etat, wiki, norm, $photoCols, ${keys.joinToString()}, $fromCol FROM food", null).use { c ->
                while (c.moveToNext()) {
                    val values = HashMap<String, Double>(keys.size)
                    keys.forEachIndexed { i, k -> if (!c.isNull(14 + i)) values[k] = c.getDouble(14 + i) }
                    fun str(i: Int) = if (c.isNull(i)) null else c.getString(i)?.takeIf { it.isNotBlank() }
                    val thumb = str(9)?.takeIf { it.startsWith("https://") }
                    val big = str(10)?.takeIf { it.startsWith("https://") }
                    val author = str(11)
                    val license = str(12)
                    val photo = if (thumb != null && big != null && author != null && license != null)
                        WebPhoto(thumb, big, author, license, str(13)?.takeIf { it.startsWith("https://") }, PhotoRepository.COMMONS)
                    else null
                    out += FoodRow(
                        src = c.getString(0), code = c.getString(1), ndb = c.getString(2)?.takeIf { it.isNotBlank() },
                        nameFr = c.getString(3)?.takeIf { it.isNotBlank() }, nameEn = c.getString(4)?.takeIf { it.isNotBlank() },
                        cat = c.getString(5), etat = c.getString(6), wiki = c.getString(7)?.takeIf { it.isNotBlank() },
                        norm = c.getString(8).orEmpty(), values = values, photo = photo, photoFrom = str(14 + keys.size),
                    )
                }
            }
            wikiOf = out.associate { "${it.src}-${it.code}" to it.wiki }
            return out
        }
    }

    private fun toItem(r: FoodRow, lang: String): FoodItem {
        val origin = when (r.src) {
            "usda-sr" -> FoodOrigin.USDA_SR
            "usda-fnd" -> FoodOrigin.USDA_FOUNDATION
            else -> FoodOrigin.CIQUAL
        }
        val s = sources[r.src]
        val state = FoodState.of(r.etat)
        val fr = lang != "en"
        val name = if (fr) r.nameFr ?: r.nameEn else r.nameEn ?: r.nameFr
        val usda = origin != FoodOrigin.CIQUAL
        val id = "${r.src}-${r.code}"
        val original = if (fr && usda && r.nameFr != null) r.nameEn else null
        val pageUrl = if (usda) "https://fdc.nal.usda.gov/food-details/${r.code}/nutrients" else "https://ciqual.anses.fr/"
        val code = if (usda) "FDC ${r.code}" + (r.ndb?.let { " · NDB $it" } ?: "") else "Ciqual ${r.code}"
        val notes = buildList {
            if (usda) {
                add(
                    when {
                        !fr -> "Official USDA description."
                        original != null -> "Nom français traduit par WorldGreen (traduction non officielle). Le libellé de l'USDA, en anglais, reste la référence."
                        else -> "Libellé officiel en anglais (USDA) : pas encore traduit."
                    },
                )
                add(if (fr) "Vitamine A exprimée en équivalents d'activité rétinol (RAE) ; vitamine K : phylloquinone (K1) ; vitamine E : alpha-tocophérol."
                    else "Vitamin A as retinol activity equivalents (RAE); vitamin K: phylloquinone (K1); vitamin E: alpha-tocopherol.")
            } else {
                add(if (fr) "Les teneurs notées « traces » ou « < seuil » dans la table Ciqual sont laissées vides. La vitamine A n'y est pas donnée en équivalents (rétinol et bêta-carotène séparés) : elle n'est donc pas affichée. Énergie : valeur du règlement UE 1169/2011 ou, à défaut, valeur Ciqual « N × facteur de Jones, avec fibres »."
                    else "Values listed as “traces” or “< threshold” in the Ciqual table are left empty. Vitamin A is not given as equivalents there (retinol and beta-carotene separately), so it is not shown. Energy: EU Regulation 1169/2011 value or, failing that, the Ciqual “N × Jones factor, with fibres” value.")
            }
            add(if (fr) "État indiqué d'après le libellé de la table source." else "State taken from the source table description.")
        }
        val a = Aliment(
            id = id,
            nom = name,
            categorie = r.cat,
            etat = stateLabel(state, fr),
            pour100g = r.values,
            sourceComposition = SourceComposition(
                titre = listOfNotNull(s?.title, s?.version?.takeIf { it.isNotBlank() }).joinToString(" — "),
                url = pageUrl,
                codeAliment = code,
            ),
            bonASavoir = notes,
            sources = listOfNotNull(
                s?.let { Source("${it.citation} — ${if (fr) "Licence" else "License"} : ${it.license}", it.licenseUrl.ifBlank { it.url }) },
            ),
        )
        return FoodItem(
            aliment = a, cat = foodCatOf(r.cat), hasPhoto = false, credit = null, origin = origin, state = state,
            photoQuery = r.photoFrom?.let { wikiOf[it] } ?: r.wiki, photo = r.photo,
            variants = variantsOf(id), originalName = original, photoAsset = r.photoFrom?.takeIf { it.startsWith(ASSET_PHOTO) }?.removePrefix(ASSET_PHOTO),
            searchText = r.norm + " " + CatalogueRepository.normalize(stateLabel(state, true) + " " + stateLabel(state, false)),
        )
    }

    companion object {
        private const val TAG = "FoodCatalogue"
        private const val ASSET_DIR = "aliments_catalogue"
        private const val ASSET_PHOTO = "fiche:"

        fun stateLabel(s: FoodState, fr: Boolean): String = when (s) {
            FoodState.CRU -> if (fr) "cru" else "raw"
            FoodState.CUIT -> if (fr) "cuit" else "cooked"
            FoodState.SECHE -> if (fr) "séché" else "dried"
            FoodState.CONSERVE -> if (fr) "en conserve" else "canned"
            FoodState.SURGELE -> if (fr) "surgelé" else "frozen"
            FoodState.JUS -> if (fr) "jus" else "juice"
            FoodState.FARINE -> if (fr) "farine / transformé" else "flour / processed"
            FoodState.AUTRE -> if (fr) "autre préparation" else "other preparation"
        }
    }
}
