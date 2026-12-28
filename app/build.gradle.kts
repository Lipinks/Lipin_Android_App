import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "com.example.helloworld"
    compileSdk = 35

    defaultConfig {
        applicationId = "com.example.helloworld"
        minSdk = 26
        targetSdk = 35
        versionCode = 1
        versionName = "1.0"

        // Your own TMDB key, for movie posters and search. It stays in local.properties, out of git.
        val local = Properties().apply { rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) } }
        buildConfigField("String", "TMDB_KEY", "\"${local.getProperty("TMDB_KEY").orEmpty().trim()}\"")
    }

    buildTypes {
        // The one to install: faster and much smaller than the debug build.
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            // The same key as the debug build, so either installs over the other and Google
            // sign-in (tied to the key) keeps working.
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        // ScreensTest draws the real screens, so it needs the app's resources.
        unitTests.isIncludeAndroidResources = true
        unitTests.all { test ->
            // The drawing libraries are unpacked here; many computers don't allow running code from /tmp.
            val temp = layout.buildDirectory.dir("test-tmp").get().asFile
            test.doFirst { temp.mkdirs() }
            test.systemProperty("java.io.tmpdir", temp.path)
            test.maxHeapSize = "2g"
            test.maxParallelForks = 6
        }
    }
}

dependencies {
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.compose.ui:ui-tooling-preview")
    debugImplementation("androidx.compose.ui:ui-tooling")

    // Keeps screen state across rotation.
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    // Google sign-in and permission to read your Sheets.
    implementation("com.google.android.gms:play-services-auth:21.2.0")
    // Unit tests (run with ./gradlew testDebugUnitTest).
    testImplementation("junit:junit:4.13.2")
    // The real org.json for tests (Android's copy is only a stub outside a phone).
    testImplementation("org.json:json:20240303")
    // Draws every screen with sample data on the computer (ScreensTest), into app/build/screens.
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation(platform("androidx.compose:compose-bom:2024.12.01"))
    testImplementation("androidx.compose.ui:ui-test-junit4")
    testImplementation("io.github.takahirom.roborazzi:roborazzi:1.40.1")

    // Home-screen widget (Wake up, Office in, Office out, Sleep) and its background saving.
    implementation("androidx.glance:glance-appwidget:1.1.1")
    implementation("androidx.datastore:datastore-preferences:1.1.1")
    implementation("androidx.work:work-runtime-ktx:2.9.1")

    // Fingerprint lock when the app opens.
    implementation("androidx.biometric:biometric:1.1.0")
    implementation("androidx.fragment:fragment:1.8.5")
    // Lets Kotlin coroutines wait for Google Play services results.
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-play-services:1.8.1")
}
