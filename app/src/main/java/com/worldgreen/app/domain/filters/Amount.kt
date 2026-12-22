package com.worldgreen.app.domain.filters

/**
 * Teneur telle que publiée par la table source. Une donnée absente n'est pas une [Amount] : elle vaut null,
 * et n'est jamais remplacée par zéro.
 */
sealed interface Amount {
    /** Valeur mesurée ou publiée (zéro compris). */
    data class Exact(val v: Double) : Amount

    /** « < x » : présent en dessous de la limite de quantification [limit]. */
    data class Below(val limit: Double) : Amount

    /** « traces » : présent, en quantité non chiffrée. */
    data object Trace : Amount

    /** Change de base (pour 100 kcal, par portion) ; « traces » reste « traces ». */
    fun times(f: Double): Amount = when (this) {
        is Exact -> Exact(v * f)
        is Below -> Below(limit * f)
        Trace -> Trace
    }

    /** Plus grande valeur possible ; null pour « traces » (borne inconnue). */
    val upper: Double? get() = when (this) {
        is Exact -> v
        is Below -> limit
        Trace -> null
    }

    companion object {
        /** Lit une teneur de table : « 1,2 », « < 0,5 », « traces » ; « - », vide ou illisible -> null (sans donnée). */
        fun parse(text: String?): Amount? {
            val s = text?.trim().orEmpty()
            return when {
                s.lowercase().startsWith("trace") || s == "t" -> Trace
                s.startsWith("<") -> number(s.drop(1))?.takeIf { it > 0 }?.let(::Below)
                else -> number(s)?.takeIf { it >= 0 }?.let(::Exact)
            }
        }

        private fun number(s: String): Double? =
            s.filterNot { it == ' ' || it == '\u00a0' || it == '\u202f' }.replace(',', '.').toDoubleOrNull()?.takeIf { it.isFinite() }
    }
}

/**
 * Valeur de classement, prudente dans les deux sens : pour « le plus de », une teneur non chiffrée compte comme sa plus
 * petite valeur possible (0) ; pour « le moins de », « < x » compte comme x et « traces » passe juste après zéro.
 */
fun Amount.rankValue(dir: Direction): Double = when (this) {
    is Amount.Exact -> v
    is Amount.Below -> if (dir == Direction.MOST) 0.0 else limit
    Amount.Trace -> if (dir == Direction.MOST) 0.0 else TRACE_RANK
}

/** Plus petit que toute teneur publiée, mais strictement au-dessus de zéro. */
private const val TRACE_RANK = 1e-9

/** Vrai seulement si la teneur respecte à coup sûr les bornes (« < 0,5 » respecte « max 0,5 », jamais « min 0,1 »). */
fun Amount.within(min: Double?, max: Double?): Boolean {
    val minOk = min == null || min <= 0.0 || (this is Amount.Exact && v >= min)
    val maxOk = max == null || when (this) {
        is Amount.Exact -> v <= max
        is Amount.Below -> limit <= max
        Amount.Trace -> max > 0.0
    }
    return minOk && maxOk
}
