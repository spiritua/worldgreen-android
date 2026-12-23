# Identification par photo : modèle embarqué (version 3, essai)

Reconnaissance **sur le téléphone, sans réseau** : `app/src/main/assets/identification/` (≈ 10 Mo) + moteur LiteRT 1.4.1 (≈ 6,9 Mo pour les deux ABI ARM).

> **Modèles d'essai, non commerciaux, « libre » compris : ne pas publier (Play Store, publicité) sans l'accord d'iNaturalist ou un avis juridique.** Les [conditions d'iNaturalist](https://www.inaturalist.org/terms) (article 7) interdisent d'entraîner une IA à des
> fins commerciales avec ses données ; leur articulation avec les licences CC des photos n'y est pas précisée. 101 620 des 123 725 photos apprises viennent
> d'iNaturalist, et Iris 9 lui-même a appris sur iNaturalist, GBIF et Wikimedia Commons (sa fiche). Le modèle embarqué (« essai ») a en plus appris sur
> 12 754 photos CC BY-NC et CC BY-NC-SA. « Libre » (branche `camera-ml-v2-modele-libre`) n'a pas de photo NC, mais il est concerné de la même façon.

| Fichier | Contenu |
|---|---|
| `tronc.tflite` | tronc d'**Iris 9** (MobileNetV3-Large, float16, 960 valeurs en sortie), sans sa dernière couche |
| `tetes.bin` | trois têtes linéaires sur 8 bits : Iris d'origine (1 569 sorties) ; toutes les espèces + « pas une plante » ; fruits et légumes + « autre » |
| `plantes.tsv` | classe → nom accepté WCVP ; « ? » en 3e colonne = espèce « peu sûre », jamais annoncée « probable » |
| `risques.tsv` | par espèce, part des observations du genre venant d'espèces absentes de l'appli (monde et six continents), d'après les comptages publics d'iNaturalist |
| `filtre.bin` | filtre « plante / animal ou autre / champignon » : trois sorties linéaires en réels |
| `aliments.tsv` | produit → espèce et fiche aliment (vide = pas de fiche fidèle) |
| `modele.properties` | version, nombre d'espèces, présence de photos non commerciales |

2436 espèces (909 ajoutées à Iris) et 83 fruits et légumes ; « libre » : 2305 espèces. Réponse = `a · Iris + (1 − a) · tête réapprise`, avec
`a = 0,6 × (part donnée aux espèces d'Iris)^0,3`. Quelques classes d'Iris sans correspondance sûre dans la WCVP sont montrées sans fiche ; cinq (oiseaux, algues) ne sont jamais proposées.

## Cadrages et lieu

La réponse est la moyenne de quatre lectures de la photo : centre, deux plans plus serrés (76 % et 50 %), bord (ou miroir si la photo est carrée). Fruits et légumes : deux lectures.
Si le calcul complet s'annonce plus long que 1,5 s, un premier résultat (centre seul) est montré puis affiné. Sur l'émulateur de GitHub Actions
(x86, sans carte graphique) : 1,3 à 2,2 s pour quatre lectures, 0,4 à 1,2 s pour la première ; jamais mesuré sur un vrai téléphone. Plusieurs photos : moyenne des photos.

Le lieu est **facultatif et désactivé par défaut** : pays choisi, ou position approximative si elle est déjà autorisée ailleurs dans l'appli (l'écran ne la demande jamais).
La position est réduite sur le téléphone à une zone botanique (grille de 0,25°) ; elle n'est ni enregistrée ni envoyée. Le score d'une espèce est multiplié par 0,4 si elle n'est connue
que dans une zone de la même grande région, par 0,1 si elle n'y est pas connue du tout ; par 0,8 et 0,3 si elle est comestible ou introduite dans au moins 40 zones. Jamais par zéro.
L'écran signale les espèces hors de leur zone connue ; une plante toxique que le lieu fait sortir de la liste reste signalée.

Tables écrites par `zones.py` : `zones.tsv`, `regions.tsv`, `pays.tsv` (répartition WCVP, zones WGSRPD) et `grille.bin` (contours WGSRPD, <https://github.com/tdwg/wgsrpd>).

Réglages choisis sur un lot séparé (3 029 photos, 2025 - septembre 2026, autres auteurs). Banc ci-dessous, en % (1re place / 5 premières) ; il a été lu pour plusieurs variantes :

| Réglage | Tout (3 535) | Afrique | Courantes |
|---|---|---|---|
| 1 cadrage | 62,3 / 81,4 | 63,3 / 81,2 | 56,0 / 77,8 |
| 4 cadrages | 66,6 / 84,3 | 67,7 / 85,1 | 60,1 / 81,3 |
| **4 cadrages + position** | **70,9 / 87,4** | 72,7 / 86,9 | 65,8 / 85,8 |
| 4 cadrages + pays | 70,4 / 86,6 | 73,1 / 86,4 | 65,0 / 84,7 |
| Photo carrée (cadre de visée) + position | 70,4 / 87,1 | 71,9 / 86,7 | 65,5 / 85,6 |
| 4 cadrages + mauvais pays, tiré au sort | 64,2 / 84,0 | 68,3 / 84,9 | 61,6 / 83,7 |

Quand la bonne espèce est hors de sa zone connue (22 % du banc), le lieu coûte 3,4 points (67,1 → 63,7). Sans l'adoucissement pour les plantes cultivées, il coûtait plus :
57,9 contre 64,9 sur le lot de réglage. Deux photos d'une même observation au lieu d'une : 60,8 → 66,5 (1 178 observations, 1 cadrage).
Fruits et légumes, deux cadrages : 54,3 → 56,1 (798 photos de contrôle).

## Mode précision

Second avis facultatif d'un grand modèle téléchargé à la demande (BioCLIP 2 et 166 563 noms) : `precision/README.md`.

## Licences

- Iris 9 : Bruno Paiva, <https://huggingface.co/brunopaiva15/iris>, CC BY 4.0. Modifié ici (têtes complétées).
- Photos d'apprentissage ajoutées : iNaturalist, GBIF, Wikimedia Commons, Flickr et Open Images (étiquettes CC BY 4.0). Jamais de photo ND, « tous droits réservés », de licence inconnue
  ou trouvée par Google Images. Les photos ne sont ni dans l'appli ni dans le dépôt. Une ligne par photo (source, identifiant, licence, auteur) : `attributions.tsv.gz`.
  Les auteurs ne figurent pas dans les métadonnées d'Open Images utilisées : retrouvables par identifiant.
- LiteRT : Apache 2.0.

## Réponse à trois niveaux (règle actuelle de l'appli)

1. **Espèce probable** : score ≥ 0,98, espèce non « peu sûre », et au plus 50 % des observations de son genre viennent d'espèces absentes de l'appli (`risques.tsv`, selon le continent).
2. **Genre probable** (« sans doute un Cola, espèce à confirmer ») : somme des scores du genre ≥ 0,95.
3. **Pas sûr** : les espèces les plus proches, sans rien affirmer. C'est toujours le cas des fruits et légumes, de Pl@ntNet et du premier résultat.

Seuils choisis sur le lot de calage, figés (`cd0b5de` de `camera-ml`), puis lus **une fois** sur un troisième lot : 25 686 photos d'autres auteurs, 1 942 espèces connues.
Détail : `niveaux_final.txt`. « Basse » : borne basse de l'intervalle à 95 %.

| Photos | Lieu | Affirmé (espèce + genre) | Juste (basse) |
|---|---|---|---|
| Espèces connues (15 523) | non | 28,1 % (6,7 + 21,4) | **99,54 % (99,3)** |
| | position | 34,7 % (10,3 + 24,4) | **99,54 % (99,3)** |
| Plantes sauvages au hasard, absentes comprises (8 338) | non | 9,6 % | **91,3 % (89,1)** |
| | position | 11,9 % | **92,0 % (90,2)** |
| dont Afrique (486) | non | 9,7 % | 39 sur 47 (69,2) |

72 % des plantes du tirage au hasard sont absentes de l'appli : c'est là que se trouvent presque toutes les erreurs. L'écran prévient qu'une espèce voisine absente peut ressembler.
22 plantes africaines : 166 photos neuves seulement, dont 150 de karité et de néré ; 11 réponses affirmées justes sur 12, trop peu pour conclure.

**Photos refusées** avec un conseil : trop floues (variance du laplacien < 12 sur l'image réduite à 160 px), trop sombres (luminance < 12), trop claires (> 235). Mesuré sur 2 400 photos
dégradées exprès (`qualite.py`) : au-delà, le modèle avait raison au plus une fois sur dix ; aucune photo d'origine n'était refusée.

## Version 3 : photos africaines ajoutées (23 décembre 2026)

`train3.py` : mêmes classes, même ordre et mêmes réglages que la version 2 ; 120 photos douteuses retirées, 621 photos de 15 plantes africaines ajoutées (branche `photos-afrique`).
Seule la tête « toutes les espèces » de `tetes.bin` change. Bonnes réponses sur des photos d'auteurs réservés, quatre lectures de la photo, sans lieu :

| Plante | Ajoutées | 1re place, avant → après | 5 premières, avant → après | Photos |
|---|---|---|---|---|
| Combretum micranthum (kinkeliba) | 110 | 1 → 9 | 7 → 15 | 17 |
| Gymnanthemum amygdalinum (ndolé) | 95 | 8 → 9 | 16 → 17 | 19 |
| Xylopia aethiopica | 20 | 2 → 6 | 9 → 12 | 16 |
| Alstonia boonei | 32 | 1 → 2 | 3 → 3 | 13 |
| Garcinia kola | 15 | 0 → 0 | 3 → 2 | 9 |
| Irvingia gabonensis | 46 | 0 → 0 | 0 → 1 | 9 |
| Milicia excelsa | 36 | 3 → 6 | 5 → 6 | 9 |
| Prunus africana | 35 | 5 → 7 | 6 → 7 | 8 |
| Ricinodendron heudelotii | 7 | 0 → 0 | 0 → 2 | 8 |
| Cola nitida | 56 | 2 → 2 | 6 → 5 | 7 |
| Cola acuminata | 24 | 2 → 1 | 2 → 2 | 3 |
| Pachylobus edulis (safoutier) | 69 | 1 → 0 | 2 → 0 | 3 |
| Aframomum melegueta, Gnetum africanum | 9 et 7 | 0 → 0 | 0 → 0 | 2 et 1 |
| **Toutes** | | **25 → 42** | **59 → 72** | 124 |

Sur les 69 photos « mesure » : 29 → 45 en 1re place. Avec si peu de photos, un chiffre par plante n'est qu'une indication (moins de 5 photos : ne pas conclure). Les 9 plantes notées « ? » le restent.
Non-régression, banc 3 relu avec les mêmes seuils (`niveaux_final.txt`) : espèces connues 71,4 → 71,3 en 1re place ; réponses affirmées justes à 99,59 % (basse 99,4), contre 99,54 (99,3).

## Fiabilité, étape précédente à un seul seuil (lot final lu une seule fois, réglages figés avant : commit `4b6d0ec` de `camera-ml`)

20 799 photos iNaturalist depuis 2025, d'auteurs absents de tout apprentissage et de tout réglage ; lot de calage séparé (20 733 photos). Détail : `fiabilite.txt`.
« Tout-venant » : plantes tirées au hasard sur six continents, espèces inconnues du modèle comprises. « Basse » : borne basse de l'intervalle à 95 %.

« Probable » = score ≥ 0,98, espèce non « peu sûre », photo non écartée par le filtre. Jamais pour les fruits et légumes, Pl@ntNet ou le premier résultat : trop peu mesurés.

| Photos | Lieu | 1re / 5 premières | Dites « probable » | Justes (basse) |
|---|---|---|---|---|
| Espèces connues du modèle (11 761) | non | 71,0 / 87,2 | 15,7 % | 99,46 % (99,00) |
| | position | 74,9 / 90,2 | 19,6 % | 99,35 % (98,93) |
| dont propres à l'Afrique (1 634) | non | 70,3 / 85,6 | 12,6 % | 206 sur 206 (98,23) |
| | position | 72,8 / 88,3 | 16,8 % | 275 sur 275 (98,67) |
| **Tout-venant (7 205)** | non | **19,7 / 23,3** | 5,4 % | **84,3 % (80,3)** |
| | position | 21,2 / 24,3 | 6,8 % | 83,7 % (80,2) |

**Les 99 % ne valent donc que pour les espèces connues.** 73 % des plantes sauvages tirées au hasard sont absentes du modèle, et une espèce voisine absente peut recevoir un score très
élevé. L'écran le dit. Sur le tout-venant, un score < 0,5 vient d'une espèce absente 85 fois sur 100 ; il repère 75 % des absentes et alerte à tort pour 37 % des connues (sans lieu).

Liste : 12 noms au plus, jusqu'à 91 % de masse. Elle contient la bonne espèce connue 90,6 fois sur 100 (longueur médiane 4), 92,5 avec la position (médiane 3). Une liste à 99 % est trop
longue pour servir : sur le lot de calage, médiane 41 noms pour les espèces d'Iris et 251 pour les espèces ajoutées (26 et 124 avec la position) ; à 95 %, 6 et 41 (5 et 16).

Filtre `filtre.bin` (`filtre.py`) : animaux écartés 83,2 %, champignons 86,3 %, plantes écartées à tort 1,0 %. L'ancien critère n'écartait que 5 % des photos sans plante et aucun champignon,
sur le lot de calage. Appris sur 1 961 photos d'animaux et de champignons du lot de calage. **Environ un champignon sur sept n'est pas repéré.**

## Mesure finale de la version 2 (une seule, réglages figés avant ; 1 cadrage, sans lieu)

3 535 photos iNaturalist publiées depuis le 1er octobre 2026, d'auteurs absents de l'apprentissage et des réglages (presque toutes CC BY-NC, utilisées pour mesurer seulement).
Bonne réponse en 1re place / parmi les 5 premières, en %. Une espèce absente d'un modèle compte comme une erreur.

| Banc (photos, espèces) | **Essai (embarqué)** | Libre | Version 1 | Iris 9 seul |
|---|---|---|---|---|
| Afrique (616, 38) | 63,3 / 81,2 | 64,4 / 82,0 | 53,2 / 74,0 | 26,5 / 31,3 |
| Courantes (1042, 54) | 56,0 / 77,8 | 56,6 / 78,4 | 45,5 / 63,2 | 54,2 / 73,5 |
| Tirage d'espèces d'Iris (1877, 111) | 65,5 / 83,5 | 65,6 / 83,4 | 56,4 / 72,5 | 67,1 / 84,7 |
| **Tout** (3535, 203) | 62,3 / 81,4 | 62,7 / 81,7 | 52,6 / 70,0 | 56,2 / 72,1 |

L'essai ne bat **pas** Iris seul sur le tirage d'espèces d'Iris (-1,6 point). « Libre » est très légèrement devant « essai » sur ce banc ; l'essai l'emporte sur les espèces ajoutées,
que ce banc contient peu.

Autres mesures (`mesures.json`, `mesures_libre.json`) :

- espèces de la version 2, auteurs réservés : essai 53,2 / 70,7 % (7088 photos, 344 espèces) ; libre 37,6 / 58,0 % (5339, 211). Ensembles différents, donc pas comparables point par point ;
- espèces ajoutées en version 1, photos de contrôle : 60,6 / 79,5 % (version 1 : 55,4 / 81,9 %, meilleure parmi les 5 premières) ;
- fruits et légumes (734 photos) : 55,3 / 78,2 % ; sur les seuls produits déjà connus (512) : 56,1 / 80,1 % contre 54,3 / 78,9 % ;
- photos sans plante (600) : reconnues comme telles 65,5 fois sur 100 (version 1 : 77 sur un autre lot) ; 5 % reçoivent un score ≥ 0,8.

Seuils : voir « Réponse à trois niveaux ». 

« Peu sûres » : moins de 25 photos d'apprentissage, ou moins de 5 photos de contrôle, ou moins de 25 % de bonnes premières réponses (`prudence.py`). Les deux derniers critères ont été
ajoutés après lecture des mesures ; ils ne changent ni les scores ni le classement.

## Les 22 plantes africaines absentes de la version 1

Contrôle : photos d'auteurs réservés. Moins de 5 photos : non mesurée. Avec 5 à 20 photos, le chiffre reste très imprécis.

| Espèce | Photos de contrôle | Essai : photos apprises | Essai, 1re / 5 premières | Libre : photos apprises | Libre, 1re / 5 premières |
|---|---|---|---|---|---|
| Aframomum melegueta | 2 | 18 | non mesurée | 13 | non mesurée |
| Alstonia boonei | 2 | 33 | non mesurée | 18 | non mesurée |
| Cola acuminata | 12 | 53 | 33,3 / 41,7 | 24 | 0,0 / 16,7 |
| Cola nitida | 29 | 96 | 20,7 / 65,5 | 74 | 27,6 / 55,2 |
| Combretum micranthum | 22 | 84 | 45,5 / 63,6 | 22 | 4,5 / 9,1 |
| Garcinia kola | 2 | 28 | non mesurée | 26 | non mesurée |
| Gnetum africanum | 3 | 23 | non mesurée | 15 | non mesurée |
| Irvingia gabonensis | 5 | 25 | 0,0 / 0,0 | 25 | 0,0 / 0,0 |
| Milicia excelsa | 61 | 90 | 27,9 / 50,8 | 46 | 3,3 / 13,1 |
| Monodora myristica | 16 | 71 | 68,8 / 87,5 | 39 | 43,8 / 56,2 |
| Newbouldia laevis | 22 | 59 | 63,6 / 72,7 | 18 | 31,8 / 50,0 |
| Pachylobus edulis | 18 | 82 | 55,6 / 77,8 | 58 | 16,7 / 55,6 |
| Parkia biglobosa | 50 | 161 | 54,0 / 80,0 | 103 | 44,0 / 74,0 |
| Prunus africana | 50 | 89 | 12,0 / 46,0 | 41 | 6,0 / 18,0 |
| Rauvolfia vomitoria | 21 | 63 | 76,2 / 95,2 | 17 | 14,3 / 57,1 |
| Ricinodendron heudelotii | 2 | 17 | non mesurée | 10 | non mesurée |
| Solanum aethiopicum | 52 | 170 | 67,3 / 86,5 | 116 | 55,8 / 76,9 |
| Solanum macrocarpon | 28 | 92 | 71,4 / 92,9 | 25 | 35,7 / 64,3 |
| Strophanthus gratus | 34 | 140 | 88,2 / 88,2 | 82 | 88,2 / 88,2 |
| Tabernanthe iboga | 8 | 29 | 12,5 / 12,5 | 12 | 0,0 / 0,0 |
| Vitellaria paradoxa | 37 | 222 | 59,5 / 64,9 | 161 | 51,4 / 70,3 |
| Xylopia aethiopica | 14 | 40 | 42,9 / 85,7 | 22 | 14,3 / 35,7 |

Produits ajoutés : aubergine africaine, betterave, haricots secs, kaki, pistache, poireau, ramboutan. Écartés (moins de 5 photos de contrôle ou moins de 50 % dans les 5 premières) : safou, noix de kola,
manioc (racine), taro, navet.

## Refaire le modèle

`v2.py` (comptes, listes, vecteurs, licences) → `train2.py libre|essai` (têtes, mesures) → `export2.py` (fichiers de l'appli) → `prudence.py` (espèces peu sûres) → `zones.py` (lieu).
`fiable.py` (lots de calage, final et banc 3) → `filtre.py` → `frequences.py`, `risques.py` → `niveaux_final.py` (trois niveaux). `produce_filter.py` : tri des photos de produits.
Exécuté dans GitHub Actions sur la branche `camera-ml` ; vecteurs sur `camera-ml-vec-*` et `camera-ml-v2-*`, modèles sur `camera-ml-v2-modele-essai` et `camera-ml-v2-modele-libre`.
Version 1 (comparaison des modèles publics, `evaluate.py`, `features.py`, `produits.py`, `train.py`, `export.py`) : voir l'historique de ce fichier.
`plantnet_check.py` : essai ponctuel de la clé (workflow manuel).
