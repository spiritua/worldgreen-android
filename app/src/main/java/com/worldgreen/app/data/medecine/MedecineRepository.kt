package com.worldgreen.app.data.medecine

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.worldgreen.app.data.catalogue.CatalogueRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URLEncoder
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Source citée (référence de la base Duke ou monographie EMA). */
data class MedSource(val id: Long, val kind: Int, val title: String, val author: String, val year: String?, val url: String?, val license: String, val note: String?) {
    val isEma: Boolean get() = kind == 1
}

/** Garde-fou : signal de toxicité (1), contre-indications (2), interactions (3), grossesse/allaitement (4), mises en garde (5). */
data class MedGuard(val kind: Int, val text: String, val textFr: String?, val lang: String, val country: String?, val source: MedSource)

/**
 * Usage documenté. [level] : 0 usage traditionnel rapporté (Duke), 1 usage traditionnel reconnu (EMA),
 * 2 usage bien établi (EMA : fondé sur des essais cliniques).
 */
data class MedUsage(
    val indicationEn: String,
    val indicationFr: String?,
    val region: String,
    val country: String?,
    val localName: String?,
    val part: String?,
    val prep: String?,
    val detail: String?,
    val level: Int,
    val source: MedSource,
    val origName: String?,
)

data class MedRegion(val code: String, val fr: String, val en: String, val order: Int)

/**
 * Recherche publiée sur la plante (PubMed, tous usages confondus).
 * [level] : -1 non évaluée, 0 aucune étude trouvée, 1 études en laboratoire, 2 essais chez l'humain.
 */
data class MedResearch(val level: Int, val trials: Int?, val lab: Int?, val date: String?, val name: String) {
    val pubmedUrl: String get() {
        val q = if (level == 2) "\"$name\"[tiab] AND (clinical trial[pt] OR randomized controlled trial[pt]) AND humans[mh]" else "\"$name\"[tiab]"
        return "https://pubmed.ncbi.nlm.nih.gov/?term=" + URLEncoder.encode(q, "UTF-8")
    }
}

data class MedFiche(
    val name: String,
    val research: MedResearch,
    val guards: List<MedGuard>,
    val usages: List<MedUsage>,
    val regions: Map<String, MedRegion>,
)

data class MedIndication(val id: Long, val en: String, val fr: String?, val count: Int)

/** Plante associée à un usage (recherche inverse). */
data class MedPlantHit(
    val name: String,
    /** Meilleur niveau d'usage pour cette indication (0, 1, 2). */
    val level: Int,
    val research: MedResearch,
    val entries: Int,
    val regions: List<String>,
    val hasGuards: Boolean,
)

/**
 * Base « Médecine traditionnelle » (scripts/medecine/build_medecine.py, workflow medecine.yml) :
 * SQLite compressée dans assets/medecine, décompressée une fois par version, lue en lecture seule.
 * Indexée par nom scientifique accepté de la WCVP.
 */
class MedecineRepository private constructor(private val context: Context) {
    private val lock = Mutex()
    @Volatile private var db: SQLiteDatabase? = null
    @Volatile private var missing = false
    private var regionCache: Map<String, MedRegion>? = null
    var stats: Map<String, String> = emptyMap()
        private set

    private suspend fun open(): SQLiteDatabase? = lock.withLock {
        db?.let { return@withLock it }
        if (missing) return@withLock null
        withContext(Dispatchers.IO) {
            runCatching {
                val props = Properties()
                context.assets.open("$ASSET_DIR/medecine.properties").use { props.load(it) }
                stats = props.stringPropertyNames().associateWith { props.getProperty(it) }
                val version = props.getProperty("version").orEmpty()
                val dir = File(context.filesDir, "medecine").apply { mkdirs() }
                val file = File(dir, "medecine.db")
                val prefs = context.getSharedPreferences("medecine", Context.MODE_PRIVATE)
                if (prefs.getString("version", null) != version || !file.exists()) {
                    val tmp = File(dir, "medecine.db.tmp")
                    val gzName = props.getProperty("file", "medecine.db.gz")
                    // aapt peut retirer le suffixe « .gz » (fichier alors stocké décompressé) : on accepte les deux formes.
                    val input = runCatching { GZIPInputStream(context.assets.open("$ASSET_DIR/$gzName").buffered()) }
                        .getOrElse { context.assets.open("$ASSET_DIR/${gzName.removeSuffix(".gz")}").buffered() }
                    input.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
                    if (!tmp.renameTo(file)) { file.delete(); tmp.renameTo(file) }
                    prefs.edit().putString("version", version).apply()
                }
                SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            }.onFailure { Log.w(TAG, "base médecine indisponible", it); missing = true }.getOrNull()?.also { db = it }
        }
    }

    private fun regions(d: SQLiteDatabase): Map<String, MedRegion> = regionCache ?: run {
        val m = LinkedHashMap<String, MedRegion>()
        d.rawQuery("SELECT code, fr, en, ord FROM region ORDER BY ord", null).use { c ->
            while (c.moveToNext()) m[c.getString(0)] = MedRegion(c.getString(0), c.getString(1), c.getString(2), c.getInt(3))
        }
        m.also { regionCache = it }
    }

    private fun sourceAt(c: android.database.Cursor, i: Int) = MedSource(
        id = c.getLong(i), kind = c.getInt(i + 1), title = c.getString(i + 2).orEmpty(), author = c.getString(i + 3).orEmpty(),
        year = c.getString(i + 4), url = c.getString(i + 5), license = c.getString(i + 6).orEmpty(), note = c.getString(i + 7),
    )

    private fun research(name: String, c: android.database.Cursor, i: Int) = MedResearch(
        level = c.getInt(i), trials = if (c.isNull(i + 1)) null else c.getInt(i + 1),
        lab = if (c.isNull(i + 2)) null else c.getInt(i + 2), date = c.getString(i + 3), name = name,
    )

    /** Fiche santé d'une espèce (nom accepté WCVP, ou binôme) ; null si aucune donnée sourcée. */
    suspend fun fiche(scientificName: String?): MedFiche? {
        val raw = scientificName?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val d = open() ?: return null
        return withContext(Dispatchers.IO) {
            val binomial = raw.split(Regex("\\s+")).take(2).joinToString(" ")
            val row = d.rawQuery("SELECT id, name, research, trials, lab, pubmed_date FROM species WHERE name = ? OR name = ? LIMIT 1", arrayOf(raw, binomial)).use { c ->
                if (c.moveToFirst()) Triple(c.getLong(0), c.getString(1), research(c.getString(1), c, 2)) else null
            } ?: return@withContext null
            val (sid, name, res) = row
            val src = "s.id, s.kind, s.title, s.author, s.year, s.url, s.license, s.note"
            val guards = ArrayList<MedGuard>()
            d.rawQuery("SELECT g.kind, g.text, g.text_fr, g.lang, g.country, $src FROM guard g JOIN source s ON s.id = g.source_id WHERE g.species_id = ? ORDER BY g.kind", arrayOf(sid.toString())).use { c ->
                while (c.moveToNext()) guards += MedGuard(c.getInt(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), sourceAt(c, 5))
            }
            val usages = ArrayList<MedUsage>()
            d.rawQuery(
                "SELECT i.en, i.fr, u.region, u.country, u.local_name, u.part, u.prep, u.detail, u.level, u.orig_name, $src " +
                    "FROM usage u JOIN indication i ON i.id = u.indication_id JOIN source s ON s.id = u.source_id WHERE u.species_id = ? " +
                    "ORDER BY u.level DESC, i.en",
                arrayOf(sid.toString()),
            ).use { c ->
                while (c.moveToNext()) usages += MedUsage(
                    c.getString(0), c.getString(1), c.getString(2), c.getString(3), c.getString(4), c.getString(5), c.getString(6),
                    c.getString(7), c.getInt(8), sourceAt(c, 10), c.getString(9),
                )
            }
            if (guards.isEmpty() && usages.isEmpty()) null else MedFiche(name, res, guards, usages, regions(d))
        }
    }

    /** Usages (indications) correspondant à une recherche libre, ex. « contre la toux », « cough ». */
    suspend fun searchIndications(query: String, limit: Int = 30): List<MedIndication> {
        val tokens = tokens(query)
        if (tokens.isEmpty()) return emptyList()
        val d = open() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val where = tokens.joinToString(" AND ") { "(' ' || norm) LIKE ?" }
            val args = tokens.map { "% $it%" }.toTypedArray()
            val out = ArrayList<MedIndication>()
            d.rawQuery("SELECT id, en, fr, n FROM indication WHERE n > 0 AND $where ORDER BY n DESC LIMIT $limit", args).use { c ->
                while (c.moveToNext()) out += MedIndication(c.getLong(0), c.getString(1), c.getString(2), c.getInt(3))
            }
            out
        }
    }

    /** Plantes documentées pour une indication, meilleur niveau de preuve d'abord. */
    suspend fun plantsFor(indicationId: Long, limit: Int = 400): List<MedPlantHit> {
        val d = open() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val out = ArrayList<MedPlantHit>()
            d.rawQuery(
                "SELECT s.name, MAX(u.level) AS lv, s.research, s.trials, s.lab, s.pubmed_date, COUNT(*) AS n, " +
                    "GROUP_CONCAT(DISTINCT u.region), EXISTS(SELECT 1 FROM guard g WHERE g.species_id = s.id) " +
                    "FROM usage u JOIN species s ON s.id = u.species_id WHERE u.indication_id = ? " +
                    "GROUP BY s.id ORDER BY lv DESC, s.research DESC, n DESC, s.name LIMIT $limit",
                arrayOf(indicationId.toString()),
            ).use { c ->
                while (c.moveToNext()) {
                    val name = c.getString(0)
                    out += MedPlantHit(name, c.getInt(1), research(name, c, 2), c.getInt(6),
                        c.getString(7).orEmpty().split(',').filter { it.isNotBlank() }, c.getInt(8) == 1)
                }
            }
            out
        }
    }

    suspend fun regionMap(): Map<String, MedRegion> = open()?.let { withContext(Dispatchers.IO) { regions(it) } } ?: emptyMap()

    suspend fun available(): Boolean = open() != null

    companion object {
        private const val TAG = "Medecine"
        private const val ASSET_DIR = "medecine"
        private val STOP = setOf(
            "contre", "la", "le", "les", "l", "de", "du", "des", "d", "pour", "un", "une", "et", "en", "au", "aux", "a",
            "soigner", "traiter", "plante", "plantes", "remede", "remedes", "mal", "maux",
            "against", "for", "the", "of", "to", "and", "treat", "treatment", "plant", "plants", "remedy", "herb", "herbs",
        )

        fun tokens(q: String): List<String> =
            CatalogueRepository.normalize(q).split(' ').filter { it.length >= 2 && it !in STOP }.take(5)

        @Volatile private var instance: MedecineRepository? = null
        fun get(context: Context): MedecineRepository = instance ?: synchronized(this) {
            instance ?: MedecineRepository(context.applicationContext).also { instance = it }
        }
    }
}
