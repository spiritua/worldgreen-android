package com.worldgreen.app.domain

/* Réponse à trois niveaux : espèce, genre, ou pas sûre. Règles pures, testées en JVM. */

enum class AnswerLevel { SPECIES, GENUS, UNSURE }

/**
 * Seuils d'UN modèle, choisis sur le lot de calage de ce modèle et vérifiés une fois sur des photos jamais vues
 * (scripts/identification/README.md). Un autre modèle a ses propres seuils : ne pas réutiliser ceux-ci.
 */
data class LevelThresholds(
    /** Score minimal pour nommer l'espèce. */
    val species: Float,
    /** Somme minimale des scores du genre pour nommer le genre. */
    val genus: Float,
    /** Part maximale (0..1) d'espèces voisines absentes de l'appli dans les observations du genre : au-delà, le genre seulement. */
    val risk: Float,
)

object AnswerLevels {
    /** Modèle embarqué (tronc Iris, quatre cadrages). */
    val EMBEDDED = LevelThresholds(species = .98f, genus = .95f, risk = .5f)

    /**
     * [risk] null : inconnu, compté comme élevé. [fragile] : espèce peu mesurée, jamais nommée à elle seule.
     * [sameGenus] : l'espèce proposée appartient au genre dominant.
     */
    fun of(species: Float, genus: Float, risk: Float?, fragile: Boolean, sameGenus: Boolean, t: LevelThresholds): AnswerLevel = when {
        species >= t.species && !fragile && (risk ?: 1f) <= t.risk -> AnswerLevel.SPECIES
        genus >= t.genus && sameGenus -> AnswerLevel.GENUS
        else -> AnswerLevel.UNSURE
    }

    fun genusOf(name: String): String = name.substringBefore(' ')

    /** Genre dominant et somme de ses scores. [nameOf] null : sortie ignorée. */
    fun topGenus(p: FloatArray, nameOf: (Int) -> String?): Pair<String, Float>? {
        val sum = HashMap<String, Float>()
        for (i in p.indices) { val n = nameOf(i) ?: continue; val g = genusOf(n); sum[g] = (sum[g] ?: 0f) + p[i] }
        return sum.maxByOrNull { it.value }?.toPair()
    }
}

/** Part des observations du genre qui viennent d'espèces absentes de l'appli, par territoire (table risques.tsv). */
class GenusRisk(private val table: Map<String, IntArray>, private val regionOf: Map<String, Int>) {
    /** [place] : zones WGSRPD niveau 3 ; vide = monde. */
    fun of(species: String, place: Set<String>): Float? {
        val r = table[species] ?: return null
        val t = place.mapNotNull { regionOf[it]?.let(::territory) }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: 0
        return r[t] / 100f
    }

    companion object {
        /** Continent WGSRPD (1 à 8) -> colonne de la table : monde, Afrique, Europe, Asie, Amérique du Sud, Amérique du Nord, Océanie. */
        fun territory(l2: Int): Int = when (l2 / 10) { 1 -> 2; 2 -> 1; 3, 4 -> 3; 5, 6 -> 6; 7 -> 5; 8 -> 4; else -> 0 }

        fun parse(risks: Sequence<String>, regions: Sequence<String>) = GenusRisk(
            risks.filter { it.isNotBlank() }.associate { l -> val p = l.split('\t'); p[0] to p[1].split(' ').map { it.toInt() }.toIntArray() },
            regions.filter { it.isNotBlank() }.associate { l -> val p = l.split('\t'); p[0] to p[1].toInt() },
        )
    }
}

/** Photo que le modèle ne peut pas lire. */
enum class PhotoFlaw { BLURRED, DARK, OVEREXPOSED }

object PhotoQuality {
    /**
     * Seuils mesurés sur 2 400 photos dégradées exprès puis recompressées (scripts/identification/README.md) : au-delà, le modèle avait raison au plus une fois sur dix.
     * Aucune des photos d'origine ne les franchissait.
     */
    const val MIN_SHARPNESS = 12f
    const val MIN_LIGHT = 12f
    const val MAX_LIGHT = 235f

    /** [x] : image lue par le modèle, [n] × [n] pixels RVB 0..255. */
    fun flaw(x: FloatArray, n: Int): PhotoFlaw? {
        val g = FloatArray(n * n) { i -> .299f * x[3 * i] + .587f * x[3 * i + 1] + .114f * x[3 * i + 2] }
        val light = g.average()
        if (light < MIN_LIGHT) return PhotoFlaw.DARK
        if (light > MAX_LIGHT) return PhotoFlaw.OVEREXPOSED
        // Netteté sur l'image réduite de moitié : les blocs du JPEG n'y passent plus pour des détails.
        val m = n / 2
        val h = FloatArray(m * m) { i -> val o = i / m * 2 * n + i % m * 2; (g[o] + g[o + 1] + g[o + n] + g[o + n + 1]) / 4 }
        var s = 0.0; var s2 = 0.0; var c = 0
        for (y in 1 until m - 1) for (k in 1 until m - 1) {
            val i = y * m + k
            val l = (4 * h[i] - h[i - 1] - h[i + 1] - h[i - m] - h[i + m]).toDouble()
            s += l; s2 += l * l; c++
        }
        val mean = s / c
        return if (s2 / c - mean * mean < MIN_SHARPNESS) PhotoFlaw.BLURRED else null
    }
}
