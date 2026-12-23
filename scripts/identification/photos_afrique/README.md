# Photos des plantes africaines (branche `photos-afrique`)

Aucune image dans le dépôt : listes, empreintes, vecteurs. Le modèle « libre » ne doit prendre que `jeu = libre`.

| Fichier | Contenu |
|---|---|
| `jeu/photos.tsv.gz` | une ligne par photo gardée : plante, `jeu` (libre / non commercial / sans licence libre), `usage`, source, page, auteur, licence, date, relecture |
| `jeu/vec_afrique.npz` + `vmeta_afrique.json.gz` | plantes : `f` = 4 vecteurs du tronc Iris (même format que `vec_inat.npz`), `bio` = BioCLIP 2 ; même ordre que le json |
| `jeu/vec_afrique_produits.*` | fruits, noix, racines, feuilles coupées |
| `jeu/vec_afrique_sanslicence.*` | exception de fouille de données (art. L122-5-3 CPI), modèle d'essai seulement, à apprendre avec ou sans |
| `exclusions_deja_utilisees.tsv` | photos DÉJÀ apprises à retirer (nom, source, identifiant, motif) |
| `jeu/a_confirmer.tsv` | étiquettes posées par une seule personne, non utilisées |
| `relecture.tsv` | `bon` : photo vue ; `titre` : gardée sur le titre et le type d'image, non vue ; `rejet` : écartée |
| `listes/journal_*.json` | règles constatées site par site (robots.txt, TDM, mentions), avec date |

`usage` : `apprendre` ; `controle` (auteurs réservés, ne jamais apprendre) ; `mesure` (photo ou auteur présents dans les bancs de l'agent caméra, ne jamais apprendre).

## Compléter plus tard
1. `collecte.trigger` : écrire `openverse` (quota anonyme de 200 requêtes par jour ; reprendre à Aframomum melegueta dans `s_openverse`), pousser.
2. `python3 choisir.py <branches> listes/lecture_4.json.gz` (ne reprend jamais une photo déjà listée), écrire `lecture_4` dans `lire.trigger`, pousser.
3. Relire, compléter `relecture.tsv`, puis `python3 finaliser.py <branches>`. `<branches>` : dossier de clones `b_<nom sans camera-ml-v2->` (voir `choisir.py`).
