# Tête BioCLIP 2 (« professeur »), en réels
- **`prof_tete_v4.npz` : à utiliser.** Même format, mêmes classes, même ordre que v3. Apprise sans 6 photos sans plante visible (regardées une à une) et sans 9 photos d'iboga de deux auteurs, gardées pour la mesure. Score égal à v3 à une photo près (69 contre 70 bonnes premières réponses sur 124). sha256 `70da512e51470b889388273f36bb42a0c9612f071b5d768e079898dc50043cd2`. Modèle d'ESSAI, non commercial : ne pas publier (Play Store, publicité) sans l'accord d'iNaturalist ou un avis juridique. Mesure : `mesure_v4.txt` (avant = v2, après = v4).
- `prof_tete_v3.npz` : réapprise le 23 déc. 2026 avec les photos africaines (601 ajoutées dont 10 sans licence libre, exclusions retirées). Modèle d'ESSAI, non commercial.
- `v2_prof_tete.npz` : la précédente. Mêmes classes, même ordre, mêmes noms.
- Clés : `w` (768 x classes), `b`, `used` (classes actives), `z` et `rc` (vecteurs des noms et leur classe).
- Score = softmax( max(log softmax(x·w + b), −20,72) + 120 × cosinus au meilleur nom de la classe ), x normalisé.
- Mesure avant / après : `mesure_v3.txt`. Code : `scripts/identification/prof_final.py` de `camera-ml`.
