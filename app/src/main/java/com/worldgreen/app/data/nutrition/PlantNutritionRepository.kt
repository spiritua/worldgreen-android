package com.worldgreen.app.data.nutrition

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import com.worldgreen.app.domain.FOOD_NUTRIENTS
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Properties
import java.util.zip.GZIPInputStream

/** Aliment relié à une espèce (pour 100 g de partie comestible). */
data class PlantFood(
    val id: String,
    val src: String,
    val code: String,
    val nameFr: String?,
    val nameEn: String?,
    /** cru, cuit, seche, farine, jus, conserve, surgele, autre. */
    val etat: String,
    /** fruit, feuille, racine, graine, fleur, tige, bulbe, autre. */
    val part: String,
    val values: Map<String, Double>,
    /** sr28 (USDA), wafct (FAO/INFOODS), wikidata (à vérifier). */
    val method: String,
    val verified: Boolean,
    /** Nom scientifique tel qu'écrit dans la source du rattachement. */
    val sourceScientific: String?,
) {
    fun name(fr: Boolean) = (if (fr) nameFr ?: nameEn else nameEn ?: nameFr).orEmpty()
    /** Une fiche aliment existe dans l'appli (catalogue USDA / Ciqual). */
    val hasFoodPage: Boolean get() = src != "wafct"
}

data class NutritionSource(val src: String, val title: String, val url: String, val license: String, val citation: String)

/** Une ligne de classement « plantes riches en … ». */
data class RichPlant(val scientific: String, val value: Double, val foodId: String, val etat: String?, val foodName: String)

/**
 * Nutrition des plantes du catalogue (liens espèce <-> aliments USDA / Ciqual / FAO-INFOODS WAFCT 2019),
 * construite par scripts/build_nutrition.py (workflow noms.yml) : base SQLite compressée dans assets/nutrition.
 */
class PlantNutritionRepository(private val context: Context) {
    private val lock = Mutex()
    @Volatile private var db: SQLiteDatabase? = null
    @Volatile private var missing = false
    private var speciesCache: List<String>? = null
    private var sourceCache: Map<String, NutritionSource>? = null

    private suspend fun open(): SQLiteDatabase? {
        db?.let { return it }
        if (missing) return null
        return lock.withLock {
            db ?: withContext(Dispatchers.IO) {
                runCatching { openDb() }.onFailure { Log.e(TAG, "nutrition indisponible", it); missing = true }.getOrNull()
            }?.also { db = it }
        }
    }

    private fun openDb(): SQLiteDatabase? {
        val props = Properties()
        if (runCatching { context.assets.open("$DIR/nutrition.properties").use { props.load(it) } }.isFailure) { missing = true; return null }
        val version = props.getProperty("version").orEmpty()
        val dir = File(context.filesDir, DIR).apply { mkdirs() }
        val file = File(dir, "nutrition.db")
        val prefs = context.getSharedPreferences("nutrition_plantes", Context.MODE_PRIVATE)
        if (prefs.getString("version", null) != version || !file.exists()) {
            val tmp = File(dir, "nutrition.db.tmp")
            val gz = props.getProperty("file", "nutrition.db.gz")
            val input = runCatching { GZIPInputStream(context.assets.open("$DIR/$gz").buffered()) }
                .getOrElse { context.assets.open("$DIR/${gz.removeSuffix(".gz")}").buffered() }
            input.use { inp -> tmp.outputStream().use { inp.copyTo(it) } }
            file.delete()
            check(tmp.renameTo(file)) { "renommage impossible" }
            prefs.edit().putString("version", version).apply()
        }
        return SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
    }

    private val keys = FOOD_NUTRIENTS.map { it.key }

    suspend fun foods(scientific: String): List<PlantFood> = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext emptyList()
        val out = ArrayList<PlantFood>()
        d.rawQuery(
            "SELECT f.id, f.src, f.code, f.name_fr, f.name_en, f.etat, f.part, l.method, l.verified, l.sci, ${keys.joinToString { "f.$it" }} " +
                "FROM link l JOIN food f ON f.id = l.food WHERE l.sp = ? ORDER BY f.part, f.etat, f.id",
            arrayOf(scientific),
        ).use { c ->
            while (c.moveToNext()) {
                val v = HashMap<String, Double>()
                keys.forEachIndexed { i, k -> if (!c.isNull(10 + i)) v[k] = c.getDouble(10 + i) }
                fun s(i: Int) = if (c.isNull(i)) null else c.getString(i)
                out += PlantFood(c.getString(0), c.getString(1), c.getString(2), s(3), s(4), s(5) ?: "autre", s(6) ?: "autre", v,
                    c.getString(7), c.getInt(8) == 1, s(9))
            }
        }
        out.distinctBy { it.id }
    }

    /** Espèce reliée à un aliment (lien inverse), avec la fiabilité du rattachement ; null si aucune. */
    suspend fun speciesOfFood(foodId: String): Pair<String, Boolean>? = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext null
        d.rawQuery("SELECT sp, verified FROM link WHERE food = ? ORDER BY verified DESC LIMIT 1", arrayOf(foodId))
            .use { c -> if (c.moveToFirst()) c.getString(0) to (c.getInt(1) == 1) else null }
    }

    /** Tous les liens espèce / aliment : espèce, id de l'aliment, catégorie, noms FR et EN (index de la carte). */
    suspend fun allLinks(): List<List<String>> = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext emptyList()
        val out = ArrayList<List<String>>(1500)
        d.rawQuery("SELECT l.sp, f.id, COALESCE(f.cat, ''), COALESCE(f.name_fr, ''), COALESCE(f.name_en, '') FROM link l JOIN food f ON f.id = l.food", null)
            .use { c -> while (c.moveToNext()) out += List(5) { c.getString(it) } }
        out
    }

    /** Plantes classées par teneur (meilleur aliment cru, sinon cuit) ; filtre facultatif sur une liste d'espèces. */
    suspend fun richIn(key: String, fr: Boolean, limit: Int = 300, among: Set<String>? = null): List<RichPlant> = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext emptyList()
        if (key !in keys) return@withContext emptyList()
        val out = ArrayList<RichPlant>()
        d.rawQuery(
            "SELECT b.sp, b.value, b.food, b.etat, f.name_fr, f.name_en FROM best b JOIN food f ON f.id = b.food " +
                "WHERE b.key = ? ORDER BY b.value DESC",
            arrayOf(key),
        ).use { c ->
            while (c.moveToNext() && out.size < limit) {
                val sp = c.getString(0)
                if (among != null && sp !in among) continue
                val name = (if (fr) c.getString(4) ?: c.getString(5) else c.getString(5) ?: c.getString(4)).orEmpty()
                out += RichPlant(sp, c.getDouble(1), c.getString(2), c.getString(3), name)
            }
        }
        out
    }

    /** Meilleure valeur (crue, sinon cuite) de chaque nutriment pour une espèce. */
    suspend fun best(scientific: String): Map<String, RichPlant> = withContext(Dispatchers.IO) {
        val d = open() ?: return@withContext emptyMap()
        val m = HashMap<String, RichPlant>()
        d.rawQuery(
            "SELECT b.key, b.value, b.food, b.etat, COALESCE(f.name_fr, f.name_en) FROM best b JOIN food f ON f.id = b.food WHERE b.sp = ?",
            arrayOf(scientific),
        ).use { c -> while (c.moveToNext()) m[c.getString(0)] = RichPlant(scientific, c.getDouble(1), c.getString(2), c.getString(3), c.getString(4).orEmpty()) }
        m
    }

    /** Espèces ayant au moins un aliment relié (comparateur). */
    suspend fun species(): List<String> = withContext(Dispatchers.IO) {
        speciesCache?.let { return@withContext it }
        val d = open() ?: return@withContext emptyList()
        val out = ArrayList<String>()
        d.rawQuery("SELECT DISTINCT sp FROM link ORDER BY sp", null).use { c -> while (c.moveToNext()) out += c.getString(0) }
        out.also { speciesCache = it }
    }

    suspend fun sources(): Map<String, NutritionSource> = withContext(Dispatchers.IO) {
        sourceCache?.let { return@withContext it }
        val d = open() ?: return@withContext emptyMap()
        val m = HashMap<String, NutritionSource>()
        d.rawQuery("SELECT src, title, url, license, citation FROM source", null).use { c ->
            while (c.moveToNext()) m[c.getString(0)] = NutritionSource(c.getString(0), c.getString(1).orEmpty(), c.getString(2).orEmpty(),
                c.getString(3).orEmpty(), c.getString(4).orEmpty())
        }
        m.also { sourceCache = it }
    }

    companion object {
        private const val TAG = "NutritionPlantes"
        private const val DIR = "nutrition"
        val PART_ORDER = listOf("fruit", "feuille", "graine", "racine", "tige", "fleur", "bulbe", "autre")
        val ETAT_ORDER = listOf("cru", "cuit", "seche", "farine", "jus", "conserve", "surgele", "autre")
    }
}
