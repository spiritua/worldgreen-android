# Identification par photo : modèle embarqué (version 2, essai)

Reconnaissance **sur le téléphone, sans réseau** : `app/src/main/assets/identification/` (≈ 10 Mo) + moteur LiteRT 1.4.1 (≈ 6,9 Mo pour les deux ABI ARM).

> **À remplacer ou à faire valider avant le Play Store.** Le modèle embarqué (« essai ») a appris en partie sur des photos CC BY-NC et CC BY-NC-SA
> (12 260 sur 123 544). Le modèle « libre » (CC0, CC BY, CC BY-SA seulement) est prêt : copier `assets/` de la branche `camera-ml-v2-modele-libre` dans
> `app/src/main/assets/identification/`, son `attributions.tsv.gz` ici, et revoir les textes `idn_credit_local_plant`.

| Fichier | Contenu |
|---|---|
| `tronc.tflite` | tronc d'**Iris 9** (MobileNetV3-Large, float16, 960 valeurs en sortie), sans sa dernière couche |
| `tetes.bin` | trois têtes linéaires sur 8 bits : Iris d'origine (1 569 sorties) ; toutes les espèces + « pas une plante » ; fruits et légumes + « autre » |
| `plantes.tsv` | classe → nom accepté WCVP ; « ? » en 3e colonne = espèce « peu sûre », jamais annoncée « probable » |
| `aliments.tsv` | produit → espèce et fiche aliment (vide = pas de fiche fidèle) |
| `modele.properties` | version, nombre d'espèces, présence de photos non commerciales |

2436 espèces (909 ajoutées à Iris) et 83 fruits et légumes ; « libre » : 2305 espèces. Réponse = `a · Iris + (1 − a) · tête réapprise`, avec
`a = 0,6 × (part donnée aux espèces d'Iris)^0,3`. Quelques classes d'Iris sans correspondance sûre dans la WCVP sont montrées sans fiche ; cinq (oiseaux, algues) ne sont jamais proposées.

## Licences

- Iris 9 : Bruno Paiva, <https://huggingface.co/brunopaiva15/iris>, CC BY 4.0. Modifié ici (têtes complétées).
- Photos d'apprentissage ajoutées : iNaturalist, GBIF, Wikimedia Commons, Flickr et Open Images (étiquettes CC BY 4.0). Jamais de photo ND, « tous droits réservés », de licence inconnue
  ou trouvée par Google Images. Les photos ne sont ni dans l'appli ni dans le dépôt. Une ligne par photo (source, identifiant, licence, auteur) : `attributions.tsv.gz`.
  Les auteurs ne figurent pas dans les métadonnées d'Open Images utilisées : retrouvables par identifiant.
- LiteRT : Apache 2.0.

## Mesure finale (une seule, réglages figés avant)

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

Seuils : ≥ 0,80 → « probable » (93,7 % de bonnes réponses sur le banc, 43,7 % des photos) ; ≥ 0,50 → « possible » (82,1 % ; 65,9 %) ; en dessous « Identification incertaine ».
Une plante absente du modèle peut recevoir un score élevé : non mesuré.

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

`v2.py` (comptes, listes, vecteurs, licences) → `train2.py libre|essai` (têtes, mesures) → `export2.py` (fichiers de l'appli) → `prudence.py` (espèces peu sûres). `produce_filter.py` : tri des photos de produits.
Exécuté dans GitHub Actions sur la branche `camera-ml` ; vecteurs sur `camera-ml-vec-*` et `camera-ml-v2-*`, modèles sur `camera-ml-v2-modele-essai` et `camera-ml-v2-modele-libre`.
Version 1 (comparaison des modèles publics, `evaluate.py`, `features.py`, `produits.py`, `train.py`, `export.py`) : voir l'historique de ce fichier.
`plantnet_check.py` : essai ponctuel de la clé (workflow manuel).
