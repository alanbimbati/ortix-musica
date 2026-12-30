// Scritto da Ortix Musica; il codice in src/ è di AntennaPod, senza modifiche (utils/antennapod.sh).
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "de.danoeh.antennapod.ui.appstartintent"
    compileSdk { version = release(37) { minorApiLevel = 2 } }
    defaultConfig { minSdk = 26 }
    buildFeatures { buildConfig = true }
    defaultConfig.buildConfigField("boolean", "USE_MEDIA3_PLAYBACK_SERVICE", "true")
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
}

dependencies {
    implementation(libs.androidx.annotation)
    implementation(libs.media3.session)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }
