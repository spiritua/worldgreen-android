# Signalements (plante interdite, espèce protégée) : données collectées

Source de vérité : `supabase/migrations/20261231120000_signalements.sql`. Les durées sont les valeurs par défaut de
`wg.sig_reglages` ; l'appli affiche celles que le serveur lui donne.

## Sur le téléphone, avant l'envoi

Brouillon (type, plante, lieu, date, description, photo réduite) dans le stockage privé de l'appli, hors sauvegarde Android.
Rien ne part tout seul, même quand le réseau revient : l'utilisateur relit, donne son accord et appuie sur « Envoyer ». Le
brouillon reste jusqu'à l'envoi ou jusqu'à son effacement par l'utilisateur.

## Sur le serveur (Supabase, Paris), après l'envoi

| Donnée | Obligatoire | Qui la lit | Durée |
|---|---|---|---|
| Type : plante interdite ou espèce protégée détruite | oui | l'auteur, l'administrateur | celle du signalement |
| Nom de la plante (120 caractères) | non | idem | idem |
| Lieu : position précise (GPS avec accord et sa précision, ou repère posé sur la carte) **ou** description (200 caractères) | l'un des deux | idem | idem |
| Date des faits (jour) | oui | idem | idem |
| Description (20 à 1 000 caractères) | oui | idem | idem |
| Photo JPEG (400 Ko au plus, 1 280 px, sans EXIF ni position) | non | l'administrateur ; l'auteur par l'export | idem |
| Date d'envoi, état, date et motif de la décision, compte de l'administrateur qui a décidé | automatique | l'auteur (sauf l'identité de l'administrateur), l'administrateur | idem |
| Lien avec le compte de l'auteur | automatique | personne dans l'appli : l'administrateur ne le voit pas | idem ; coupé dès la suppression du compte |
| **Coordonnées : adresse e-mail du compte Google**, version et date de l'accord | oui | l'administrateur, une à une, par une action motivée et inscrite au journal | idem |
| Journal : administrateur, signalement concerné, action, motif, date | automatique | l'administrateur, pour chaque signalement | 730 jours |

Ne sont **pas** collectés : nom, téléphone, adresse, photo du profil Google, adresse IP dans ces tables, identité ou
description d'une personne soupçonnée (aucun champ, et un texte demande de ne pas en donner dans la description).

## Durées de conservation du signalement et des coordonnées

| Situation | Effacement automatique |
|---|---|
| Reçu, jamais examiné | 365 jours après l'envoi |
| Vérifié | 365 jours après la décision |
| Rejeté | 90 jours après la décision |
| Suppression demandée par l'auteur, ou compte supprimé | 30 jours après la demande |
| Conservation prolongée par l'administrateur (demande d'une autorité ou abus avéré), motivée et inscrite au journal | à la date fixée, 365 jours au plus par prolongation |

L'effacement (tâche quotidienne, et à chaque nouvel envoi) retire ensemble le signalement, la photo et l'e-mail. Les
sauvegardes de l'hébergeur suivent leur propre durée.

## Usage et destinataires

- Usage : vérifier le signalement et empêcher les abus.
- Aucune transmission automatique. **Aucune autorité n'est prévenue par l'appli.** Les coordonnées ne sont données à une autorité
  que si elle les demande, ou en cas d'abus avéré.
- Jamais public : ni le signalement, ni son lieu, ni son auteur. Rien n'apparaît sur la carte partagée.
- Accord explicite (case à cocher) avant chaque envoi.

## Services tiers

- Supabase (hébergement, Paris) et Google (connexion).
- OpenStreetMap : quand la carte du formulaire ou de l'espace de vérification est affichée, le serveur de tuiles reçoit
  l'adresse IP et la zone regardée, comme pour toute carte de l'appli. Décrire le lieu avec des mots évite cette carte.
- Aucune publicité dans ces écrans.

## Droits

« Mes signalements » montre l'état et permet de demander la suppression. L'export du compte (« Exporter mes données »)
contient les signalements, leurs photos et l'e-mail conservé.
