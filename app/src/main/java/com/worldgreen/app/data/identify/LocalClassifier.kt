package com.worldgreen.app.data.identify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.worldgreen.app.data.precision.PreciseReading
import com.worldgreen.app.domain.AnswerLevel
import com.worldgreen.app.domain.AnswerLevels
import com.worldgreen.app.domain.ClassTables
import com.worldgreen.app.domain.GenusRisk
import com.worldgreen.app.domain.GeoPrior
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.domain.LevelThresholds
import com.worldgreen.app.domain.PhotoFlaw
import com.worldgreen.app.domain.PhotoQuality
import com.worldgreen.app.domain.PhotoView
import com.worldgreen.app.domain.PhotoViews
import com.worldgreen.app.domain.PlantClass
import com.worldgreen.app.domain.ProduceClass
import com.worldgreen.app.domain.Resample
import com.worldgreen.app.domain.WideAnswer
import com.worldgreen.app.domain.ZoneFit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Properties
import kotlin.math.min

/** Réponse du modèle embarqué. [plants] est toujours calculé (sert aussi d'alerte toxicité en mode fruit ou légume). */
class LocalResult(
    val plants: List<Pair<PlantClass, Float>>,
    val produce: List<Pair<ProduceClass, Float>>,
    /** Probabilité que la photo ne montre pas une plante / pas un fruit ou légume connu. */
    val notPlant: Float,
    val notProduce: Float,
    /** Espèces proposées hors de leur zone connue (vide si le lieu n'est pas pris en compte). */
    val outside: Set<String> = emptySet(),
    /** Espèces que la photo évoque mais que le lieu a fait sortir de la liste : leur toxicité reste signalée. */
    val setAside: List<Pair<PlantClass, Float>> = emptyList(),
    /** Premier résultat, qui sera affiné. */
    val partial: Boolean = false,
    /** La photo ressemble plutôt à un champignon : l'appli n'en identifie aucun. */
    val mushroom: Boolean = false,
    /** Réponse complète (toutes les classes, sans le lieu), photo par photo : point de départ du mode précision. */
    val byPhoto: List<FloatArray> = emptyList(),
    /** Photos réellement lues, dans le même ordre (les photos inexploitables sont écartées). */
    val read: List<File> = emptyList(),
    /** Ce que le modèle peut affirmer (plantes seulement) : l'espèce, le genre [genus], ou rien. */
    val level: AnswerLevel = AnswerLevel.UNSURE,
    val genus: String? = null,
    /** Aucune photo n'est exploitable : pas de proposition, un conseil à la place. */
    val flaw: PhotoFlaw? = null,
)

/**
 * Reconnaissance sur le téléphone, sans réseau : tronc du modèle Iris 9 (MobileNetV3-Large, CC BY 4.0) exécuté par LiteRT,
 * suivi de têtes linéaires (plantes ; fruits et légumes). Voir scripts/identification/README.md pour les mesures.
 */
class LocalClassifier(private val context: Context) {
    /** Tête linéaire : poids sur 8 bits, une échelle par classe. */
    private class Head(val classes: Int, val dim: Int, val scale: FloatArray, val bias: FloatArray, val weights: ByteArray) {
        fun probabilities(f: FloatArray): FloatArray {
            val z = FloatArray(classes)
            for (c in 0 until classes) {
                var s = 0f
                val o = c * dim
                for (i in 0 until dim) s += weights[o + i] * f[i]
                z[c] = s * scale[c] + bias[c]
            }
            return IdRules.softmax(z)
        }
    }

    /** Deux têtes « plantes » combinées : celle d'Iris, intacte, et celle réapprise sur toutes les espèces (voir IdRules.blend). */
    private class Model(
        val net: Interpreter, val irisShare: Float, val irisPower: Float, val irisHead: Head, val plantHead: Head, val produceHead: Head, val filter: Array<FloatArray>, val risk: GenusRisk,
        val plants: List<PlantClass>, val produce: List<ProduceClass>,
    ) {
        val byKey = HashMap<String, PlantClass>().apply { plants.forEach { putIfAbsent(it.key, it) } }
        /** Première classe de chaque espèce : une espèce présente sous deux noms ne compte qu'une fois. */
        private val first = HashMap<String, Int>().let { h -> IntArray(plants.size) { i -> h.getOrPut(plants[i].key) { i } } }
        fun merged(p: FloatArray) = FloatArray(p.size).also { o -> for (i in p.indices) o[if (i < first.size) first[i] else i] += p[i] }
        fun filterProbabilities(f: FloatArray) = IdRules.softmax(FloatArray(filter.size) { c ->
            val w = filter[c]; var s = w[f.size]
            for (i in f.indices) s += w[i] * f[i]
            s
        })
        fun plantProbabilities(f: FloatArray) = IdRules.blend(irisHead.probabilities(f), plantHead.probabilities(f), irisShare, irisPower)
    }

    private val lock = Mutex()
    private var model: Model? = null

    private fun load(): Model {
        val a = context.assets
        val bytes = a.open("$DIR/tronc.tflite").use { it.readBytes() }
        val buf = ByteBuffer.allocateDirect(bytes.size).order(ByteOrder.nativeOrder()).apply { put(bytes); rewind() }
        val net = Interpreter(buf, Interpreter.Options().setNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4)))
        val b = ByteBuffer.wrap(a.open("$DIR/tetes.bin").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN)
        check(b.get() == 'W'.code.toByte() && b.get() == 'G'.code.toByte() && b.get() == '2'.code.toByte()) { "format de têtes inconnu" }
        b.get()
        val share = b.float; val power = b.float
        fun head(): Head {
            val n = b.int; val d = b.int
            val scale = FloatArray(n) { b.float }
            val bias = FloatArray(n) { b.float }
            return Head(n, d, scale, bias, ByteArray(n * d).also { b.get(it) })
        }
        val hi = head(); val hp = head(); val hf = head()
        val plants = a.open("$DIR/plantes.tsv").bufferedReader().useLines { ClassTables.plants(it) }
        val produce = a.open("$DIR/aliments.tsv").bufferedReader().useLines { ClassTables.produce(it) }
        // Dernière sortie de chaque tête : « pas une plante » / « autre ».
        check(hi.classes < hp.classes && hp.classes == plants.size + 1 && hf.classes == produce.size + 1) { "classes et têtes incohérentes" }
        // Filtre « plante / animal ou autre / champignon » : poids puis biais de chaque sortie, en réels.
        val r = ByteBuffer.wrap(a.open("$DIR/filtre.bin").use { it.readBytes() }).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        check(r.capacity() == 3 * (hp.dim + 1)) { "filtre incohérent" }
        val filter = Array(3) { FloatArray(hp.dim + 1).also { w -> r.get(w) } }
        val risk = a.open("$DIR/risques.tsv").bufferedReader().useLines { x -> a.open("$DIR/regions.tsv").bufferedReader().useLines { y -> GenusRisk.parse(x, y) } }
        return Model(net, share, power, hi, hp, hf, filter, risk, plants, produce)
    }

    /** Nombre d'espèces et de fruits / légumes que le modèle peut proposer (fiche « À propos »). */
    suspend fun info(): Properties = withContext(Dispatchers.IO) {
        Properties().apply { runCatching { context.assets.open("$DIR/modele.properties").use { load(it.reader()) } } }
    }

    /** Réponses du tronc déjà calculées pendant cette identification (fichier + cadrage) : ajouter une photo ne recalcule pas les autres. */
    private val seen = LinkedHashMap<String, FloatArray>()
    /** Défaut relevé sur le centre de chaque photo. */
    private val flaws = HashMap<String, PhotoFlaw>()

    /**
     * Analyse une ou plusieurs photos de la même plante : moyenne des cadrages, puis des photos, puis lieu éventuel. Émet un seul
     * résultat, ou deux si le calcul complet s'annonce long : le premier ([LocalResult.partial]) ne lit que le centre des photos.
     */
    fun classify(photos: List<File>, mode: IdMode, place: Set<String>, prior: () -> GeoPrior): Flow<LocalResult> = flow {
        lock.withLock {
            val m = model ?: load().also { model = it }
            val t0 = SystemClock.elapsedRealtime()
            var passes = 0
            val open = arrayOfNulls<Bitmap>(photos.size)
            fun bitmap(i: Int) = open[i] ?: decode(photos[i]).also { open[i] = it }
            fun view(i: Int, v: PhotoView): FloatArray {
                val key = photos[i].path + "|" + v
                return seen[key] ?: features(m, bitmap(i), v, photos[i].path).also { passes++; seen[key] = it }
            }
            try {
                val centres = photos.indices.map { i -> currentCoroutineContext().ensureActive(); view(i, PhotoView.CENTRE) }
                // Photos illisibles : écartées s'il en reste une bonne ; sinon, pas de réponse.
                val good = photos.indices.filter { photos[it].path !in flaws }
                if (good.isEmpty()) {
                    emit(LocalResult(emptyList(), emptyList(), 0f, 0f, flaw = flaws[photos.last().path]))
                    return@withLock
                }
                val views = photos.indices.map { i -> sizeOf(photos[i], open[i]).let { (w, h) -> PhotoViews.of(w, h, mode) } }
                val left = good.sumOf { i -> views[i].count { (photos[i].path + "|" + it) !in seen } }
                val spent = SystemClock.elapsedRealtime() - t0
                if (left > 0 && passes > 0 && spent + spent / passes * left > PhotoViews.FIRST_RESULT_AFTER_MS)
                    emit(result(m, good.map { listOf(centres[it]) }, mode, place, prior, partial = true))
                val all = good.map { i -> views[i].map { v -> currentCoroutineContext().ensureActive(); view(i, v) } }
                // Durée seule, pour les mesures : ni photo, ni résultat, ni lieu.
                Log.i("LocalClassifier", "analyse : $passes passages en ${SystemClock.elapsedRealtime() - t0} ms, dont $spent ms pour le premier résultat")
                emit(result(m, all, mode, place, prior, partial = false, read = good.map { photos[it] }))
            } finally {
                open.forEach { it?.recycle() }
                while (seen.size > MAX_SEEN) seen.remove(seen.keys.first())
            }
        }
    }.flowOn(Dispatchers.Default)

    private fun result(m: Model, feats: List<List<FloatArray>>, mode: IdMode, place: Set<String>, prior: () -> GeoPrior, partial: Boolean, read: List<File> = emptyList()): LocalResult {
        val byPhoto = feats.map { vs -> IdRules.average(vs.map { m.plantProbabilities(it) }) }
        val q = IdRules.average(feats.map { vs -> IdRules.average(vs.map { m.produceHead.probabilities(it) }) })
        val seenAs = IdRules.average(feats.map { m.filterProbabilities(IdRules.average(it)) })
        return assemble(m, IdRules.average(byPhoto), seenAs, q, mode, place, prior, partial, AnswerLevels.EMBEDDED, byPhoto.map { m.merged(it) }, read)
    }

    /** Même présentation (lieu, longueur de liste, plantes écartées) pour la réponse du mode précision, sur les mêmes classes. */
    suspend fun rank(r: PreciseReading, mode: IdMode, place: Set<String>, prior: () -> GeoPrior): LocalResult = withContext(Dispatchers.Default) {
        lock.withLock {
            val m = model ?: load().also { model = it }
            require(r.probabilities.size == m.plants.size + 1) { "classes incohérentes" }
            assemble(m, r.probabilities, r.kinds, r.produce ?: FloatArray(m.produce.size + 1), mode, place, prior, partial = false, r.levels, wide = r::widen,
                table = r.produceKeys?.let { k -> val all = CandidateResolver.produceTable(context).associateBy { it.key }; k.map { all[it] } })
        }
    }

    private fun assemble(
        m: Model, raw: FloatArray, seenAs: FloatArray, q: FloatArray, mode: IdMode, place: Set<String>, prior: () -> GeoPrior, partial: Boolean, levels: LevelThresholds,
        byPhoto: List<FloatArray> = emptyList(), read: List<File> = emptyList(), wide: ((FloatArray, Set<String>) -> WideAnswer)? = null,
        /** Fruits et légumes dans l'ordre de [q] ; un produit inconnu de cette version de l'appli est ignoré. */
        table: List<ProduceClass?>? = null,
    ): LocalResult {
        // Fruits et légumes : vendus partout, le lieu ne dit rien.
        val geo = if (mode == IdMode.PLANT && place.isNotEmpty()) prior() else null
        val own = geo?.apply(raw, place) { m.plants.getOrNull(it)?.key } ?: raw
        // Mode précision : une part de la réponse va aux espèces du catalogue que la tête n'a pas apprises, reconnues par leur nom.
        val mixed = wide?.invoke(own, place)
        val p = mixed?.known ?: own
        val others = mixed?.others.orEmpty()
        val byKey = m.byKey
        fun best(x: FloatArray) = IdRules.best(x, IdRules.LONG_LIST) { i -> m.plants.getOrNull(i)?.key }.map { (k, s) -> byKey.getValue(k) to s }
        val plants = (best(p) + others.map { PlantClass(it.name, it.name, fragile = true) to it.score }).sortedByDescending { it.second }
            .let { l -> l.take(IdRules.listLength(l.map { it.second })) }
        val genus = AnswerLevels.topGenus(FloatArray(p.size + others.size) { i -> if (i < p.size) p[i] else others[i - p.size].score }) { i -> if (i < p.size) m.plants.getOrNull(i)?.key else others[i - p.size].name }
        val top = plants.firstOrNull()
        val level = if (partial || mode != IdMode.PLANT || top == null || genus == null || seenAs[0] <= 1 - IdRules.NOT_PLANT) AnswerLevel.UNSURE else
            AnswerLevels.of(top.second, genus.second, m.risk.of(top.first.key, place), top.first.fragile, AnswerLevels.genusOf(top.first.key) == genus.first, levels)
        return LocalResult(
            plants = plants,
            produce = if (mode == IdMode.PRODUCE) IdRules.best(q, IdRules.SHOWN) { i -> (table ?: m.produce).getOrNull(i) } else emptyList(),
            notPlant = 1 - seenAs[0],
            mushroom = seenAs[2] > seenAs[1],
            notProduce = q.last(),
            outside = if (geo == null) emptySet() else plants.map { it.first.key }.filterTo(HashSet()) { geo.fit(it, place) == ZoneFit.OUTSIDE || geo.fit(it, place) == ZoneFit.NEARBY } + others.filter { it.fit == ZoneFit.OUTSIDE || it.fit == ZoneFit.NEARBY }.map { it.name },
            setAside = if (geo == null) emptyList() else best(raw).filter { r -> plants.none { it.first == r.first && it.second >= IdRules.MIN_SHOWN } },
            partial = partial, level = level, genus = genus?.first, byPhoto = byPhoto, read = read,
        )
    }

    private fun sizeOf(photo: File, b: Bitmap?): Pair<Int, Int> = b?.let { it.width to it.height } ?: BitmapFactory.Options().run {
        inJustDecodeBounds = true; BitmapFactory.decodeFile(photo.path, this); outWidth to outHeight
    }

    private fun decode(photo: File): Bitmap {
        val (w, h) = sizeOf(photo, null)
        var sample = 1
        while (min(w, h) / (sample * 2) >= 896) sample *= 2
        return BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?: error("photo illisible")
    }

    private fun features(m: Model, bmp: Bitmap, view: PhotoView, path: String): FloatArray {
        val c = PhotoViews.square(view, bmp.width, bmp.height)
        val px = IntArray(c.size * c.size)
        bmp.getPixels(px, 0, c.size, c.left, c.top, c.size, c.size)
        if (view == PhotoView.MIRROR) PhotoViews.mirror(px, c.size)
        val x = Resample.iris(px, c.size)
        if (view == PhotoView.CENTRE) PhotoQuality.flaw(x, 320)?.let { flaws[path] = it }
        val input = ByteBuffer.allocateDirect(x.size * 4).order(ByteOrder.nativeOrder())
        input.asFloatBuffer().put(x)
        val out = Array(1) { FloatArray(m.plantHead.dim) }
        m.net.run(input, out)
        return out[0]
    }

    /** Libère la mémoire quand l'écran se ferme ; rechargé au besoin. */
    suspend fun close() = lock.withLock {
        runCatching { model?.net?.close() }.onFailure { Log.w("LocalClassifier", "fermeture", it) }
        model = null; seen.clear(); flaws.clear()
    }

    private companion object { const val DIR = "identification"; const val MAX_SEEN = 25 }
}
