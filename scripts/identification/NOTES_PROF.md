# Notes de travail : BioCLIP 2 comme professeur (branche camera-ml, pas pour main)

État (23 déc. 2026)
- `identification-prof.yml` (fini, run 51229852715) : vecteurs des lots réglage / banc / v2 récentes -> branche `camera-ml-prof`.
- `identification-prof-t.yml` (run 51235109867, 12 lots reprenables) : vecteurs du professeur sur les photos d'apprentissage -> `camera-ml-prof-t0..11`. Relancer = modifier `prof_t.trigger`.
- `prof_mesure.py` : étape A(1) et C, résultats dans `prof_mesure.txt`. `prof_tete.py` : étape A(2), à lancer quand les 12 lots sont là.
- Étape B (distillation) : PAS lancée, attend l'accord du coordinateur.

Fuite : TreeOfLife-200M = instantané GBIF du 1er mai 2024, EOL août 2024. Toutes les photos mesurées sont publiées après le 1er sept. 2024 (banc : après le 1er oct. 2026).
Réglages choisis sur « reglage » (2025 - sept. 2026, autres auteurs) ; le banc a été lu pour plusieurs variantes : il faudra un banc neuf avant une livraison de l'étape B.

Licences : poids BioCLIP 2 MIT ; images d'entraînement de CC0 à CC BY-NC-SA, FathomNet en CC BY-NC-ND.
iNaturalist, conditions d'utilisation, article 7 : pas d'entraînement de modèle à des fins commerciales avec ses données. Concerne aussi le modèle « libre » : à clarifier avant le Play Store.
