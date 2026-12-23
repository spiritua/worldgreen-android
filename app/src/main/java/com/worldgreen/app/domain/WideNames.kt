package com.worldgreen.app.domain

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.max

/** Espèce reconnue par son nom seul (hors de la tête apprise) : jamais annoncée « probable ». */
class WideHit(val name: String, val score: Float, val fit: ZoneFit?)

/** [known] : réponse de la tête, ramenée à la part donnée aux espèces apprises ; [others] : espèces reconnues par leur nom. */
class WideAnswer(val known: FloatArray, val others: List<WideHit>)

/**
 * Noms du catalogue vus par BioCLIP 2 (vecteurs réduits, 8 bits), avec leurs zones, et la règle qui partage la réponse entre
 * les espèces apprises et toutes les autres. Fichier noms.bin écrit par scripts/identification/precision/noms_bin.py, lu en place.
 */
class WideNames(source: ByteBuffer) {
    private val b: ByteBuffer = source.duplicate().order(ByteOrder.LITTLE_ENDIAN)
    val size: Int
    private val d: Int
    val dim: Int
    private val zoneIndex: Map<String, Int>
    private val region: IntArray
    private val sharp: Float
    private val near: Float
    private val far: Float
    private val mean: FloatArray
    private val axes: FloatArray
    private val mu: FloatArray
    private val sd: FloatArray
    private val coef: FloatArray
    private val bias: Float
    private val scale: FloatArray
    private val known: ShortArray
    private val zoneAt: IntArray
    private val zones: ShortArray
    private val nameAt: IntArray
    private val names: Int
    private val rows: Int

    init {
        b.position(0)
        check(String(ByteArray(4) { b.get() }, Charsets.US_ASCII) == "WGN1") { "format de noms inconnu" }
        size = b.int; d = b.int; dim = b.int
        val nz = b.int; val nf = b.int
        check(size in 1..2_000_000 && d in 1..4096 && dim in 1..4096 && nz in 1..1000 && nf == FEATURES) { "noms invalides" }
        sharp = b.float; near = b.float; far = b.float
        zoneIndex = HashMap<String, Int>().apply { for (i in 0 until nz) put(String(ByteArray(3) { b.get() }, Charsets.US_ASCII), i) }
        region = IntArray(nz) { b.get().toInt() }
        fun floats(n: Int) = FloatArray(n) { b.float }
        mean = floats(dim); axes = floats(d * dim); mu = floats(nf); sd = floats(nf); coef = floats(2 * nf); bias = b.float
        scale = floats(size)
        known = ShortArray(size).also { b.asShortBuffer().get(it) }; b.position(b.position() + 2 * size)
        zoneAt = IntArray(size + 1).also { b.asIntBuffer().get(it) }; b.position(b.position() + 4 * (size + 1))
        zones = ShortArray(zoneAt[size]).also { b.asShortBuffer().get(it) }; b.position(b.position() + 2 * zones.size)
        nameAt = IntArray(size + 1).also { b.asIntBuffer().get(it) }; b.position(b.position() + 4 * (size + 1))
        names = b.position(); rows = names + nameAt[size]
        check(b.capacity().toLong() == rows + size.toLong() * d) { "fichier de noms incomplet" }
    }

    fun name(i: Int): String = ByteArray(nameAt[i + 1] - nameAt[i]).let { a -> val c = b.duplicate(); c.position(names + nameAt[i]); c.get(a); String(a, Charsets.UTF_8) }

    /** Meilleurs noms d'un groupe (dans la zone, région voisine, ailleurs), sans tri complet. */
    private class Top(n: Int) {
        val id = IntArray(n) { -1 }; val s = FloatArray(n) { Float.NEGATIVE_INFINITY }
        fun add(i: Int, v: Float) {
            if (v <= s[s.size - 1]) return
            var k = s.size - 1
            while (k > 0 && s[k - 1] < v) { s[k] = s[k - 1]; id[k] = id[k - 1]; k-- }
            s[k] = v; id[k] = i
        }
    }

    /**
     * [z] : vecteur de l'image (norme 1) ; [head] : réponse de la tête, lieu compris ([classes] espèces puis « pas une plante ») ;
     * [quick] : réponse du modèle embarqué ; [place] : zones WGSRPD, vide si le lieu n'est pas pris en compte.
     */
    fun answer(z: FloatArray, head: FloatArray, quick: FloatArray, place: Set<String>): WideAnswer {
        require(z.size == dim && head.size == quick.size) { "tailles différentes" }
        val q = FloatArray(d) { k -> var s = 0f; val o = k * dim; for (i in 0 until dim) s += axes[o + i] * z[i]; s }
        var base = 0f
        for (i in 0 until dim) base += mean[i] * z[i]
        val here = BooleanArray(region.size); val around = HashSet<Int>()
        for (p in place) zoneIndex[p]?.let { here[it] = true; around += region[it] }
        val located = around.isNotEmpty()
        val closeTo = BooleanArray(region.size) { region[it] in around }
        val cos = FloatArray(head.size) { NONE }
        val tops = arrayOf(Top(INSIDE), Top(NEARBY), Top(OUTSIDE))
        val block = ByteArray(BLOCK * d); val src = b.duplicate()
        var from = 0
        while (from < size) {
            val n = minOf(BLOCK, size - from)
            src.position(rows + from * d); src.get(block, 0, n * d)
            for (r in 0 until n) {
                var s = 0f; val o = r * d
                for (k in 0 until d) s += block[o + k] * q[k]
                val i = from + r; val v = base + s * scale[i]; val c = known[i].toInt()
                if (c >= 0) { cos[c] = v; continue }
                var g = 0
                if (located) {
                    g = 2
                    for (x in zoneAt[i] until zoneAt[i + 1]) { val w = zones[x].toInt(); if (here[w]) { g = 0; break }; if (closeTo[w]) g = 1 }
                }
                tops[g].add(i, v)
            }
            from += n
        }
        val id = ArrayList<Int>(); val s = ArrayList<Float>(); val fit = ArrayList<Int>()
        for (g in 0..2) for (k in tops[g].id.indices) if (tops[g].id[k] >= 0) { id += tops[g].id[k]; s += tops[g].s[k]; fit += g }
        if (id.isEmpty()) return WideAnswer(head, emptyList())
        val share = IdRules.softmax(FloatArray(id.size) { k -> sharp * s[k] + if (located) ln(when (fit[k]) { 0 -> 1f; 1 -> near; else -> far }) else 0f })
        val first = share.indices.maxBy { share[it] }
        var t = 0
        for (i in 0 until head.size - 1) if (head[i] > head[t]) t = i
        val sorted = cos.copyOf(head.size - 1).apply { sort() }
        val b0 = sorted[sorted.size - 1]; val b5 = sorted[max(0, sorted.size - 6)]
        val pu = s[first]
        val f = floatArrayOf(
            b0, cos[t], s.max(), pu, b0 - pu, cos[t] - pu, log(head[t]), log(1 - head[t]), log(quick[t]), log(quick.max()), log(share[first]), b0 - b5,
        )
        var gate = bias
        for (k in f.indices) { val x = (f[k] - mu[k]) / sd[k]; gate += coef[k] * x + coef[FEATURES + k] * x.coerceIn(-4f, 4f).let { it * it } }
        val part = 1f / (1f + exp(-gate))
        return WideAnswer(
            FloatArray(head.size) { head[it] * part },
            share.indices.sortedByDescending { share[it] }.take(IdRules.LONG_LIST).map { k ->
                WideHit(name(id[k]), share[k] * (1 - part), if (!located) null else ZoneFit.entries[fit[k]])
            },
        )
    }

    private fun log(x: Float) = ln(x.coerceIn(1e-6f, 1f))

    companion object {
        const val FEATURES = 12
        private const val INSIDE = 25; private const val NEARBY = 10; private const val OUTSIDE = 10
        private const val BLOCK = 1024
        /** Classe sans nom (doublon) : jamais la meilleure. */
        private const val NONE = -9f
    }
}
