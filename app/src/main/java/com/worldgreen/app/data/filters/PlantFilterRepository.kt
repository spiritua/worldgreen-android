package com.worldgreen.app.data.filters

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import android.util.LruCache
import com.worldgreen.app.data.catalogue.CatalogueRepository
import com.worldgreen.app.data.catalogue.CatalogueState
import com.worldgreen.app.data.chimie.ChimieRepository
import com.worldgreen.app.data.medecine.MedecineRepository
import com.worldgreen.app.data.noms.LocalNamesRepository
import com.worldgreen.app.data.nutrition.PlantNutritionRepository
import com.worldgreen.app.domain.filters.PlantFlag
import com.worldgreen.app.domain.filters.PlantIndex
import com.worldgreen.app.domain.filters.PlantQuery
import com.worldgreen.app.domain.filters.applyPlantQuery
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.util.BitSet

/** Région WGSRPD de niveau 3 avec son groupe de niveau 2 (ex. CMN, groupe 23). */
data class ZoneRow(val code: String, val group: Int, val fr: String, val en: String)

/**
 * Index des filtres du catalogue mondial. Les bases (catalogue, noms, médecine, chimie, nutrition) sont séparées et liées
 * par le nom scientifique accepté : un seul passage les réunit en indicateurs par espèce, gardés dans filesDir/filtres.
 * Les filtres suivants sont des intersections en mémoire. Aucune base d'origine n'est modifiée.
 */
class PlantFilterRepository(
    private val context: Context,
    private val catalogue: CatalogueRepository,
    private val names: LocalNamesRepository,
    private val nutrition: PlantNutritionRepository,
) {
    private class Loaded(val db: SQLiteDatabase, val index: PlantIndex, /** plante_id (chimie) -> id catalogue */ val chem: IntArray)

    private val lock = Mutex()
    @Volatile private var loaded: Loaded? = null
    private val sets = LruCache<String, BitSet>(24)
    private var zoneCache: List<ZoneRow>? = null

    /** Index prêt à l'emploi, ou null si le catalogue n'est pas disponible. */
    suspend fun index(): PlantIndex? = load()?.index

    private suspend fun load(): Loaded? {
        loaded?.let { return it }
        return lock.withLock {
            loaded ?: withContext(Dispatchers.IO) {
                try { open() } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    Log.e(TAG, "index des filtres indisponible", e); null
                }
            }?.also { loaded = it }
        }
    }

    private suspend fun open(): Loaded? {
        catalogue.prepare()
        if (catalogue.state.value !is CatalogueState.Ready) return null
        // Chaque dépôt décompresse sa base au besoin ; une base absente laisse simplement ses indicateurs vides.
        val chimie = ChimieRepository.get(context).prepare()
        val noms = names.open()
        val food = nutrition.species()
        val hasMed = MedecineRepository.get(context).available()

        val dir = context.filesDir
        val catFile = File(dir, "catalogue/catalogue.db")
        val medFile = File(dir, "medecine/medecine.db")
        val key = listOf(catFile, medFile, File(dir, "chimie/chimie.db"), File(dir, "noms/noms.db"), File(dir, "nutrition/nutrition.db"))
            .joinToString("|", "$SCHEMA|") { "${it.length()}.${it.lastModified()}" }
        val db = SQLiteDatabase.openDatabase(catFile.path, null, RO)
        val cache = File(File(dir, "filtres").apply { mkdirs() }, "plantes.idx")
        read(cache, key)?.let { (i, c) -> return Loaded(db, i, c) }

        val byName = HashMap<String, Int>(160_000)
        fun mark(name: String, flags: Int) { byName[name] = (byName[name] ?: 0) or flags }
        noms?.rawQuery("SELECT name FROM sp", null)?.use { c -> while (c.moveToNext()) mark(c.getString(0), PlantFlag.LOCAL_NAME) }
        food.forEach { mark(it, PlantFlag.FOOD) }
        if (hasMed) SQLiteDatabase.openDatabase(medFile.path, null, RO).use { d ->
            d.rawQuery(
                "SELECT s.name, s.research, (SELECT MAX(u.level) FROM usage u WHERE u.species_id = s.id), " +
                    "EXISTS(SELECT 1 FROM guard g WHERE g.species_id = s.id AND g.kind = 1) FROM species s", null,
            ).use { c ->
                while (c.moveToNext()) {
                    var f = 0
                    if (c.getInt(1) == 2) f = f or PlantFlag.HUMAN_TRIALS
                    if (!c.isNull(2)) {
                        f = f or PlantFlag.USE
                        if (c.getInt(2) >= 1) f = f or PlantFlag.USE_RECOGNISED
                        if (c.getInt(2) >= 2) f = f or PlantFlag.USE_ESTABLISHED
                    }
                    if (c.getInt(3) == 1) f = f or PlantFlag.TOXICITY
                    mark(c.getString(0), f)
                }
            }
        }
        val chemId = HashMap<String, Int>(32_000)
        var maxChem = 0
        chimie?.rawQuery("SELECT id, nom FROM plantes", null)?.use { c ->
            while (c.moveToNext()) { chemId[c.getString(1)] = c.getInt(0); maxChem = maxOf(maxChem, c.getInt(0)) }
        }

        val n = db.rawQuery("SELECT MAX(id) FROM species", null).use { c -> c.moveToFirst(); c.getInt(0) } + 1
        val flags = ByteArray(n)
        val family = ShortArray(n) { -1 }
        val chem = IntArray(maxChem + 1)
        db.rawQuery("SELECT id, family_id, name FROM species", null).use { c ->
            while (c.moveToNext()) {
                val id = c.getInt(0)
                val name = c.getString(2)
                family[id] = c.getInt(1).toShort()
                flags[id] = (byName[name] ?: 0).toByte()
                chemId[name]?.let { chem[it] = id }
            }
        }
        val hasPhotos = db.rawQuery("SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'photo'", null).use { it.moveToFirst() }
        if (hasPhotos) db.rawQuery("SELECT species_id FROM photo WHERE rank = 0", null).use { c ->
            while (c.moveToNext()) { val id = c.getInt(0); if (id < n) flags[id] = (flags[id].toInt() or PlantFlag.PHOTO).toByte() }
        }
        val index = PlantIndex(flags, family)
        runCatching { write(cache, key, index, chem) }.onFailure { Log.w(TAG, "index non enregistré", it); cache.delete() }
        return Loaded(db, index, chem)
    }

    private fun write(f: File, key: String, index: PlantIndex, chem: IntArray) {
        val tmp = File(f.path + ".tmp")
        DataOutputStream(tmp.outputStream().buffered(1 shl 16)).use { o ->
            o.writeUTF(key)
            o.writeInt(index.size)
            o.write(index.flags)
            index.family.forEach { o.writeShort(it.toInt()) }
            o.writeInt(chem.size)
            chem.forEach(o::writeInt)
        }
        f.delete()
        check(tmp.renameTo(f)) { "renommage impossible" }
    }

    private fun read(f: File, key: String): Pair<PlantIndex, IntArray>? {
        if (!f.exists()) return null
        return runCatching {
            DataInputStream(f.inputStream().buffered(1 shl 16)).use { i ->
                if (i.readUTF() != key) return@use null
                val n = i.readInt()
                val flags = ByteArray(n).also(i::readFully)
                val family = ShortArray(n) { i.readShort() }
                val chem = IntArray(i.readInt()) { i.readInt() }
                PlantIndex(flags, family) to chem
            }
        }.getOrNull()
    }

    /** Identifiants des espèces qui correspondent à [q] (hors du thread principal) ; null si le catalogue manque. */
    suspend fun find(q: PlantQuery): IntArray? {
        val l = load() ?: return null
        return withContext(Dispatchers.IO) {
            val zones = if (q.zones.isEmpty()) null else BitSet().also { all -> q.zones.forEach { all.or(zoneSet(l, it.codes, q.introduced)) } }
            val must = ArrayList<BitSet>()
            CatalogueRepository.normalize(q.text).takeIf { it.isNotEmpty() }?.let { must += textSet(l, q.text, it) }
            q.molecules.forEach { must += moleculeSet(l, it.id) }
            withContext(Dispatchers.Default) { applyPlantQuery(l.index, q, zones, must) }
        }
    }

    private inline fun cached(key: String, make: () -> BitSet): BitSet = sets.get(key) ?: make().also { sets.put(key, it) }

    private fun zoneSet(l: Loaded, codes: List<String>, introduced: Boolean): BitSet {
        val ok = codes.filter { c -> c.length == 3 && c.all { it in 'A'..'Z' } }.sorted()
        return cached("z$introduced$ok") {
            val out = BitSet(l.index.size)
            // Codes de 3 lettres séparés par des virgules : un code trouvé dans la chaîne est toujours un code entier.
            val cols = if (introduced) listOf("native", "introduced") else listOf("native")
            val where = ok.flatMap { c -> cols.map { "$it LIKE '%$c%'" } }.joinToString(" OR ")
            if (where.isNotEmpty()) l.db.rawQuery("SELECT id FROM species WHERE $where", null).use { c -> while (c.moveToNext()) out.set(c.getInt(0)) }
            out
        }
    }

    private suspend fun moleculeSet(l: Loaded, id: Long): BitSet = cached("m$id") {
        val out = BitSet(l.index.size)
        ChimieRepository.get(context).prepare()?.rawQuery("SELECT DISTINCT plante_id FROM plante_compose WHERE compose_id = ?", arrayOf(id.toString()))
            ?.use { c -> while (c.moveToNext()) l.chem.getOrNull(c.getInt(0))?.takeIf { it > 0 }?.let(out::set) }
        out
    }

    private suspend fun textSet(l: Loaded, raw: String, norm: String): BitSet = cached("t$norm") {
        val out = BitSet(l.index.size)
        val tokens = norm.split(' ').take(6)
        for (col in listOf("name", "syn")) {
            runCatching {
                l.db.rawQuery("SELECT docid FROM species_fts WHERE species_fts MATCH ?", arrayOf(tokens.joinToString(" ") { "$col:$it*" }))
                    .use { c -> while (c.moveToNext()) out.set(c.getInt(0)) }
            }.onFailure { Log.w(TAG, "recherche « $norm »", it) }
        }
        catalogue.hitsForNames(names.search(raw).map { it.scientific }).forEach { out.set(it.id.toInt()) }
        out
    }

    /** Régions WGSRPD de niveau 3, avec leur groupe. */
    suspend fun zones(): List<ZoneRow> {
        zoneCache?.let { return it }
        val l = load() ?: return emptyList()
        return withContext(Dispatchers.IO) {
            val out = ArrayList<ZoneRow>(369)
            l.db.rawQuery("SELECT code, l2, fr, en FROM region", null).use { c ->
                while (c.moveToNext()) out += ZoneRow(c.getString(0), c.getInt(1), c.getString(2), c.getString(3))
            }
            out
        }.also { zoneCache = it }
    }

    private companion object {
        const val TAG = "Filtres"
        const val SCHEMA = 1
        const val RO = SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS
    }
}
