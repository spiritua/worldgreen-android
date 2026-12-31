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

## Photos des plantes et des aliments (précalculées, chargées directement depuis les CDN)

Les adresses des photos, leur auteur et leur licence sont **calculés à la construction des catalogues**
(GitHub Actions) et enregistrés dans les bases. L'appli charge les vignettes directement (Coil 3, jusqu'à
16 téléchargements simultanés par serveur, cache disque de 300 Mo, préchargement des lignes proches de
l'écran) : aucune requête d'API par espèce dans les listes. Seules les licences **CC0, domaine public,
CC BY, CC BY-SA, CC BY-NC, CC BY-NC-SA** sont gardées (jamais « ND » ni « tous droits réservés »), et
uniquement avec un auteur connu ; le crédit (auteur, licence, source, lien vers la page de la photo) est
affiché sur la fiche, sous la grande photo et dans la section « Crédits photo ».

### Plantes (workflow `.github/workflows/photos.yml`, résultats dans la branche `photos-data`)

1. **iNaturalist Open Data** (AWS Open Data, bucket public `inaturalist-open-data`,
   https://github.com/inaturalist/inaturalist-open-data) — fichiers mensuels `taxa`, `observations`,
   `photos`, `observers` (lus en flux, `scripts/inat_photos.py`). Taxon relié à l'espèce WCVP par nom
   scientifique exact (nom accepté, ou synonyme WCVP non ambigu). Observations de qualité « research »
   d'abord (sinon autres qualités), observateurs variés ; 1 photo principale + jusqu'à 4. Licence propre à
   chaque photo (colonne `license`), auteur = nom de l'observateur (à défaut son identifiant), attribution
   au format iNaturalist : « (c) auteur, some rights reserved (CC BY-NC) » / « auteur, no rights reserved (CC0) ».
   Images : `https://inaturalist-open-data.s3.amazonaws.com/photos/<photo_id>/{small|large}.<ext>`,
   page : `https://www.inaturalist.org/photos/<photo_id>`.
2. Pour les espèces encore sans photo (`scripts/photo_complements.py`, incrémental sur plusieurs passages) :
   - **Wikidata** — image (P18) de l'élément dont le nom de taxon (P225) est le nom accepté ou un synonyme
     (service SPARQL, données CC0) ; fichier sur **Wikimedia Commons**, auteur et licence lus dans
     `extmetadata` (Artist, LicenseShortName).
   - **Wikimedia Commons** — catégorie « Category:<nom scientifique> » : photos d'abord ; à défaut une
     illustration botanique ancienne ou une planche d'herbier, signalée comme telle sur la fiche.
   - **GBIF** — images d'occurrences (`api.gbif.org/v1/occurrence/search`, mediaType=StillImage),
     licence du média (CC0, CC BY, CC BY-NC) et auteur (creator / rightsHolder / recordedBy) ; images servies par
     le cache d'images de GBIF, page : `https://www.gbif.org/occurrence/<clé>`.
   La source de chaque photo est enregistrée (colonne `src` de la table `photo` du catalogue).
3. En dernier recours seulement, pour une espèce sans aucune photo précalculée, la **fiche** (jamais les
   listes) interroge encore l'API iNaturalist puis Wikipédia (une requête à la fois, ≥ 1,1 s d'écart).

### Aliments du catalogue (`scripts/aliments_fr/photos.txt`, `photos_credits.tsv`)

Liste blanche : un aliment n'a de photo que si une règle de `photos.txt` relie son nom à une image de Wikimedia
Commons **regardée une à une** (fichiers, auteurs et licences dans `photos_credits.tsv`) ou à la photo embarquée
d'une fiche vérifiée. Les images trouvées automatiquement (`build_aliments.py --thumbs`) ne servent plus et l'appli
ne cherche plus de photo sur Wikipédia. Sans règle : illustration neutre. La photo montre l'aliment ou sa plante,
parfois dans un autre état que la fiche. Colonnes `photo_thumb`, `photo_url`, `photo_author`, `photo_license`,
`photo_page` de la base. Une photo n'est jamais un moyen d'identifier une plante ou un champignon à cueillir.

Toutes les requêtes envoient le User-Agent `WorldGreen/1.0 (github.com/spiritua/worldgreen-android)`.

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
  manioc, taro…) séparés des légumes, algues dans « Autres ». Libellé anglais officiel gardé ; nom français : voir ci-dessous.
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
- **Noms français des aliments USDA** (`scripts/aliments_finition.py`, glossaire relu dans `scripts/aliments_fr/`) : traduction
  WorldGreen, non officielle, dans le style de Ciqual. Le libellé USDA reste dans `name_en`, sur la fiche et dans la recherche.
  Contrôles : tout est traduit, pas de mot anglais oublié, pas deux aliments différents sous le même nom, valeurs inchangées.
- **Même aliment dans plusieurs tables** : regroupé à l'affichage (table `food_group`, liste `scripts/aliments_fr/regroupements.txt`,
  choisie à la main, même état seulement). Aucune valeur supprimée ni moyennée : la source se choisit sur la fiche, et les
  classements prennent les valeurs d'une seule table, indiquée sous le nom.
- **Photos** (`scripts/aliments_fr/photos.txt`) : images contrôlées à l'œil, les fiches d'un même aliment partagent la leur, crédits gardés.
- Les 12 fiches enrichies (rédigées et vérifiées pour l'appli) restent en tête de la vue Aliments.

Aucune donnée de nutrition, de chimie ou de médecine traditionnelle n'est déduite ni inventée pour les
espèces du catalogue : seules les fiches enrichies (vérifiées) en contiennent.

## Carte : localisation connue

- **Zones botaniques** (hors ligne) : colonnes `native` et `introduced` du catalogue, WCVP (Kew, CC BY 4.0), régions WGSRPD
  niveau 3. « Introduite » regroupe naturalisation et culture : la WCVP ne les distingue pas.
- **Observations** (en ligne) : GBIF.org, `v1/species/match` (correspondance exacte seulement), `v1/occurrence/search`,
  `v2/map/occurrence/density` (hexagones). Clés du GBIF Backbone. Licences acceptées : CC0 1.0, CC BY 4.0, CC BY-NC 4.0 ;
  toute autre licence, ou une licence inconnue, écarte l'observation. Licence et jeu de données affichés pour chacune.
  Les données CC BY-NC excluent l'usage commercial : aucune publicité sur la carte.
- **Statut de conservation** : catégorie UICN renvoyée par GBIF, fiches de l'appli, annexes CITES du 5 mars 2026
  (genres et familles à risque de cueillette). Espèce non évaluée ou DD : position publiée, non floutée.
- **Plantes interdites** : arrêté français du 22 février 1990 (stupéfiants), fiches de l'appli, et par prudence des espèces
  contrôlées ailleurs (liste commentée dans `domain/LocationGuard.kt`).
- **Fond de carte** : © les contributeurs d'OpenStreetMap (ODbL), serveur standard, sans préchargement.

## Reconnaissance par photo (modèle embarqué)

- Iris 9 (Bruno Paiva, CC BY 4.0) complété par WorldGreen ; photos d'apprentissage : iNaturalist, GBIF, Wikimedia Commons, Flickr, Open Images.
  Source, identifiant, licence et auteur de chaque photo : `scripts/identification/attributions.tsv.gz`. Aucune photo n'est embarquée ni publiée ici.
- **Modèle d'essai, non commercial : ne pas publier (Play Store, publicité) sans l'accord d'iNaturalist ou un avis juridique** : 101 620 des 123 725 photos apprises viennent d'iNaturalist, dont 12 754 en CC BY-NC ou CC BY-NC-SA, et Iris 9 a
  lui-même appris sur iNaturalist. Les conditions d'iNaturalist (https://www.inaturalist.org/terms, article 7) interdisent d'entraîner une IA à des fins
  commerciales avec ses données. Le modèle « libre » (sans photo NC) est concerné de la même façon. Détail : `scripts/identification/README.md`.
- 10 photos de deux sites sans licence libre (congotrees.rbge.org.uk, blogs.reading.ac.uk) ont servi à l'apprentissage au titre de la fouille de données (art. L122-5-3 CPI) :
  modèle embarqué seulement (la tête du mode précision ne les contient plus depuis `precision-2`), à retirer avant toute publication.
- Lieu facultatif : répartition WCVP (Kew, CC BY 4.0) et contours WGSRPD (TDWG, https://github.com/tdwg/wgsrpd ; licence non précisée dans ce dépôt).
- Mode précision (pack facultatif, releases `precision-1` et `precision-2`) : BioCLIP 2, Imageomics Institute, licence MIT ; noms et répartition WCVP (Kew, CC BY 4.0). Têtes apprises sur des photos Creative Commons ou du domaine public, dont certaines non commerciales
  (elles aussi dans `attributions.tsv.gz`). Modèle d'essai, non commercial. Détail : `scripts/identification/precision/`.
