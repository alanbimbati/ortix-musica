// Scritto da Ortix Musica; il codice in src/ è di AntennaPod, senza modifiche (utils/antennapod.sh).
plugins { alias(libs.plugins.android.library) }

android {
    namespace = "de.danoeh.antennapod.net.common"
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
    implementation(project(":antennapod:net:ssl"))
    implementation(project(":antennapod:storage:preferences"))
    implementation(libs.androidx.annotation)
    implementation(libs.ktor.client.okhttp)
    implementation(libs.okhttp.urlconnection)
}

java { toolchain { languageVersion.set(JavaLanguageVersion.of(25)) } }

// Escluso senza toccare il sorgente: usa una classe interna di OkHttp sparita in OkHttp 5, e qui non lo chiama nessuno.
tasks.withType<JavaCompile>().configureEach { exclude("de/danoeh/antennapod/net/common/RedirectChecker.java") }
