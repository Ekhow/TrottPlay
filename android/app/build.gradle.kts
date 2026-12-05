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
        // Numéro de version automatique : chaque APK fabriqué par GitHub a un numéro plus grand,
        // ce qui permet à l'app de savoir qu'une mise à jour existe.
        val build = System.getenv("GITHUB_RUN_NUMBER")?.toIntOrNull()
        versionCode = 100 + (build ?: 0)
        versionName = "0.5" + (build?.let { ".$it" } ?: "-local")

        // Adresse du serveur en ligne (VPS, en service depuis le 30/11) et clé d'accès, fournies par GitHub au moment
        // de fabriquer l'APK (jamais écrites dans le code). Vides en local.
        val server = System.getenv("TROTTPLAY_SERVER") ?: ""
        val key = System.getenv("TROTTPLAY_KEY") ?: ""
        buildConfigField("String", "SERVER_URL", "\"$server\"")
        buildConfigField("String", "API_KEY", "\"$key\"")
    }

    // Même signature à chaque APK fabriqué, pour qu'une nouvelle version s'installe
    // par-dessus l'ancienne. C'est la clé « debug » standard d'Android (mots de passe
    // publics « android ») : elle ne protège rien, elle sert juste à rester identique.
    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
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
    implementation("androidx.core:core-ktx:1.16.0")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.2")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    // Fenêtre Android « Activer la localisation ? » en un appui
    implementation("com.google.android.gms:play-services-location:21.3.0")

    // Carte open source (affiche les tuiles OpenStreetMap)
    implementation("org.maplibre.gl:android-sdk:12.3.1")
}
