// Scritto da Ortix Musica; il codice in src/ è di AntennaPod, senza modifiche (utils/antennapod.sh).
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "de.danoeh.antennapod.net.download.serviceinterface"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 25 }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":antennapod:model"))
    implementation(project(":antennapod:net:common"))
    implementation(project(":antennapod:storage:preferences"))
    implementation(libs.androidx.annotation)
    implementation(libs.commons.lang3)
    implementation(libs.commons.io)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
