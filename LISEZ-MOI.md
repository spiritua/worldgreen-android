# Lots de fiabilité (photos iNaturalist, références et vecteurs seulement, aucune image)

- `fl_0..3.json.gz` : listes (adresse, licence, auteur, espèce acceptée `name`, `connu` = espèce du modèle, `lot` : connu / venant / sans, position).
- `fv_*.npz` + `fv_*.json.gz` : vecteurs Iris de 5 cadrages (centre, zoom 76, zoom 50, bord, miroir), même ordre que le .json.gz.
- **Calage** (réglages permis) : photos dont `features.h("cal" + auteur) % 2 == 0`. **Final** : les autres, à lire UNE fois par modèle, réglages figés et poussés avant.
  Le final a été lu une fois pour le modèle embarqué le 23 déc. 2026 (`scripts/identification/fiabilite.txt` sur main).
- Troisième lot (« banc3 »), d'autres auteurs : branches `camera-ml-banc3-0..7` (`fl_`, `fv_` et vecteurs BioCLIP 2 `fb_`). Écarter les photos dont l'auteur figure dans `fl_0..3` ici
  (`scripts/identification/fiable_mesure.py`, `charge3`). Calage du professeur : `camera-ml-fiable-b0..7`.
- Code : `scripts/identification/fiable*.py`, `niveaux.py` de la branche `camera-ml`.
