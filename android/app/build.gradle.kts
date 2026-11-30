plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

android {
    namespace = "fr.trottplay.app"
    compileSdk = 36

    defaultConfig {
        applicationId = "fr.trottplay.app"
        minSdk = 26
        targetSdk = 36
        versionCode = 2
        versionName = "0.2-tableau-de-bord"

        // Adresse du serveur en ligne et clé d'accès, fournies par GitHub au moment
        // de fabriquer l'APK (jamais écrites dans le code). Vides en local.
        val server = System.getenv("TROTTPLAY_SERVER") ?: ""
        val key = System.getenv("TROTTPLAY_KEY") ?: ""
        buildConfigField("String", "SERVER_URL", "\"$server\"")
        buildConfigField("String", "API_KEY", "\"$key\"")
    }

    buildTypes {
        release {
            isMinifyEnabled = false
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

kotlin {
    jvmToolchain(17)
}

dependencies {
    val composeBom = platform("androidx.compose:compose-bom:2025.09.00")
    implementation(composeBom)
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.material3:material3")
    implementation("androidx.activity:activity-compose:1.10.1")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")

    // Carte open source (affiche les tuiles OpenStreetMap)
    implementation("org.maplibre.gl:android-sdk:12.3.1")
}
