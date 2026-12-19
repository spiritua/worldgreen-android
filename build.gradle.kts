// Fichier racine : déclare les plugins sans les appliquer.
// AGP 9 compile le Kotlin lui-même (« built-in Kotlin ») : pas de plugin org.jetbrains.kotlin.android.
plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.ksp) apply false
}
