package com.worldgreen.app.data.chimie

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.worldgreen.app.data.images.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Source d'un lien ou d'une donnée (table « sources » de la base). */
data class ChimieSource(val id: String, val title: String, val url: String, val license: String, val licenseUrl: String, val version: String, val citation: String)

/** Référence bibliographique : abrégé Duke (+ texte long) ou DOI (LOTUS). */
data class ChimieRef(val type: String, val short: String, val long: String?) {
    val url: String? get() = if (type == "doi") "https://doi.org/$short" else null
    val label: String get() = when {
        type == "doi" -> "doi:$short"
        !long.isNullOrBlank() -> long
        else -> short
    }
}

/** Composé présent dans une plante (ligne de la section « Chimie » d'une fiche). */
data class PlantCompound(
    val id: Long,
    val name: String,
    val formula: String?,
    val chemClass: String?,
    val classSource: String?,
    val toxic: Boolean,
    /** Parties de la plante (noms Duke, anglais) ; vide pour LOTUS. */
    val parts: List<String>,
    val ppmMin: Double?,
    val ppmMax: Double?,
    /** Sources du lien plante–composé : « duke », « lotus ». */
    val sources: List<String>,
    val refIds: List<Long>,
)

data class Activity(val name: String, val toxic: Boolean, val dosage: String?, val ref: ChimieRef?)

/** Plante contenant un composé (navigation inverse). */
data class CompoundPlant(val name: String, val parts: List<String>, val ppmMin: Double?, val ppmMax: Double?, val sources: List<String>)

data class Compound(
    val id: Long,
    val name: String,
    val dukeName: String?,
    val cid: Long?,
    val formula: String?,
    val mass: Double?,
    val exactMass: Double?,
    val smiles: String?,
    val inchikey: String?,
    val chemClass: String?,
    val classSource: String?,
    /** Sources de l'identité du composé : duke, lotus, pubchem. */
    val sources: List<String>,
    val toxic: Boolean,
    val plantCount: Int,
) {
    val pubchemUrl: String? get() = when {
        cid != null -> "https://pubchem.ncbi.nlm.nih.gov/compound/$cid"
        !inchikey.isNullOrBlank() -> "https://pubchem.ncbi.nlm.nih.gov/#query=$inchikey"
        else -> null
    }
}

data class CompoundHit(val id: Long, val name: String, val formula: String?, val toxic: Boolean, val plantCount: Int)

/** Structure téléchargée depuis PubChem (fichier SDF / molfile V2000). */
data class Structure(val sdf: String, val is3d: Boolean)

/**
 * Pilier « Chimie » : base SQLite construite par scripts/build_chimie.py (workflow chimie.yml) à partir du
 * Dr Duke (USDA, CC0), de LOTUS (CC BY 4.0) et de PubChem. Décompressée une fois par version dans le stockage
 * interne ; les index sont créés à ce moment-là (ils ne sont pas dans l'asset, pour sa taille).
 * Clé de rapprochement avec le catalogue : le nom scientifique accepté (WCVP).
 */
class ChimieRepository private constructor(private val context: Context) {
    private val lock = Mutex()
    @Volatile private var db: SQLiteDatabase? = null
    @Volatile var available: Boolean? = null
        private set
    private var sourceCache: Map<String, ChimieSource>? = null
    private val partNames = HashMap<String, String>()

    suspend fun prepare(): SQLiteDatabase? = lock.withLock {
        db?.let { return@withLock it }
        if (available == false) return@withLock null
        withContext(Dispatchers.IO) {
            runCatching { open() }.onFailure { Log.e(TAG, "base chimie indisponible", it) }.getOrNull()
                .also { db = it; available = it != null }
        }
    }

    private fun open(): SQLiteDatabase? {
        val props = Properties()
        val ok = runCatching { context.assets.open("$ASSET_DIR/chimie.properties").use { props.load(it) } }.isSuccess
        if (!ok) return null
        val version = props.getProperty("version").orEmpty()
        val dir = File(context.filesDir, "chimie").apply { mkdirs() }
        val file = File(dir, "chimie.db")
        val prefs = context.getSharedPreferences("chimie", Context.MODE_PRIVATE)
        if (prefs.getString("version", null) != version || !file.exists()) {
            prefs.edit().remove("version").apply()
            dir.listFiles()?.forEach { it.delete() }
            val tmp = File(dir, "chimie.db.tmp")
            val gzName = props.getProperty("file", "chimie.db.gz")
            // aapt peut retirer le suffixe « .gz » d'un asset (et le décompresser) : on accepte les deux formes.
            val input = runCatching { GZIPInputStream(context.assets.open("$ASSET_DIR/$gzName").buffered(1 shl 16), 1 shl 16) }
                .getOrElse { context.assets.open("$ASSET_DIR/${gzName.removeSuffix(".gz")}").buffered(1 shl 16) }
            input.use { inp -> tmp.outputStream().buffered(1 shl 16).use { inp.copyTo(it, 1 shl 16) } }
            val d = SQLiteDatabase.openDatabase(tmp.path, null, SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            d.use {
                it.execSQL("CREATE INDEX IF NOT EXISTS pc_plante ON plante_compose(plante_id)")
                it.execSQL("CREATE INDEX IF NOT EXISTS pc_compose ON plante_compose(compose_id)")
                it.execSQL("CREATE INDEX IF NOT EXISTS act_compose ON activites(compose_id)")
                it.execSQL("CREATE INDEX IF NOT EXISTS plantes_nom ON plantes(nom COLLATE NOCASE)")
            }
            check(tmp.renameTo(file)) { "renommage impossible" }
            prefs.edit().putString("version", version).apply()
        }
        val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
        d.rawQuery("SELECT code, nom FROM parties", null).use { c -> while (c.moveToNext()) partNames[c.getString(0)] = c.getString(1) }
        return d
    }

    suspend fun sources(): Map<String, ChimieSource> = withContext(Dispatchers.IO) {
        sourceCache?.let { return@withContext it }
        val d = prepare() ?: return@withContext emptyMap()
        val m = HashMap<String, ChimieSource>()
        d.rawQuery("SELECT id, titre, url, licence, licence_url, version, citation FROM sources", null).use { c ->
            while (c.moveToNext()) m[c.getString(0)] = ChimieSource(
                c.getString(0), c.str(1).orEmpty(), c.str(2).orEmpty(), c.str(3).orEmpty(), c.str(4).orEmpty(), c.str(5).orEmpty(), c.str(6).orEmpty(),
            )
        }
        m.also { sourceCache = it }
    }

    /** Composés d'une espèce (nom scientifique accepté) : liens Duke d'abord, puis les plus répandus. */
    suspend fun compoundsOf(plantName: String): List<PlantCompound> = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext emptyList()
        val pid = d.rawQuery("SELECT id FROM plantes WHERE nom = ? COLLATE NOCASE LIMIT 1", arrayOf(plantName.trim()))
            .use { if (it.moveToFirst()) it.getLong(0) else null } ?: return@withContext emptyList()
        val out = ArrayList<PlantCompound>()
        d.rawQuery(
            "SELECT c.id, c.nom, c.formule, c.classe, c.classe_src, c.toxique, group_concat(DISTINCT pc.partie), " +
                "min(pc.ppm_min), max(COALESCE(pc.ppm_max, pc.ppm_min)), group_concat(DISTINCT pc.src), group_concat(DISTINCT pc.ref_id), " +
                "max(pc.src = 'duke') AS duke, c.n FROM plante_compose pc JOIN composes c ON c.id = pc.compose_id " +
                "WHERE pc.plante_id = ? GROUP BY c.id ORDER BY duke DESC, c.n DESC, c.nom",
            arrayOf(pid.toString()),
        ).use { c ->
            while (c.moveToNext()) {
                out += PlantCompound(
                    id = c.getLong(0), name = c.getString(1), formula = c.str(2), chemClass = c.str(3), classSource = c.str(4),
                    toxic = c.getInt(5) == 1, parts = c.list(6).map { partNames[it] ?: it }, ppmMin = c.dbl(7), ppmMax = c.dbl(8),
                    sources = c.list(9), refIds = c.list(10).mapNotNull { it.toLongOrNull() },
                )
            }
        }
        out
    }

    /** Activités (noms seulement) d'un lot de composés, pour la liste d'une fiche. */
    suspend fun activityNames(ids: Collection<Long>): Map<Long, List<Pair<String, Boolean>>> = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext emptyMap()
        if (ids.isEmpty()) return@withContext emptyMap()
        val m = HashMap<Long, MutableList<Pair<String, Boolean>>>()
        ids.chunked(400).forEach { chunk ->
            d.rawQuery(
                "SELECT DISTINCT a.compose_id, ac.nom, ac.toxique FROM activites a JOIN activite ac ON ac.id = a.activite_id " +
                    "WHERE a.compose_id IN (${chunk.joinToString(",")}) ORDER BY ac.toxique DESC, ac.nom",
                null,
            ).use { c -> while (c.moveToNext()) m.getOrPut(c.getLong(0)) { ArrayList() } += c.getString(1) to (c.getInt(2) == 1) }
        }
        m
    }

    suspend fun refs(ids: Collection<Long>): Map<Long, ChimieRef> = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext emptyMap()
        if (ids.isEmpty()) return@withContext emptyMap()
        val m = HashMap<Long, ChimieRef>()
        ids.distinct().chunked(400).forEach { chunk ->
            d.rawQuery("SELECT id, type, court, long FROM refs WHERE id IN (${chunk.joinToString(",")})", null).use { c ->
                while (c.moveToNext()) m[c.getLong(0)] = ChimieRef(c.getString(1), c.getString(2), c.str(3))
            }
        }
        m
    }

    suspend fun compound(id: Long): Compound? = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext null
        d.rawQuery(
            "SELECT id, nom, nom_duke, cid, formule, masse, masse_exacte, smiles, inchikey, classe, classe_src, src, toxique, n " +
                "FROM composes WHERE id = ?",
            arrayOf(id.toString()),
        ).use { c ->
            if (!c.moveToFirst()) return@use null
            Compound(
                id = c.getLong(0), name = c.getString(1), dukeName = c.str(2), cid = if (c.isNull(3)) null else c.getLong(3),
                formula = c.str(4), mass = c.dbl(5), exactMass = c.dbl(6), smiles = c.str(7), inchikey = c.str(8),
                chemClass = c.str(9), classSource = c.str(10), sources = c.list(11), toxic = c.getInt(12) == 1, plantCount = c.getInt(13),
            )
        }
    }

    suspend fun activities(id: Long): List<Activity> = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext emptyList()
        val out = ArrayList<Activity>()
        d.rawQuery(
            "SELECT ac.nom, ac.toxique, a.dosage, r.type, r.court, r.long FROM activites a JOIN activite ac ON ac.id = a.activite_id " +
                "LEFT JOIN refs r ON r.id = a.ref_id WHERE a.compose_id = ? ORDER BY ac.toxique DESC, ac.nom",
            arrayOf(id.toString()),
        ).use { c ->
            while (c.moveToNext()) out += Activity(
                c.getString(0), c.getInt(1) == 1, c.str(2),
                if (c.isNull(3)) null else ChimieRef(c.getString(3), c.getString(4), c.str(5)),
            )
        }
        out
    }

    /** Toutes les plantes qui contiennent le composé (ordre alphabétique). */
    suspend fun plantsOf(id: Long): List<CompoundPlant> = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext emptyList()
        val out = ArrayList<CompoundPlant>()
        d.rawQuery(
            "SELECT p.nom, group_concat(DISTINCT pc.partie), min(pc.ppm_min), max(COALESCE(pc.ppm_max, pc.ppm_min)), group_concat(DISTINCT pc.src) " +
                "FROM plante_compose pc JOIN plantes p ON p.id = pc.plante_id WHERE pc.compose_id = ? GROUP BY p.id ORDER BY p.nom",
            arrayOf(id.toString()),
        ).use { c ->
            while (c.moveToNext()) out += CompoundPlant(c.getString(0), c.list(1).map { partNames[it] ?: it }, c.dbl(2), c.dbl(3), c.list(4))
        }
        out
    }

    /**
     * Recherche par molécule (≥ 2 caractères) : nom PubChem / LOTUS, nom Duke ou formule brute exacte.
     * Les espaces et traits d'union de la saisie sont des jokers (« beta carotene » trouve « beta-Carotene »).
     */
    suspend fun search(query: String, limit: Int = 30): List<CompoundHit> = withContext(Dispatchers.IO) {
        val d = prepare() ?: return@withContext emptyList()
        val tokens = query.trim().lowercase().split(Regex("[\\s\\-_,]+")).filter { it.isNotEmpty() }.map { it.replace("%", "").replace("_", "") }
        if (tokens.joinToString("").length < 2) return@withContext emptyList()
        val starts = tokens.joinToString("%") + "%"
        val inside = "%" + tokens.joinToString("%") + "%"
        val out = LinkedHashMap<Long, CompoundHit>()
        val sqls = listOf(
            "SELECT id, nom, formule, toxique, n FROM composes WHERE formule = ? COLLATE NOCASE ORDER BY n DESC LIMIT ?" to query.trim(),
            "SELECT id, nom, formule, toxique, n FROM composes WHERE nom LIKE ? OR nom_duke LIKE ? ORDER BY n DESC LIMIT ?" to starts,
            "SELECT id, nom, formule, toxique, n FROM composes WHERE nom LIKE ? OR nom_duke LIKE ? ORDER BY n DESC LIMIT ?" to inside,
        )
        for ((sql, arg) in sqls) {
            if (out.size >= limit) break
            val args = if (sql.contains("nom_duke")) arrayOf(arg, arg, limit.toString()) else arrayOf(arg, limit.toString())
            runCatching {
                d.rawQuery(sql, args).use { c ->
                    while (c.moveToNext() && out.size < limit) {
                        val id = c.getLong(0)
                        if (id !in out) out[id] = CompoundHit(id, c.getString(1), c.str(2), c.getInt(3) == 1, c.getInt(4))
                    }
                }
            }.onFailure { Log.w(TAG, "recherche molécule", it) }
        }
        out.values.toList()
    }

    /** Structure PubChem (SDF 3D si elle existe, sinon 2D), téléchargée à la demande ; null hors ligne / introuvable. */
    suspend fun structure(c: Compound): Structure? = withContext(Dispatchers.IO) {
        val id = when {
            c.cid != null -> "cid/${c.cid}"
            !c.inchikey.isNullOrBlank() -> "inchikey/${c.inchikey}"
            else -> return@withContext null
        }
        val cache = File(context.cacheDir, "chimie_sdf").apply { mkdirs() }
        for ((type, is3d) in listOf("3d" to true, "2d" to false)) {
            val f = File(cache, id.replace('/', '_') + "_$type.sdf")
            if (f.exists() && f.length() > 0) return@withContext Structure(f.readText(), is3d)
            val url = "https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/$id/SDF?record_type=$type"
            val body = runCatching {
                Net.client.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
            }.getOrNull()
            if (!body.isNullOrBlank() && body.contains("V2000")) {
                runCatching { f.writeText(body) }
                return@withContext Structure(body, is3d)
            }
        }
        null
    }

    /**
     * SMILES et InChIKey depuis PubChem (en ligne) quand l'asset ne les contient pas (asset compact : SMILES gardés
     * pour les composés Dr Duke seulement, InChIKey seulement sans CID). null hors ligne.
     */
    suspend fun onlineIds(c: Compound): Pair<String?, String?>? = withContext(Dispatchers.IO) {
        val id = when {
            c.cid != null -> "cid/${c.cid}"
            !c.inchikey.isNullOrBlank() -> "inchikey/${c.inchikey}"
            else -> return@withContext null
        }
        val url = "https://pubchem.ncbi.nlm.nih.gov/rest/pug/compound/$id/property/SMILES,InChIKey/JSON"
        runCatching {
            Net.client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                if (!r.isSuccessful) return@use null
                val p = org.json.JSONObject(r.body?.string() ?: return@use null)
                    .getJSONObject("PropertyTable").getJSONArray("Properties").getJSONObject(0)
                p.optString("SMILES").ifBlank { null } to p.optString("InChIKey").ifBlank { null }
            }
        }.getOrNull()
    }

    private fun Cursor.str(i: Int): String? = if (isNull(i)) null else getString(i)?.takeIf { it.isNotBlank() }
    private fun Cursor.dbl(i: Int): Double? = if (isNull(i)) null else getDouble(i)
    private fun Cursor.list(i: Int): List<String> = str(i)?.split(',')?.map { it.trim() }?.filter { it.isNotEmpty() }.orEmpty()

    companion object {
        private const val TAG = "Chimie"
        private const val ASSET_DIR = "chimie"
        @Volatile private var instance: ChimieRepository? = null

        fun get(context: Context): ChimieRepository =
            instance ?: synchronized(this) { instance ?: ChimieRepository(context.applicationContext).also { instance = it } }
    }
}
