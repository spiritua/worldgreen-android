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

## Deuxième lot livré sur main (identifier, petit écran, GPS, liste autour de moi). Run 9 = contrôle final du contenu exact de main.
Langue (dabc19f) ABANDONNÉE : 6 fermetures sur 6 avec, 1 sur 6 sans (WebView 113, français imposé avant le 1er lancement). Choisir Français dans l'appli marche déjà, même après relance (runs 1, 7).
EmojiCompat (f73ec97) ABANDONNÉ : gain non prouvé (6/21 avant, 3/29 après).

## Troisième lot livré : 0eab3e1 (Signature), edb9e0a (fiche aliment, grande police). Essais terminés (run 12), rapport à rendre.
Run 13 : structure de la molécule vide (WebView sans MATCH_PARENT) : correction 8615aef076e9f88722115fec4d86492f09196983 à livrer si la structure se voit.
Livré sur main : molécule 3D (run 14 vert). Tout est livré, reste le rapport.

# LOT 2 (démarrage, portrait, toxicité, bouton, APK exact) — travail dans /home/claude/wg-livre, commit « lot 2 (à découper) » recopié ici.
Run 15 = référence (essai/avant.sha) : vitesse, services, APK exact de la branche apk. Run 16 = lot 2.

## Lot 2 (runs 15 à 21)
- Liste dessinée, réouverture (médianes) : avant 10,4 / 10,7 s ; après 3,7–3,8 s (cache chaud), 3,8–4,4 s (vidé). Fiches prêtes à 0,5–0,8 s ; le reste est le dessin logiciel de l'émulateur.
- Causes : liste calculée sur le fil principal, ouverture en feuilles sans plafond réel, gouttes de la loupe parties de (0, 0) = shader plein écran.
- Services Google tués à 6/12/18/25/45 s : avant 15/60 fermetures (15/48 avant 30 s), après 3/60 (0/48 avant 30 s, 3/12 à 45 s, une fois la publicité lancée).
- Faux « CHEVAUCHE » : légende de photo, la case de uiautomator est plus large que le texte.
