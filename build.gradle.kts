plugins {
    // AGP 9 compiles Kotlin itself (built-in Kotlin), so the separate org.jetbrains.kotlin.android plugin is gone.
    id("com.android.application") version "9.3.0" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
    id("com.google.devtools.ksp") version "2.3.14" apply false
    id("com.android.test") version "9.3.0" apply false
    id("androidx.baselineprofile") version "1.5.0" apply false
}
