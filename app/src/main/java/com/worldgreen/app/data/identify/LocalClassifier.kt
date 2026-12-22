package com.worldgreen.app.data.identify

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import com.worldgreen.app.domain.ClassTables
import com.worldgreen.app.domain.IdMode
import com.worldgreen.app.domain.IdRules
import com.worldgreen.app.domain.PlantClass
import com.worldgreen.app.domain.ProduceClass
import com.worldgreen.app.domain.Resample
import kotlinx.coroutines.Dispatchers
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
        val net: Interpreter, val irisShare: Float, val irisPower: Float, val irisHead: Head, val plantHead: Head, val produceHead: Head,
        val plants: List<PlantClass>, val produce: List<ProduceClass>,
    ) {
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
        return Model(net, share, power, hi, hp, hf, plants, produce)
    }

    /** Nombre d'espèces et de fruits / légumes que le modèle peut proposer (fiche « À propos »). */
    suspend fun info(): Properties = withContext(Dispatchers.IO) {
        Properties().apply { runCatching { context.assets.open("$DIR/modele.properties").use { load(it.reader()) } } }
    }

    /** Analyse une ou plusieurs photos de la même plante (moyenne des réponses). */
    suspend fun classify(photos: List<File>, mode: IdMode): LocalResult = lock.withLock {
        withContext(Dispatchers.Default) {
            val m = model ?: load().also { model = it }
            val feats = photos.map { features(m, it) }
            val p = IdRules.average(feats.map { m.plantProbabilities(it) })
            val q = IdRules.average(feats.map { m.produceHead.probabilities(it) })
            LocalResult(
                plants = IdRules.best(p, IdRules.SHOWN) { i -> m.plants.getOrNull(i)?.key }
                    .map { (k, s) -> m.plants.first { it.key == k } to s },
                produce = if (mode == IdMode.PRODUCE) IdRules.best(q, IdRules.SHOWN) { i -> m.produce.getOrNull(i) } else emptyList(),
                notPlant = p[m.plants.size],
                notProduce = q[m.produce.size],
            )
        }
    }

    private fun features(m: Model, photo: File): FloatArray {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(photo.path, o)
        var sample = 1
        while (min(o.outWidth, o.outHeight) / (sample * 2) >= 896) sample *= 2
        val bmp = BitmapFactory.decodeFile(photo.path, BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.ARGB_8888 })
            ?: error("photo illisible")
        val n = min(bmp.width, bmp.height)
        val px = IntArray(n * n)
        bmp.getPixels(px, 0, n, (bmp.width - n) / 2, (bmp.height - n) / 2, n, n)
        bmp.recycle()
        val x = Resample.iris(px, n)
        val input = ByteBuffer.allocateDirect(x.size * 4).order(ByteOrder.nativeOrder())
        input.asFloatBuffer().put(x)
        val out = Array(1) { FloatArray(m.plantHead.dim) }
        m.net.run(input, out)
        return out[0]
    }

    /** Libère la mémoire quand l'écran se ferme ; rechargé au besoin. */
    suspend fun close() = lock.withLock {
        runCatching { model?.net?.close() }.onFailure { Log.w("LocalClassifier", "fermeture", it) }
        model = null
    }

    private companion object { const val DIR = "identification" }
}
