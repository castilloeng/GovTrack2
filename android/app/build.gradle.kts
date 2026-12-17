import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

// Servidor y token de pruebas: salen de android/local.properties (no se versiona).
//   govtrack.url   = http://localhost:5173   (con `adb reverse tcp:5173 tcp:5173`)
//   govtrack.token = salida de `node scripts/token_movil.mjs <usuario_id>` (carpeta web/)
val local = Properties().apply {
    rootProject.file("local.properties").takeIf { it.exists() }?.inputStream()?.use { load(it) }
}

android {
    namespace = "mx.govtrack.captura"
    compileSdk {
        version = release(36) {
            minorApiLevel = 1
        }
    }

    defaultConfig {
        applicationId = "mx.govtrack.captura"
        minSdk = 26
        targetSdk = 36
        versionCode = 1
        versionName = "0.2-prototipo"

        buildConfigField("String", "API_URL", "\"${local.getProperty("govtrack.url", "https://govtrack.rosain.workers.dev")}\"")
        buildConfigField("String", "API_TOKEN", "\"${local.getProperty("govtrack.token", "")}\"")
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)

    // Sincronización en segundo plano
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.kotlinx.coroutines.android)

    // Cámara
    implementation(libs.androidx.camera.core)
    implementation(libs.androidx.camera.camera2)
    implementation(libs.androidx.camera.lifecycle)
    implementation(libs.androidx.camera.view)

    // OCR en el dispositivo (modelo latino incluido en la app, sin conexión)
    implementation(libs.mlkit.text.recognition)

    testImplementation(libs.junit)
    testImplementation(libs.org.json) // org.json real: el de Android no existe en pruebas unitarias
}
