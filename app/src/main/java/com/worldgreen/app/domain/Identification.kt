package com.worldgreen.app.domain

import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/* Règles pures de l'identification par photo (aucune dépendance Android : testées en JVM). */

/** Ce que l'utilisateur dit photographier. */
enum class IdMode { PLANT, PRODUCE }

/** Partie photographiée ; [api] = valeur attendue par l'API Pl@ntNet v2. */
enum class PlantOrgan(val api: String) { AUTO("auto"), LEAF("leaf"), FLOWER("flower"), FRUIT("fruit"), BARK("bark") }

/** Où l'analyse a eu lieu. */
enum class IdMethod { ON_DEVICE, PLANTNET }

/** Confiance affichée : jamais « certain », une photo ne suffit pas à le dire. */
enum class Certainty { LIKELY, POSSIBLE, UNCERTAIN, NONE }

/** Score d'une classe : indice dans la liste des classes et probabilité 0..1. */
data class ClassScore(val index: Int, val score: Float)

object IdRules {
    /** Nombre de candidats affichés. */
    const val SHOWN = 5
    /** Pl@ntNet : 5 photos au plus par requête. */
    const val MAX_PHOTOS = 5
    /** Liste longue : on ajoute des espèces tant que les précédentes ne totalisent pas [LIST_MASS], [LONG_LIST] au plus. */
    const val LONG_LIST = 12
    const val LIST_MASS = 0.91f
    /** Au-dessus, la photo est signalée comme ne montrant sans doute pas une plante. */
    const val NOT_PLANT = 0.5f
    /** Sous ce score, un candidat n'apprend rien : il n'est pas affiché, sauf dans la liste longue. */
    const val MIN_SHOWN = 0.02f

    /**
     * « Probable » : seuil fixé sur un lot de calage pour avoir raison 99 fois sur 100, puis vérifié une fois sur des photos jamais
     * vues (scripts/identification/README.md). Cela ne vaut QUE si la plante fait partie des espèces connues du modèle : l'écran le
     * dit. Une espèce absente du modèle peut malgré tout obtenir un score élevé.
     */
    const val LIKELY = 0.98f
    /** Premier résultat, fruits et légumes, Pl@ntNet : trop peu mesurés pour tenir cette promesse, jamais « probable ». */
    const val NEVER_LIKELY = 2f
    const val POSSIBLE = 0.50f
    /** Écart minimal avec le deuxième candidat pour dire « probable ». */
    const val MARGIN = 0.25f
    /** Sous ce score, aucun candidat n'est crédible. */
    const val NOTHING = 0.10f

    /** [fragile] : l'espèce proposée a été apprise sur peu de photos ; on ne dit alors jamais « probable ». */
    fun certainty(best: Float?, second: Float?, fragile: Boolean = false, likely: Float = LIKELY): Certainty = when {
        best == null || best < NOTHING -> Certainty.NONE
        !fragile && best >= likely && best - (second ?: 0f) >= MARGIN -> Certainty.LIKELY
        best >= POSSIBLE -> Certainty.POSSIBLE
        else -> Certainty.UNCERTAIN
    }

    /** Nombre de candidats à garder ([scores] décroissants). */
    fun listLength(scores: List<Float>): Int {
        var before = 0f; var n = 0
        for (s in scores) { if (n >= LONG_LIST || (before > LIST_MASS && (n >= SHOWN || s < MIN_SHOWN))) break; before += s; n++ }
        return n
    }

    fun softmax(logits: FloatArray, temperature: Float = 1f): FloatArray {
        if (logits.isEmpty()) return logits
        var m = Float.NEGATIVE_INFINITY
        for (v in logits) m = max(m, v)
        val out = FloatArray(logits.size)
        var sum = 0.0
        for (i in logits.indices) { val e = exp(((logits[i] - m) / temperature).toDouble()); out[i] = e.toFloat(); sum += e }
        for (i in out.indices) out[i] = (out[i] / sum).toFloat()
        return out
    }

    /**
     * Combine la réponse d'Iris ([first], mêmes premiers indices) et celle de la tête réapprise ([all]). Iris compte pour
     * [share] × (part que [all] donne aux espèces d'Iris) ^ [power] : il ne pèse presque rien quand la photo semble
     * montrer une espèce qu'il ne connaît pas.
     */
    fun blend(first: FloatArray, all: FloatArray, share: Float, power: Float): FloatArray {
        require(first.size <= all.size && share in 0f..1f)
        var mass = 0f
        for (i in first.indices) mass += all[i]
        val a = share * mass.coerceIn(0f, 1f).pow(power)
        return FloatArray(all.size) { i -> (if (i < first.size) a * first[i] else 0f) + (1 - a) * all[i] }
    }

    /** Moyenne des probabilités de plusieurs photos d'une même plante. */
    fun average(all: List<FloatArray>): FloatArray {
        require(all.isNotEmpty() && all.all { it.size == all[0].size }) { "tailles différentes" }
        val out = FloatArray(all[0].size)
        for (p in all) for (i in out.indices) out[i] += p[i] / all.size
        return out
    }

    /**
     * Regroupe les classes portant la même clé (synonymes d'une même espèce : les scores s'additionnent)
     * et rend les [n] meilleures, score décroissant. Clé null : classe ignorée.
     */
    fun <K : Any> best(probabilities: FloatArray, n: Int, keyOf: (Int) -> K?): List<Pair<K, Float>> {
        val sum = LinkedHashMap<K, Float>()
        for (i in probabilities.indices) { val k = keyOf(i) ?: continue; sum[k] = (sum[k] ?: 0f) + probabilities[i] }
        return sum.entries.sortedByDescending { it.value }.take(n).map { it.key to it.value }
    }
}

/* ------------------------------------------------------------------ toxicité */

/**
 * Gravité d'un signal de toxicité, de la moins à la plus haute dans la liste des alertes : partie qu'on ne mange pas d'habitude (PARTS),
 * signal de la base médecine sans partie connue (REPORTED), aliment toxique cru ou mal préparé (FOOD), plante dangereuse (SEVERE).
 */
enum class ToxLevel { NONE, PARTS, REPORTED, FOOD, SEVERE }

object ToxRules {
    private val SEVERE = Regex("fatal|homicide|suicide|arrow|criminal|mortel", RegexOption.IGNORE_CASE)

    /** [texts] : libellés d'origine des garde-fous de type « toxicité » d'une espèce. */
    fun level(texts: List<String>): ToxLevel = when {
        texts.isEmpty() -> ToxLevel.NONE
        texts.any { SEVERE.containsMatchIn(it) } -> ToxLevel.SEVERE
        else -> ToxLevel.REPORTED
    }

    /**
     * Alertes à montrer AVANT les résultats : tous les candidats porteurs d'un signal de toxicité, quel que soit
     * leur rang ; les plus graves d'abord, puis les plus probables.
     */
    fun <T> alerts(candidates: List<T>, level: (T) -> ToxLevel, score: (T) -> Float): List<T> =
        candidates.filter { level(it) != ToxLevel.NONE }
            .sortedWith(compareByDescending<T> { level(it).ordinal }.thenByDescending { score(it) })
}

/* ------------------------------------------------------------------ classes du modèle */

/** Classe « plante » : [label] = nom du modèle, [accepted] = nom accepté WCVP (null si aucun rattachement sûr), [fragile] = apprise sur peu de photos. */
data class PlantClass(val label: String, val accepted: String?, val fragile: Boolean = false) {
    val key: String get() = accepted ?: label
}

/** Classe « fruit ou légume » : nom courant, espèce acceptée et fiche aliment (null quand il n'y en a pas). */
data class ProduceClass(val key: String, val fr: String, val en: String, val accepted: String?, val foodId: String?)

object ClassTables {
    /** Lignes « nom du modèle ⇥ nom accepté » ; le nom accepté vide veut dire « identique », « - » « non rattaché » ; 3e colonne « ? » = peu de photos. */
    fun plants(lines: Sequence<String>): List<PlantClass> = lines.filter { it.isNotBlank() }.map { l ->
        val p = l.split('\t')
        PlantClass(p[0], when (val a = p.getOrNull(1).orEmpty()) { "" -> p[0]; "-" -> null; else -> a }, p.getOrNull(2) == "?")
    }.toList()

    /** Lignes « clé ⇥ fr ⇥ en ⇥ espèce ⇥ aliment ». */
    fun produce(lines: Sequence<String>): List<ProduceClass> = lines.filter { it.isNotBlank() }.map { l ->
        val p = l.split('\t')
        ProduceClass(p[0], p[1], p[2], p.getOrNull(3)?.takeIf { it.isNotBlank() }, p.getOrNull(4)?.takeIf { it.isNotBlank() })
    }.toList()
}

/* ------------------------------------------------------------------ cadre de visée */

/** Carré en pixels de l'image. */
data class CropSquare(val left: Int, val top: Int, val size: Int)

object Framing {
    /**
     * Zone de la photo qui correspond au cadre affiché. L'aperçu remplit la vue (FILL_CENTER) : même calcul que la
     * photo ait été recadrée ou non par CameraX. [margin] élargit le cadre (le modèle rogne lui-même les bords).
     * (cx, cy, side) : centre et côté du cadre, en pixels de la vue.
     */
    fun crop(viewW: Float, viewH: Float, cx: Float, cy: Float, side: Float, imgW: Int, imgH: Int, margin: Float = MODEL_MARGIN): CropSquare {
        val short = min(imgW, imgH)
        if (viewW <= 0f || viewH <= 0f || side <= 0f) return CropSquare((imgW - short) / 2, (imgH - short) / 2, short)
        val scale = max(viewW / imgW, viewH / imgH)
        val s = (side * margin / scale).toInt().coerceIn(1, short)
        val x = imgW / 2f + (cx - viewW / 2f) / scale
        val y = imgH / 2f + (cy - viewH / 2f) / scale
        return CropSquare((x - s / 2f).toInt().coerceIn(0, imgW - s), (y - s / 2f).toInt().coerceIn(0, imgH - s), s)
    }

    /** Le modèle lit les 320 px centraux d'une image de 366 px. */
    const val MODEL_MARGIN = 366f / 320f
}

/* ------------------------------------------------------------------ Pl@ntNet */

enum class PlantNetError { NO_NETWORK, QUOTA, KEY, TOO_LARGE, SERVER }

object PlantNetRules {
    /** Traduit un code HTTP ; null = réponse exploitable (404 = « aucune espèce reconnue », pas une panne). */
    fun errorOf(code: Int): PlantNetError? = when (code) {
        in 200..299, 404 -> null
        401, 403 -> PlantNetError.KEY
        413 -> PlantNetError.TOO_LARGE
        429 -> PlantNetError.QUOTA
        else -> PlantNetError.SERVER
    }
}
