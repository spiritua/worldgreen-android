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

Aucune donnée de nutrition, de chimie ou de médecine traditionnelle n'est déduite ni inventée pour les
espèces du catalogue : seules les fiches enrichies (vérifiées) en contiennent.
