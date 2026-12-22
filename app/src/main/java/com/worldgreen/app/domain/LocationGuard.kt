package com.worldgreen.app.domain

/**
 * GARDE-FOUS DE LOCALISATION. Fichier sans dépendance Android, testé par LocationGuardTest.
 *
 * Aucune donnée de position ne doit arriver à l'écran sans être passée par ici :
 *  - plante interdite (stupéfiant) : rien, jamais (ni zone, ni tuile de densité, ni point, ni guidage) ;
 *  - espèce CONNUE comme menacée (NT à EX) ou protégée : maille de plusieurs kilomètres, jamais de point ;
 *  - toute autre espèce, y compris non évaluée ou aux données insuffisantes (décision du 22/12/2026) : point publié par GBIF.
 */
enum class LocationPolicy { FORBIDDEN, BLURRED, EXACT }

/** Règles tirées des fiches de l'appli (statut légal, rareté) : binômes en minuscules, voir [LocationGuard.binomial]. */
data class GuardContext(
    val forbidden: Set<String> = emptySet(),
    val sensitive: Set<String> = emptySet(),
)

object LocationGuard {
    /**
     * Genres et espèces jamais localisés. Sources :
     *  - France, arrêté du 22 février 1990 (stupéfiants) : cannabis, coca, pavot à opium, khat, peyotl, Tabernanthe
     *    iboga et T. manii, et les plantes de l'ayahuasca (Banisteriopsis caapi, B. rusbyana, Diplopterys cabrerana,
     *    Psychotria viridis, Mimosa hostilis, Peganum harmala) ;
     *  - par prudence : Salvia divinorum, Mitragyna speciosa (kratom), pavots proches du pavot à opium et cactus à
     *    mescaline, réglementés ou interdits dans certains pays.
     * Les synonymes courants sont listés, car GBIF et la WCVP n'emploient pas toujours le même nom.
     */
    private val FORBIDDEN_GENERA = setOf("cannabis", "lophophora", "tabernanthe")
    private val FORBIDDEN_SPECIES = setOf(
        "papaver somniferum", "papaver setigerum", "papaver bracteatum",
        "erythroxylum coca", "erythroxylum novogranatense", "erythroxylon coca", "erythroxylon novogranatense",
        "catha edulis", "celastrus edulis",
        "banisteriopsis caapi", "banisteria caapi", "banisteriopsis rusbyana", "banisteriopsis cabrerana",
        "diplopterys cabrerana", "diplopterys longialata", "psychotria viridis",
        "mimosa hostilis", "mimosa tenuiflora", "acacia hostilis", "acacia tenuiflora", "acacia jurema",
        "peganum harmala",
        "salvia divinorum",
        "mitragyna speciosa", "nauclea speciosa", "stephegyne speciosa",
        "echinopsis pachanoi", "trichocereus pachanoi", "cereus pachanoi",
        "echinopsis peruviana", "trichocereus peruvianus", "echinopsis macrogona", "trichocereus macrogonus",
        "echinopsis lageniformis", "trichocereus bridgesii", "echinopsis scopulicola", "trichocereus scopulicola",
    )

    /**
     * Taxons inscrits à la CITES (annexes du 5 mars 2026) dont la cueillette ou le trafic est un risque : position
     * toujours floutée, même si l'espèce est classée LC. Un genre inscrit en partie est flouté en entier.
     */
    private val SENSITIVE_FAMILIES = setOf(
        "orchidaceae", "cactaceae", "cycadaceae", "zamiaceae", "stangeriaceae", "nepenthaceae", "sarraceniaceae",
        "didiereaceae", "cyatheaceae", "dicksoniaceae", "anacampserotaceae",
    )
    private val SENSITIVE_GENERA = setOf(
        "adenia", "adonis", "afzelia", "agave", "aloe", "aloestrela", "aloiampelos", "aloidendron", "aristaloe", "anacampseros",
        "aniba", "aquilaria", "araucaria", "avonia", "beaucarnea", "beccariophoenix", "bowenia", "bulnesia", "caryocar",
        "cedrela", "cibotium", "cistanche", "commiphora", "conophytum", "cyathea", "cyclamen", "cyphostemma", "dalbergia",
        "dicksonia", "dionaea", "dipteryx", "dypsis", "euphorbia", "fitzroya", "fouquieria", "galanthus", "gonialoe",
        "gonystylus", "guaiacum", "guibourtia", "gyrinops", "handroanthus", "hoodia", "hydrastis", "jubaea", "khaya", "kumara",
        "lemurophoenix", "lewisia", "lodoicea", "marojejya", "nardostachys", "nepenthes", "operculicarya", "oreomunnea",
        "osyris", "othonna", "pachypodium", "panax", "paubrasilia", "pericopsis", "picrorhiza", "pilgerodendron", "platymiscium",
        "podophyllum", "pterocarpus", "ravenea", "rhodiola", "roseodendron", "sarracenia", "satranala", "saussurea",
        "siphonochilus", "stangeria", "sternbergia", "swietenia", "tabebuia", "tetracentron", "tylecodon", "uncarina",
        "voanioala", "welwitschia", "widdringtonia", "zygosicyos",
    )
    private val SENSITIVE_SPECIES = setOf(
        "abies guatemalensis", "adansonia grandidieri", "balmea stormiae", "dioscorea deltoidea", "fraxinus mandshurica",
        "gnetum montanum", "hedychium philippinense", "meconopsis regia", "nolina interrata", "pinus koraiensis",
        "podocarpus neriifolius", "podocarpus parlatorei", "prunus africana", "pygeum africanum", "quercus mongolica",
        "rauvolfia serpentina", "senna meridionalis", "taxus chinensis", "taxus cuspidata", "taxus fuana", "taxus sumatrana",
        "taxus wallichiana", "tillandsia harrisii", "tillandsia kammii", "tillandsia xerographica", "yucca queretaroensis",
    )

    private val SPACES = Regex("\\s+")
    private val HYBRID_MARKS = setOf("x", "×")
    /** Un second mot de ce type ne désigne pas une espèce (« Dioscorea spp. », « Taraxacum sect. … »). */
    private val NOT_EPITHET = setOf("sp", "sp.", "spp", "spp.", "cf", "cf.", "aff", "aff.", "sect.", "subg.", "ser.")

    /** « Genre espèce » en minuscules, sans accent, auteur ni signe d'hybride ; « genre » seul si l'espèce manque. */
    fun binomial(name: String?): String =
        norm(name).replace("×", " ").split(SPACES).filter { it.isNotEmpty() && it !in HYBRID_MARKS }.take(2).joinToString(" ")

    /** Nom d'espèce utilisable pour chercher une localisation, sinon null (« Dioscorea spp. » → null). */
    fun speciesNameOrNull(name: String?): String? {
        val clean = name?.trim()?.substringBefore('(')?.trim().orEmpty()
        val parts = clean.split(SPACES).filter { it.isNotEmpty() }
        val i = if (parts.getOrNull(1) in HYBRID_MARKS) 2 else 1
        val epithet = parts.getOrNull(i)?.lowercase() ?: return null
        if (epithet in NOT_EPITHET || !epithet.first().isLetter()) return null
        return parts.take(i + 1).joinToString(" ")
    }

    /** true si UN SEUL des noms (accepté, synonyme, nom GBIF, nom d'origine) désigne une plante interdite. */
    fun isForbidden(names: Iterable<String?>, ctx: GuardContext = GuardContext()): Boolean = names.any { n ->
        val b = binomial(n)
        b.isNotEmpty() && (b.substringBefore(' ') in FORBIDDEN_GENERA || b in FORBIDDEN_SPECIES || b in ctx.forbidden)
    }

    fun isSensitive(names: Iterable<String?>, family: String?, ctx: GuardContext = GuardContext()): Boolean =
        norm(family) in SENSITIVE_FAMILIES || names.any { n ->
            val b = binomial(n)
            b.isNotEmpty() && (b.substringBefore(' ') in SENSITIVE_GENERA || b in SENSITIVE_SPECIES || b in ctx.sensitive)
        }

    /** Code UICN à deux lettres depuis un code ou un libellé GBIF (« LEAST_CONCERN », « lc »…) ; null si inconnu. */
    fun iucnCode(raw: String?): String? = when (raw?.trim()?.uppercase()?.replace(' ', '_')) {
        "LC", "LEAST_CONCERN" -> "LC"
        "NT", "NEAR_THREATENED" -> "NT"
        "VU", "VULNERABLE" -> "VU"
        "EN", "ENDANGERED" -> "EN"
        "CR", "CRITICALLY_ENDANGERED" -> "CR"
        "EW", "EXTINCT_IN_THE_WILD" -> "EW"
        "EX", "EXTINCT" -> "EX"
        "DD", "DATA_DEFICIENT" -> "DD"
        "NE", "NOT_EVALUATED" -> "NE"
        else -> null
    }

    /**
     * Règle unique. On ne floute que sur une raison connue : statut NT, VU, EN, CR, EW ou EX, ou espèce protégée. L'absence
     * de statut, NE et DD ne suffisent pas. Un code illisible, dont [UNREAD] (lecture échouée), reste flouté.
     */
    fun policy(names: Iterable<String?>, family: String?, iucn: Iterable<String?>, ctx: GuardContext = GuardContext()): LocationPolicy {
        val list = names.toList()
        if (isForbidden(list, ctx)) return LocationPolicy.FORBIDDEN
        if (list.none { ' ' in binomial(it) }) return LocationPolicy.BLURRED
        if (isSensitive(list, family, ctx)) return LocationPolicy.BLURRED
        val codes = iucn.filter { !it.isNullOrBlank() }.map { iucnCode(it) }
        return if (codes.all { it in NOT_THREATENED }) LocationPolicy.EXACT else LocationPolicy.BLURRED
    }

    private val NOT_THREATENED = setOf("LC", "DD", "NE")

    /** Statut que GBIF n'a pas pu fournir (panne réseau) : à ne pas confondre avec une espèce sans statut. */
    const val UNREAD = "UNREAD"
}
