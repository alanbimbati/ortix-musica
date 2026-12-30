// Scritto da Ortix Musica; il codice in src/ è di AntennaPod, senza modifiche (utils/antennapod.sh).
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "de.danoeh.antennapod.parser.feed"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":antennapod:model"))
    implementation(libs.androidx.core)
    implementation(libs.commons.lang3)
    implementation(libs.commons.io)
    implementation(libs.jsoup)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
