# Tête BioCLIP 2 (« professeur »), en réels
- `prof_tete_v3.npz` : réapprise le 23 déc. 2026 avec les photos africaines (601 ajoutées dont 10 sans licence libre, exclusions retirées). Modèle d'ESSAI, non commercial.
- `v2_prof_tete.npz` : la précédente. Mêmes classes, même ordre, mêmes noms.
- Clés : `w` (768 x classes), `b`, `used` (classes actives), `z` et `rc` (vecteurs des noms et leur classe).
- Score = softmax( max(log softmax(x·w + b), −20,72) + 120 × cosinus au meilleur nom de la classe ), x normalisé.
- Mesure avant / après : `mesure_v3.txt`. Code : `scripts/identification/prof_final.py` de `camera-ml`.
