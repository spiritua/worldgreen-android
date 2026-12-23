package com.worldgreen.app.data.noms

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.Normalizer
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Un nom local (vernaculaire) d'une espèce, avec sa langue, son pays éventuel et sa source. */
data class LocalName(
    val name: String,
    val lang: String,
    val langFr: String,
    val langEn: String,
    val african: Boolean,
    /** Code pays ISO 3166 (GBIF) ou null : la source ne précise pas de pays. */
    val country: String?,
    val countryFr: String?,
    val countryEn: String?,
    val source: String,
    val license: String,
    /** 1 = Wikidata P1843, 2 = libellé Wikidata, 3 = alias Wikidata, 4 = GBIF Backbone. */
    val kind: Int,
) {
    fun langLabel(fr: Boolean) = if (fr) langFr else langEn
    fun countryLabel(fr: Boolean) = if (fr) countryFr ?: countryEn else countryEn ?: countryFr
}

/** Noms d'une espèce regroupés par langue (ordre : français, anglais, langues d'Afrique centrale/Ouest, autres). */
data class LangGroup(val lang: String, val label: String, val african: Boolean, val names: List<LocalName>)

/** Contour simplifié d'une région WGSRPD niveau 3 (degrés). */
class RegionShape(val code: String, val continent: Int, val minX: Float, val minY: Float, val maxX: Float, val maxY: Float, val rings: List<FloatArray>)

/** Résultat de recherche par nom local. */
data class LocalNameHit(val scientific: String, val matched: String, val lang: String)

class NamesInfo(val species: Int, val names: Int, val languages: Int, val africanSpecies: Int, val sources: String)

/**
 * Noms locaux multilingues hors ligne (Wikidata CC0 + GBIF Backbone CC BY 4.0), construits par
 * scripts/build_noms.py (workflow noms.yml) : base SQLite compressée dans assets/noms, décompressée
 * une fois par version dans le stockage interne, lue en lecture seule. Clé : nom scientifique accepté (WCVP).
 */
class LocalNamesRepository(private val context: Context) {
    private val lock = Mutex()
    @Volatile private var db: SQLiteDatabase? = null
    @Volatile private var missing = false
    private val vernCache = LruCache<String, Pair<String?, String?>>(4000)
    private var shapeCache: List<RegionShape>? = null
    private var regionIsoCache: Map<String, Set<String>>? = null
    private var langTerrCache: Map<String, Set<String>>? = null
    private var countryCache: List<Triple<String, String, Set<String>>>? = null

    suspend fun open(): SQLiteDatabase? {
        db?.let { return it }
        if (missing) return null
        return lock.withLock {
            db ?: withContext(Dispatchers.IO) {
                runCatching { openDb() }.onFailure { Log.e(TAG, "noms locaux indisponibles", it); missing = true }.getOrNull()
            }?.also { db = it }
        }
    }

    private fun openDb(): SQLiteDatabase? {
        val props = Properties()
        if (runCatching { context.assets.open("$DIR/noms.properties").use { props.load(it) } }.isFailure) { missing = true; return null }
        val version = props.getProperty("version").orEmpty()
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val file = File(dir, "noms.db")
        val prefs = context.getSharedPreferences("noms_locaux", Context.MODE_PRIVATE)
        if (prefs.getString("version", null) != version || !file.exists()) {
            val tmp = File(dir, "noms.db.tmp")
            val gz = props.getProperty("file", "noms.db.gz")
            // aapt peut retirer le suffixe .gz (et décompresser) : on accepte les deux formes.
            val input = runCatching { GZIPInputStream(context.assets.open("$DIR/$gz").buffered(1 shl 16), 1 shl 16) }
                .getOrElse { context.assets.open("$DIR/${gz.removeSuffix(".gz")}").buffered(1 shl 16) }
            input.use { inp -> tmp.outputStream().buffered(1 shl 16).use { inp.copyTo(it, 1 shl 16) } }
            file.delete()
            check(tmp.renameTo(file)) { "renommage impossible" }
            prefs.edit().putString("version", version).apply()
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }

    suspend fun info(): NamesInfo? = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext null
        val m = HashMap<String, String>()
        d.rawQuery("SELECT key, value FROM meta", null).use { c -> while (c.moveToNext()) m[c.getString(0)] = c.getString(1) }
        NamesInfo(m["species"]?.toIntOrNull() ?: 0, m["names"]?.toIntOrNull() ?: 0, m["languages"]?.toIntOrNull() ?: 0,
            m["african_species"]?.toIntOrNull() ?: 0, m["sources"].orEmpty())
    }

    /** Tous les noms locaux d'une espèce (nom scientifique accepté). */
    suspend fun names(scientific: String): List<LocalName> = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext emptyList()
        val out = ArrayList<LocalName>()
        d.rawQuery(
            "SELECT n.name, l.code, l.fr, l.en, l.african, n.cc, c.fr, c.en, s.label, s.license, n.kind FROM sp " +
                "JOIN name n ON n.sp = sp.id JOIN lang l ON l.id = n.lang JOIN src s ON s.id = n.src " +
                "LEFT JOIN country c ON c.iso = n.cc WHERE sp.name = ? ORDER BY l.prio, l.n DESC, n.id",
            arrayOf(scientific),
        ).use { c ->
            while (c.moveToNext()) {
                fun s(i: Int) = if (c.isNull(i)) null else c.getString(i)
                out += LocalName(c.getString(0), c.getString(1), s(2) ?: c.getString(1), s(3) ?: c.getString(1), c.getInt(4) == 1,
                    s(5), s(6), s(7), c.getString(8), s(9).orEmpty(), c.getInt(10))
            }
        }
        out
    }

    fun group(list: List<LocalName>, fr: Boolean): List<LangGroup> =
        list.groupBy { it.lang }.map { (l, n) -> LangGroup(l, n.first().langLabel(fr).replaceFirstChar { it.uppercase() }, n.first().african, n) }

    /** En français, jamais de nom anglais à la place (« ZZ plant ») : l'écran montre alors le nom scientifique. */
    private fun pick(v: Pair<String?, String?>, fr: Boolean): String? = (if (fr) v.first else v.second ?: v.first)?.replaceFirstChar { it.uppercase() }

    /** Nom principal dans la langue de l'appli, pour les listes ; null si inconnu. Mis en cache. */
    suspend fun vernacular(scientific: String, fr: Boolean): String? {
        val hit = vernCache.get(scientific) ?: withContext(Dispatchers.IO) {
            val d = open() ?: return@withContext null
            d.rawQuery("SELECT v.fr, v.en FROM sp JOIN vern v ON v.sp = sp.id WHERE sp.name = ?", arrayOf(scientific)).use { c ->
                if (c.moveToFirst()) (if (c.isNull(0)) null else c.getString(0)) to (if (c.isNull(1)) null else c.getString(1)) else null to null
            }
        }?.also { vernCache.put(scientific, it) } ?: return null
        return pick(hit, fr)
    }

    /** Peek synchrone (cache uniquement) pour un premier affichage sans clignotement. */
    fun cachedVernacular(scientific: String, fr: Boolean): String? = vernCache.get(scientific)?.let { pick(it, fr) }

    /** Recherche par n'importe quel nom local (préfixes des mots, sans accents). */
    suspend fun search(query: String, limit: Int = 60): List<LocalNameHit> = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext emptyList()
        val toks = fold(query).split(' ').filter { it.isNotEmpty() }.take(6)
        if (toks.isEmpty() || toks.joinToString("").length < 3) return@withContext emptyList()
        val match = toks.joinToString(" ") { "${it.replace("\"", "")}*" }
        val out = LinkedHashMap<String, LocalNameHit>()
        runCatching {
            d.rawQuery(
                "SELECT sp.name, n.name, l.code FROM name_fts f JOIN name n ON n.id = f.docid JOIN sp ON sp.id = n.sp " +
                    "JOIN lang l ON l.id = n.lang WHERE name_fts MATCH ? ORDER BY l.prio LIMIT ?",
                arrayOf(match, (limit * 4).toString()),
            ).use { c ->
                while (c.moveToNext() && out.size < limit) {
                    val sci = c.getString(0)
                    if (sci !in out) out[sci] = LocalNameHit(sci, c.getString(1), c.getString(2))
                }
            }
        }.onFailure { Log.w(TAG, "recherche « $match »", it) }
        // Correspondances exactes (nom entier) en tête.
        val q = fold(query)
        out.values.sortedBy { if (fold(it.matched) == q) 0 else if (fold(it.matched).startsWith(q)) 1 else 2 }
    }

    suspend fun shapes(): List<RegionShape> = withContext(Dispatchers.IO) {
        shapeCache?.let { return@withContext it }
        val d = open() ?: return@withContext emptyList()
        val out = ArrayList<RegionShape>(380)
        d.rawQuery("SELECT code, l1, minx, miny, maxx, maxy, data FROM shape", null).use { c ->
            while (c.moveToNext()) {
                val bb = ByteBuffer.wrap(c.getBlob(6)).order(ByteOrder.LITTLE_ENDIAN)
                val n = bb.short.toInt() and 0xffff
                val rings = ArrayList<FloatArray>(n)
                repeat(n) {
                    val m = bb.short.toInt() and 0xffff
                    val a = FloatArray(m * 2)
                    for (i in 0 until m) { a[2 * i] = bb.short / 100f; a[2 * i + 1] = bb.short / 100f }
                    rings += a
                }
                out += RegionShape(c.getString(0), c.getInt(1), c.getInt(2) / 100f, c.getInt(3) / 100f, c.getInt(4) / 100f, c.getInt(5) / 100f, rings)
            }
        }
        out.also { shapeCache = it }
    }

    /** Région WGSRPD niveau 3 -> pays ISO (d'après les unités de niveau 4). */
    suspend fun regionCountries(): Map<String, Set<String>> = withContext(Dispatchers.IO) {
        regionIsoCache?.let { return@withContext it }
        val d = open() ?: return@withContext emptyMap()
        val m = HashMap<String, MutableSet<String>>()
        d.rawQuery("SELECT code, iso FROM region_iso", null).use { c -> while (c.moveToNext()) m.getOrPut(c.getString(0)) { HashSet() } += c.getString(1) }
        m.also { regionIsoCache = it }
    }

    /** Langue -> pays où elle est officielle ou parlée par au moins 5 % de la population (CLDR). */
    suspend fun languageCountries(): Map<String, Set<String>> = withContext(Dispatchers.IO) {
        langTerrCache?.let { return@withContext it }
        val d = open() ?: return@withContext emptyMap()
        val m = HashMap<String, MutableSet<String>>()
        d.rawQuery("SELECT lang, iso FROM lang_terr WHERE pct >= 5 OR official = 1", null).use { c ->
            while (c.moveToNext()) m.getOrPut(c.getString(0)) { HashSet() } += c.getString(1)
        }
        m.also { langTerrCache = it }
    }

    /** Pays (noms CLDR FR/EN) -> régions WGSRPD niveau 3 qui les couvrent (recherche par pays). */
    suspend fun countryRegions(): List<Triple<String, String, Set<String>>> = withContext(Dispatchers.IO) {
        countryCache?.let { return@withContext it }
        val d = open() ?: return@withContext emptyList()
        val byIso = HashMap<String, MutableSet<String>>()
        regionCountries().forEach { (code, isos) -> isos.forEach { byIso.getOrPut(it) { HashSet() } += code } }
        val out = ArrayList<Triple<String, String, Set<String>>>()
        d.rawQuery("SELECT iso, fr, en FROM country", null).use { c ->
            while (c.moveToNext()) {
                val regs = byIso[c.getString(0)]
                val fr = if (c.isNull(1)) null else c.getString(1)
                val en = if (c.isNull(2)) null else c.getString(2)
                val a = fr ?: en
                val b = en ?: fr
                if (regs != null && a != null && b != null) out += Triple(a, b, regs)
            }
        }
        out.also { countryCache = it }
    }

    /** Noms valables dans une région : pays indiqué par la source, ou langue parlée dans un pays de la région. */
    suspend fun namesInRegion(all: List<LocalName>, region: String): List<LocalName> {
        val iso = regionCountries()[region].orEmpty()
        if (iso.isEmpty()) return emptyList()
        val lt = languageCountries()
        return all.filter { n -> (n.country != null && n.country in iso) || (n.country == null && lt[n.lang].orEmpty().any { it in iso }) }
    }

    companion object {
        private const val TAG = "NomsLocaux"
        private const val DIR = "noms"

        /** Même normalisation que scripts/build_noms.py (fold) : sans accents, minuscules, lettres de toutes écritures. */
        fun fold(s: String): String {
            val d = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "")
            return d.lowercase().replace(Regex("[^\\p{L}\\p{N}]+"), " ").trim().replace(Regex(" +"), " ")
        }
    }
}
