import java.util.Properties
plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.plugin.compose")
    id("com.google.devtools.ksp")
}
// Release upload key (Play App Signing). keystore.properties sits in the project root, is git-ignored and holds:
//   storeFile=/absolute/path/to/dayflow-upload.jks
//   storePassword=…   keyAlias=upload   keyPassword=…
// Without it, release builds fall back to the debug key (fine for side-loading, rejected by Play).
val keystoreProps = Properties().apply {
    rootProject.file("keystore.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}
val hasUploadKey = keystoreProps.getProperty("storeFile") != null

android {
    namespace = "com.dayflow.app"
    // 37.1: the newest AndroidX needs at least 37.1 to compile, and AGP 9.3 (the newest Android Studio supports)
    // is tested up to 37.1. targetSdk stays 36.
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        applicationId = "com.dayflow.app"
        minSdk = 31
        targetSdk = 36
        versionCode = 5
        versionName = "1.0.4"
        // in-memory database + test settings file, so instrumented tests never touch real data (ISS-33)
        testInstrumentationRunner = "com.dayflow.app.DayflowTestRunner"
    }
    signingConfigs {
        if (hasUploadKey) create("upload") {
            storeFile = file(keystoreProps.getProperty("storeFile"))
            storePassword = keystoreProps.getProperty("storePassword")
            keyAlias = keystoreProps.getProperty("keyAlias")
            keyPassword = keystoreProps.getProperty("keyPassword")
        }
    }
    buildTypes {
        release {
            // R8: strip unused code/resources (APK ~63 MB debug -> ~3.5 MB release)
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The upload key when keystore.properties exists; otherwise the debug key (side-loading only).
            signingConfig = signingConfigs.getByName(if (hasUploadKey) "upload" else "debug")
        }
        // Release code (R8, not debuggable) signed with the debug key: for measuring start-up and checking a
        // release-like build on a test phone. Never uploaded.
        create("benchmark") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += listOf("release")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildFeatures { compose = true; buildConfig = true }
    // Room schema JSONs (app/schemas) are packaged into instrumented tests so MigrationTestHelper can
    // build old database versions and check every migration.
    sourceSets { getByName("androidTest").assets.directories.add("$projectDir/schemas") }
}
kotlin { compilerOptions { jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17) } }
// Room writes one JSON per database version into app/schemas — commit them; they are the history migrations need.
ksp { arg("room.schemaLocation", "$projectDir/schemas") }

// After every release build: the new APK goes to the project root as Dayflow-v<versionName>.apk, and any older
// APKs in the root are moved into apk/ (never deleted; a same-named file already in apk/ gets a timestamp suffix).
// A root APK with the *same* name (rebuilding without a version bump) is archived too, never overwritten.
// APKs stay out of git (*.apk in .gitignore).
val publishReleaseApk = tasks.register("publishReleaseApk") {
    group = "build"; description = "Copies the release APK to the root and archives older APKs into apk/"
    val root = rootProject.layout.projectDirectory.asFile
    val built = layout.buildDirectory.file("outputs/apk/release/app-release.apk")
    val name = "Dayflow-v${android.defaultConfig.versionName}.apk"
    doLast {
        val archive = File(root, "apk").apply { mkdirs() }
        root.listFiles { f -> f.isFile && f.name.endsWith(".apk") }?.sortedBy { it.name }?.forEach { old ->
            var target = File(archive, old.name)
            if (target.exists()) target = File(archive, old.nameWithoutExtension + "-" + System.currentTimeMillis() + ".apk")
            check(old.renameTo(target)) { "Could not move ${old.name} into apk/" }
            println("Archived ${old.name} -> apk/${target.name}")
        }
        built.get().asFile.copyTo(File(root, name))
        println("Release APK -> $name")
    }
}
tasks.matching { it.name == "assembleRelease" }.configureEach { finalizedBy(publishReleaseApk) }
// The App Bundle goes to Google Play, which rejects debug-signed uploads — stop early instead.
tasks.matching { it.name == "bundleRelease" }.configureEach {
    doFirst { check(hasUploadKey) { "bundleRelease needs the upload key: create keystore.properties (see the top of app/build.gradle.kts)" } }
}
dependencies {
    constraints {
        // Navigation 3 brings serialization 1.7.3 into the app; room-testing needs ≥1.8, and the test APK reuses
        // the app's copy (MigrationTest failed with AbstractMethodError). Keep one, current version for both.
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-core:1.13.0")
        implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.13.0")
    }
    implementation(platform("androidx.compose:compose-bom:2026.11.01"))
    implementation("androidx.core:core-ktx:1.19.1")
    implementation("androidx.activity:activity-compose:1.13.0")
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-graphics")
    implementation("androidx.compose.material3:material3")
    // core set only; the 11 extra icons the app uses live in ui/icons (the extended set is ~13 MB of code)
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.11.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.11.1")
    // Navigation 3: the back stack is a plain list the app owns (ui/nav)
    implementation("androidx.navigation3:navigation3-runtime:1.2.2")
    implementation("androidx.navigation3:navigation3-ui:1.2.2")
    implementation("androidx.room:room-runtime:2.8.5")
    implementation("androidx.room:room-ktx:2.8.5")
    ksp("androidx.room:room-compiler:2.8.5")
    implementation("androidx.datastore:datastore-preferences:1.3.0")
    implementation("androidx.work:work-runtime-ktx:2.12.0")
    implementation("androidx.glance:glance-appwidget:1.2.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.11.0")
    // drag-and-drop reordering for Compose lists (Apache-2.0, github.com/Calvin-LL/Reorderable)
    implementation("sh.calvin.reorderable:reorderable:3.1.0")

    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")   // History.kt uses org.json, which is only a stub in unit tests
    androidTestImplementation("androidx.test.ext:junit:1.3.0")
    androidTestImplementation("androidx.test:runner:1.7.0")
    androidTestImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.11.0")
    androidTestImplementation("androidx.test:rules:1.7.0")
    androidTestImplementation("androidx.test.espresso:espresso-core:3.7.0")
    androidTestImplementation("androidx.room:room-testing:2.8.5")
    androidTestImplementation(platform("androidx.compose:compose-bom:2026.11.01"))
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4-accessibility")
    debugImplementation("androidx.compose.ui:ui-test-manifest")
}
