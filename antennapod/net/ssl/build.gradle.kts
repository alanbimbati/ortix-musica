// Scritto da Ortix Musica; il codice in src/ è di AntennaPod, senza modifiche (utils/antennapod.sh).
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "de.danoeh.antennapod.net.ssl"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(libs.androidx.annotation)
    implementation(libs.androidx.appcompat)
    implementation(libs.ktor.client.okhttp)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
