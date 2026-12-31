package com.worldgreen.app.domain

/** Une annonce ne peut être chargée que si cette règle l'accorde. Sans dépendance Android (AdsRulesTest). */
object AdsRules {
    /** Espace économique européen, régions ultrapériphériques comprises, Royaume-Uni et Suisse. */
    private val CONSENT_COUNTRIES = ("AT BE BG HR CY CZ DK EE FI FR DE GR HU IE IT LV LT LU MT NL PL PT RO SK SI ES SE IS LI NO " +
        "GP MQ GF RE YT MF AX GB GG JE IM GI CH").split(' ').toSet()

    /** Google dans la liste mondiale des partenaires du TCF. */
    const val GOOGLE_VENDOR = 755

    /**
     * L'accord est-il exigé ici ? [countries] : réseau, carte SIM et région du téléphone. Un seul indice européen suffit, et
     * l'absence d'indice aussi : mieux vaut aucune annonce qu'une annonce sans accord.
     */
    fun consentZone(countries: List<String?>, timeZone: String): Boolean {
        val known = countries.mapNotNull { c -> c?.trim()?.uppercase()?.takeIf { it.length == 2 } }
        return known.isEmpty() || known.any { it in CONSENT_COUNTRIES } || timeZone.startsWith("Europe/")
    }

    /**
     * [canRequest] et [obtained] viennent de Google (UMP). Dans la zone, cela ne suffit pas : UMP répond aussi « non requis »
     * quand aucun message n'est publié, et « obtenu » après un refus. L'accord est donc lu dans la réponse elle-même, au
     * format IAB : but 1 (lire ou écrire sur le téléphone) et Google comme partenaire.
     */
    fun mayLoad(canRequest: Boolean, obtained: Boolean, zone: Boolean, purposes: String?, vendors: String?): Boolean =
        canRequest && (!zone || obtained && purposes?.getOrNull(0) == '1' && vendors?.getOrNull(GOOGLE_VENDOR - 1) == '1')
}
