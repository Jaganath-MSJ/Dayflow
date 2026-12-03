plugins {
    id("com.android.test")
    id("androidx.baselineprofile")
}

/*
 * The app's baseline profile (P7): BaselineProfileGenerator walks the common journey (start → Today → Plan → Routines
 * → Progress) and the plugin writes the result into app/src/<variant>/generated/baselineProfiles. StartupBenchmark
 * measures cold start with and without it. Run on a test emulator only:
 *   ANDROID_SERIAL=emulator-5560 ./gradlew :app:generateBaselineProfile
 *   ANDROID_SERIAL=emulator-5560 ./gradlew :baselineprofile:connectedBenchmarkReleaseAndroidTest
 */
android {
    namespace = "com.dayflow.baselineprofile"
    compileSdk { version = release(37) { minorApiLevel = 1 } }
    defaultConfig {
        minSdk = 31
        targetSdk = 36
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // the test emulator: numbers are for comparing with and without the profile, not absolute
        testInstrumentationRunnerArguments["androidx.benchmark.suppressErrors"] = "EMULATOR"
    }
    targetProjectPath = ":app"
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

baselineProfile { useConnectedDevices = true }

dependencies {
    implementation("androidx.test.ext:junit:1.3.0")
    implementation("androidx.test.uiautomator:uiautomator:2.4.1")
    implementation("androidx.benchmark:benchmark-macro-junit4:1.5.0")
}
