import java.util.Properties

plugins {
    alias(libs.plugins.android)
    alias(libs.plugins.android.safeargs)
    id("kotlin-parcelize")
    alias(libs.plugins.kotlin.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.aboutlibraries)
}

// Ortix Musica ha una numerazione propria: parte da 0.1.0 e non segue quella di BoomingMusic.
val ortixVersionName = "0.7.0"
val ortixVersionCode = 10

android {
    compileSdk {
        version = release(37) {
            minorApiLevel = 2
        }
    }
    namespace = "com.mardous.booming"

    defaultConfig {
        minSdk = 25
        targetSdk = 36

        applicationId = "it.ortix.musica"
        versionCode = ortixVersionCode
        versionName = ortixVersionName

        // Una sola variante: quella senza servizi proprietari, con la rete spenta in partenza.
        resValue("bool", "network_features_enabled_by_default", "false")
        resValue("bool", "enable_builtin_updater", "false")
        resValue("bool", "enable_lyrically_provider", "false")
        resValue("bool", "enable_lastfm_integration", "false")
        buildConfigField("String", "ORIGINAL_VERSION", "\"1.4.3\"")
    }

    // La firma sta fuori dal repository. Senza chiave la versione release esce non firmata.
    val signingFile = File(System.getProperty("user.home"), ".config/ortix-musica/signing.properties")
    val releaseSigning = if (signingFile.exists()) {
        val signing = Properties().also { p -> signingFile.inputStream().use { p.load(it) } }
        signingConfigs.create("release") {
            keyAlias = signing.getProperty("keyAlias")
            keyPassword = signing.getProperty("keyPassword")
            storePassword = signing.getProperty("storePassword")
            storeFile = file(signing.getProperty("storeFile"))
            storeType = "PKCS12"
        }
    } else null

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = releaseSigning
        }
        debug {
            applicationIdSuffix = ".debug"
            versionNameSuffix = ".debug"
        }
    }
    buildFeatures {
        buildConfig = true
        resValues = true
        viewBinding = true
        compose = true
    }
    androidResources {
        generateLocaleConfig = true
        // Le altre traduzioni restano nel codice di partenza ma non coprono le funzioni nuove.
        localeFilters += listOf("en", "it")
    }
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64", "x86")
            isUniversalApk = true
        }
    }
    packaging {
        resources {
            excludes += "META-INF/LICENSE"
            excludes += "META-INF/NOTICE"
            excludes += "META-INF/java.properties"
            excludes += "META-INF/androidx/*/*/LICENSE.txt"
            excludes += "DebugProbesKt.bin"
        }
    }
    lint {
        abortOnError = true
        // Android minimo 7.1: una chiamata più recente senza controllo ferma anche la compilazione di rilascio.
        fatal += "NewApi"
        warning += listOf("ImpliedQuantity", "Instantiatable", "MissingQuantity", "MissingTranslation")
    }
    testOptions {
        unitTests {
            // Allows android.util.Log and other framework stubs to return defaults in JVM tests.
            isReturnDefaultValues = true
            isIncludeAndroidResources = true
        }
    }
    compileOptions {
        // java.time e java.util.Base64 mancano ad Android 7.1.
        isCoreLibraryDesugaringEnabled = true
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }
}

androidComponents {
    onVariants { variant ->
        variant.outputs.forEach { output ->
            val abi = output.filters.joinToString("-") { it.identifier }.ifEmpty { "universal" }
            output.outputFileName = "OrtixMusica-${output.versionName.get()}-${variant.buildType}-$abi.apk"
        }
    }
}

kotlin {
    compilerOptions {
        optIn.add("kotlin.RequiresOptIn")
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_21)
    }
    jvmToolchain(25)
}

dependencies {
    coreLibraryDesugaring(libs.desugar)
    implementation(libs.material.components)
    implementation(libs.androidx.core)
    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.concurrent.futures)
    implementation(libs.androidx.documentfile)
    implementation(libs.androidx.mediarouter)
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.palette)
    implementation(libs.androidx.preference)
    implementation(libs.androidx.constraintlayout)
    implementation(libs.androidx.swiperefreshlayout)
    implementation(libs.androidx.recyclerview)
    implementation(libs.androidx.cardview)
    implementation(libs.androidx.viewpager)
    implementation(libs.androidx.shapes)
    implementation(libs.accompanist.permissions)

    implementation(platform(libs.compose.bom))
    implementation(libs.compose.runtime.livedata)
    implementation(libs.compose.material3)
    implementation(libs.compose.ui)
    implementation(libs.compose.ui.tooling.preview)
    debugImplementation(libs.compose.ui.tooling)

    implementation(libs.bundles.kotlinx)
    implementation(libs.bundles.lifecycle)
    implementation(libs.bundles.media3)
    implementation(libs.bundles.navigation)
    implementation(libs.bundles.glance)
    implementation(libs.bundles.koin)
    implementation(libs.bundles.coil)
    implementation(libs.bundles.ktor)
    implementation(libs.bundles.markwon)

    implementation(libs.room)
    ksp(libs.room.compiler)

    implementation(libs.m3color)
    implementation(libs.coil.transformations)

    implementation(libs.balloon)
    implementation(libs.scrollbar)
    implementation(libs.reorderable)
    implementation(libs.compose.markdown)
    implementation(libs.aboutlibraries)

    implementation(libs.fadingedgelayout)
    implementation(libs.advrecyclerview) {
        isTransitive = true
    }
    implementation(libs.fastscroll)

    implementation(libs.customactivityoncrash)
    implementation(libs.keyboardvisibilityevent)

    // Kyant0/taglib 1.0.6 con libtaglib.so ricompilata da TagLib 2.2.1: utils/taglib.sh.
    implementation(files("libs/taglib-1.0.6-ortix1.aar"))
    implementation(libs.jaudiotagger)

    // Podcast: moduli di AntennaPod (docs/podcast.md)
    implementation(project(":antennapod:model"))
    implementation(project(":antennapod:event"))
    implementation(project(":antennapod:system"))
    implementation(project(":antennapod:parser:feed"))
    implementation(project(":antennapod:parser:media"))
    implementation(project(":antennapod:storage:database"))
    implementation(project(":antennapod:storage:preferences"))
    implementation(project(":antennapod:storage:importexport"))
    implementation(project(":antennapod:net:common"))
    implementation(project(":antennapod:net:ssl"))
    implementation(project(":antennapod:net:sync:service-interface"))
    implementation(project(":antennapod:net:download:service-interface"))
    implementation(project(":antennapod:ui:app-start-intent"))
    implementation(libs.androidx.work)
    implementation(libs.eventbus)

    implementation(libs.versioncompare)
    implementation(libs.commons.text)
    implementation(libs.juniversalchardet)

    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    // Le API org.json di Android sono vuote nei test: qui serve la libreria vera.
    testImplementation("org.json:json:20251224")
}
