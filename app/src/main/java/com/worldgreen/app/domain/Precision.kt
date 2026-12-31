package com.worldgreen.app.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ln

/* Mode précision : règles pures (aucune dépendance Android, testées en JVM). Mesures : scripts/identification/precision/README.md. */

/** Fichier du pack, tel que publié : l'empreinte est dans l'appli, un fichier différent est refusé. */
data class PackFile(val name: String, val url: String, val bytes: Long, val sha256: String)

data class PackManifest(val version: String, val files: List<PackFile>) {
    val bytes: Long get() = files.sumOf { it.bytes }
    /** Empreintes du pack : c'est ce qui est mémorisé quand tout a été contrôlé. */
    val stamp: String get() = files.joinToString(",") { it.sha256 }

    /** Fichier d'un rôle donné (« tour », « noms », « tete ») : son nom change à chaque nouvelle version de ce fichier. */
    fun file(role: String): PackFile = files.first { it.name.substringBefore('.').substringBefore('-') == role }

    /** Fichiers à télécharger, d'après la taille de ceux déjà en place. */
    fun missing(sizeOf: (String) -> Long): List<PackFile> = files.filter { sizeOf(it.name) != it.bytes }

    companion object {
        /** Pack en service parmi les versions connues (la plus récente d'abord) : contrôlé en entier et toujours en place. */
        fun installed(known: List<PackManifest>, verified: String?, sizeOf: (String) -> Long): PackManifest? =
            known.firstOrNull { it.stamp == verified && it.missing(sizeOf).isEmpty() }

        /** Lignes « version ⇥ … » puis « nom ⇥ octets ⇥ sha256 ⇥ adresse ». */
        fun parse(lines: Sequence<String>): PackManifest {
            val l = lines.filter { it.isNotBlank() && !it.startsWith("#") }.map { it.split('\t') }.toList()
            require(l.first()[0] == "version") { "manifeste illisible" }
            return PackManifest(l.first()[1], l.drop(1).map { PackFile(it[0], it[3], it[1].toLong(), it[2].lowercase()) }).also { m ->
                require(m.files.isNotEmpty() && m.files.all { it.url.startsWith("https://") && it.sha256.length == 64 && it.bytes > 0 && '/' !in it.name }) { "manifeste invalide" }
            }
        }
    }
}

/** Pourquoi ce téléphone ne peut pas utiliser le mode précision. */
enum class PrecisionLimit { ABI, MEMORY }

object PrecisionRules {
    private const val MIB = 1024L * 1024
    /** Un téléphone vendu avec 4 Go en déclare environ 3,6 : en dessous, le modèle n'a pas la place de tourner. */
    const val MIN_TOTAL_MEMORY = 3_400 * MIB
    /** Mémoire libre demandée juste avant le chargement, en plus du seuil où Android ferme des applis. */
    const val NEEDED_MEMORY = 750 * MIB
    /** Place gardée libre sur le téléphone après le téléchargement. */
    const val SPACE_MARGIN = 200 * MIB
    /** Même garde pour une petite mise à jour. */
    const val SMALL_MARGIN = 20 * MIB
    private const val SMALL = 50 * MIB

    fun limit(is64Bit: Boolean, totalMemory: Long): PrecisionLimit? = when {
        !is64Bit -> PrecisionLimit.ABI
        totalMemory < MIN_TOTAL_MEMORY -> PrecisionLimit.MEMORY
        else -> null
    }

    fun memoryOk(available: Long, threshold: Long): Boolean = available - threshold >= NEEDED_MEMORY

    /** Octets qui manquent pour finir le téléchargement ; 0 : assez de place. */
    fun missingSpace(total: Long, done: Long, free: Long): Long = (total - done).coerceAtLeast(0).let { left ->
        (left + (if (total <= SMALL) SMALL_MARGIN else SPACE_MARGIN) - free).coerceAtLeast(0)
    }

    /** Reprise : position de départ acceptée d'après la réponse du serveur, ou null si elle ne correspond pas à la demande. */
    fun resumeAt(code: Int, contentRange: String?, asked: Long, total: Long): Long? = when {
        code == 200 -> 0L
        code == 206 -> contentRange?.let { Regex("bytes (\\d+)-\\d+/(\\d+)").matchEntire(it.trim()) }
            ?.let { m -> asked.takeIf { m.groupValues[1].toLong() == asked && m.groupValues[2].toLong() == total } }
        else -> null
    }
}

/**
 * Tête du mode précision : une couche linéaire sur le vecteur de l'image (poids sur 8 bits, une échelle par espèce), mêmes
 * classes et même ordre que le modèle embarqué. Les vecteurs des noms d'espèces de BioCLIP 2 y sont déjà ajoutés.
 */
class PrecisionHead private constructor(
    val classes: Int, val dim: Int, private val scale: FloatArray, private val bias: FloatArray, private val weights: ByteArray,
    /** Poids du modèle embarqué dans la réponse, et température qui rend les scores honnêtes. */
    private val share: Float, private val temperature: Float,
    /** Seuils « espèce » et « genre » propres à ce modèle, choisis sur son lot de calage. */
    val levels: LevelThresholds,
    private val filter: Array<FloatArray>,
    /** Fruits, légumes et racines (null : pack de la première version). */
    val produce: ProduceHead?,
) {
    /** Probabilités par classe ; [quick] : réponse du modèle embarqué pour la même photo. */
    fun probabilities(z: FloatArray, quick: FloatArray): FloatArray {
        require(z.size == dim && quick.size == classes) { "tailles différentes" }
        val out = FloatArray(classes) { c ->
            var s = 0f
            val o = c * dim
            for (i in 0 until dim) s += weights[o + i] * z[i]
            s * scale[c] + bias[c] + share * ln(quick[c] + FLOOR)
        }
        return IdRules.softmax(out, temperature)
    }

    /** [plante, animal ou autre, champignon]. */
    fun kinds(z: FloatArray): FloatArray = IdRules.softmax(FloatArray(filter.size) { k ->
        val w = filter[k]; var s = w[dim]
        for (i in 0 until dim) s += w[i] * z[i]
        s
    })

    companion object {
        private const val FLOOR = 1e-4f
        /**
         * Relevé après la première mesure : avec le seuil du pack (0,97), le genre n'était juste que 98,4 fois sur 100 sur des plantes
         * prises au hasard. À partir de cette valeur, il l'est plus de 99 fois sur 100 sur le lot de calage.
         */
        private const val MIN_GENUS = .9925f

        /** Format écrit par scripts/identification/precision/tete.py. */
        fun parse(bytes: ByteArray): PrecisionHead {
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            val format = String(ByteArray(4) { b.get() }, Charsets.US_ASCII)
            check(format == "WGP2" || format == "WGP3") { "format de tête inconnu" }
            val n = b.int; val d = b.int
            val share = b.float; val t = b.float; val levels = LevelThresholds(species = b.float, genus = maxOf(b.float, MIN_GENUS), risk = b.float)
            check(n in 2..100_000 && d in 1..4096 && t > 0) { "tête invalide" }
            val scale = FloatArray(n) { b.float }; val bias = FloatArray(n) { b.float }
            val w = ByteArray(n * d).also { b.get(it) }
            val filter = Array(3) { FloatArray(d + 1) { b.float } }
            val produce = if (format == "WGP3") ProduceHead.read(b, d) else null
            check(!b.hasRemaining()) { "tête trop longue" }
            return PrecisionHead(n, d, scale, bias, w, share, t, levels, filter, produce)
        }
    }
}

/** Tête « fruits et légumes » : [keys] dans l'ordre des sorties ; la dernière sortie, sans clé, veut dire « autre chose ». */
class ProduceHead private constructor(val keys: List<String>, private val dim: Int, private val scale: FloatArray, private val bias: FloatArray, private val weights: ByteArray, private val temperature: Float) {
    fun probabilities(z: FloatArray): FloatArray = IdRules.softmax(FloatArray(scale.size) { c ->
        var s = 0f; val o = c * dim
        for (i in 0 until dim) s += weights[o + i] * z[i]
        s * scale[c] + bias[c]
    }, temperature)

    companion object {
        fun read(b: ByteBuffer, dim: Int): ProduceHead {
            val n = b.int; val t = b.float; val len = b.int
            check(n in 2..5_000 && t > 0 && len in 1..b.remaining()) { "tête des produits invalide" }
            val keys = String(ByteArray(len).also { b.get(it) }, Charsets.UTF_8).split('\n')
            check(keys.size == n - 1) { "classes des produits incohérentes" }
            val scale = FloatArray(n) { b.float }; val bias = FloatArray(n) { b.float }
            return ProduceHead(keys, dim, scale, bias, ByteArray(n * dim).also { b.get(it) }, t)
        }
    }
}

/** Préparation d'image de BioCLIP 2 : carré central, 224 px (bicubique de Pillow), normalisation ; plans rouge, vert, bleu. */
object PrecisionInput {
    const val SIDE = 224
    private val MEAN = floatArrayOf(.48145466f, .4578275f, .40821073f)
    private val STD = floatArrayOf(.26862954f, .26130258f, .27577711f)

    fun of(square: IntArray, n: Int): FloatArray {
        val px = Resample.square(square, n, SIDE, Resample.Filter.BICUBIC)
        val out = FloatArray(3 * SIDE * SIDE)
        for (c in 0..2) for (i in 0 until SIDE * SIDE) out[c * SIDE * SIDE + i] = ((px[i] shr (16 - 8 * c) and 255) / 255f - MEAN[c]) / STD[c]
        return out
    }
}
