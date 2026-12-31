import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
}

// Clé Pl@ntNet lue dans local.properties (jamais committée). Absente -> identification sur le téléphone seulement.
val localProps = Properties().apply {
    val f = rootProject.file("local.properties")
    if (f.exists()) f.inputStream().use { load(it) }
}
val plantNetKey: String = (localProps.getProperty("PLANTNET_API_KEY") ?: "").trim()
// Serveur relais Pl@ntNet (facultatif) : s'il est défini, la clé n'est PAS mise dans l'APK, c'est le relais qui l'ajoute.
val plantNetRelay: String = (localProps.getProperty("PLANTNET_RELAY_URL") ?: "").trim()

// Observations partagées (Supabase). La clé « publishable » est publique par conception : elle est faite pour être dans
// l'appli et ne donne que les droits d'un visiteur (supabase/README.md). Surchargeable dans local.properties ; valeur
// « aucun » : partage désactivé, les ajouts restent en brouillon. Une clé secrète n'a rien à faire ici.
fun supabase(name: String, default: String): String = (localProps.getProperty(name)?.trim()?.ifEmpty { null } ?: default).let { if (it == "aucun") "" else it.trimEnd('/') }
val supabaseUrl = supabase("SUPABASE_URL", "https://fcufftgmyusodavkpvlw.supabase.co")
val supabaseKey = supabase("SUPABASE_PUBLISHABLE_KEY", "sb_publishable_NaVK7SPlquX3WfjD0Bsy9g_y3NJyfEe")
require(!supabaseKey.startsWith("sb_secret_")) { "SUPABASE_PUBLISHABLE_KEY contient une clé SECRÈTE : elle ne doit jamais être embarquée." }

// Signature release : fournie par l'environnement (GitHub Actions, voir .github/workflows/build.yml et README).
// Sans WG_KEYSTORE_FILE (compilation locale), la release est signée avec la clé debug pour rester installable.
val wgKeystore: String? = System.getenv("WG_KEYSTORE_FILE")?.takeIf { it.isNotBlank() && file(it).exists() }

android {
    namespace = "com.worldgreen.app"
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }

    defaultConfig {
        applicationId = "com.worldgreen.app"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        buildConfigField("String", "PLANTNET_API_KEY", "\"${if (plantNetRelay.isEmpty()) plantNetKey else ""}\"")
        buildConfigField("String", "PLANTNET_RELAY_URL", "\"$plantNetRelay\"")
        buildConfigField("String", "SUPABASE_URL", "\"$supabaseUrl\"")
        buildConfigField("String", "SUPABASE_PUBLISHABLE_KEY", "\"$supabaseKey\"")
    }

    // Langues embarquées (FR par défaut, EN) + locale_config générée pour le choix de langue système (Android 13+)
    androidResources {
        localeFilters += listOf("fr", "en")
        generateLocaleConfig = true
    }

    signingConfigs {
        if (wgKeystore != null) {
            create("release") {
                storeFile = file(wgKeystore)
                storePassword = System.getenv("WG_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("WG_KEY_ALIAS")
                keyPassword = System.getenv("WG_KEY_PASSWORD")
            }
        }
    }

    buildTypes {
        release {
            // R8 : réduction du code + suppression des ressources inutilisées
            isMinifyEnabled = true
            isShrinkResources = true
            // Téléphones uniquement (ARM) : retire les bibliothèques natives x86/x86_64 des émulateurs (~15 Mo).
            // La version debug garde toutes les architectures (émulateur Android Studio).
            ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = if (wgKeystore != null) signingConfigs.getByName("release")
                            else signingConfigs.getByName("debug")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

ksp {
    arg("room.generateKotlin", "true")
}

// Pages d'information (docs/site) copiées dans l'appli sous assets/site : mêmes textes que ceux qui seront publiés.
abstract class CopieSite : DefaultTask() {
    @get:InputDirectory @get:PathSensitive(PathSensitivity.RELATIVE) abstract val source: DirectoryProperty
    @get:OutputDirectory abstract val sortie: DirectoryProperty
    @get:Inject abstract val fichiers: FileSystemOperations
    @TaskAction fun copier() { fichiers.sync { from(source); into(sortie.dir("site")) } }
}
val copieSite = tasks.register<CopieSite>("copieSite") { source.set(rootProject.layout.projectDirectory.dir("docs/site")) }
androidComponents { onVariants { it.sources.assets?.addGeneratedSourceDirectory(copieSite, CopieSite::sortie) } }

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat) // langue par appli (AppCompatDelegate.setApplicationLocales)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.navigation.compose)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.graphics)
    implementation(libs.compose.foundation)
    implementation(libs.compose.animation)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.room.runtime)
    implementation(libs.room.ktx)
    ksp(libs.room.compiler)

    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.android)

    implementation(libs.camerax.core)
    implementation(libs.camerax.camera2)
    implementation(libs.camerax.lifecycle)
    implementation(libs.camerax.view)
    implementation(libs.litert) // reconnaissance de plantes sur le téléphone (modèle dans assets/identification)

    implementation(libs.osmdroid.android)
    implementation(libs.play.services.location)
    implementation(libs.okhttp)
    implementation(libs.coil.compose)       // vignettes / photos en ligne (iNaturalist, Wikimedia Commons)
    implementation(libs.coil.network.okhttp)
    implementation(libs.androidx.browser) // connexion Google dans un onglet Custom Tabs
    implementation(libs.androidx.webkit) // vue 3D : WebView servie depuis les assets (WebViewAssetLoader)

    implementation(libs.rive.android)

    implementation(libs.play.services.ads)
    implementation(libs.ump) // TODO consentement RGPD : voir ads/AdsConsent.kt

    testImplementation(libs.junit)
}
