# Identification par photo : modèle embarqué

Reconnaissance **sur le téléphone, sans réseau** : `app/src/main/assets/identification/` (≈ 8,1 Mo) + moteur LiteRT 1.4.1 (≈ 6,9 Mo pour les deux ABI ARM).

| Fichier | Contenu |
|---|---|
| `tronc.tflite` | tronc d'**Iris 9** (MobileNetV3-Large, float16, 960 valeurs en sortie), sans sa dernière couche |
| `tetes.bin` | deux têtes linéaires sur 8 bits : plantes (1 569 sorties d'Iris + 520 espèces ajoutées + « pas une plante ») ; fruits et légumes (76 + « autre ») |
| `plantes.tsv`, `aliments.tsv` | classe → nom accepté WCVP ; produit → espèce et fiche aliment (vide = pas de fiche fidèle) |

2 047 espèces et 76 fruits et légumes. 33 classes d'Iris n'ont pas de correspondance sûre dans la WCVP (hybrides horticoles…) : le nom est montré sans fiche.
Cinq d'entre elles (oiseaux, algues) ne sont jamais proposées.

## Licences

- Iris 9 : Bruno Paiva, <https://huggingface.co/brunopaiva15/iris>, CC BY 4.0, appris seulement sur des photos CC0 / CC BY / CC BY-SA. Modifié ici (tête complétée).
- Photos d'apprentissage ajoutées : iNaturalist et GBIF (CC0, CC BY, CC BY-SA), Open Images V7 (images CC BY 2.0, étiquettes CC BY 4.0), Wikimedia
  Commons (CC0, CC BY, CC BY-SA). Aucune photo NC ou ND. Une ligne par photo (source, identifiant, licence, auteur) : `attributions.tsv.gz`.
  Les auteurs ne figurent pas dans les métadonnées d'Open Images utilisées : retrouvables par identifiant.
- LiteRT : Apache 2.0.

## Comparaison (829 photos iNaturalist CC0 / CC BY publiées depuis le 1er octobre 2026, 80 espèces)

Bonne réponse en 1re place / parmi les 5 premières. Une espèce absente d'un modèle compte comme une erreur.

| Modèle | Licence | Afrique (243 photos, 28 espèces) | Courantes (586, 52) | Tout |
|---|---|---|---|---|
| **Retenu** (Iris 9 complété) | CC BY 4.0 | **63,8 / 82,3 %** | 45,2 / 61,8 % | **50,7 / 67,8 %** |
| Iris 9 seul | CC BY 4.0 | 27,2 / 32,5 % | **57,0 / 74,1 %** | 48,3 / 61,9 % |
| Google AIY Plants V1 (2 101 classes) | Apache 2.0 | 14,4 / 19,3 % | 37,9 / 52,6 % | 31,0 / 42,8 % |
| Pl@ntCLEF 2024 MobileNetV4-S (7 806, Europe du Sud-Ouest) | Apache 2.0 | 8,6 / 16,5 % | 19,8 / 40,8 % | 16,5 / 33,7 % |
| Pl@ntNet-300K ResNet18 (1 081) | Apache 2.0 | 1,2 / 2,9 % | 8,9 / 11,8 % | 6,6 / 9,2 % |

Ajouter 520 espèces a un prix : le modèle retenu est **moins bon qu'Iris seul sur les plantes courantes**.

Autres mesures du modèle retenu (`mesures.json`) :

- 520 espèces ajoutées, photos d'auteurs jamais vus : 55,4 / 81,9 % (6 992 photos) ; espèces d'Iris, photos de contrôle : 61,5 / 75,7 % (9 159 ; une partie a pu servir à apprendre Iris) ;
- fruits et légumes : 58,9 / 82,4 % (2 421 photos Open Images et Commons, étiquettes parfois bruitées). Faibles en 1re place : chou de Bruxelles, banane plantain, citron, kiwi, courgette, gingembre, abricot, arachide, igname ;
- photos sans plante : reconnues comme telles 77 fois sur 100 (4 % reçoivent un score ≥ 0,8) ; sans fruit ni légume : 71 sur 100 (1 %).

Seuils : score ≥ 0,90 → « probable » (88 % de bonnes réponses sur le banc, 22 % des photos) ; ≥ 0,50 → « possible » (75 %) ; en dessous « Identification incertaine ».
Une plante absente du modèle peut recevoir un score élevé : non mesuré ici (la fiche d'Iris 9 annonce environ 4 sur 10 au-dessus de 0,70 en intérieur).

## Non reconnus

- 22 des 56 plantes africaines du banc, faute de photos libres (≥ 24) : Garcinia kola, Cola acuminata et C. nitida, Gnetum africanum, Pachylobus edulis (safoutier), Prunus africana,
  Ricinodendron heudelotii, Tabernanthe iboga, Combretum micranthum, Vitellaria paradoxa, Parkia biglobosa, Irvingia gabonensis, Xylopia aethiopica, Monodora myristica, Aframomum melegueta, etc.
- Produits écartés (trop peu de photos fiables, ou mesure trop mauvaise) : safou, noix de kola, manioc (racine), taro, aubergine africaine, betterave, haricots secs, kaki, navet, pistache, poireau, ramboutan.

## Refaire le modèle

`evaluate.py` (comparaison) → `features.py plants|old|produce` et `produits.py old2` (listes de photos libres, vecteurs du tronc) → `train.py` (têtes, mesures) → `export.py` (fichiers de l'appli).
`rares.py` et `produits.py rare|commons` préparent la version suivante (espèces complétées par Wikimedia Commons). Exécuté dans GitHub Actions sur la branche `camera-ml` ; vecteurs sur `camera-ml-vec-*`.
`plantnet_check.py` : essai ponctuel de la clé (workflow manuel).
