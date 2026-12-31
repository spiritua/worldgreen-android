package com.worldgreen.app.data.precision

import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.domain.LevelThresholds
import com.worldgreen.app.domain.PackManifest
import com.worldgreen.app.domain.PrecisionHead
import com.worldgreen.app.domain.PrecisionInput
import com.worldgreen.app.domain.PrecisionRules
import com.worldgreen.app.domain.WideAnswer
import com.worldgreen.app.domain.WideNames
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.tensorflow.lite.Interpreter
import java.io.File
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.math.min
import kotlin.math.sqrt

/** Pourquoi le grand modèle n'a pas répondu. */
enum class PrecisionFailure { MEMORY, ENGINE }
class PrecisionException(val reason: PrecisionFailure, cause: Throwable? = null) : Exception(reason.name, cause)

/** [probabilities] : mêmes classes que le modèle embarqué, sans le lieu ; [kinds] : plante, animal ou autre, champignon ; [levels] : seuils de ce modèle. */
class PreciseReading(
    val probabilities: FloatArray, val kinds: FloatArray, val levels: LevelThresholds, val photoMs: Long,
    /** Fruits, légumes et racines : clés du modèle et scores (« autre chose » en dernier) ; null si le pack installé n'en a pas. */
    val produceKeys: List<String>?, val produce: FloatArray?,
    private val vector: FloatArray, private val quick: FloatArray, private val names: WideNames,
) {
    /** Élargit la réponse ([known], lieu compris) à tout le catalogue. */
    fun widen(known: FloatArray, place: Set<String>): WideAnswer = names.answer(vector, known, quick, place)
}

/** Second avis d'un grand modèle, sur le téléphone. L'écran Identifier n'en connaît que cette interface. */
interface ClassifieurPrecision {
    /** Installé, activé et supporté par ce téléphone. */
    val usable: Boolean

    /** Le pack installé sait-il répondre à cette demande ? La première version ne connaît que les plantes. */
    fun handles(mode: IdMode): Boolean

    /** [quick] : réponse du modèle embarqué pour chaque photo. Lève [PrecisionException] : on garde alors le résultat rapide. */
    suspend fun read(photos: List<File>, quick: List<FloatArray>): PreciseReading

    /** Libère la mémoire. */
    suspend fun close()
}

/**
 * Tour image de BioCLIP 2 (ViT-L/14, MIT) sur 8 bits, exécutée par LiteRT, puis tête de WorldGreen. Le fichier est lu en place
 * (mmap) ; environ 330 Mo de mémoire en plus pendant le calcul. Chargé au premier besoin, une seule fois, libéré après
 * [IDLE_MS] sans analyse, quand l'écran se ferme ou quand l'appli passe à l'arrière-plan.
 */
class PrecisionClassifier(private val context: Context, private val store: PrecisionStore) : ClassifieurPrecision {
    private class Model(val pack: PackManifest, val net: Interpreter, val head: PrecisionHead, val names: WideNames)

    private val lock = Mutex()
    private var model: Model? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var idle: Job? = null
    private val seen = LinkedHashMap<String, FloatArray>()

    init {
        context.registerComponentCallbacks(object : ComponentCallbacks2 {
            override fun onTrimMemory(level: Int) { if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) release() }
            override fun onConfigurationChanged(c: Configuration) {}
            @Deprecated("Deprecated in Java") override fun onLowMemory() = release()
        })
    }

    override val usable: Boolean get() = store.usable
    override fun handles(mode: IdMode) = usable && (mode == IdMode.PLANT || store.installed?.stamp == store.manifest.stamp)

    override suspend fun read(photos: List<File>, quick: List<FloatArray>): PreciseReading = withContext(Dispatchers.Default) {
        require(photos.isNotEmpty() && photos.size == quick.size)
        lock.withLock {
            idle?.cancel()
            try {
                val t0 = SystemClock.elapsedRealtime()
                val fresh = photos.count { it.path !in seen }
                // Pack mis à jour depuis le dernier calcul : l'ancien modèle laisse la place.
                val pack = store.installed ?: throw PrecisionException(PrecisionFailure.ENGINE)
                if (model != null && model?.pack !== pack) { free(); seen.clear() }
                val cold = model == null
                if (cold) store.memory().let { if (!PrecisionRules.memoryOk(it.availMem, it.threshold)) throw PrecisionException(PrecisionFailure.MEMORY) }
                store.running(true)
                val m = model ?: load(pack).also { model = it }
                val t1 = SystemClock.elapsedRealtime()
                val z = photos.map { f -> currentCoroutineContext().ensureActive(); seen.getOrPut(f.path) { vector(m, f) } }
                val photoMs = if (fresh > 0) (SystemClock.elapsedRealtime() - t1) / fresh else store.timing.value?.photoMs ?: 0
                if (fresh > 0) {
                    store.measured(PrecisionTiming(photoMs, if (cold) t1 - t0 else store.timing.value?.loadMs ?: 0))
                    // Durées seules : ni photo, ni résultat.
                    Log.i(TAG, "analyse précise : $fresh photo(s), $photoMs ms par photo, chargement ${t1 - t0} ms")
                }
                PreciseReading(
                    IdRules.average(z.zip(quick) { v, q -> m.head.probabilities(v, q) }),
                    IdRules.average(z.map { m.head.kinds(it) }), m.head.levels, photoMs,
                    m.head.produce?.keys, m.head.produce?.let { h -> IdRules.average(z.map { h.probabilities(it) }) },
                    unit(IdRules.average(z)), IdRules.average(quick), m.names,
                )
            } catch (e: CancellationException) { throw e } catch (e: PrecisionException) { throw e } catch (e: OutOfMemoryError) {
                Log.w(TAG, "mémoire insuffisante"); free(); throw PrecisionException(PrecisionFailure.MEMORY, e)
            } catch (e: Throwable) {
                Log.w(TAG, "modèle indisponible", e); free(); throw PrecisionException(PrecisionFailure.ENGINE, e)
            } finally {
                store.running(false)
                while (seen.size > IdRules.MAX_PHOTOS) seen.remove(seen.keys.first())
                idle = scope.launch { delay(IDLE_MS); close() }
            }
        }
    }

    private fun load(pack: PackManifest): Model {
        fun file(role: String) = store.file(pack.file(role).name)
        val head = PrecisionHead.parse(file("tete").readBytes())
        val names = RandomAccessFile(file("noms"), "r").use { WideNames(it.channel.map(FileChannel.MapMode.READ_ONLY, 0, it.length())) }
        check(names.dim == head.dim) { "noms et tête incohérents" }
        val net = Interpreter(file("tour"), Interpreter.Options().setNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(1, 4)))
        return try {
            check(net.getInputTensor(0).shape().contentEquals(intArrayOf(1, 3, PrecisionInput.SIDE, PrecisionInput.SIDE)) && net.getOutputTensor(0).shape().last() == head.dim) { "modèle inattendu" }
            Model(pack, net, head, names)
        } catch (e: Throwable) { net.close(); throw e }
    }

    private fun vector(m: Model, photo: File): FloatArray {
        val t0 = SystemClock.elapsedRealtime()
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.path, o)
        var sample = 1
        while (min(o.outWidth, o.outHeight) / (sample * 2) >= 2 * PrecisionInput.SIDE) sample *= 2
        val b = BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 }) ?: error("photo illisible")
        val n = min(b.width, b.height); val px = IntArray(n * n)
        b.getPixels(px, 0, n, (b.width - n) / 2, (b.height - n) / 2, n, n); b.recycle()
        val x = PrecisionInput.of(px, n)
        val input = ByteBuffer.allocateDirect(x.size * 4).order(ByteOrder.nativeOrder()).also { it.asFloatBuffer().put(x) }
        val out = Array(1) { FloatArray(m.head.dim) }
        val t1 = SystemClock.elapsedRealtime()
        m.net.run(input, out)
        Log.i(TAG, "préparation ${t1 - t0} ms, modèle ${SystemClock.elapsedRealtime() - t1} ms, ${Runtime.getRuntime().availableProcessors()} cœurs")
        check(out[0].all { it.isFinite() }) { "réponse invalide" }
        return out[0]
    }

    /** Moyenne de plusieurs photos ramenée à une longueur de 1. */
    private fun unit(v: FloatArray): FloatArray { var s = 0f; for (x in v) s += x * x; val n = sqrt(s); return FloatArray(v.size) { v[it] / n } }

    private fun free() {
        val m = model ?: return
        model = null
        runCatching { m.net.close() }.onFailure { Log.w(TAG, "fermeture", it) }
        Log.i(TAG, "mémoire libérée")
    }

    private fun release() { scope.launch { close() } }

    override suspend fun close() = lock.withLock { free(); seen.clear() }

    private companion object {
        const val TAG = "PrecisionClassifier"
        const val IDLE_MS = 45_000L
    }
}
