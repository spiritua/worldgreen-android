# Observations partagées (Supabase)

Un utilisateur ajoute une plante trouvée sur la carte, tout le monde la voit. La base décide seule de ce qui est public :
l'appli ne fait que prévenir avant l'envoi.

## Ce qui est appliqué par le serveur

- **Position exacte d'une espèce sensible : jamais publiée.** Statut UICN de NT à EX, ou protection connue (CITES, fiches) :
  seul le centre d'une maille fixe de 8 à 16 km sort, sans la note. La grille est celle de `BlurGrid`.
- **Statut inconnu, NE ou DD : position publiée** (décision du 22/12/2026).
- **Statut UICN lu par le serveur** auprès de GBIF (`pg_net`), pas par l'appli. Entre la première publication d'une espèce et
  cette lecture, l'observation est montrée en zone large ; la position choisie la remplace ensuite toute seule. En
  cas de panne de GBIF, la zone reste large et la lecture est retentée.
- **Plante interdite, synonymes compris : refusée.** Nom absent du catalogue WCVP : refusé.
- 30 ajouts par jour et par compte, 500 observations au plus par requête, note de 280 caractères sans coordonnées, lien,
  e-mail ni téléphone, photo JPEG de 500 Ko au plus dans un dossier privé impossible à lister.
- « Confirmée » après 2 autres comptes. Masquée après 3 signalements de comptes distincts, jusqu'à la décision d'un modérateur.
- Le public voit : plante, position publique, mois, type, note, photo, pseudonyme, état. Jamais : compte, e-mail, nom
  Google, jour exact.

Tables dans le schéma `wg`, non exposé par l'API, avec RLS partout et aucune règle d'accès : l'appli passe uniquement par les
fonctions `public.wg_*`. Un visiteur sans compte ne peut appeler que `wg_carte`, `wg_regle` et `wg_photo_visible`.

## Fichiers

| Ordre | Fichier | Rôle |
|---|---|---|
| 1 | `migrations/20261222180000_communaute.sql` | tables, règles, fonctions, droits, photos |
| 2 | `migrations/20261222180100_regles.sql` | plantes interdites et sensibles (**généré**) |
| 3 | `migrations/20261222180200_catalogue.sql` | empreintes du catalogue, chargement, tâche de fond (**généré**) |
| après les signalements | `migrations/20261231130000_suppression_compte.sql` | suppression sur demande, journaux (**proposée, pas appliquée**) |
| ensuite | `migrations/20261231140000_google_minimal.sql` | nom et photo Google jamais enregistrés (**proposée, pas appliquée**). Après application, se connecter puis se reconnecter avec un compte réel |
| – | `catalogue/lot-NN.txt` | 365 806 noms WCVP (CC BY 4.0), environ 9 Mo une fois en base |

La migration 3 fait télécharger les lots par la base depuis la branche `main` de ce dépôt public, et refuse tout fichier dont
l'empreinte SHA-256 diffère. **Les lots doivent donc être sur `main` avant de l'appliquer.** Compter une à trois minutes :

    select lot, charge_le from wg.lots_catalogue order by lot;   -- charge_le rempli partout
    select wg.catalogue_pret();                                  -- true

Tant que ce n'est pas `true`, les ajouts sont refusés sans perdre le brouillon.

Après une modification de `LocationGuard.kt`, des fiches ou du catalogue : `python3 supabase/scripts/generer.py`. Les
migrations déjà appliquées ne rejouent pas : copier le contenu du nouveau fichier `…_regles.sql` dans une nouvelle migration.

## Réglages du projet

1. **Authentication → URL Configuration** : ajouter `com.worldgreen.app://login-callback` aux *Redirect URLs*.
2. **Authentication → Sign In / Providers → Google** : activer, avec l'identifiant et le secret d'un client OAuth « Application
   Web » créé dans Google Cloud. URI de redirection à y déclarer : `https://<ref>.supabase.co/auth/v1/callback`. Le secret se
   saisit dans Supabase, jamais dans ce dépôt. Tant que l'écran de consentement Google est « en test », seuls les testeurs
   déclarés peuvent se connecter : le publier pour ouvrir à tous.
3. **Anonymous sign-ins** : laisser désactivé (les fonctions refusent de toute façon ces comptes).
4. **E-mail (facultatif)** : le service intégré n'écrit qu'aux membres de l'équipe du projet. Pour ouvrir le code par e-mail à
   tous, configurer un SMTP, puis mettre `{{ .Token }}` à la place du lien dans les modèles « Magic link or OTP » et « Confirm sign up ».

## Modération

Nommer un modérateur (il doit déjà avoir un pseudonyme), dans l'éditeur SQL seulement :

    insert into wg.moderateurs (compte) select id from wg.profils where pseudonyme = '…';

Examiner et décider dans l'éditeur SQL. `wg_moderation_file` et `wg_moderer` existent pour un futur écran, mais restent fermées
(aucun droit d'exécution) tant qu'il n'existe pas :

    select o.id, o.nom, s.motif, s.detail from wg.observations o join wg.signalements s on s.observation = o.id where o.statut = 'masquee' and s.traite_le is null;
    select wg.appliquer_moderation('<id>', 'retablir');            -- ou 'retirer', avec un motif en 3e valeur

## Limites connues

- Le serveur ne peut pas vérifier qu'une photo est sans EXIF ni qu'elle ne montre pas le lieu : l'appli la réencode et
  contrôle le fichier, mais un client modifié pourrait déposer autre chose.
- L'en-tête HTTP `Last-Modified` d'une photo donne l'heure de dépôt à qui voit l'observation.
- Projet gratuit : mis en pause après une semaine de faible activité ; l'appli le dit et garde les brouillons.
- `Taraxacum officinale` (pissenlit) et d'autres noms courants non acceptés par la WCVP ne peuvent pas être ajoutés.

## Tests

    ADMIN_URL=postgresql://postgres:…@localhost:5432/postgres supabase/tests/lancer.sh

Postgres + PostGIS jetable, jamais le vrai projet. La CI (`.github/workflows/serveur.yml`) les lance à chaque changement.
