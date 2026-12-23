package com.worldgreen.app.data.catalogue

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.worldgreen.app.data.images.WebPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FilterInputStream
import java.io.InputStream
import java.io.SequenceInputStream
import java.text.Normalizer
import java.util.Collections
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Espèce du catalogue mondial (ligne de liste). */
data class CatalogueHit(
    val id: Long,
    val name: String,
    val author: String?,
    val family: String,
    /** Trouvée par un synonyme (et non par son nom accepté). */
    val viaSynonym: Boolean = false,
    /** Photo principale précalculée (null : aucune photo libre connue). */
    val photo: WebPhoto? = null,
    /** Trouvée par ce nom local (noms vernaculaires hors ligne), sinon null. */
    val viaLocal: String? = null,
)

data class FamilyRow(val id: Long, val name: String, val count: Int)

data class Region(val code: String, val continent: Int, val nameFr: String, val nameEn: String)

/** Fiche de base d'une espèce du catalogue (WCVP). */
data class CatalogueSpecies(
    val id: Long,
    val name: String,
    val author: String?,
    val familyId: Long,
    val family: String,
    val year: Int?,
    val wcvpId: String?,
    val ipniId: String?,
    val native: List<Region>,
    val introduced: List<Region>,
    val synonyms: List<String>,
    val lifeform: String?,
    val climate: String?,
) {
    val genus: String get() = name.removePrefix("× ").substringBefore(' ')
    val powoUrl: String? get() = ipniId?.takeIf { it.isNotBlank() }?.let { "https://powo.science.kew.org/taxon/urn:lsid:ipni.org:names:$it" }
}

sealed interface CatalogueState {
    /** Pas de catalogue dans cette version de l'appli (APK compilé avant la génération). */
    data object Missing : CatalogueState
    data class Preparing(val progress: Float) : CatalogueState
    data class Ready(val species: Int, val families: Int, val source: String, val sourceVersion: String) : CatalogueState
    data class Failed(val message: String) : CatalogueState
}

/**
 * Catalogue mondial (≈ 350 000 espèces, WCVP) : base SQLite compressée dans assets/catalogue,
 * décompressée une seule fois dans le stockage interne (puis à chaque nouvelle version), lue en lecture seule.
 */
class CatalogueRepository(private val context: Context) {
    private val _state = MutableStateFlow<CatalogueState>(CatalogueState.Preparing(0f))
    val state: StateFlow<CatalogueState> = _state.asStateFlow()

    private val lock = Mutex()
    @Volatile private var db: SQLiteDatabase? = null
    private val dir get() = File(context.filesDir, "catalogue")
    private val prefs get() = context.getSharedPreferences("catalogue", Context.MODE_PRIVATE)
    private var familyCache: List<FamilyRow>? = null
    private var regionCache: Map<String, Region>? = null
    /** La base contient les photos précalculées (schéma 2). */
    @Volatile private var hasPhotos = false

    /** Colonnes de la photo principale (à joindre avec [PHOTO_JOIN]) ; NULL si la base n'a pas de photos. */
    private val photoCols get() = if (hasPhotos) "p.src, p.pid, p.ref, p.w, l.label, a.name, p.kind"
        else "NULL, NULL, NULL, NULL, NULL, NULL, NULL"
    private val photoJoin get() = if (hasPhotos) PHOTO_JOIN else ""

    /** À appeler au démarrage (tâche de fond). Sans effet si déjà prêt. */
    suspend fun prepare(): Unit = lock.withLock {
        if (db != null) return
        withContext(Dispatchers.IO) {
            try {
                val props = Properties()
                val ok = runCatching { context.assets.open("$ASSET_DIR/catalogue.properties").use { props.load(it) } }.isSuccess
                if (!ok) { _state.value = CatalogueState.Missing; return@withContext }
                val version = props.getProperty("version").orEmpty()
                val parts = props.getProperty("parts").orEmpty().split(',').map { it.trim() }.filter { it.isNotEmpty() }
                val file = File(dir, "catalogue.db")
                if (prefs.getString(KEY_VERSION, null) != version || !file.exists()) {
                    _state.value = CatalogueState.Preparing(0f)
                    extract(parts, props.getProperty("gz_bytes")?.toLongOrNull() ?: 0L, file)
                    prefs.edit().putString(KEY_VERSION, version).apply()
                }
                val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
                hasPhotos = d.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'photo'", null)
                    .use { it.moveToFirst() }
                db = d
                val meta = HashMap<String, String>()
                d.rawQuery("SELECT key, value FROM meta", null).use { c -> while (c.moveToNext()) meta[c.getString(0)] = c.getString(1) }
                // Totaux écrits à la génération : pas de comptage de 365 000 lignes à chaque ouverture.
                fun count(sql: String) = d.rawQuery(sql, null).use { c -> c.moveToFirst(); c.getInt(0) }
                val n = meta["species"]?.toIntOrNull() ?: count("SELECT COUNT(*) FROM species")
                val f = meta["families"]?.toIntOrNull() ?: count("SELECT COUNT(*) FROM family WHERE id > 0")
                _state.value = CatalogueState.Ready(n, f, meta["source"].orEmpty(), meta["source_version"].orEmpty())
                com.worldgreen.app.Demarrage.etape("catalogue")
            } catch (e: Exception) {
                Log.e(TAG, "catalogue indisponible", e)
                prefs.edit().remove(KEY_VERSION).apply()
                _state.value = CatalogueState.Failed(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    private fun extract(parts: List<String>, gzBytes: Long, target: File) {
        dir.mkdirs()
        dir.listFiles()?.forEach { if (it.name != target.name) it.delete() }
        val tmp = File(dir, "catalogue.db.tmp")
        var read = 0L
        var lastPct = -1
        val streams = parts.map { context.assets.open("$ASSET_DIR/$it") }
        val counting = object : FilterInputStream(SequenceInputStream(Collections.enumeration<InputStream>(streams))) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val r = super.read(b, off, len)
                if (r > 0 && gzBytes > 0) {
                    read += r
                    val pct = (read * 100 / gzBytes).toInt()
                    if (pct != lastPct) { lastPct = pct; _state.value = CatalogueState.Preparing((pct / 100f).coerceIn(0f, 1f)) }
                }
                return r
            }
        }
        GZIPInputStream(counting, 1 shl 16).use { gz -> tmp.outputStream().buffered(1 shl 16).use { out -> gz.copyTo(out, 1 shl 16) } }
        target.delete()
        check(tmp.renameTo(target)) { "renommage impossible" }
    }

    private fun requireDb(): SQLiteDatabase? = db

    /* ------------------------------------------------------------------ requêtes */

    /**
     * Recherche (≥ 2 caractères) : noms commençant par la saisie, puis noms contenant les mots, puis synonymes.
     * Résultats dans l'ordre alphabétique à l'intérieur de chaque groupe.
     */
    suspend fun search(query: String, limit: Int = 120): List<CatalogueHit> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        val tokens = normalize(query).split(' ').filter { it.isNotEmpty() }.take(6)
        if (tokens.isEmpty() || tokens.joinToString("").length < 2) return@withContext emptyList()
        val out = LinkedHashMap<Long, CatalogueHit>()
        val starts = (listOf("name:^${tokens[0]}*") + tokens.drop(1).map { "name:$it*" }).joinToString(" ")
        val inName = tokens.joinToString(" ") { "name:$it*" }
        val inSyn = tokens.joinToString(" ") { "syn:$it*" }
        for ((match, viaSyn) in listOf(starts to false, inName to false, inSyn to true)) {
            if (out.size >= limit) break
            runCatching {
                d.rawQuery(
                    "SELECT s.id, s.name, s.author, COALESCE(f.name, ''), $photoCols FROM species_fts x " +
                        "JOIN species s ON s.id = x.docid LEFT JOIN family f ON f.id = s.family_id $photoJoin " +
                        "WHERE species_fts MATCH ? LIMIT ?",
                    arrayOf(match, (limit - out.size + 20).toString()),
                ).use { c ->
                    while (c.moveToNext() && out.size < limit) {
                        val id = c.getLong(0)
                        if (id !in out) out[id] = CatalogueHit(id, c.getString(1), c.getString(2), c.getString(3), viaSyn, photoAt(c, 4))
                    }
                }
            }.onFailure { Log.w(TAG, "recherche « $match »", it) }
        }
        out.values.toList()
    }

    suspend fun families(): List<FamilyRow> = withContext(Dispatchers.IO) {
        familyCache?.let { return@withContext it }
        val d = requireDb() ?: return@withContext emptyList()
        val list = ArrayList<FamilyRow>(500)
        d.rawQuery("SELECT id, name, n FROM family WHERE id > 0 ORDER BY name", null).use { c ->
            while (c.moveToNext()) list += FamilyRow(c.getLong(0), c.getString(1), c.getInt(2))
        }
        list.also { familyCache = it }
    }

    suspend fun speciesOfFamily(familyId: Long, offset: Int, limit: Int): List<CatalogueHit> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        val out = ArrayList<CatalogueHit>(limit)
        d.rawQuery(
            "SELECT s.id, s.name, s.author, f.name, $photoCols FROM species s JOIN family f ON f.id = s.family_id $photoJoin " +
                "WHERE s.family_id = ? ORDER BY s.id LIMIT ? OFFSET ?",
            arrayOf(familyId.toString(), limit.toString(), offset.toString()),
        ).use { c -> while (c.moveToNext()) out += CatalogueHit(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), photo = photoAt(c, 4)) }
        out
    }

    /** Id catalogue d'un nom scientifique exact (lien fiche enrichie <-> catalogue). */
    suspend fun idOfName(name: String): Long? = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext null
        val clean = name.trim().split(Regex("\\s+")).take(2).joinToString(" ")
        if (clean.isEmpty()) return@withContext null
        // « name » n'a pas d'index : l'index plein texte désigne les candidats, l'égalité est vérifiée ensuite (0,1 ms au lieu d'un parcours complet).
        runCatching {
            d.rawQuery(
                "SELECT s.id FROM species_fts x JOIN species s ON s.id = x.docid WHERE species_fts MATCH ? AND s.name = ? LIMIT 1",
                arrayOf("\"${normalize(clean)}\"", clean),
            ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
        }.getOrNull()
            ?: d.rawQuery("SELECT id FROM species WHERE name = ? LIMIT 1", arrayOf(clean)).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            ?: runCatching {
                // Nom devenu synonyme dans la WCVP (ex. Dacryodes edulis -> Pachylobus edulis).
                // FTS4 n'accepte pas « colonne:"expression" » : l'expression porte sur tout l'index, le nom accepté ayant déjà été écarté.
                d.rawQuery("SELECT docid FROM species_fts WHERE species_fts MATCH ? LIMIT 1", arrayOf("\"${normalize(clean)}\""))
                    .use { c -> if (c.moveToFirst()) c.getLong(0) else null }
            }.getOrNull()
    }

    suspend fun species(id: Long): CatalogueSpecies? = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext null
        val regions = regions(d)
        d.rawQuery(
            "SELECT s.id, s.name, s.author, s.family_id, COALESCE(f.name, ''), s.year, s.wcvp, s.ipni, s.native, s.introduced, " +
                "s.synonyms, s.life, s.climate FROM species s LEFT JOIN family f ON f.id = s.family_id WHERE s.id = ?",
            arrayOf(id.toString()),
        ).use { c ->
            if (!c.moveToFirst()) return@use null
            fun str(i: Int): String? = if (c.isNull(i)) null else c.getString(i)
            fun regs(i: Int) = str(i).orEmpty().split(',').filter { it.isNotBlank() }
                .map { regions[it] ?: Region(it, 0, it, it) }
            CatalogueSpecies(
                id = c.getLong(0), name = c.getString(1), author = str(2), familyId = c.getLong(3), family = c.getString(4),
                year = if (c.isNull(5)) null else c.getInt(5), wcvpId = str(6), ipniId = str(7),
                native = regs(8), introduced = regs(9),
                synonyms = str(10).orEmpty().split('|').filter { it.isNotBlank() },
                lifeform = str(11), climate = str(12),
            )
        }
    }

    /** Toutes les photos précalculées d'une espèce (fiche / galerie), dans l'ordre. */
    suspend fun photos(id: Long): List<WebPhoto> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        if (!hasPhotos) return@withContext emptyList()
        val out = ArrayList<WebPhoto>(5)
        d.rawQuery(
            "SELECT p.src, p.pid, p.ref, p.w, l.label, a.name, p.kind FROM photo p " +
                "JOIN license l ON l.id = p.lic JOIN author a ON a.id = p.author WHERE p.species_id = ? ORDER BY p.rank",
            arrayOf(id.toString()),
        ).use { c -> while (c.moveToNext()) photoAt(c, 0)?.let(out::add) }
        out
    }

    /** Lignes de liste pour des noms scientifiques acceptés (ordre conservé, noms inconnus ignorés). */
    suspend fun hitsForNames(names: List<String>): List<CatalogueHit> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        val found = HashMap<String, CatalogueHit>()
        names.distinct().chunked(400).forEach { chunk ->
            d.rawQuery(
                "SELECT s.id, s.name, s.author, COALESCE(f.name, ''), $photoCols FROM species s LEFT JOIN family f ON f.id = s.family_id " +
                    "$photoJoin WHERE s.name IN (${chunk.joinToString(",") { "?" }})",
                chunk.toTypedArray(),
            ).use { c -> while (c.moveToNext()) found[c.getString(1).lowercase()] = CatalogueHit(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), photo = photoAt(c, 4)) }
        }
        names.mapNotNull { found[it.lowercase()] }.distinctBy { it.id }
    }

    /** Lignes de liste pour une page d'identifiants (ordre conservé). */
    suspend fun hitsForIds(ids: List<Int>): List<CatalogueHit> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        val found = HashMap<Int, CatalogueHit>()
        ids.chunked(400).forEach { chunk ->
            d.rawQuery(
                "SELECT s.id, s.name, s.author, COALESCE(f.name, ''), $photoCols FROM species s LEFT JOIN family f ON f.id = s.family_id " +
                    "$photoJoin WHERE s.id IN (${chunk.joinToString(",")})", null,
            ).use { c -> while (c.moveToNext()) found[c.getInt(0)] = CatalogueHit(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), photo = photoAt(c, 4)) }
        }
        ids.mapNotNull { found[it] }
    }

    /** Espèces indigènes d'une région WGSRPD niveau 3 (pagination). */
    suspend fun speciesInRegion(code: String, offset: Int, limit: Int): List<CatalogueHit> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        val out = ArrayList<CatalogueHit>(limit)
        d.rawQuery(
            "SELECT s.id, s.name, s.author, COALESCE(f.name, ''), $photoCols FROM species s LEFT JOIN family f ON f.id = s.family_id $photoJoin " +
                "WHERE (',' || s.native || ',') LIKE ? ORDER BY (p.src IS NULL), s.id LIMIT ? OFFSET ?".let { if (hasPhotos) it else it.replace("(p.src IS NULL), ", "") },
            arrayOf("%,$code,%", limit.toString(), offset.toString()),
        ).use { c -> while (c.moveToNext()) out += CatalogueHit(c.getLong(0), c.getString(1), c.getString(2), c.getString(3), photo = photoAt(c, 4)) }
        out
    }

    /** Noms de toutes les espèces indigènes d'une région (filtre de la recherche inverse). */
    suspend fun namesInRegion(code: String): Set<String> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptySet()
        val out = HashSet<String>()
        d.rawQuery("SELECT name FROM species WHERE (',' || native || ',') LIKE ?", arrayOf("%,$code,%"))
            .use { c -> while (c.moveToNext()) out += c.getString(0) }
        out
    }

    /** Toutes les régions WGSRPD niveau 3 (noms FR/EN). */
    suspend fun allRegions(): List<Region> = withContext(Dispatchers.IO) {
        val d = requireDb() ?: return@withContext emptyList()
        regions(d).values.toList()
    }

    private fun photoAt(c: android.database.Cursor, i: Int): WebPhoto? {
        if (c.isNull(i) || c.isNull(i + 4) || c.isNull(i + 5)) return null
        return CataloguePhotos.build(
            src = c.getInt(i), pid = if (c.isNull(i + 1)) null else c.getLong(i + 1),
            ref = if (c.isNull(i + 2)) null else c.getString(i + 2), width = if (c.isNull(i + 3)) null else c.getInt(i + 3),
            license = c.getString(i + 4), author = c.getString(i + 5), kind = c.getInt(i + 6),
        )
    }

    private fun regions(d: SQLiteDatabase): Map<String, Region> {
        regionCache?.let { return it }
        val m = HashMap<String, Region>(400)
        d.rawQuery("SELECT code, l1, fr, en FROM region", null).use { c ->
            while (c.moveToNext()) m[c.getString(0)] = Region(c.getString(0), c.getInt(1), c.getString(2), c.getString(3))
        }
        return m.also { regionCache = it }
    }

    companion object {
        private const val TAG = "Catalogue"
        private const val ASSET_DIR = "catalogue"
        private const val KEY_VERSION = "extracted_version"
        private const val PHOTO_JOIN = "LEFT JOIN photo p ON p.species_id = s.id AND p.rank = 0 " +
            "LEFT JOIN license l ON l.id = p.lic LEFT JOIN author a ON a.id = p.author"

        /** Même normalisation que scripts/build_catalogue.py (minuscules, sans accents, alphanumérique). */
        fun normalize(s: String): String {
            val d = Normalizer.normalize(s, Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "")
            return d.replace('×', ' ').lowercase().replace("œ", "oe").replace("æ", "ae").replace(Regex("[^0-9a-z]+"), " ").trim().replace(Regex(" +"), " ")
        }
    }
}
