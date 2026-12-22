package com.worldgreen.app.ui.filters

/** Groupes de régions du WGSRPD, niveau 2 (Brummitt 2001) : code -> nom français, nom anglais. */
internal val ZONE_GROUPS: Map<Int, Pair<String, String>> = mapOf(
    10 to ("Europe du Nord" to "Northern Europe"), 11 to ("Europe centrale" to "Middle Europe"),
    12 to ("Europe du Sud-Ouest" to "Southwestern Europe"), 13 to ("Europe du Sud-Est" to "Southeastern Europe"),
    14 to ("Europe de l'Est" to "Eastern Europe"),
    20 to ("Afrique du Nord" to "Northern Africa"), 21 to ("Macaronésie" to "Macaronesia"),
    22 to ("Afrique de l'Ouest" to "West Tropical Africa"), 23 to ("Afrique centrale" to "West-Central Tropical Africa"),
    24 to ("Afrique du Nord-Est" to "Northeast Tropical Africa"), 25 to ("Afrique de l'Est" to "East Tropical Africa"),
    26 to ("Afrique tropicale du Sud" to "South Tropical Africa"), 27 to ("Afrique australe" to "Southern Africa"),
    28 to ("Atlantique central" to "Middle Atlantic Ocean"), 29 to ("Ouest de l'océan Indien" to "Western Indian Ocean"),
    30 to ("Sibérie" to "Siberia"), 31 to ("Extrême-Orient russe" to "Russian Far East"), 32 to ("Asie centrale" to "Middle Asia"),
    33 to ("Caucase" to "Caucasus"), 34 to ("Asie de l'Ouest" to "Western Asia"), 35 to ("Péninsule Arabique" to "Arabian Peninsula"),
    36 to ("Chine" to "China"), 37 to ("Mongolie" to "Mongolia"), 38 to ("Asie de l'Est" to "Eastern Asia"),
    40 to ("Sous-continent indien" to "Indian Subcontinent"), 41 to ("Indochine" to "Indo-China"),
    42 to ("Malésie" to "Malesia"), 43 to ("Papouasie" to "Papuasia"),
    50 to ("Australie" to "Australia"), 51 to ("Nouvelle-Zélande" to "New Zealand"),
    60 to ("Pacifique Sud-Ouest" to "Southwestern Pacific"), 61 to ("Pacifique Centre-Sud" to "South-Central Pacific"),
    62 to ("Pacifique Nord-Ouest" to "Northwestern Pacific"), 63 to ("Pacifique Centre-Nord" to "North-Central Pacific"),
    70 to ("Amérique subarctique" to "Subarctic America"), 71 to ("Ouest du Canada" to "Western Canada"),
    72 to ("Est du Canada" to "Eastern Canada"), 73 to ("Nord-Ouest des États-Unis" to "Northwestern U.S.A."),
    74 to ("Centre-Nord des États-Unis" to "North-Central U.S.A."), 75 to ("Nord-Est des États-Unis" to "Northeastern U.S.A."),
    76 to ("Sud-Ouest des États-Unis" to "Southwestern U.S.A."), 77 to ("Centre-Sud des États-Unis" to "South-Central U.S.A."),
    78 to ("Sud-Est des États-Unis" to "Southeastern U.S.A."), 79 to ("Mexique" to "Mexico"),
    80 to ("Amérique centrale" to "Central America"), 81 to ("Caraïbes" to "Caribbean"),
    82 to ("Nord de l'Amérique du Sud" to "Northern South America"), 83 to ("Ouest de l'Amérique du Sud" to "Western South America"),
    84 to ("Brésil" to "Brazil"), 85 to ("Sud de l'Amérique du Sud" to "Southern South America"),
    90 to ("Îles subantarctiques" to "Subantarctic Islands"), 91 to ("Continent antarctique" to "Antarctic Continent"),
)

/** Afrique centrale au sens du WGSRPD : Burundi, Cabinda, Cameroun, Centrafrique, Congo, Gabon, Guinée équatoriale, golfe de Guinée, RD Congo, Rwanda. */
internal const val CENTRAL_AFRICA = 23
