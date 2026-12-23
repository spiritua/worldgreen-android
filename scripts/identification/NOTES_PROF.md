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

Résultats (détail : `prof_mesure.txt`, `prof_tete_essai.txt`, `prof_tete_libre.txt`)
- A : banc 62,3/81,4 (actuel) ; 85,1/96,4 (BioCLIP 2, noms seuls) ; 88,5/96,5 (tête apprise + noms, « essai »), 10 lots d'apprentissage sur 12 (57 719 photos ; lots 3 et 7 encore en cours à la mesure).
- C (banc) : 4 cadrages 66,6 ; géographie 0,1/0,4 66,7 ; les deux 70,9 ; 2 photos au lieu d'une 60,8 -> 66,5 (1 178 observations).
- Élève sur tronc Iris gelé (`prof_eleve_gele.py`, 5 lots) : +2,7 points au mieux. Il faut donc réapprendre un tronc pour l'étape B.
- Vitesse : 0,5 à 0,7 s/photo pour le professeur ; MobileNetV4 medium 22,8 photos/s à l'apprentissage, small 81,6 (calcul seul, une machine Actions).
Suite proposée : livrer C dans l'appli ; B seulement après accord, par paliers.
