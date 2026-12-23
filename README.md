# WorldGreen — appli Android (encyclopédie des plantes)

Version Android native du prototype validé (`worldgreen/src/template.html`) : mêmes couleurs Material 3,
mêmes écrans, mêmes règles métier. Kotlin + Jetpack Compose, une seule activité, consultable hors ligne.

> **État :** la base du projet compile chez l'utilisateur (AGP 9.5, compileSdk 37). Les ajouts listés dans
> « Nouveautés » ont été écrits sans SDK Android : syntaxe Kotlin contrôlée avec le compilateur, règles des aliments
> compilées et testées, vue 3D testée dans Chrome (WebGL). La prochaine compilation Android Studio est la vraie vérification.

## Animations (19/12/2026)

Les 9 « signatures de mouvement » du Motion Lab validé (`worldgreen/motionlab/src.html`) sont intégrées à leur place
dans l'appli. Code : `app/src/main/java/com/worldgreen/app/ui/motion/`.

| # | Où | Signature | Technique | Repli (Android ≤ 12 ou animations réduites) |
|---|---|---|---|---|
| 1 | Ouverture (Accueil Plantes, une fois par lancement) | Des feuilles tombent (physique de feuille de papier : balancement, glissade lente, plongée rapide), se posent sur ressort sous-amorti et deviennent les photos des premières cartes | `LeafFall.kt` : Canvas, morphing feuille → rectangle (40 points), rotations 3D simulées, aberration chromatique fugace | Animations réduites : pas d'ouverture (cartes en fondu court). Un toucher termine l'ouverture, rien n'est bloqué (≤ 1,9 s, cartes lisibles dès ~1 s) |
| 2 | Carte → fiche plante | La photo se liquéfie / réfracte pendant qu'elle s'étire en en-tête ; nom et nom scientifique recomposés lettre par lettre ; **glisser la fiche vers le bas pour fermer** | `Reveal.kt` : `RuntimeShader` AGSL + `RenderEffect.createRuntimeShaderEffect` posé après l'élément partagé ; `ScatterText` (TextMeasurer) ; défilement imbriqué pour le geste de fermeture | Élément partagé seul ; texte affiché directement ; le geste de fermeture reste actif |
| 3 | Bascule Plantes \| Aliments | Tourbillon net piloté par le glissement du `HorizontalPager` : spirale à 3 bras autour d'un centre qui suit le doigt, particules peu nombreuses et grosses, traînées courbes ; pages atténuées/floutées | `Vortex.kt` : Canvas natif (`drawLines`/`drawPoints`, tampons pré-alloués, 6 groupes de couleurs), flou `BlurEffect` quantifié (Android 12+) | Glissement simple |
| 4 | Identifier | Onde de scan organique (front bruité + lignes de niveau) sur l'aperçu pendant l'analyse ; la meilleure correspondance jaillit avec un ressort sous-amorti à raideur aléatoire | `Reveal.kt` : pinceau AGSL dessiné par-dessus l'aperçu (SurfaceView non déformable), `rememberSpringPop` | Ligne de balayage d'origine ; résultat en fondu |
| 5 | Loupe flottante | Goutte visqueuse : des gouttelettes suivent la loupe sur ressorts, la loupe « coule » et s'étale en barre de recherche | `Goo.kt` + `Lens.kt` : metaballs AGSL (union lisse + capsule), `ShaderBrush` limitée à la zone utile | Formes actuelles. Déplacement, aimantation, pastille et appui long inchangés |
| 6 | Défilement des grilles | Vent : inclinaison 3D et retard individuel par carte selon la vitesse | `Wind.kt` : `NestedScrollConnection` (aucun geste intercepté), un ressort par carte modulé par bruit, `graphicsLayer` uniquement | Aucun effet |
| 7 | Ajout à la collection (1ʳᵉ consultation) et aux favoris | La photo éclate en spores (couleurs de la photo) qui tombent comme des feuilles puis convergent vers l'onglet **Profil** (pastille + rebond ; bulle Profil temporaire quand la barre est cachée) | `Spores.kt` : superposition plein écran sans geste, 320 à 820 spores | Pastille seule |
| 8 | Accueil et fiches | Ride ondulante très courte depuis le point de contact | `TouchRipple.kt` : AGSL, contact observé en passe `Initial` sans consommation (ne vole jamais un clic) | Aucun effet |
| 9 | Accueil (haut de la grille Plantes) | Carrousel « Herbier » arc ↔ éventail de tarot piloté au doigt, pagination « worm » ; toucher la carte active ouvre la fiche (avec la signature 2) | `Herbarium.kt` : ressorts par carte, `VelocityTracker`, `graphicsLayer` 3D | Ressorts critiques (sans rebond) |

**Réglage** : Profil › Réglages › *Intensité des animations* — **Douce** / **Signature** (défaut) / **Extrême**
(amplitude et nombre de particules). Si *Supprimer les animations* est activé dans Android
(`ANIMATOR_DURATION_SCALE == 0`), l'appli passe en versions calmes : fondus courts, aucune distorsion.

**Performance** : boucles `withFrameNanos` réveillées par un événement et arrêtées dès que tout est au repos
(rien ne tourne quand rien ne bouge), aucune allocation dans les boucles d'images (tableaux et ressorts pré-alloués),
shaders légers (bruit de valeur, 4 rides max, 7 gouttes max). Tout shader refusé par le pilote est ignoré
(repli silencieux, jamais de plantage). Aucune nouvelle dépendance.

## Nouveautés (17/12/2026)

| Fonction | Détails |
|---|---|
| **Accueil « Plantes \| Aliments »** | Bascule en haut façon TikTok (« Suivis \| Pour toi ») : `HorizontalPager`, glissement au doigt ou toucher du libellé, indicateur animé (s'étire pendant le glissement). Filtres propres à chaque vue (Comestible/Médicinale… ou Fruits/Légumes/Tubercules…). La vue choisie est mémorisée. Toucher l'onglet actif = remonter en haut. |
| **Loupe flottante** | Remplace la barre de recherche fixe. Glisser = déplacer (aimantée au bord gauche/droit, hauteur mémorisée dans `SettingsRepository`). Toucher = barre de recherche pleine largeur qui se déploie **à la hauteur de la loupe** (jamais sous le clavier). Pastille = nombre de résultats. **Appui long** (anneau de progression) = effacer la recherche. Chaque vue garde sa propre recherche. |
| **Aliments** | 12 fiches `assets/aliments/*.json` + photos `assets/photos_aliments/` (crédits Wikimedia). Table Room `foods` (base v2, migration destructive : favoris remis à zéro au 1er lancement). Grille (kcal, 3 nutriments marquants, catégorie), **fiche aliment** : base 100 g / portion (désactivée si la source ne donne pas de portion), anneau des macronutriments, tableau groupé avec **% AR (règlement UE 1169/2011)**, index glycémique avec note bas/modéré/élevé, allergènes, saison/origine, « Bon à savoir », sources, crédit photo, état vide (safou : « Composition non disponible »). **Mode pro** : tableau complet (n.d. visibles, 3 décimales) + **Copier le tableau** (texte tabulé pour tableur, presse-papiers Android). |
| **Comparateur / classement** | « Comparer » (2 aliments côte à côte, barres miroir, valeur la plus haute en gras) et « Les plus riches en… » (fer, calcium, vitamine C, fibres, protéines, potassium ; podium or/argent/bronze). **Aucune publicité** sur la fiche aliment, le comparateur ni le classement. |
| **Lien plante ↔ aliment** | Carte « Voir la fiche plante » sur la fiche aliment (`id_fiche_plante`) et « Voir la fiche aliment » en tête de l'onglet Nutrition de la plante (moringa, safou). |
| **Signaler une atteinte** | Pour une espèce protégée (plante rare, UICN VU/EN/CR/EW ou mention CITES) : bouton dans le bloc **Conservation** de la fiche et dans la fiche d'un point de la **carte**. Formulaire démo identique au prototype : type d'atteinte, pays → destinataire (OFB / MINFOF / service de l'environnement), photos via le **sélecteur de photos Android** (aperçu local, 4 max), date et heure, position (simulée), description, garde-fous, case de sincérité obligatoire, confirmation avec **n° de suivi DÉMO**. Rien n'est envoyé. |
| **Vue 3D annotée** | Bouton **« Voir en 3D »** sur la photo de la fiche. WebView plein écran chargée depuis `assets/viewer3d/` (code three.js du prototype + copie locale de `three.module.js` 0.160, licence MIT) via `WebViewAssetLoader` : **aucun accès réseau**, JavaScript activé pour cette seule WebView, accès fichiers/contenus désactivé, seules les ressources de `viewer3d/` sont servies, aucune navigation. La fiche est transmise en JSON (`evaluateJavascript`) ; pont minimal `WgBridge.post()` (prêt / fermer / « Voir dans la fiche » → rouvre l'onglet voulu). |
| **Traductions** | Toutes les nouvelles chaînes en `values/strings.xml` (FR) et `values-en/strings.xml` (EN). Contenu des fiches toujours en français (bandeau en anglais). |

Nouvelle dépendance : `androidx.webkit:webkit` 1.15.0 (WebViewAssetLoader). Si Android Studio ne la trouve pas,
prendre la dernière version stable proposée.

## 1. Ouvrir le projet

1. Installer **Android Studio** (version récente, compatible AGP 9.5 / JDK 17+).
2. *File › Open…* → choisir le dossier `worldgreen-android/`.
3. Laisser Android Studio télécharger Gradle 9.6.0 (wrapper fourni) et les dépendances, puis *Sync*.
   - Le fichier `gradle/wrapper/gradle-wrapper.jar` est inclus. S'il manquait ou était refusé,
     Android Studio le régénère (ou lancez `gradle wrapper --gradle-version 9.6.0`).
   - Android Studio crée `local.properties` avec `sdk.dir=…` automatiquement.

## 2. Clé Pl@ntNet (identification par photo)

1. Créez un compte gratuit sur <https://my.plantnet.org/> et générez une clé d'API.
2. Ajoutez dans **`local.properties`** (à la racine, fichier jamais committé) :

   ```properties
   PLANTNET_API_KEY=votre_cle_ici
   ```
3. *Sync Gradle* puis relancez l'appli. La clé arrive dans `BuildConfig.PLANTNET_API_KEY`, elle n'est jamais écrite en dur.

Sans clé, l'écran **Identifier** fonctionne quand même : la reconnaissance se fait sur le téléphone, hors ligne (voir
`scripts/identification/README.md`). La clé ajoute seulement le bouton « Vérifier avec Pl@ntNet ». Il n'y a plus de mode démo.

**Une clé placée dans un APK est extractible** par quiconque télécharge l'appli (R8 n'y change rien) : elle convient à des essais,
pas à une publication. Pour le Play Store, mettre la clé sur un petit serveur relais qui reçoit la même requête
(`POST /v2/identify/all`, mêmes champs, sans `api-key`), ajoute la clé, limite le débit par appareil et transmet à Pl@ntNet. Il suffit
alors de définir `PLANTNET_RELAY_URL=https://…` dans `local.properties` : la clé n'est plus incluse dans l'APK, le code de l'appli ne change pas.
L'accès gratuit est limité à 500 identifications par jour **pour toute l'appli** ; au-delà, Pl@ntNet demande un contrat payant.

Vérifier la clé sans l'exposer : *Actions › Test de la clé Pl@ntNet (à la main) › Run workflow* (une seule requête, seul le code HTTP et l'espèce sont affichés).

## 2 bis. Compilation automatique, version release et signature

Chaque push sur `main` lance GitHub Actions (`.github/workflows/build.yml`) qui compile **debug + release**
et publie sur la branche **`apk`** :

| Fichier | Usage |
|---|---|
| `WorldGreen.apk` | **Version à installer** : release optimisée (R8 : code réduit et obscurci, ressources inutilisées supprimées). |
| `WorldGreen-debug.apk` | Version de développement (plus lourde, non optimisée). |

Le fichier `mapping.txt` (pour décoder les traces de plantage de la release) est dans l'artefact du build.

**Clé Pl@ntNet en CI** : dépôt GitHub › *Settings › Secrets and variables › Actions › New repository secret*,
nom `PLANTNET_API_KEY`. Le workflow l'écrit dans `local.properties` sans l'afficher. Sans ce secret : identification sur le téléphone seulement.

**Signature (clé de test en attendant)** : sans secret de signature, le workflow génère **une seule fois** une clé de
TEST (mot de passe public `worldgreen-test`, jamais committée) et la garde dans le cache GitHub Actions : elle reste la
même d'un build à l'autre, les mises à jour s'installent par-dessus. Si le cache disparaît (inutilisé 7 jours, ou
vidé), une nouvelle clé est créée : Android refusera alors la mise à jour → **désinstaller l'appli puis réinstaller**.
Cette clé de test ne doit jamais servir pour le Play Store. En compilation locale sans clé, la release est signée
avec la clé debug d'Android Studio.

**Créer la vraie clé (Play Store)** — une fois, sur votre PC, à conserver précieusement (perdue = plus de mises à jour
possibles hors Play App Signing) :

1. Android Studio › *Build › Generate Signed App Bundle or APK › Create new…*, ou en ligne de commande :
   ```
   keytool -genkeypair -v -keystore worldgreen-release.jks -storetype PKCS12 -alias worldgreen -keyalg RSA -keysize 2048 -validity 10000
   ```
2. Encoder le fichier en base64 :
   - Windows PowerShell : `[Convert]::ToBase64String([IO.File]::ReadAllBytes("worldgreen-release.jks")) | Set-Clipboard`
   - Linux/macOS : `base64 -w0 worldgreen-release.jks`
3. Créer 4 secrets GitHub (*Settings › Secrets and variables › Actions*) : `WG_KEYSTORE_BASE64` (le texte base64),
   `WG_KEYSTORE_PASSWORD`, `WG_KEY_ALIAS` (ex. `worldgreen`), `WG_KEY_PASSWORD`.
4. Le build suivant signe avec la vraie clé. Changement de clé (test → vraie) : désinstaller une dernière fois.
5. Ne jamais committer le `.jks` (`*.jks` et `*.keystore` sont dans `.gitignore`). Pour le Play Store, activer
   *Play App Signing* : la clé ci-dessus devient la clé d'importation.

## 3. Lancer sur un téléphone

1. Sur le téléphone : *Paramètres › À propos › Numéro de build* (7 appuis) → *Options pour les développeurs* → **Débogage USB**.
2. Brancher le téléphone, accepter l'empreinte, le choisir dans la barre d'Android Studio, bouton ▶ *Run*.
3. Android 8.0 (API 26) minimum. Au premier lancement, les 10 fiches et leurs photos sont importées dans la base Room :
   tout est ensuite consultable sans réseau (seules la vérification Pl@ntNet, les tuiles de carte et la pub demandent Internet).

## 4. Ce que fait l'appli

| Écran | Contenu |
|---|---|
| **Accueil** | Bascule Plantes \| Aliments, loupe flottante de recherche (nom courant, scientifique, synonyme, nom local, sans tenir compte des accents), filtres, grilles avec vraies photos. **Seul écran avec une bannière AdMob.** |
| **Fiche aliment** | Composition pour 100 g (% AR UE), macronutriments, IG, allergènes, sources, mode pro + copie, comparateur, classement. Sans publicité. |
| **Fiche** | Photo en élément partagé (grille → fiche), favoris, annonce « +10 XP » avec éclats de feuilles, onglets **Identité**, **Nutrition** (barres animées, apports de référence UE), **Chimie** (liens PubChem), **Médecine trad.** (bandeau **Sécurité avant tout** toujours en tête, niveaux de preuve, aucune posologie), **Légal** (statut par pays, bouton **Signaler** si interdit → parcours démo, rien n'est envoyé), **Sources** + crédits photo. |
| **Identifier** | CameraX (cadre de visée, flash, zoom, mise au point au toucher) ou galerie → reconnaissance **sur le téléphone, hors ligne** (LiteRT, plantes ou fruits et légumes) → 5 candidats comparables à la photo du catalogue, signaux de toxicité toujours en tête, « Identification incertaine » sous le seuil. Lieu facultatif (pays, ou position déjà autorisée), désactivé par défaut et utilisé sur le téléphone seulement. Vérification facultative par Pl@ntNet (1 à 5 photos, organe, sans métadonnées). Historique local supprimable. |
| **Carte** | Localisations connues et réelles : zones d'origine et d'introduction WCVP (hors ligne), densité et observations GBIF (en ligne), recherche plante ou aliment, « Autour de moi », guidage à pied. Règles dans `domain/LocationGuard.kt` et `domain/ObservationGuard.kt` : **plantes interdites jamais localisées**, **position précise seulement pour une espèce LC non protégée**, sinon maille de plusieurs kilomètres. |
| **Guidage à pied** | Boussole : capteur de rotation + localisation fusionnée → flèche vers le point, distance, temps à pied. Pour une plante rare, arrêt à l'entrée de la zone floutée. |
| **Profil** | Niveau / XP, statistiques, collection, favoris, 6 badges, mode sombre, **langue FR/EN** (ressources `values/` et `values-en/`, changement immédiat via AppCompat), « Signaler une nouvelle plante » (parcours démo en 5 étapes). |

Règles publicitaires : bannière uniquement sur l'Accueil, ID d'unité de **test officiel Google**
(`ca-app-pub-3940256099942544/9214589741`) et ID d'application de test dans le manifeste.
Jamais de pub sur Médecine, Légal, Signalement, Guidage, Identifier.

## 5. Structure

```
worldgreen-android/
├─ gradle/libs.versions.toml        versions (catalogue)
├─ gradle/wrapper/                  wrapper Gradle 9.6.0
├─ build.gradle.kts, settings.gradle.kts
├─ local.properties.example         modèle pour la clé (ou le relais) Pl@ntNet
└─ app/
   ├─ build.gradle.kts              BuildConfig.PLANTNET_API_KEY, Compose, KSP (Room)
   └─ src/
      ├─ main/assets/plantes/*.json 10 fiches (schéma SCHEMA.md)
      ├─ main/assets/photos/        10 photos + credits.json
      ├─ main/assets/aliments/      12 fiches aliments (schéma SCHEMA_ALIMENTS.md)
      ├─ main/assets/photos_aliments/ 12 photos + credits.json
      ├─ main/assets/viewer3d/      vue 3D : index.html + three.module.js (copie locale, MIT)
      ├─ main/res/values(-en)/      textes FR (défaut) / EN
      ├─ main/res/raw/              vide : emplacement des fichiers Rive .riv (voir ci-dessous)
      ├─ main/java/com/worldgreen/app/
      │  ├─ WorldGreenApp.kt        Application : conteneur, osmdroid, AdMob
      │  ├─ MainActivity.kt         activité unique, thème, bords à bords
      │  ├─ di/AppContainer.kt      injection manuelle
      │  ├─ data/model/Plante.kt    modèle kotlinx.serialization
      │  ├─ data/local/             Room : entités, DAO, base
      │  ├─ data/PlantRepository.kt import assets → Room, flux de fiches
      │  ├─ data/SettingsRepository.kt  réglages / succès
      │  ├─ data/remote/PlantNetClient.kt  API Pl@ntNet (OkHttp)
      │  ├─ domain/PlantRules.kt    règles métier du prototype (flags, recherche, XP…)
      │  ├─ ads/AdsConsent.kt       AdMob + TODO consentement RGPD
      │  ├─ domain/FoodRules.kt     règles des aliments (AR UE, catégories, classement…)
      │  └─ ui/                     theme, icons, components, navigation, home (+ Lens.kt), detail
      │                             (+ HarmReportSheet.kt), food (fiche, comparateur, classement),
      │                             viewer3d, identify, map, guide, profile (ViewModel + écran)
      └─ test/…/PlantRulesTest.kt   tests unitaires des règles
```

Architecture : MVVM simple (un ViewModel par écran, `PlantRepository` + `SettingsRepository`), injection manuelle
via `AppContainer`, Navigation Compose type-safe, `SharedTransitionLayout` pour la photo partagée, courbes
Material Motion (`ui/theme/Theme.kt › Motion`).

## 6. Rive (animations)

La dépendance `app.rive:rive-android` est incluse, avec le composable `ui/components/RiveSlot.kt` (nouvelle API `app.rive.*`).
Aucun fichier `.riv` n'est fourni. Pour en utiliser un : exporter l'animation depuis <https://rive.app>, la copier dans
`app/src/main/res/raw/wg_mascotte.riv` → elle remplace automatiquement l'avatar du Profil. Ailleurs :
`RiveSlot(R.raw.mon_fichier, Modifier.size(120.dp))`.

## 7. Versions (vérifiées le 17/12/2026 dans la documentation officielle)

AGP 9.5.0 · Gradle 9.6.0 · Kotlin 2.4.10 (Kotlin intégré à AGP 9, plugins Compose et serialization) · KSP 2.3.12 ·
Compose BOM 2026.12.00 · Navigation 2.10.2 · Activity 1.13.0 · Lifecycle 2.11.1 · Room 2.8.4 · CameraX 1.7.0 ·
osmdroid 6.1.20 · Rive 11.16.3 · play-services-ads 25.5.0 · UMP 4.0.0 · kotlinx-serialization-json 1.13.0 ·
compileSdk/targetSdk 37, minSdk 26.
Non vérifiées faute de documentation disponible (versions stables connues) : core-ktx 1.17.0, appcompat 1.7.1,
play-services-location 21.3.0, OkHttp 4.12.0, coroutines 1.10.2, JUnit 4.13.2.

### Si la compilation échoue

- *« Failed to apply plugin org.jetbrains.kotlin.android »* : ne pas l'ajouter, AGP 9 compile Kotlin lui-même.
- Version introuvable : prendre la dernière version stable proposée par Android Studio (*Project Structure › Suggestions*).
- API Rive : la nouvelle API Compose évolue vite ; en cas d'erreur dans `RiveSlot.kt`, adapter les imports `app.rive.*`
  selon la doc <https://rive.app/docs/runtimes/android/android> (fichier isolé, rien d'autre n'en dépend).
- `ExperimentalSharedTransitionApi` : si Android Studio signale l'annotation comme inutile ou absente, retirer les `@OptIn`.
- `beyondViewportPageCount` (HorizontalPager, Accueil) : nom depuis Compose Foundation 1.7 ; s'il est refusé, supprimer l'argument.
- Vue 3D écran blanc : vérifier que `assets/viewer3d/three.module.js` a bien été copié (1,3 Mo) ; la page n'utilise aucun réseau.

## 8. TODO restants

- **Consentement RGPD (UMP)** avant toute pub réelle : procédure détaillée dans `ads/AdsConsent.kt`. Remplacer ensuite les ID AdMob de test.
- **Itinéraire piéton** rue par rue : OSRM (profil `foot`, instance auto-hébergée) ou GraphHopper ; détails dans `ui/guide/GuideScreen.kt`.
- **Signalements** (plante interdite, nouvelle plante) : back-end, comptes vérifiés (e-mail + téléphone), envoi chiffré.
- **Signalement d'atteinte** : back-end réel (comptes vérifiés, envoi chiffré des photos et de la position aux autorités), vraie localisation (aujourd'hui simulée comme dans le prototype).
- **Portions courantes** des aliments : aucune fiche n'en donne encore (le choix « Portion » reste désactivé).
- **Vraies migrations Room** (v1 → v2 est destructive dans ce prototype).
- Contenu des fiches en anglais (aujourd'hui seule l'interface est traduite).
- Migration **Room 3** (`androidx.room3`, pilote SQLite obligatoire) et vraies migrations de schéma avant la 1re mise à jour publique.
- Icône d'appli définitive, écran de démarrage, tests instrumentés (Compose UI).

## Observations partagées

Un utilisateur peut ajouter une plante qu'il a trouvée sur la carte, visible par tous. Serveur Supabase, règles, mise en
service et modération : [`supabase/README.md`](supabase/README.md). L'adresse du projet et sa clé publique ont une valeur par
défaut dans `app/build.gradle.kts`, remplaçable par les variables de dépôt `SUPABASE_URL` et `SUPABASE_PUBLISHABLE_KEY`.
