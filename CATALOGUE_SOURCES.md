# Sources du catalogue mondial des plantes

WorldGreen embarque un catalogue de **toutes les espèces de plantes vasculaires acceptées**
(≈ 350 000 espèces), en plus des fiches enrichies rédigées pour l'appli.

## Liste de référence : World Checklist of Vascular Plants (WCVP)

- Éditeur : Royal Botanic Gardens, Kew — https://powo.science.kew.org / https://wcvp.science.kew.org
- Fichier : `wcvp.zip` (wcvp_names.csv + wcvp_distribution.csv), https://sftp.kew.org/pub/data-repositories/WCVP/
- Licence : **Creative Commons Attribution 4.0 (CC BY 4.0)**
- Citation : Govaerts R., Nic Lughadha E., Black N., Turner R. & Paton A. (2021).
  *The World Checklist of Vascular Plants, a continuously updated resource for exploring global plant diversity.*
  Scientific Data 8: 215. https://doi.org/10.1038/s41597-021-00997-6
- Données extraites : nom scientifique, auteur, famille, genre, année de première publication, identifiants
  WCVP / IPNI, forme de vie et climat (tels que fournis, en anglais), répartition native et introduite par
  zone WGSRPD niveau 3, jusqu'à 5 synonymes par espèce. Seules les espèces au statut « Accepted » sont gardées.
- Modifications : sélection des colonnes, normalisation pour la recherche (minuscules, sans accents),
  conversion en SQLite compressé (`scripts/build_catalogue.py`, workflow `.github/workflows/catalogue.yml`).
  La version et la date du fichier sont enregistrées dans la table `meta` du catalogue et dans
  `app/src/main/assets/catalogue/catalogue.properties`.

## Zones géographiques : WGSRPD (TDWG)

- *World Geographical Scheme for Recording Plant Distributions*, 2e édition (Brummitt, 2001), TDWG —
  https://github.com/tdwg/wgsrpd (codes et noms anglais des 369 zones de niveau 3).
- Noms français : traduction propre à WorldGreen (`scripts/wgsrpd_l3.tsv`).

## Enrichissement en ligne (facultatif, à la demande, mis en cache sur le téléphone)

- Résumé et photo : API REST de Wikipédia (fr, puis en) — textes sous licence **CC BY-SA 4.0** ;
  le crédit et le lien vers l'article sont affichés sur la fiche.
- Auteur et licence de la photo : métadonnées Wikimedia Commons (affichées sous la photo).
- Noms vernaculaires : Wikidata, propriété P1843 (données **CC0**).
- Toutes les requêtes envoient le User-Agent `WorldGreen/1.0 (github.com/spiritua/worldgreen-android)`
  (politique User-Agent de Wikimedia).

## Photos des plantes et des aliments (en ligne, mises en cache)

1. **iNaturalist** (plantes, en premier) — API `https://api.inaturalist.org/v1/taxa?q=<nom scientifique>&rank=species` :
   le taxon n'est retenu que si son nom, ou le terme reconnu (synonyme), est exactement le nom scientifique.
   Photo par défaut (`default_photo`) puis photos du taxon (`/v1/taxa/<id>` → `taxon_photos`) pour la galerie.
   Seules les photos sous licence **CC0, CC BY, CC BY-SA, CC BY-NC, CC BY-NC-SA** sont affichées
   (les « tous droits réservés » et les variantes « ND » sont écartées) ; l'attribution fournie par
   iNaturalist (`attribution`, ex. « (c) auteur, some rights reserved (CC BY-NC) ») est toujours affichée,
   avec un lien vers la page de la photo. Vignettes : taille `small`, fiche : taille `large`.
   Respect des limites : une seule requête à la fois, espacées d'au moins 1,1 s (file d'attente ; une
   vignette sortie de l'écran quitte la file), résultats gardés sur le téléphone 6 semaines (1 semaine si rien).
2. **Wikipédia / Wikimedia Commons** (repli pour les plantes ; source des photos d'aliments du catalogue) —
   image principale libre de l'article anglais (`prop=pageimages&pilicense=free`), recherchée par le nom
   scientifique (plantes) ou par le libellé anglais simplifié de l'aliment (colonne `wiki` de la base), puis
   auteur et licence lus sur Commons (`extmetadata`). Sans licence connue, la photo n'est pas affichée.
   Pour un aliment, la photo illustre l'aliment ou la plante et peut montrer un autre état que la fiche
   (mention affichée sur la fiche).
- Les images sont chargées par Coil 3 (cache disque de 200 Mo).

## Catalogue complet des aliments végétaux

Construit par `scripts/build_aliments.py` (workflow `.github/workflows/aliments.yml`), base SQLite compressée
dans `app/src/main/assets/aliments_catalogue/` (`aliments.db.gz` + `aliments.properties`).

### USDA FoodData Central (États-Unis)

- Éditeur : U.S. Department of Agriculture, Agricultural Research Service — https://fdc.nal.usda.gov/
- Fichiers : *SR Legacy* (`FoodData_Central_sr_legacy_food_csv_2018-04.zip`) et *Foundation Foods* (dernière
  version publiée sur https://fdc.nal.usda.gov/download-datasets, version enregistrée dans la table `source`).
- Licence : **CC0 1.0** (domaine public). Citation : U.S. Department of Agriculture, Agricultural Research
  Service. FoodData Central.
- Données gardées : catégories USDA *Fruits and Fruit Juices*, *Vegetables and Vegetable Products*,
  *Nut and Seed Products*, *Legumes and Legume Products*, *Cereal Grains and Pasta*, *Spices and Herbs* ;
  préparations contenant un ingrédient animal (lait, beurre, fromage, œuf, viande, poisson, miel…) exclues ;
  champignons à part (catégorie « Champignons »), tubercules (pomme de terre, patate douce, igname,
  manioc, taro…) séparés des légumes, algues dans « Autres ». Libellé anglais officiel (pas de traduction).
- Nutriments : énergie (Energy kcal ; à défaut Atwater spécifique puis général pour les Foundation Foods),
  eau, protéines, glucides (by difference ; à défaut by summation), sucres totaux, fibres, lipides, AG saturés,
  mono- et polyinsaturés, Ca, Fe, Mg, P, K, Na, Zn, vitamine C, vitamine A (RAE, µg), B1, B2, B3, B6,
  folates totaux, vitamine E (alpha-tocophérol), vitamine K (phylloquinone). Les unités sont vérifiées.
- Chaque fiche garde l'identifiant FDC (et le numéro NDB pour SR Legacy) et renvoie à sa page FoodData Central.

### ANSES-CIQUAL 2020 (France)

- Éditeur : Anses — https://ciqual.anses.fr/ ; fichier XML `XML_2020_07_07.zip` téléchargé depuis le dépôt
  officiel de l'ANSES sur Zenodo (https://doi.org/10.5281/zenodo.4770600, **CC BY 4.0**) ; la même table est
  référencée sur data.gouv.fr sous **Licence Ouverte Etalab**. Les liens directs historiques du site Ciqual
  ne répondent plus (404) depuis la mise en ligne de la nouvelle version de la table (novembre 2025),
  qui n'est pas encore intégrée.
- Citation : Anses. 2020. Table de composition nutritionnelle des aliments Ciqual.
- Données gardées : sous-groupes « légumes », « pommes de terre et autres tubercules », « légumineuses »,
  « fruits », « fruits à coque et graines oléagineuses », « pâtes, riz et céréales », épices et herbes ;
  mêmes exclusions (ingrédients animaux) ; noms français et anglais officiels.
- Nutriments : énergie (règlement UE 1169/2011, kcal ; à défaut, valeur Ciqual « N × facteur de Jones,
  avec fibres », kcal — la moitié des fiches végétales n'ont que celle-ci), eau, protéines (N × facteur de Jones ; à défaut
  N × 6,25), glucides, sucres, fibres, lipides, AG saturés / mono / poly, Ca, Fe, Mg, P, K, Na, Zn,
  vitamines C, B1, B2, B3, B6, B9 (folates totaux), E, K1. Les teneurs « traces », « < seuil » ou « - » restent
  vides. La vitamine A n'est pas fournie en équivalents par la table (rétinol et bêta-carotène séparés) :
  le champ reste vide (aucun recalcul).

### Règles communes

- L'état (cru, cuit, séché, en conserve, surgelé, jus, farine/transformé, autre préparation) est déduit du
  libellé officiel et affiché sur la fiche ; aucune valeur n'est calculée, complétée ou inventée.
- Source, code aliment et licence sont gardés pour chaque fiche (table `food` : `src`, `code`, `ndb` ;
  table `source` : titre, URL, licence, version, citation).
- Recherche sans accents : colonne `norm` (noms FR + EN normalisés), index `food_norm`.
- Les 12 fiches enrichies (rédigées et vérifiées pour l'appli) restent en tête de la vue Aliments.

Aucune donnée de nutrition, de chimie ou de médecine traditionnelle n'est déduite ni inventée pour les
espèces du catalogue : seules les fiches enrichies (vérifiées) en contiennent.
