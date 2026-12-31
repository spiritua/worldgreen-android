# Inventaire des données de WorldGreen

Relevé dans le code le 31 décembre 2026, version `79b7fd2` de `main`. Les signalements viennent d'une branche séparée.
Une lecture seule du projet Supabase a confirmé la région (Paris, `eu-west-3`), deux migrations appliquées, et aucun compte.

## Sur le téléphone seulement

| Donnée | Où dans le code | Durée | Sauvegarde Android |
|---|---|---|---|
| Photos en cours d'analyse, réencodées sans métadonnées | `data/identify/PhotoFiles.kt`, cache | session, puis nettoyage | non |
| Historique : vignette, noms, scores, 200 au plus, sans position | `data/identify/IdentificationHistory.kt` | jusqu'à suppression | non (`noBackupFilesDir`) |
| Brouillons d'observation, **avec position**, jour, note, photo | `data/community/DraftStore.kt` | jusqu'à l'envoi ou la suppression, même après suppression du compte | non |
| Favoris, fiches vues | `data/local/Entities.kt` (Room) | jusqu'à désinstallation | oui |
| Réglages, succès | `data/SettingsRepository.kt` | idem | oui |
| Pays choisi pour l'identification | `data/identify/IdentifyPlace.kt` | idem | exclu depuis cette branche |
| Jetons de connexion et e-mail, chiffrés (AES-GCM, Keystore) | `data/community/SecureStore.kt` | jusqu'à la déconnexion | exclu depuis cette branche |
| Pseudonyme et identifiant de compte | `CommunityRepository.kt`, préférences `communaute` | jusqu'à la suppression du compte | exclu depuis cette branche |
| Réponse à la demande d'accord publicitaire (format IAB TCF) | préférences écrites par Google UMP, `ads/AdsConsent.kt` | jusqu'à changement ou désinstallation | exclue |
| Noms des photos du serveur à effacer | `CommunityRepository.kt`, préférences `communaute` | jusqu'à l'effacement | exclus |
| Images, textes, tuiles et résultats déjà vus | cache, `filesDir/webphotos`, `enrich`, osmdroid | cache ou désinstallation | textes et liens possibles ; stockage externe exclu depuis cette branche |

La position lue pour l'identification est réduite à une zone botanique, puis oubliée. Le guidage l'utilise sur le téléphone.
Toutes les mesures du mode précision restent sur le téléphone.

## Sur le serveur (Supabase, Paris)

| Donnée | Pourquoi | Qui y accède | Durée |
|---|---|---|---|
| E-mail, nom, adresse de la photo, identifiant Google (`auth.users`, `auth.identities`) | connexion | responsable du projet, Supabase ; la personne par l'export | jusqu'à la suppression du compte |
| Session : adresse IP, type d'appareil, dates (`auth.sessions`) | sécurité de la connexion | responsable, Supabase | jusqu'à la fin de la session ou du compte |
| Pseudonyme, version des règles acceptées, date | publier | pseudonyme public | jusqu'à la suppression du compte |
| Observation : plante, mois, type, note, photo, état | carte partagée | public, sauf la note d'une espèce floutée | jusqu'à la suppression par l'auteur |
| Position donnée, précision, jour exact (`wg.positions_privees`) | recalculer la position publique | l'auteur, le responsable | idem |
| Position publique | carte | public | idem |
| Confirmations, erreurs signalées, auteurs bloqués | fiabilité, modération | la personne, le responsable | jusqu'à la suppression du compte |
| Compteur d'actions (`wg.actions`) | limites | responsable | 7 jours |
| Journal de modération : observation, décision, motif, modérateur | preuve des décisions | responsable | **aucune limite aujourd'hui** ; 12 mois proposés |
| Journaux techniques de Supabase, dont l'adresse IP | sécurité, pannes | responsable, Supabase | fixée par Supabase, **à vérifier selon l'offre** |

- **Champs Google.** Le code demande la connexion standard, sans autorisation supplémentaire. Aucun compte n'existe encore : la liste
  exacte des champs est déduite du fonctionnement de Supabase et de `wg_exporter`. À contrôler au premier compte réel.
- **Code par e-mail.** Seule l'adresse est reçue. Ce service n'est pas encore ouvert à tous.
- **Floutage.** Espèce de NT à EX ou protégée : centre d'une maille de 8 à 16 km. Le point donné reste pourtant sur le
  serveur, sauf avec « Position approximative », où le téléphone n'envoie que le centre d'une maille d'environ 1 km.
- **Photo.** Réencodée sans EXIF, 500 Ko au plus. L'en-tête `Last-Modified` donne l'heure de dépôt.

## Services contactés par le téléphone

Tous voient l'adresse IP.

| Service | Quand | Ce qui est transmis |
|---|---|---|
| Supabase | carte, compte, partage | zone affichée, contenu partagé, jeton |
| Google (connexion) | bouton « Continuer avec Google » | échange fait dans le navigateur |
| Services Google Play (position) | carte, guidage, identification avec position | demande de position au téléphone |
| Google UMP (demande d'accord) | Accueil, après 30 secondes, ou « Choix publicitaires » | données techniques du SDK |
| Google AdMob | Accueil, après la demande ; en Europe, seulement avec un accord | données du SDK, dont l'identifiant publicitaire ; identifiants de **test** |
| Pl@ntNet | bouton « Envoyer », si la version contient une clé ou un relais | 1 à 5 photos sans métadonnées, partie de la plante, langue ; jamais la position |
| OpenStreetMap | affichage d'une carte | tuiles de la zone regardée |
| GBIF | carte d'une plante, « Autour de moi », images | plante, zone arrondie |
| Wikimedia (Wikipédia, Wikidata, Commons) | fiches et images | nom de la plante, image demandée |
| iNaturalist, photos chez Amazon | images | nom de la plante, image demandée |
| PubChem (États-Unis) | molécule en 3D | identifiant de la molécule |
| GitHub | téléchargement du mode précision, à la demande | fichiers demandés |

Le serveur demande aussi à GBIF le statut d'une espèce, sans rien dire de l'utilisateur. Les liens extérieurs s'ouvrent dans le
navigateur.

La clé Pl@ntNet est incluse dans l'APK si le secret GitHub existe : elle peut en être extraite. Un relais est prévu par le code.

## Accord publicitaire

- Zone : Espace économique européen, Royaume-Uni, Suisse. Un seul indice suffit (réseau, carte SIM, région, fuseau `Europe/`), et
  l'absence d'indice compte comme l'Europe.
- La réponse de Google « annonces possibles » ne suffit pas : elle est donnée aussi quand aucun message n'est publié, et après un
  refus. L'appli lit donc la réponse elle-même et exige le but 1 et Google (partenaire 755). Règle : `domain/AdsRules.kt`.
- Tant que le propriétaire n'a pas publié de message dans AdMob, aucune annonce n'est chargée en Europe.

## Nom et photo Google

Le service de connexion de Supabase réécrit ces champs à chaque connexion (vérifié dans son
[code source](https://github.com/supabase/auth/blob/master/internal/api/external.go)). Un nettoyage unique ne tiendrait pas. La
migration `20261231140000` les retire donc à chaque écriture, dans `auth.users` et `auth.identities`. Testé en base avec les mêmes
écritures, première connexion et reconnexion ; **pas encore avec un vrai compte Google**. Le jeton remis au téléphone juste après la
connexion peut encore les contenir ; il est chiffré et expire.

## Autorisations

`INTERNET`, `ACCESS_NETWORK_STATE`, `CAMERA`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`. Pas de position en arrière-plan. Le SDK
publicitaire ajoute ses propres autorisations au manifeste final, dont l'identifiant publicitaire.

## Signalements (en préparation, pas dans `main`)

Dans `main`, « Signaler une atteinte », « Signaler aux autorités » et « Signaler une nouvelle plante » sont des démonstrations :
rien n'est envoyé. La version réelle est décrite dans `docs/donnees-signalements.md` de la branche `signalements`, et sa migration
n'est pas appliquée. Résumé : type, plante, lieu, jour, description, photo, e-mail Google ; accord avant chaque envoi ; consultation
de l'e-mail motivée et inscrite au journal ; 365 jours, 90 si rejeté, 30 après une demande de suppression ; journal 730 jours.

## Écarts

| Écart | État |
|---|---|
| Politique absente de l'appli | corrigé : Profil, connexion, compte, envoi à Pl@ntNet |
| Champs reçus de Google non annoncés avant la connexion | corrigé |
| Adresse IP et personnes visibles non mentionnées avant Pl@ntNet (un avertissement existait) | corrigé |
| Sauvegarde Android sans exclusion | corrigé |
| Suppression de compte dans l'appli | existait déjà |
| Suppression sans l'appli, journal de connexion, durée du journal de modération | migration `20261231130000` **proposée, non appliquée** |
| Consentement publicitaire et bouton pour le modifier | corrigé dans l'appli ; le message reste à créer dans AdMob par le propriétaire |
| Nom et photo Google enregistrés sans être utilisés | migration `20261231140000` **proposée, non appliquée** |
| Comptes inactifs jamais effacés | durée à décider |
| Photo orpheline si l'effacement du fichier échoue | corrigé : reprise au retour du réseau et à l'ouverture. Reste possible si l'appli est désinstallée ou déconnectée avant la reprise ; la photo n'est plus publique et part avec le compte |
| Position exacte d'une espèce protégée gardée sur le serveur | à décider : « Position approximative » imposée la supprimerait |
| Brouillons gardés après suppression du compte | annoncé dans l'appli |
| Âge minimum | à décider |

## Règles vérifiées

Textes lus en ligne le 31 décembre 2026, par résumé automatique pour les pages longues.

**Établi par les sources**

- Google Play : suppression du compte dans l'appli **et** par une page web qui n'oblige pas à réinstaller l'appli ; une adresse
  e-mail peut suffire. [Source](https://support.google.com/googleplay/android-developer/answer/13327111?hl=en)
- Google Play : politique publique, hors PDF, liée dans la console et dans l'appli, avec un contact, les durées et les
  destinataires. [Source](https://support.google.com/googleplay/android-developer/answer/10144311?hl=en-GB)
- Google Play, « Data safety » : les données envoyées par les SDK, publicité comprise, sont à déclarer.
  [Source](https://support.google.com/googleplay/android-developer/answer/10787469?hl=en)
- Google OAuth : page d'accueil publique qui décrit l'appli, politique sur le même domaine, domaines vérifiés dans la Search
  Console. [Source](https://developers.google.com/identity/verification/authentication-verification?hl=en)
- « Limited Use » vise les autorisations sensibles et restreintes. L'appli n'en demande pas, mais la politique générale sur les
  données Google s'applique. [Source](https://developers.google.com/terms/api-services-user-data-policy.md)
- Publicité : une plateforme de consentement certifiée et intégrée au TCF est nécessaire aux annonces personnalisées dans l'EEE, au
  Royaume-Uni et en Suisse. [Source](https://support.google.com/admob/answer/13554116?hl=en) L'accord doit pouvoir être retiré à
  tout moment. [Source](https://developers.google.com/admob/android/next-gen/privacy/gdpr)
- RGPD, articles 13 et 14 : responsable et contact, buts, base légale, destinataires, durées, droits, CNIL, transferts.
  [Source](https://www.cnil.fr/fr/conformite-rgpd-information-des-personnes-et-transparence)
- CNIL, applis mobiles : politique facile à trouver, information au moment de la collecte, accord avant les traceurs. Un particulier
  qui garde les données d'autres personnes sur son serveur peut être responsable de traitement.
  [Source](https://www.cnil.fr/sites/cnil/files/2024-09/recommandation-applications-mobiles.pdf) (lue en partie)
- Moins de 15 ans : accord d'un parent quand le traitement repose sur le consentement.
  [Source](https://cnil.fr/fr/recommandation-4-rechercher-le-consentement-dun-parent-pour-les-mineurs-de-moins-de-15-ans)
- Supabase : base et sauvegardes dans la région choisie ; assistance possible hors de l'Union, avec clauses contractuelles types.
  [Source](https://supabase.com/legal/privacy-resources/data-residency-and-transfers-faq)
- Pl@ntNet : photos non conservées, date et heure de la demande conservées. [Source](https://my.plantnet.org/terms_of_use)

**À faire relire par un juriste**

1. Signalements : ils peuvent décrire une infraction (article 10 du RGPD). Un particulier peut-il les conserver, et une analyse
   d'impact est-elle nécessaire ?
2. Transmission des coordonnées : la forme de la demande d'une autorité, et le sens d'« abus avéré ».
3. Bases légales, durées, âge minimum.
4. Mentions légales d'un éditeur particulier, surtout avec des revenus publicitaires. Les pages de Légifrance et d'economie.gouv.fr
   n'ont pas pu être lues.
5. Obligations liées aux contenus publiés par les utilisateurs (règlement européen sur les services numériques) : non vérifié.

**Incertain**

- `github.io` comme domaine vérifié pour Google : aucune des pages lues ne le confirme. Le domaine de retour `supabase.co`
  pourrait aussi bloquer la vérification du nom et du logo. Un domaine personnel lèverait le premier doute.
