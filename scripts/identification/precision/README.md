# Mode précision (à l'essai, facultatif)

Grand modèle téléchargé une fois (383 Mo, release `precision-1`), puis utilisé sans réseau. Il donne un second avis après le résultat rapide.

> **Modèle d'essai, non commercial : ne pas publier (Play Store, publicité)**, pour les mêmes raisons que le modèle embarqué (`../README.md`).

| Fichier | Contenu |
|---|---|
| `tour.tflite` (308 Mo) | tour image de BioCLIP 2 (ViT-L/14, MIT), poids sur 8 bits, une échelle par ligne ; vecteur de 768 valeurs |
| `noms.bin` (73 Mo) | 166 563 noms d'espèces (les 2 436 apprises et toutes celles qui ont une photo iNaturalist au catalogue), 384 axes sur 8 bits, zones WCVP, règle de partage |
| `tete.bin` (1,9 Mo) | tête linéaire des 2 436 espèces (`prof_tete_v3` + 60 × vecteur du nom), part du modèle embarqué (0,3), température, seuils, filtre plante / animal / champignon |

Empreintes et adresses : `app/src/main/assets/precision/pack.tsv`. Un fichier différent est refusé. Licence, crédits : `LICENCE_BIOCLIP2.txt`, `CREDITS.txt`.

## Calcul

1. Carré central, 224 px, vecteur de l'image. 2. Tête + noms + 0,3 × log(modèle embarqué), température 1,2, puis lieu. 3. Les autres noms du catalogue
sont classés par ressemblance et par zone. 4. Une régression logistique (écart entre le meilleur nom appris et le meilleur nom non appris, scores) partage la réponse entre les deux groupes.
Une espèce reconnue par son seul nom n'est jamais dite « probable ».

## Mesure (lot final de `camera-ml-fiable`, lu une fois le 23 déc. 2026, réglages figés avant : `reglages_figes.json`)

Bonne réponse en 1re place / parmi les 5 premières, en % ; intervalle à 95 % par auteur. Vecteurs calculés par le fichier publié.

| Photos | Lieu | Modèle embarqué | Mode précision |
|---|---|---|---|
| Espèces connues (11 761) | sans | 70,8 / 87,2 | 91,3 [90,8 ; 91,8] / 98,3 |
| | position | 74,9 / 90,2 | **92,2 [91,8 ; 92,7] / 98,7** |
| dont propres à l'Afrique (1 634) | position | 73,1 / 88,4 | 93,1 [91,7 ; 94,3] / 98,4 |
| Plantes sauvages au hasard (7 205) | sans | 19,6 / 23,3 | 65,0 [63,9 ; 66,1] / 84,0 |
| | position | 21,2 / 24,3 | **70,4 [69,2 ; 71,3] / 88,3** |
| dont hors des 2 436 (5 276) | position | 0 / 0 | 61,0 [59,6 ; 62,3] / 84,5 |
| dont Afrique (570) | position | 20,4 / 22,3 | 65,1 [61,0 ; 69,1] / 88,4 |

Réponses affirmées (position) : espèces connues, espèce 31,5 % des photos (juste 99,78 %), genre 50,9 % (99,35 %) ; plantes au hasard, espèce 11,5 % (99,40 %), genre 38,2 % (98,36 %).
Avec ce seuil du pack (0,9701), le genre affirmé sur des plantes au hasard reste sous 99 %. L'appli applique donc 0,9925 (`Precision.kt`), choisi sur le calage : 99,4 à 99,6 % de genres justes
sur les plantes au hasard (21 à 25 % des photos), 99,9 % sur les connues (40 à 41 %). Ce nouveau seuil n'a pas été vérifié sur un lot jamais vu.
Photos sans plante : animaux écartés 96,9 %, champignons 96,8 % ; plantes écartées à tort 0,35 %.
Les 22 plantes africaines ajoutées ne figurent pas dans ce lot (leurs photos ont servi ailleurs).

## BioCLIP 2 a-t-il vu ces photos ?

Non : TreeOfLife-200M vient de l'instantané GBIF du 1er mai 2024 (DOI 10.15468/dl.bfv433) et d'EOL (août 2024) ; toutes nos photos de test ont été mises en ligne depuis le 1er janvier 2025.
Effet de mémoire recherché quand même (`controle_dates.py`) : noms seuls, 2 010 espèces communes, 88,0 % sur des photos d'avant mai 2024 contre 88,4 % sur des récentes, écart -0,3 [-1,1 ; +0,4].
Les zones viennent de la WCVP (listes de Kew), pas des observations GBIF ou iNaturalist. Sur le calage, les espèces hors tête passent de 63,5 % à 53,4 % (204 photos, [46 ; 60]) pour les photos d'octobre à décembre 2026 : à surveiller.

## Écart entre Python et l'appli (émulateur x86, 200 photos du calage, sans lieu)

Même première réponse : 197 sur 200 pour la tête, 192 sur 200 avec tous les noms ; écart moyen de score 0,015 et 0,017. Le modèle embarqué seul a le même écart (192 sur 200) : la lecture des JPEG diffère.
Temps par photo sur l'émulateur : 2,6 s lors de cet essai, mais 18 à 51 s lors de deux autres (deux cœurs ; au dernier, processeur virtuel sans les instructions AVX2). Ces durées ne disent rien d'un vrai téléphone, où rien n'a été mesuré :
l'appli affiche son propre temps par photo. Mémoire de l'appli : 121 Mo avant, 873 Mo modèle chargé (fichier lu en place compris), 273 Mo après libération.

## Choix (mesurés sur le calage)

- Moteur : LiteRT (déjà dans l'appli, rien à ajouter). Cosinus avec le modèle d'origine 0,9988, contre 0,9921 pour ONNX dynamique et 0,9996 pour MatMulNBits, 2 à 3 fois plus lent.
  Serveur ARM : 0,67 s par photo avec un cœur, 0,19 s avec quatre ; 327 Mo de mémoire propre, plus le fichier lu en place. Jamais mesuré sur un vrai téléphone.
- Vocabulaire, plantes au hasard, 1re place avec position : 2 436 noms 24,6 ; 20 000 : 52,3 ; 100 000 : 69,5 ; 166 000 : 73,9 ; catalogue complet : 73,2 (au prix de 0,8 point sur les connues).
- Compression, à 0,3 point de perte sur les connues : 768 valeurs 70,8 ; **384 : 70,3** ; 256 : 68,6 ; 192 : 68,3 ; 128 : 66,1 ; 4 bits : 64,5.

## Refaire

Branche `precision` (workflows `precision-*.yml`) : `exporter.py` (tour), `lire.py` (vecteurs des lots), `noms_catalogue.py` (vecteurs des noms), `tete.py regler`, `noms_bin.py construire` puis `final`.
Changer `tetes.bin` (têtes « plantes ») ou la tête du mode précision oblige à refaire le calage et le pack.
