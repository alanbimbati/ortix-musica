// Scritto da Ortix Musica; il codice in src/ è di AntennaPod, senza modifiche (utils/antennapod.sh).
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "de.danoeh.antennapod.storage.database"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    buildFeatures { buildConfig = true }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(project(":antennapod:event"))
    implementation(project(":antennapod:model"))
    implementation(project(":antennapod:net:download:service-interface"))
    implementation(project(":antennapod:net:sync:service-interface"))
    implementation(project(":antennapod:storage:preferences"))
    implementation(project(":antennapod:system"))
    implementation(project(":antennapod:ui:app-start-intent"))
    implementation(libs.androidx.core)
    implementation(libs.androidx.documentfile)
    implementation(libs.commons.io)
    implementation(libs.eventbus)
    implementation(libs.guava.android)
    implementation(libs.commons.lang3)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
