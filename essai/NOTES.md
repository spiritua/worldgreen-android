# Notes de l'essai complet (reprise après coupure)
Run Actions « Essai complet » : se lance en modifiant essai/plan.json sur la branche `essai`. Captures : branche `essai-out`, dossier = numéro de run.
Run 1 (d6f77a2) = avant corrections. Run 2 (012d955) = 1er lot. Run 3 = 1er + 2e + 3e lots.

## Causes établies
- Appli absente du premier plan : tuée par Android (« depends on provider …FontsProvider in dying proc com.google.android.gms.persistent »). Police d'emojis demandée à Google Play au démarrage. Run 1 : 5 cas et plus. Retirée du manifeste (f73ec97). Le run 51224064631 : erreur 429 de Maven, sans rapport.
- Accueil vide : double retour qui dépile aussi l'Accueil (5a913de).
- Traits sous la barre d'état : shader de la ride sans découpe (c994fd6).
- Loupe absente (petit écran, 1er lancement) : hauteur périmée de BoxWithConstraints quand la bannière arrive (1d9099a).
- « toux », « riche en fer » : écran vide au lieu des raccourcis (1d9099a).
- Mangue prise pour un avocat (51 %) : affichée « possible » ; autres candidats désormais nommés dans l'encadré (d796154).

## À proposer (pas corrigé)
Paysage inutilisable (Identifier, Carte) ; bouton de défilement qui recouvre du texte ; alertes de toxicité avant le résultat sur petit écran ; « Fiche de base, pas encore de données » alors que des données existent ; noms anglais dans des écrans français.

## Alerte (run 4) : NE PAS LIVRER dabc19f (langue) avant comparaison
Téléphone en anglais + français imposé à l'appli : fermeture native dans WebView 113 au 1er lancement, 5 fois sur 5 avec la correction, 0 sur 1 avant. Run 6 = comparaison avec / sans (`sansfr`).
FontsProvider : encore 2 cas après retrait d'EmojiCompat ; la bannière (WebView) y a sans doute recours aussi. Déclencheur : redémarrage des services Google Play.

## Livré sur main (d899acc) : retour, ride, affichage, accueil. Vus et bons aux runs 2, 3 et 5 : accueil, recherches, filtres (fer/sucres/frais, Afrique centrale), doubles retours.
## En attente de vérification : identifier (d796154), petit écran (f04ebef), GPS, langue (comparaison run 6). FontsProvider : ne pas livrer f73ec97 (gain non prouvé).
